package app.veksel.data

import app.veksel.tr

import androidx.room.withTransaction
import app.veksel.core.Direction
import app.veksel.core.Duplicates
import app.veksel.core.FallbackExtractor
import app.veksel.core.Fx
import app.veksel.core.FxCost
import app.veksel.core.FxCostResult
import app.veksel.core.FxLeg
import app.veksel.core.FxRate
import app.veksel.core.MerchantMemoryKey
import app.veksel.core.Money
import app.veksel.core.NotificationText
import app.veksel.core.ParseResult
import app.veksel.core.RateBook
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 根据历史记忆给出的默认账户与分类建议 */
data class MerchantSuggestion(
    val account: Account?,
    val category: Category?,
)

/** 一次汇率同步的结果：取到几条汇率、补锁了几笔交易 */
data class FxSyncResult(val fetched: Int, val locked: Int, val error: String? = null)

/** 一笔换汇和它的成本；[costBase] / [paidBase] 是折成主币种的成本和付出金额（没有汇率是 null） */
data class FxCostItem(val row: TransactionRow, val leg: FxLeg, val result: FxCostResult, val costBase: Long?, val paidBase: Long?)

/** 一段时间里的换汇成本：[items] 新的在前；[missingRate] 是查不到中间价、没算进去的笔数 */
data class FxCostSummary(val items: List<FxCostItem>, val missingRate: Int)

