package app.veksel.data

import androidx.room.withTransaction
import app.veksel.core.Direction
import app.veksel.core.Duplicates
import app.veksel.core.NotificationText
import app.veksel.core.ParseResult
import kotlinx.coroutines.flow.Flow

class Repository(
    private val db: AppDatabase,
    val settings: Settings,
    val rules: RuleStore,
) {
    val accounts get() = db.accounts()
    val categories get() = db.categories()
    val transactions get() = db.transactions()
    val rawCaptures get() = db.rawCaptures()
    val pending get() = db.pending()

    suspend fun seedIfEmpty() = db.withTransaction {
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
        }
        if (db.accounts().count() == 0) DefaultData.accounts.forEach { db.accounts().insert(it) }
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
            val created = (result as? ParseResult.Parsed)?.let { createPending(rawId, it, postedAt) }
            CaptureOutcome(rawId, created)
        }
    }

    /** 改了规则以后，对一条旧通知重新解析。已经有待确认/已入账的不会重复生成。 */
    suspend fun reparse(rawId: Long): CaptureOutcome? = db.withTransaction {
        val raw = db.rawCaptures().get(rawId) ?: return@withTransaction null
        val n = NotificationText(raw.packageName, raw.title, raw.text, raw.bigText)
        val result = rules.engine.parse(n)
        val (status, sourceId, detail) = describe(result)
        db.rawCaptures().update(raw.copy(status = status, sourceId = sourceId ?: raw.sourceId, detail = detail))
        val already = db.pending().forCapture(rawId).isNotEmpty()
        val created = if (!already) (result as? ParseResult.Parsed)?.let { createPending(rawId, it, raw.postedAt) } else null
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
            occurredAt = time,
            possibleDuplicateTxId = txDup?.id,
            possibleDuplicatePendingId = pendingDup?.id,
        )
        return p.copy(id = db.pending().insert(p))
    }

    /**
     * 待确认交易默认记到哪个账户：绑定了这个来源、币种相同的优先，其次绑定了这个来源的。
     * 都没有就返回 null（这时只能打开 app 手动选）。
     */
    suspend fun defaultAccountFor(p: PendingTransaction): Account? {
        val bound = db.accounts().active().filter { p.sourceId in it.sources() }
        return bound.firstOrNull { it.currency == p.currency } ?: bound.firstOrNull()
    }

    /** 直接按识别结果入账（通知上的「记一笔」）。没有默认账户时返回 null。 */
    suspend fun quickConfirm(pendingId: Long): Long? {
        val p = db.pending().get(pendingId) ?: return null
        if (p.status != PendingStatus.PENDING) return p.transactionId
        val account = defaultAccountFor(p) ?: return null
        return confirm(p, TransactionEntity(
            kind = p.kind, amountMinor = p.amountMinor, currency = p.currency,
            accountId = account.id, merchant = p.merchant, occurredAt = p.occurredAt,
        ))
    }

    /** 用户核对/修改后入账。[draft] 里的来源字段会被这里覆盖。 */
    suspend fun confirm(p: PendingTransaction, draft: TransactionEntity): Long = db.withTransaction {
        val current = db.pending().get(p.id)
        if (current != null && current.status != PendingStatus.PENDING) {
            current.transactionId?.let { return@withTransaction it }
        }
        val id = db.transactions().insert(draft.copy(
            id = 0,
            origin = TxOrigin.NOTIFICATION,
            rawCaptureId = p.rawCaptureId,
            sourceId = p.sourceId,
            ruleVersion = p.ruleVersion,
        ))
        db.pending().update(p.copy(status = PendingStatus.CONFIRMED, transactionId = id))
        id
    }

    suspend fun dismiss(pendingId: Long) {
        val p = db.pending().get(pendingId) ?: return
        if (p.status == PendingStatus.PENDING) db.pending().update(p.copy(status = PendingStatus.DISMISSED))
    }

    // ---------- 手动记账和账户 ----------

    suspend fun saveTransaction(t: TransactionEntity): Long =
        if (t.id == 0L) db.transactions().insert(t) else { db.transactions().update(t); t.id }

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
