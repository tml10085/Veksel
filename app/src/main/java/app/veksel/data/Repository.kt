package app.veksel.data

import androidx.room.withTransaction
import app.veksel.core.Direction
import app.veksel.core.Duplicates
import app.veksel.core.FallbackExtractor
import app.veksel.core.MerchantMemoryKey
import app.veksel.core.NotificationText
import app.veksel.core.ParseResult
import kotlinx.coroutines.flow.Flow

/** 根据历史记忆给出的默认账户与分类建议 */
data class MerchantSuggestion(
    val account: Account?,
    val category: Category?,
)

class Repository(
    private val db: AppDatabase,
    val settings: Settings,
    val rules: RuleStore,
) {
    val accounts get() = db.accounts()
    val categories get() = db.categories()
    val transactions get() = db.transactions()
    val merchantMemories get() = db.merchantMemories()
    val rawCaptures get() = db.rawCaptures()
    val pending get() = db.pending()
    val exporter get() = Exporter(db)

    suspend fun seedIfEmpty() {
        db.withTransaction {
            if (db.categories().count() == 0) {
                DefaultData.expense.forEachIndexed { i, (name, children) ->
                    val parent = db.categories().insert(Category(name = name, kind = TxKind.EXPENSE, sortOrder = i))
                    children.forEachIndexed { j, child ->
                        db.categories().insert(Category(name = child, kind = TxKind.EXPENSE, parentId = parent, sortOrder = j))
                    }
                }
                DefaultData.income.forEachIndexed { i, name ->
                    db.categories().insert(Category(name = name, kind = TxKind.INCOME, sortOrder = i))
                }
                settings.categoryDefaultsVersion = DefaultData.CATEGORY_VERSION
            }
            if (db.accounts().count() == 0) DefaultData.accounts.forEach { db.accounts().insert(it) }
        }
        if (settings.categoryDefaultsVersion < DefaultData.CATEGORY_VERSION) {
            addMissingDefaultCategories()
            settings.categoryDefaultsVersion = DefaultData.CATEGORY_VERSION
        }
    }

    /**
     * 默认分类表更新后，给已经在用的数据库补上缺的分类：按名字（含已归档的）找，找不到才加，
     * 加在同级最后面。不删、不改、不移动已有分类。
     */
    internal suspend fun addMissingDefaultCategories() = db.withTransaction {
        val all = db.categories().all().toMutableList()
        suspend fun ensure(name: String, kind: TxKind, parentId: Long?): Long {
            all.firstOrNull { it.name == name && it.kind == kind && it.parentId == parentId }?.let { return it.id }
            val order = (all.filter { it.kind == kind && it.parentId == parentId }.maxOfOrNull { it.sortOrder } ?: -1) + 1
            val c = Category(name = name, kind = kind, parentId = parentId, sortOrder = order)
            val id = db.categories().insert(c)
            all += c.copy(id = id)
            return id
        }
        DefaultData.expense.forEach { (name, children) ->
            val parent = ensure(name, TxKind.EXPENSE, null)
            children.forEach { ensure(it, TxKind.EXPENSE, parent) }
        }
        DefaultData.income.forEach { ensure(it, TxKind.INCOME, null) }
    }

    // ---------- 商户历史记忆 ----------

    /**
     * 按商户名（和可选来源、币种、收支方向）查找之前记住的分类与账户。
     * 同来源精确匹配优先，其次取该商户最近一次用过的有效分类/账户。
     */
    suspend fun suggestForMerchant(
        merchant: String?,
        kind: TxKind,
        sourceId: String? = null,
        currency: String? = null,
    ): MerchantSuggestion {
        if (kind == TxKind.TRANSFER) return MerchantSuggestion(null, null)
        val key = MerchantMemoryKey.normalize(merchant) ?: return MerchantSuggestion(null, null)
        val src = sourceId?.trim().orEmpty()
        val exact = db.merchantMemories().findExact(key, src)
        val all = db.merchantMemories().findAllForMerchant(key)
        val candidates = listOfNotNull(exact) + all.filterNot { it.id == exact?.id }
        if (candidates.isEmpty()) return MerchantSuggestion(null, null)

        val activeCategories = db.categories().active().filter { it.kind == kind }.associateBy { it.id }
        val activeAccounts = db.accounts().active().associateBy { it.id }

        val category = candidates.firstNotNullOfOrNull { m -> m.categoryId?.let { activeCategories[it] } }
        val account = candidates.firstNotNullOfOrNull { m ->
            val a = m.accountId?.let { activeAccounts[it] } ?: return@firstNotNullOfOrNull null
            if (currency == null || a.currency.equals(currency, ignoreCase = true)) a else null
        }
        return MerchantSuggestion(account = account, category = category)
    }

    /** [isNew]：新记的一笔才算一次使用；修改已有交易只更新分类/账户，不加 hitCount */
    private suspend fun recordMerchantMemory(t: TransactionEntity, isNew: Boolean = true) {
        if (t.kind == TxKind.TRANSFER) return
        val key = MerchantMemoryKey.normalize(t.merchant) ?: return
        if (t.categoryId == null && t.accountId <= 0L) return
        val src = t.sourceId?.trim().orEmpty()
        val now = System.currentTimeMillis()
        val existing = db.merchantMemories().findExact(key, src)
        if (existing == null) {
            db.merchantMemories().upsert(
                MerchantMemory(
                    merchantKey = key,
                    sourceId = src,
                    categoryId = t.categoryId,
                    accountId = t.accountId.takeIf { it > 0L },
                    hitCount = 1,
                    updatedAt = now,
                )
            )
        } else {
            db.merchantMemories().update(
                existing.copy(
                    categoryId = t.categoryId ?: existing.categoryId,
                    accountId = t.accountId.takeIf { it > 0L } ?: existing.accountId,
                    hitCount = existing.hitCount + if (isNew) 1 else 0,
                    updatedAt = now,
                )
            )
        }
    }

    // ---------- 通知 → 待确认 ----------

    /** 一条通知的处理结果；只有 [created] 不为空时需要弹确认通知 */
    data class CaptureOutcome(val captureId: Long, val created: PendingTransaction?)

    /**
     * 存原文、解析、查重。返回 null 表示不用存（不在白名单、被 captureIf 过滤、或者是同一条通知的重复推送）。
     */
    suspend fun capture(
        n: NotificationText,
        key: String,
        subText: String?,
        postedAt: Long,
        receivedAt: Long = System.currentTimeMillis(),
    ): CaptureOutcome? {
        val engine = rules.engine
        val watched = engine.shouldCapture(n)
        if (!watched && (!settings.captureAll.value || n.packageName in engine.watchedPackages)) return null

        return db.withTransaction {
            val same = db.rawCaptures().countSame(n.packageName, key, n.title, n.text, n.bigText, postedAt, receivedAt - REPOST_WINDOW_MILLIS)
            if (same > 0) return@withTransaction null

            val result = if (watched) engine.parse(n) else ParseResult.UnknownPackage
            val (status, sourceId, detail) = describe(result)
            val raw = RawCapture(
                packageName = n.packageName, notificationKey = key,
                title = n.title, text = n.text, bigText = n.bigText, subText = subText,
                postedAt = postedAt, receivedAt = receivedAt,
                status = status, sourceId = sourceId, detail = detail,
            )
            val rawId = db.rawCaptures().insert(raw)
            if (watched) settings.lastCaptureAt = receivedAt
            val created = (if (watched) parsedOrFallback(n, result) else null)?.let { createPending(rawId, it, postedAt) }
            CaptureOutcome(rawId, created)
        }
    }

    /**
     * 规则认出来就用规则的结果；规则没匹配上（或匹配了但读不出金额）时，用兜底在原文里找唯一一个「币种 + 金额」。
     * 兜底的结果 patternId 是 [FallbackExtractor.PATTERN_ID]，待确认里会标成「请核对」。
     */
    private fun parsedOrFallback(n: NotificationText, result: ParseResult): ParseResult.Parsed? {
        if (result is ParseResult.Parsed) return result
        val sourceId = when (result) {
            is ParseResult.NoMatch -> result.sourceId
            is ParseResult.Failed -> result.sourceId
            else -> return null // 规则明确说不是交易（Ignored），或者不在白名单
        }
        val version = rules.sources.firstOrNull { it.id == sourceId }?.version ?: 0
        return FallbackExtractor.extract(n, sourceId, version)?.let { ParseResult.Parsed(it) }
    }

    /**
     * 改了规则以后，对一条旧通知重新解析。已经有待确认/已入账的不会重复生成；
     * 但如果之前是兜底猜的、还没处理，现在规则认出来了，就把那条待确认换成规则的结果（作为 created 返回，重新发确认通知）。
     */
    suspend fun reparse(rawId: Long): CaptureOutcome? = db.withTransaction {
        val raw = db.rawCaptures().get(rawId) ?: return@withTransaction null
        val n = NotificationText(raw.packageName, raw.title, raw.text, raw.bigText)
        val result = rules.engine.parse(n)
        val (status, sourceId, detail) = describe(result)
        db.rawCaptures().update(raw.copy(status = status, sourceId = sourceId ?: raw.sourceId, detail = detail))
        val existing = db.pending().forCapture(rawId)
        val created = if (existing.isEmpty()) {
            parsedOrFallback(n, result)?.let { createPending(rawId, it, raw.postedAt) }
        } else {
            val guessed = existing.firstOrNull { it.status == PendingStatus.PENDING && it.needsReview }
            val tx = (result as? ParseResult.Parsed)?.tx
            if (guessed != null && tx != null) {
                val updated = guessed.copy(
                    sourceId = tx.sourceId, patternId = tx.patternId, ruleVersion = tx.ruleVersion,
                    kind = if (tx.direction == Direction.INCOME) TxKind.INCOME else TxKind.EXPENSE,
                    amountMinor = tx.amountMinor, currency = tx.currency, merchant = tx.merchant, card = tx.card,
                )
                db.pending().update(updated)
                updated
            } else null
        }
        CaptureOutcome(rawId, created)
    }

    private fun describe(r: ParseResult): Triple<CaptureStatus, String?, String?> = when (r) {
        is ParseResult.Parsed -> Triple(CaptureStatus.PARSED, r.tx.sourceId, r.tx.patternId)
        is ParseResult.Ignored -> Triple(CaptureStatus.IGNORED, r.sourceId, r.patternId)
        is ParseResult.NoMatch -> Triple(CaptureStatus.NO_MATCH, r.sourceId, null)
        is ParseResult.Failed -> Triple(CaptureStatus.FAILED, r.sourceId, "${r.patternId}：${r.reason}")
        ParseResult.UnknownPackage -> Triple(CaptureStatus.UNWATCHED, null, null)
    }

    private suspend fun createPending(rawId: Long, parsed: ParseResult.Parsed, time: Long): PendingTransaction {
        val tx = parsed.tx
        val window = settings.duplicateWindowMinutes * 60_000L
        val from = time - window
        val to = time + window
        val txDup = Duplicates.findPossible(
            tx.amountMinor, tx.currency, time,
            db.transactions().findSimilar(tx.amountMinor, tx.currency, from, to)
                .map { Duplicates.Candidate(it.id, it.amountMinor, it.currency, it.occurredAt) },
            window,
        )
        val pendingDup = if (txDup == null) Duplicates.findPossible(
            tx.amountMinor, tx.currency, time,
            db.pending().findSimilarOpen(tx.amountMinor, tx.currency, from, to)
                .map { Duplicates.Candidate(it.id, it.amountMinor, it.currency, it.occurredAt) },
            window,
        ) else null
        val p = PendingTransaction(
            rawCaptureId = rawId,
            sourceId = tx.sourceId,
            patternId = tx.patternId,
            ruleVersion = tx.ruleVersion,
            kind = if (tx.direction == Direction.INCOME) TxKind.INCOME else TxKind.EXPENSE,
            amountMinor = tx.amountMinor,
            currency = tx.currency,
            merchant = tx.merchant,
            card = tx.card,
            occurredAt = time,
            possibleDuplicateTxId = txDup?.id,
            possibleDuplicatePendingId = pendingDup?.id,
        )
        return p.copy(id = db.pending().insert(p))
    }

    /**
     * 待确认交易默认记到哪个账户：
     * 1. 绑定了这个来源、币种相同的优先；
     * 2. 该商户同来源同币种的历史记忆账户；
     * 3. 绑定了这个来源的其他币种账户。
     * 都没有就返回 null（这时只能打开 app 手动选）。
     */
    suspend fun defaultAccountFor(p: PendingTransaction): Account? {
        val active = db.accounts().active()
        // 带卡的（一个钱包 app 里有多张卡）：只认这张卡记住的账户。没记住过的新卡返回 null，
        // 要用户在「修改」里选一次，确认后自动记住（见 [confirm]）。
        p.card?.let { card ->
            val remembered = db.cardAccounts().find(p.sourceId, card) ?: return null
            return active.firstOrNull { it.id == remembered.accountId }
        }
        val bound = active.filter { p.sourceId in it.sources() }
        bound.firstOrNull { it.currency == p.currency }?.let { return it }
        suggestForMerchant(p.merchant, p.kind, p.sourceId, p.currency).account?.let { return it }
        return bound.firstOrNull()
    }

    /** 待确认交易根据历史记忆推荐的默认分类 */
    suspend fun defaultCategoryFor(p: PendingTransaction): Category? =
        suggestForMerchant(p.merchant, p.kind, p.sourceId, p.currency).category

    /**
     * 直接按识别结果入账（通知上的「记一笔」）。没有默认账户、或者金额是兜底猜的（要先核对）时返回 null。
     */
    suspend fun quickConfirm(pendingId: Long): Long? {
        val p = db.pending().get(pendingId) ?: return null
        if (p.status != PendingStatus.PENDING) return p.transactionId
        if (p.needsReview) return null
        val account = defaultAccountFor(p) ?: return null
        val category = defaultCategoryFor(p)
        return confirm(p, TransactionEntity(
            kind = p.kind,
            amountMinor = p.amountMinor,
            currency = p.currency,
            accountId = account.id,
            categoryId = category?.id,
            merchant = p.merchant,
            occurredAt = p.occurredAt,
        ))
    }

    /** 用户核对/修改后入账。[draft] 里的来源字段会被这里覆盖。 */
    suspend fun confirm(p: PendingTransaction, draft: TransactionEntity): Long = db.withTransaction {
        val current = db.pending().get(p.id)
        if (current != null && current.status != PendingStatus.PENDING) {
            current.transactionId?.let { return@withTransaction it }
        }
        val normalized = normalizeTransferFields(draft).copy(
            id = 0,
            origin = TxOrigin.NOTIFICATION,
            rawCaptureId = p.rawCaptureId,
            sourceId = p.sourceId,
            ruleVersion = p.ruleVersion,
        )
        val id = db.transactions().insert(normalized)
        db.pending().update(p.copy(status = PendingStatus.CONFIRMED, transactionId = id))
        recordMerchantMemory(normalized)
        // 记住这张卡记到哪个账户；下次同一张卡直接用
        if (p.card != null && normalized.kind != TxKind.TRANSFER) {
            db.cardAccounts().upsert(CardAccount(sourceId = p.sourceId, card = p.card, accountId = normalized.accountId))
        }
        id
    }

    /** 某个账户记住了哪些卡（账户编辑页显示，可以解除） */
    fun observeCardsFor(accountId: Long): Flow<List<CardAccount>> = db.cardAccounts().observeForAccount(accountId)

    suspend fun forgetCard(id: Long) = db.cardAccounts().delete(id)

    /** 待确认页「没认出来的通知」：最近 [days] 天 */
    fun observeUnrecognized(days: Int = 7): Flow<List<RawCapture>> =
        db.rawCaptures().observeUnrecognized(System.currentTimeMillis() - days * 24 * 60 * 60_000L)

    suspend fun dismissUnrecognized(rawId: Long) = db.rawCaptures().dismiss(rawId)

    suspend fun dismiss(pendingId: Long) {
        val p = db.pending().get(pendingId) ?: return
        if (p.status == PendingStatus.PENDING) db.pending().update(p.copy(status = PendingStatus.DISMISSED))
    }

    // ---------- 手动记账和账户 ----------

    suspend fun saveTransaction(t: TransactionEntity): Long = db.withTransaction {
        val normalized = normalizeTransferFields(t)
        val id = if (normalized.id == 0L) {
            db.transactions().insert(normalized)
        } else {
            db.transactions().update(normalized)
            normalized.id
        }
        recordMerchantMemory(normalized, isNew = t.id == 0L)
        id
    }

    private suspend fun normalizeTransferFields(t: TransactionEntity): TransactionEntity {
        return if (t.kind == TxKind.TRANSFER) {
            require(t.toAccountId != null && t.toAccountId != t.accountId) { "转账必须选择不同的转入账户" }
            val toAmount = t.toAmountMinor ?: run {
                // 只有同币种转账才能用转出金额顶上；跨币种时两边的数（甚至小数位数）都不一样
                val toCurrency = db.accounts().get(t.toAccountId)?.currency
                require(toCurrency == null || toCurrency.equals(t.currency, ignoreCase = true)) {
                    "跨币种转账要填转入金额（$toCurrency）"
                }
                t.amountMinor
            }
            t.copy(categoryId = null, toAmountMinor = toAmount)
        } else {
            t.copy(toAccountId = null, toAmountMinor = null)
        }
    }

    suspend fun deleteTransaction(id: Long) = db.transactions().delete(id)

    /** 账户有交易后不能再改币种 */
    suspend fun canChangeCurrency(accountId: Long): Boolean =
        accountId == 0L || db.accounts().transactionCount(accountId) == 0

    sealed interface AccountSaveResult {
        data class Saved(val id: Long) : AccountSaveResult
        data object CurrencyLocked : AccountSaveResult
    }

    suspend fun saveAccount(a: Account): AccountSaveResult = db.withTransaction {
        if (a.id == 0L) return@withTransaction AccountSaveResult.Saved(db.accounts().insert(a))
        val old = db.accounts().get(a.id)
        if (old != null && old.currency != a.currency && db.accounts().transactionCount(a.id) > 0) {
            return@withTransaction AccountSaveResult.CurrencyLocked
        }
        db.accounts().update(a)
        AccountSaveResult.Saved(a.id)
    }

    /** 没有交易的账户直接删除，有交易的只归档 */
    suspend fun removeAccount(a: Account) = db.withTransaction {
        if (db.accounts().transactionCount(a.id) == 0) db.accounts().delete(a.id)
        else db.accounts().update(a.copy(archived = true))
    }

    fun observeOpenPendingCount(): Flow<Int> = db.pending().observeOpenCount()

    private companion object {
        /** 同一条通知（同 key 同内容）在这段时间内重复推送就不再存 */
        const val REPOST_WINDOW_MILLIS = 30 * 60_000L
    }
}