class Repository(
    private val db: AppDatabase,
    val settings: Settings,
    val rules: RuleStore,
    /** 联网取汇率；测试里换成假的 */
    private val fetcher: RateFetcher = FrankfurterFetcher(),
    /** 后台补汇率用；为空（测试）时不自动联网 */
    private val scope: CoroutineScope? = null,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    val accounts get() = db.accounts()
    val categories get() = db.categories()
    val transactions get() = db.transactions()
    val merchantMemories get() = db.merchantMemories()
    val rawCaptures get() = db.rawCaptures()
    val pending get() = db.pending()
    val exporter get() = Exporter(db, settings.baseCurrency)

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

    /** 商户名里有这些词、又没有记忆时，默认选同名分类（收入、支出各找各的） */
    private val KEYWORD_CATEGORIES = listOf(Regex("红包") to "红包")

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
        val activeCategories = db.categories().active().filter { it.kind == kind }.associateBy { it.id }
        // 没有记忆时按关键词猜：「张三的红包」「微信红包-发出群红包」→ 同方向里叫「红包」的分类
        val keyword = KEYWORD_CATEGORIES.firstOrNull { (re, _) -> re.containsMatchIn(merchant.orEmpty()) }?.second
            ?.let { name -> activeCategories.values.firstOrNull { it.name == name } }
        if (candidates.isEmpty()) return MerchantSuggestion(null, keyword)

        val activeAccounts = db.accounts().active().associateBy { it.id }

        val category = candidates.firstNotNullOfOrNull { m -> m.categoryId?.let { activeCategories[it] } } ?: keyword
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
        val normalized = withLockedRate(normalizeOffset(normalizeTransferFields(draft))).copy(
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
        if (normalized.baseCurrency == null || normalized.kind == TxKind.TRANSFER || normalized.accountAmountMinor != null) requestRateSync()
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
        val normalized = withLockedRate(normalizeOffset(normalizeTransferFields(t)))
        if (normalized.id != 0L) checkStillCoversOffsets(normalized)
        val id = if (normalized.id == 0L) {
            db.transactions().insert(normalized)
        } else {
            db.transactions().update(normalized)
            // 支出改成了收入或转账：原来冲减它的收入变回普通收入
            if (normalized.kind != TxKind.EXPENSE) db.transactions().clearOffsetsTo(normalized.id)
            normalized.id
        }
        recordMerchantMemory(normalized, isNew = t.id == 0L)
        // 没锁上汇率，或者涉及换汇（算换汇成本要两种币种当天的中间价）：去补汇率
        if (normalized.baseCurrency == null || normalized.kind == TxKind.TRANSFER || normalized.accountAmountMinor != null) requestRateSync()
        id
    }

    /**
     * 转账字段和「账户实际扣款 / 入账」：
     * - 转账：要有不同的转入账户；跨币种要填转入金额，同币种用转出金额；不用 accountAmountMinor；
     * - 支出 / 收入：清掉转账字段；只有交易币种和账户币种不同时才留 accountAmountMinor（必须是正数）。
     */
    private suspend fun normalizeTransferFields(t: TransactionEntity): TransactionEntity {
        return if (t.kind == TxKind.TRANSFER) {
            require(t.toAccountId != null && t.toAccountId != t.accountId) { tr("转账必须选择不同的转入账户", "A transfer needs a different destination account") }
            val toAmount = t.toAmountMinor ?: run {
                // 只有同币种转账才能用转出金额顶上；跨币种时两边的数（甚至小数位数）都不一样
                val toCurrency = db.accounts().get(t.toAccountId)?.currency
                require(toCurrency == null || toCurrency.equals(t.currency, ignoreCase = true)) {
                    tr("跨币种转账要填转入金额（$toCurrency）", "A cross-currency transfer needs the amount received ($toCurrency)")
                }
                t.amountMinor
            }
            t.copy(categoryId = null, toAmountMinor = toAmount, accountAmountMinor = null)
        } else {
            val accountCurrency = db.accounts().get(t.accountId)?.currency
            val keep = t.accountAmountMinor != null && (t.kind == TxKind.EXPENSE || t.kind == TxKind.INCOME) &&
                accountCurrency != null && !accountCurrency.equals(t.currency, ignoreCase = true)
            if (keep) require(t.accountAmountMinor!! > 0) { tr("账户实际扣款 / 入账金额必须大于 0", "The account amount must be above 0") }
            t.copy(toAccountId = null, toAmountMinor = null, accountAmountMinor = if (keep) t.accountAmountMinor else null)
        }
    }

    /** 删一笔交易。删的是被冲减过的支出时，冲减它的收入变回普通收入（钱确实到账了，不能跟着删） */
    suspend fun deleteTransaction(id: Long) = db.withTransaction {
        db.transactions().clearOffsetsTo(id)
        db.transactions().delete(id)
    }

    // ---------- 冲减（退款、报销、别人还我的钱） ----------

    /**
     * 检查并补全冲减字段：只有收入能冲减，冲减对象必须是另一笔支出；
     * 同币种时冲减金额就是这笔收入的金额，跨币种时用 [TransactionEntity.offsetMinor]（那笔支出的币种）；
     * 加上别的冲减不能超过那笔支出。
     */
    private suspend fun normalizeOffset(t: TransactionEntity): TransactionEntity {
        if (t.kind != TxKind.INCOME || t.offsetOfId == null) return t.copy(offsetOfId = null, offsetMinor = null)
        val target = db.transactions().get(t.offsetOfId)?.takeIf { it.kind == TxKind.EXPENSE && it.id != t.id }
            ?: throw IllegalArgumentException(tr("被冲减的那笔支出不在了，请重新选", "The offset expense no longer exists; please pick again"))
        val minor = (if (target.currency.equals(t.currency, ignoreCase = true)) t.amountMinor else t.offsetMinor)
            ?.takeIf { it > 0 } ?: throw IllegalArgumentException(tr("跨币种冲减要填冲减多少（${target.currency}）", "A cross-currency offset needs the amount (${target.currency})"))
        val left = target.amountMinor - db.transactions().offsetTotal(target.id, excludeId = t.id)
        require(minor <= left) {
            tr("超过了那笔支出还没冲减的部分（还剩 ${Money.format(left.coerceAtLeast(0), target.currency)} ${target.currency}）", "More than what's left to offset on that expense (${Money.format(left.coerceAtLeast(0), target.currency)} ${target.currency} left)")
        }
        return t.copy(offsetMinor = minor)
    }

    /** 改一笔被冲减过的支出时，金额不能小于已经冲减的部分（换了币种也不行） */
    private suspend fun checkStillCoversOffsets(t: TransactionEntity) {
        if (t.kind != TxKind.EXPENSE) return
        val covered = db.transactions().offsetTotal(t.id, excludeId = 0)
        if (covered == 0L) return
        val old = db.transactions().get(t.id) ?: return
        require(old.currency.equals(t.currency, ignoreCase = true)) { tr("这笔支出已经被冲减过，不能改币种；先取消那几笔冲减", "This expense has offsets, so its currency can't change; remove those offsets first") }
        require(t.amountMinor >= covered) {
            tr("这笔支出已经被冲减了 ${Money.format(covered, t.currency)} ${t.currency}，金额不能比它小", "This expense is already offset by ${Money.format(covered, t.currency)} ${t.currency}; the amount can't be lower")
        }
    }

    /**
     * 可以被冲减的支出：这笔收入之前 [OFFSET_LOOKBACK_DAYS] 天到之后 7 天（先垫钱后报销、先付款后退款都在这个范围），
     * 还没被冲减完的。新的在前。
     */
    suspend fun offsetCandidates(incomeAt: Long): List<TransactionRow> {
        val day = 24 * 60 * 60_000L
        return db.transactions().expensesBetween(incomeAt - OFFSET_LOOKBACK_DAYS * day, incomeAt + 7 * day)
            .filter { it.amountMinor > it.offsetTotalMinor }
    }

    /** 被冲减的那笔支出（编辑页显示用） */
    suspend fun offsetTarget(expenseId: Long): TransactionRow? =
        db.transactions().expenseRow(expenseId)

    fun observeOffsetsOf(expenseId: Long): Flow<List<TransactionRow>> = db.transactions().observeOffsetsOf(expenseId)

    /** 跨币种冲减的参考金额：按收入那天的汇率把收入金额换成支出的币种；没有汇率返回 null */
    suspend fun suggestOffsetMinor(incomeMinor: Long, incomeCurrency: String, incomeAt: Long, expenseCurrency: String): Long? {
        if (incomeCurrency.equals(expenseCurrency, ignoreCase = true)) return incomeMinor
        val day = dayOf(incomeAt)
        val r = rateBookAround(day).rate(incomeCurrency, expenseCurrency, day) ?: return null
        return Fx.convertMinor(incomeMinor, incomeCurrency, r, expenseCurrency)
    }

    /** 账户现在的余额（和账户页显示的同一个算法） */
    suspend fun balanceOf(accountId: Long): Long =
        db.accounts().observeBalances().first().firstOrNull { it.accountId == accountId }?.balanceMinor ?: 0L

    /**
     * 余额校准：把账户余额改成 [actualMinor]。差额记一笔 [TxKind.ADJUST]（金额带正负号），不算支出也不算收入，
     * 以前的交易都不动。已经对上（差额 0）时什么都不记，返回 null；否则返回差额。
     */
    suspend fun adjustBalance(accountId: Long, actualMinor: Long, now: Long = System.currentTimeMillis()): Long? =
        db.withTransaction {
            val account = db.accounts().get(accountId) ?: error(tr("账户不存在", "Account doesn't exist"))
            val diff = actualMinor - balanceOf(accountId)
            if (diff == 0L) return@withTransaction null
            db.transactions().insert(withLockedRate(TransactionEntity(
                kind = TxKind.ADJUST, amountMinor = diff, currency = account.currency, accountId = accountId,
                note = tr("余额调整", "Balance adjustment"), occurredAt = now, createdAt = now, origin = TxOrigin.MANUAL,
            )))
            diff
        }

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

    // ---------- 汇率（每笔按发生当天锁定） ----------

    val exchangeRates get() = db.exchangeRates()

    private val syncMutex = Mutex()
    @Volatile private var lastSyncAttempt = 0L

    private fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone()).toLocalDate()

    private fun ExchangeRate.toFx(): FxRate? {
        val r = Fx.parseRate(rate) ?: return null
        val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: return null
        return FxRate(d, base, quote, r, isManual)
    }

    private suspend fun rateBook(): RateBook = RateBook(db.exchangeRates().all().mapNotNull { it.toFx() })

    private suspend fun rateBookAround(day: LocalDate): RateBook {
        val pad = RateBook.LOOKBACK_DAYS + 1
        return RateBook(db.exchangeRates().around(day.minusDays(pad).toString(), day.plusDays(pad).toString()).mapNotNull { it.toFx() })
    }

    // ---------- 换汇成本 ----------

    /** 一笔换汇当天的成本（编辑页边填边显示用）；查不到中间价返回 null */
    suspend fun fxCostOf(leg: FxLeg, at: Long): FxCostResult? {
        val day = dayOf(at)
        return FxCost.compute(leg, rateBookAround(day).rate(leg.paidCurrency, leg.gotCurrency, day))
    }

    /** [rows] 里涉及换汇的交易（跨币种转账、填了账户实际扣款的外币消费 / 收入）和各自的成本，按当天中间价算 */
    suspend fun fxCosts(rows: List<TransactionRow>): FxCostSummary {
        val legs = rows.mapNotNull { r -> r.fxLeg()?.let { r to it } }
        if (legs.isEmpty()) return FxCostSummary(emptyList(), 0)
        val base = settings.baseCurrency
        val days = legs.map { dayOf(it.first.occurredAt) }
        val pad = RateBook.LOOKBACK_DAYS + 1
        val book = RateBook(
            db.exchangeRates().around(days.min().minusDays(pad).toString(), days.max().plusDays(pad).toString()).mapNotNull { it.toFx() },
        )
        var missing = 0
        val items = legs.mapNotNull { (r, leg) ->
            val day = dayOf(r.occurredAt)
            val res = FxCost.compute(leg, book.rate(leg.paidCurrency, leg.gotCurrency, day))
            if (res == null) {
                missing++
                return@mapNotNull null
            }
            val toBase = book.rate(leg.paidCurrency, base, day)
            FxCostItem(
                row = r, leg = leg, result = res,
                costBase = toBase?.let { Fx.convertMinor(res.costMinor, leg.paidCurrency, it, base) },
                paidBase = toBase?.let { Fx.convertMinor(leg.paidMinor, leg.paidCurrency, it, base) },
            )
        }.sortedByDescending { it.row.occurredAt }
        return FxCostSummary(items, missing)
    }

    /** 这一天 1 [currency] 折合多少主币种（界面上显示参考汇率用）；查不到返回 null */
    suspend fun rateFor(currency: String, day: LocalDate): BigDecimal? =
        rateBookAround(day).rate(currency, settings.baseCurrency, day)

    /**
     * 存交易前按发生当天锁汇率（同币种记 1）。查不到汇率就先空着，[lockMissingRates] 取到汇率后补上。
     * 每次保存都按当天重新查：改了日期或币种，汇率跟着变；没改的话查出来还是同一个数。
     */
    private suspend fun withLockedRate(t: TransactionEntity): TransactionEntity {
        val base = settings.baseCurrency
        if (t.currency.equals(base, ignoreCase = true)) return t.copy(rateToBase = "1", baseCurrency = base)
        val day = dayOf(t.occurredAt)
        val r = rateBookAround(day).rate(t.currency, base, day)
        return if (r != null) t.copy(rateToBase = Fx.rateString(r), baseCurrency = base)
        else t.copy(rateToBase = null, baseCurrency = null)
    }

    /** 还没折算到当前主币种的交易数（设置页、账单页提示用） */
    fun observeUnlockedCount(): Flow<Int> = db.transactions().observeUnlockedCount(settings.baseCurrency)

    /** 给没锁汇率的交易补上（已经锁好的不动）。返回补了几笔。 */
    suspend fun lockMissingRates(): Int {
        val base = settings.baseCurrency
        val todo = db.transactions().unlocked(base)
        if (todo.isEmpty()) return 0
        val book = rateBook()
        var n = 0
        db.withTransaction {
            todo.forEach { t ->
                val r = book.rate(t.currency, base, dayOf(t.occurredAt))
                if (r != null) {
                    db.transactions().setRate(t.id, Fx.rateString(r), base)
                    n++
                } else if (t.rateToBase != null) {
                    // 锁的是以前的主币种：清掉，免得被当成现在的主币种
                    db.transactions().setRate(t.id, null, null)
                }
            }
        }
        return n
    }

    /** 按现在的汇率表把所有交易重新锁一遍（换了主币种、改了手填汇率后用）。返回锁上的笔数。 */
    suspend fun relockAllRates(): Int {
        val base = settings.baseCurrency
        val book = rateBook()
        var n = 0
        db.withTransaction {
            db.transactions().all().forEach { t ->
                val r = if (t.currency.equals(base, true)) BigDecimal.ONE else book.rate(t.currency, base, dayOf(t.occurredAt))
                db.transactions().setRate(t.id, r?.let { Fx.rateString(it) }, if (r != null) base else null)
                if (r != null) n++
            }
        }
        return n
    }

    /** 换主币种：所有交易按新主币种重新锁汇率，再去取缺的汇率 */
    suspend fun changeBaseCurrency(code: String) {
        val c = code.trim().uppercase()
        if (c == settings.baseCurrency) return
        settings.setBaseCurrency(c)
        relockAllRates()
        requestRateSync(force = true)
    }

    /** 手填汇率：[date] 起 1 [base] = [rate] [quote] */
    suspend fun saveManualRate(date: LocalDate, base: String, quote: String, rate: BigDecimal) {
        db.exchangeRates().upsert(listOf(
            ExchangeRate(date.toString(), base.trim().uppercase(), quote.trim().uppercase(), Fx.rateString(rate), isManual = true),
        ))
        lockMissingRates()
    }

    suspend fun deleteManualRate(r: ExchangeRate) {
        db.exchangeRates().deleteManual(r.date, r.base, r.quote)
    }

    /** 在后台同步汇率（不等结果） */
    fun requestRateSync(force: Boolean = false) {
        scope?.launch { syncRates(force) }
    }

    /**
     * 联网开着时：缺哪些天的汇率就取哪些天（最近几天没有更新也取一次），然后补锁交易。
     * 联网关着时只补锁（用手填汇率）。几分钟内重复调用会跳过联网，除非 [force]。
     */
    suspend fun syncRates(force: Boolean = false, today: LocalDate = LocalDate.now(zone())): FxSyncResult = syncMutex.withLock {
        var fetched = 0
        var error: String? = null
        val now = System.currentTimeMillis()
        if (settings.fxOnline.value && (force || now - lastSyncAttempt > SYNC_THROTTLE_MILLIS)) {
            lastSyncAttempt = now
            val plan = ratePlan(today)
            if (plan != null) {
                try {
                    val rows = withContext(Dispatchers.IO) { fetcher.fetch(plan.first, plan.second, plan.third) }
                    db.exchangeRates().upsert(rows.map {
                        ExchangeRate(it.date.toString(), it.base, it.quote, Fx.rateString(it.rate), isManual = false, updatedAt = now)
                    })
                    fetched = rows.size
                    settings.setFxStatus(FxStatus(now, null))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: e.javaClass.simpleName
                    settings.setFxStatus(settings.fxStatus.value.copy(error = error))
                }
            }
        }
        FxSyncResult(fetched, lockMissingRates(), error)
    }

    /** 要取的日期范围和币种；不用取返回 null */
    private suspend fun ratePlan(today: LocalDate): Triple<LocalDate, LocalDate, Set<String>>? {
        val base = settings.baseCurrency.uppercase()
        if (base !in Fx.ECB_CURRENCIES) return null
        val used = (db.transactions().currencies() + db.accounts().active().map { it.currency } + base)
            .map { it.uppercase() }.toSet()
        val symbols = used.filter { it in Fx.ECB_CURRENCIES && it != RateBook.EUR }.toSet()
        if (used.size <= 1 || symbols.isEmpty()) return null
        val book = rateBook()
        val missingDays = db.transactions().unlocked(base)
            .filter { it.currency.uppercase() in Fx.ECB_CURRENCIES }
            .filter { book.rate(it.currency, base, dayOf(it.occurredAt)) == null }
            .map { t -> dayOf(t.occurredAt).let { if (it.isAfter(today)) today else it } }
            .plus(
                // 换汇成本要两种币种当天的中间价：跨币种转账、外币消费的那几天也要有
                db.transactions().fxLegCurrencies()
                    .filter { it.currency.uppercase() in Fx.ECB_CURRENCIES && it.otherCurrency.uppercase() in Fx.ECB_CURRENCIES }
                    .filter { book.rate(it.currency, it.otherCurrency, dayOf(it.occurredAt)) == null }
                    .map { t -> dayOf(t.occurredAt).let { if (it.isAfter(today)) today else it } },
            )
        val stale = symbols.any { c -> book.latestFetchedDate(c)?.isBefore(today.minusDays(STALE_DAYS)) ?: true }
        if (missingDays.isEmpty() && !stale) return null
        val from = (missingDays.minByOrNull { it.toEpochDay() } ?: today).minusDays(RateBook.LOOKBACK_DAYS)
        val start = if (from.isBefore(ECB_FIRST_DAY)) ECB_FIRST_DAY else from
        val end = if (stale || missingDays.isEmpty()) today else missingDays.maxBy { it.toEpochDay() }
        return Triple(start, end, symbols)
    }

    // ---------- 分类管理 ----------

    fun observeAllCategories(): Flow<List<Category>> = db.categories().observeAll()

    /** 新分类放在同级最后；改名、换图标直接更新 */
    suspend fun saveCategory(c: Category): Long = db.withTransaction {
        val name = c.name.trim()
        require(name.isNotEmpty()) { tr("分类名不能为空", "Category name can't be empty") }
        val icon = c.icon?.trim()?.takeIf { it.isNotEmpty() }
        if (c.id == 0L) {
            val order = (db.categories().all().filter { it.kind == c.kind && it.parentId == c.parentId }
                .maxOfOrNull { it.sortOrder } ?: -1) + 1
            db.categories().insert(c.copy(name = name, icon = icon, sortOrder = order))
        } else {
            db.categories().update(c.copy(name = name, icon = icon))
            c.id
        }
    }

    enum class CategoryRemoval { DELETED, ARCHIVED }

    /** 没用过、也没有子分类的直接删；否则归档（连同子分类），历史账单里还看得到名字 */
    suspend fun removeCategory(c: Category): CategoryRemoval = db.withTransaction {
        if (db.categories().transactionCount(c.id) == 0 && db.categories().childCount(c.id) == 0) {
            db.categories().delete(c.id)
            CategoryRemoval.DELETED
        } else {
            db.categories().all().filter { it.id == c.id || it.parentId == c.id }
                .forEach { db.categories().update(it.copy(archived = true)) }
            CategoryRemoval.ARCHIVED
        }
    }

    /** 恢复归档的分类（上级也归档了的话一起恢复） */
    suspend fun restoreCategory(c: Category) = db.withTransaction {
        db.categories().update(c.copy(archived = false))
        c.parentId?.let { pid -> db.categories().get(pid)?.takeIf { it.archived }?.let { db.categories().update(it.copy(archived = false)) } }
    }

    /** 在同级（未归档的）里上移 / 下移一位 */
    suspend fun moveCategory(c: Category, up: Boolean) = db.withTransaction {
        val siblings = db.categories().all()
            .filter { it.kind == c.kind && it.parentId == c.parentId && !it.archived }
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))
            .toMutableList()
        val i = siblings.indexOfFirst { it.id == c.id }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in siblings.indices) return@withTransaction
        val tmp = siblings[i]; siblings[i] = siblings[j]; siblings[j] = tmp
        siblings.forEachIndexed { k, s -> if (s.sortOrder != k) db.categories().update(s.copy(sortOrder = k)) }
    }

    private companion object {
        /** 同一条通知（同 key 同内容）在这段时间内重复推送就不再存 */
        const val REPOST_WINDOW_MILLIS = 30 * 60_000L

        /** 自动同步汇率最多这么久联网一次（手动点「立即更新」不受限） */
        const val SYNC_THROTTLE_MILLIS = 10 * 60_000L

        /** 最新的联网汇率比今天早这么多天就再取一次（周末加节假日最多隔 3~4 天） */
        const val STALE_DAYS = 3L

        /** 欧洲央行参考汇率最早的一天 */
        val ECB_FIRST_DAY: LocalDate = LocalDate.of(1999, 1, 4)
    }

    // ---------- 从备份恢复 ----------

    /**
     * 从备份恢复。[RestoreMode.REPLACE] 前先把现在的数据导出一份到 [safetyDir]（app 私有目录），可以撤销；
     * 替换时主币种跟着备份走，速记草稿清掉（里面的账户编号可能已经不在了）。
     */
    suspend fun restore(backup: Backup, mode: RestoreMode, safetyDir: File?): RestoreResult {
        if (mode == RestoreMode.REPLACE && safetyDir != null) {
            val current = exporter.json()
            withContext(Dispatchers.IO) { SafetyCopies.write(safetyDir, current) }
        }
        val result = Restorer(db).apply(backup, mode)
        if (mode == RestoreMode.REPLACE) {
            backup.baseCurrency?.let { if (it != settings.baseCurrency) settings.setBaseCurrency(it) }
            settings.clearQuickDraft()
        }
        lockMissingRates()
        requestRateSync()
        return result
    }

}

/** 冲减候选往前找多少天 */
private const val OFFSET_LOOKBACK_DAYS = 180L
