package app.veksel.data

import app.veksel.tr

import androidx.room.withTransaction
import app.veksel.core.Money
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** 备份文件有问题：消息直接给用户看 */
class BackupFormatException(message: String) : Exception(message)

/** 解析好、检查过的备份（[Exporter.json] 导出的 JSON，formatVersion 1~3） */
data class Backup(
    val formatVersion: Int,
    val exportedAt: Long,
    val baseCurrency: String?,
    val accounts: List<Account>,
    val categories: List<Category>,
    val manualRates: List<ExchangeRate>,
    val transactions: List<TransactionEntity>,
    val merchantMemories: List<MerchantMemory>,
    val cardAccounts: List<CardAccount>,
    val pending: List<PendingTransaction>,
) {
    val firstOccurredAt: Long? get() = transactions.minOfOrNull { it.occurredAt }
    val lastOccurredAt: Long? get() = transactions.maxOfOrNull { it.occurredAt }

    companion object {
        /** 再大就不是正常的备份了（几万笔交易也才几 MB） */
        const val MAX_BYTES = 50L * 1024 * 1024

        fun parse(text: String): Backup = try {
            parseRoot(JSONObject(text))
        } catch (e: JSONException) {
            throw BackupFormatException(tr("文件内容不是有效的 JSON：${e.message}", "The file isn't valid JSON: ${e.message}"))
        }

        private fun parseRoot(root: JSONObject): Backup {
            if (root.optString("app") != "Veksel") throw BackupFormatException(tr("这不是 Veksel 导出的备份文件", "This isn't a Veksel backup file"))
            val version = root.optInt("formatVersion", -1)
            if (version < 1) throw BackupFormatException(tr("备份文件缺少格式版本号", "The backup file has no format version"))
            if (version > Exporter.FORMAT_VERSION) {
                throw BackupFormatException(tr("这个备份来自更新版本的 Veksel（格式 $version），请先升级 app 再恢复", "This backup is from a newer Veksel (format $version); please update the app before restoring"))
            }

            val accounts = root.arr("accounts").objects(tr("账户", "account")) { o ->
                Account(
                    id = o.getLong("id"),
                    name = o.getString("name"),
                    currency = o.currency("currency"),
                    initialBalanceMinor = o.optLong("initialBalanceMinor", 0),
                    sourceIds = o.optString("sourceIds", ""),
                    archived = o.optBoolean("archived", false),
                    sortOrder = o.optInt("sortOrder", 0),
                )
            }
            val accountIds = accounts.uniqueIds(tr("账户", "account")) { it.id }

            val categories = root.arr("categories").objects(tr("分类", "category")) { o ->
                Category(
                    id = o.getLong("id"),
                    name = o.getString("name"),
                    kind = o.enumOf<TxKind>("kind"),
                    parentId = o.longOrNull("parentId"),
                    sortOrder = o.optInt("sortOrder", 0),
                    archived = o.optBoolean("archived", false),
                    icon = o.stringOrNull("icon"),
                )
            }
            val categoryIds = categories.uniqueIds(tr("分类", "category")) { it.id }
            categories.forEach { c ->
                if (c.parentId != null && c.parentId !in categoryIds) throw BackupFormatException(tr("分类「${c.name}」的上级分类不在备份里", "The parent of category \"${c.name}\" isn't in the backup"))
            }

            val rates = root.optJSONArray("manualRates").objects(tr("手填汇率", "manual rate")) { o ->
                ExchangeRate(
                    date = o.getString("date"), base = o.currency("base"), quote = o.currency("quote"),
                    rate = o.getString("rate"), isManual = true,
                )
            }

            val transactions = root.arr("transactions").objects(tr("交易", "transaction")) { o ->
                val t = TransactionEntity(
                    id = o.getLong("id"),
                    kind = o.enumOf<TxKind>("kind"),
                    amountMinor = o.getLong("amountMinor"),
                    currency = o.currency("currency"),
                    rateToBase = o.stringOrNull("rateToBase"),
                    baseCurrency = o.stringOrNull("baseCurrency"),
                    accountId = o.getLong("accountId"),
                    toAccountId = o.longOrNull("toAccountId"),
                    toAmountMinor = o.longOrNull("toAmountMinor"),
                    // 分类不在备份里（不该发生）就当没分类，不为这个拒绝整个文件
                    categoryId = o.longOrNull("categoryId")?.takeIf { it in categoryIds },
                    merchant = o.stringOrNull("merchant"),
                    note = o.stringOrNull("note"),
                    occurredAt = o.getLong("occurredAt"),
                    createdAt = o.optLong("createdAt", o.getLong("occurredAt")),
                    // 以后版本加了新来源，这里不认识就按手动算
                    origin = runCatching { TxOrigin.valueOf(o.getString("origin")) }.getOrDefault(TxOrigin.MANUAL),
                    sourceId = o.stringOrNull("sourceId"),
                    ruleVersion = o.intOrNull("ruleVersion"),
                    offsetOfId = o.longOrNull("offsetOfId"),
                    offsetMinor = o.longOrNull("offsetMinor"),
                    accountAmountMinor = o.longOrNull("accountAmountMinor")?.takeIf { it > 0 },
                )
                if ((t.amountMinor < 0 && t.kind != TxKind.ADJUST) || (t.toAmountMinor ?: 0) < 0) throw BackupFormatException(tr("有一笔交易金额是负数", "A transaction has a negative amount"))
                if (t.accountId !in accountIds) throw BackupFormatException(tr("有交易记在一个备份里没有的账户上", "A transaction belongs to an account that isn't in the backup"))
                if (t.toAccountId != null && t.toAccountId !in accountIds) throw BackupFormatException(tr("有转账的转入账户不在备份里", "A transfer's destination account isn't in the backup"))
                t
            }
            transactions.uniqueIds(tr("交易", "transaction")) { it.id }
            // 冲减对象不在备份里、不是支出、或者金额不对：只去掉这层关系，这笔收入照样恢复
            val expenseIds = transactions.filter { it.kind == TxKind.EXPENSE }.mapTo(HashSet()) { it.id }
            val checkedTransactions = transactions.map { t ->
                val ok = t.offsetOfId != null && t.kind == TxKind.INCOME && t.offsetOfId in expenseIds && (t.offsetMinor ?: 0) > 0
                if (ok || t.offsetOfId == null && t.offsetMinor == null) t else t.copy(offsetOfId = null, offsetMinor = null)
            }

            val memories = root.optJSONArray("merchantMemories").objects(tr("商户记忆", "merchant memory")) { o ->
                MerchantMemory(
                    merchantKey = o.getString("merchantKey"),
                    sourceId = o.optString("sourceId", ""),
                    categoryId = o.longOrNull("categoryId")?.takeIf { it in categoryIds },
                    accountId = o.longOrNull("accountId")?.takeIf { it in accountIds },
                    hitCount = o.optInt("hitCount", 1),
                    updatedAt = o.optLong("updatedAt", 0),
                )
            }
            val cards = root.optJSONArray("cardAccounts").objects(tr("卡片记忆", "card memory")) { o ->
                CardAccount(
                    sourceId = o.getString("sourceId"), card = o.getString("card"),
                    accountId = o.getLong("accountId"), updatedAt = o.optLong("updatedAt", 0),
                )
            }.filter { it.accountId in accountIds }

            val pending = root.optJSONArray("pending").objects(tr("待确认", "pending item")) { o ->
                PendingTransaction(
                    rawCaptureId = 0, // 恢复时换成占位的通知记录
                    sourceId = o.getString("sourceId"),
                    patternId = o.getString("patternId"),
                    ruleVersion = o.optInt("ruleVersion", 0),
                    kind = o.enumOf<TxKind>("kind"),
                    amountMinor = o.getLong("amountMinor"),
                    currency = o.currency("currency"),
                    merchant = o.stringOrNull("merchant"),
                    card = o.stringOrNull("card"),
                    occurredAt = o.getLong("occurredAt"),
                    createdAt = o.optLong("createdAt", o.getLong("occurredAt")),
                )
            }

            val base = root.stringOrNull("baseCurrency")?.uppercase()?.takeIf { Money.isKnownCurrency(it) }
            return Backup(version, root.optLong("exportedAt", 0), base, accounts, categories, rates,
                checkedTransactions, memories, cards, pending)
        }

        private fun JSONObject.arr(key: String): JSONArray =
            optJSONArray(key) ?: throw BackupFormatException(tr("备份文件缺少 $key", "The backup file is missing $key"))

        private inline fun <T> JSONArray?.objects(what: String, f: (JSONObject) -> T): List<T> {
            if (this == null) return emptyList()
            return (0 until length()).map { i ->
                try {
                    f(getJSONObject(i))
                } catch (e: JSONException) {
                    throw BackupFormatException(tr("第 ${i + 1} 条$what 有问题：${e.message}", "$what #${i + 1} has a problem: ${e.message}"))
                } catch (e: IllegalArgumentException) {
                    throw BackupFormatException(tr("第 ${i + 1} 条$what 有问题：${e.message}", "$what #${i + 1} has a problem: ${e.message}"))
                }
            }
        }

        private inline fun <T> List<T>.uniqueIds(what: String, id: (T) -> Long): Set<Long> {
            val ids = HashSet<Long>()
            forEach { if (!ids.add(id(it))) throw BackupFormatException(tr("备份里有重复的$what 编号 ${id(it)}", "The backup has a duplicate $what id ${id(it)}")) }
            return ids
        }

        private fun JSONObject.longOrNull(key: String): Long? = if (has(key) && !isNull(key)) getLong(key) else null
        private fun JSONObject.intOrNull(key: String): Int? = if (has(key) && !isNull(key)) getInt(key) else null
        private fun JSONObject.stringOrNull(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null

        private fun JSONObject.currency(key: String): String {
            val c = getString(key).trim().uppercase()
            if (!Money.isKnownCurrency(c)) throw IllegalArgumentException(tr("不认识的币种 $c", "Unknown currency $c"))
            return c
        }

        private inline fun <reified E : Enum<E>> JSONObject.enumOf(key: String): E {
            val v = getString(key)
            return enumValues<E>().firstOrNull { it.name == v } ?: throw IllegalArgumentException(tr("不认识的类型 $v", "Unknown type $v"))
        }
    }
}

enum class RestoreMode {
    /** 合并：账户、分类按名字对上就用现有的；已经有的交易跳过，只补没有的 */
    MERGE,
    /** 替换：删掉现有的账户、分类、交易、记忆、待确认、手填汇率，换成备份里的（编号保持不变） */
    REPLACE,
}

data class RestoreResult(
    val addedTransactions: Int,
    val skippedTransactions: Int,
    val addedAccounts: Int,
    val addedCategories: Int,
    val addedPending: Int,
)

/**
 * 把 [Backup] 写进数据库，全部在一个事务里：中途出错什么都不改。
 * 通知原文不在备份里，恢复出来的待确认挂在一条占位的通知记录上（调试页能看到「从备份恢复」）。
 */
class Restorer(private val db: AppDatabase) {

    suspend fun apply(b: Backup, mode: RestoreMode, now: Long = System.currentTimeMillis()): RestoreResult =
        db.withTransaction {
            when (mode) {
                RestoreMode.REPLACE -> replace(b, now)
                RestoreMode.MERGE -> merge(b, now)
            }
        }

    private suspend fun replace(b: Backup, now: Long): RestoreResult {
        // 先删引用别人的，再删被引用的（交易对账户是 RESTRICT）
        db.pending().deleteAll()
        db.transactions().deleteAll()
        db.merchantMemories().deleteAll()
        db.cardAccounts().deleteAll()
        db.exchangeRates().deleteAllManual()
        db.categories().deleteAll()
        db.accounts().deleteAll()

        b.accounts.forEach { db.accounts().insert(it) }
        b.categories.forEach { db.categories().insert(it) }
        db.exchangeRates().upsert(b.manualRates.map { it.copy(updatedAt = now) })
        b.transactions.forEach { db.transactions().insert(it) }
        b.merchantMemories.forEach { db.merchantMemories().upsert(it.copy(id = 0)) }
        b.cardAccounts.forEach { db.cardAccounts().upsert(it.copy(id = 0)) }
        b.pending.forEach { insertPending(it, now) }
        return RestoreResult(b.transactions.size, 0, b.accounts.size, b.categories.size, b.pending.size)
    }

    private suspend fun merge(b: Backup, now: Long): RestoreResult {
        // 账户：同名同币种就是同一个
        val existingAccounts = db.accounts().all().toMutableList()
        val accountMap = HashMap<Long, Long>()
        var addedAccounts = 0
        b.accounts.forEach { a ->
            val same = existingAccounts.firstOrNull { it.name == a.name && it.currency == a.currency }
            accountMap[a.id] = if (same != null) same.id else {
                val order = (existingAccounts.maxOfOrNull { it.sortOrder } ?: -1) + 1
                val copy = a.copy(id = 0, sortOrder = order)
                val id = db.accounts().insert(copy)
                existingAccounts += copy.copy(id = id)
                addedAccounts++
                id
            }
        }

        // 分类：同名、同类型、同一个上级就是同一个；先一级再二级
        val existingCategories = db.categories().all().toMutableList()
        val categoryMap = HashMap<Long, Long>()
        var addedCategories = 0
        val ordered = b.categories.filter { it.parentId == null } + b.categories.filter { it.parentId != null }
        ordered.forEach { c ->
            val parent = c.parentId?.let { categoryMap[it] }
            val same = existingCategories.firstOrNull { it.name == c.name && it.kind == c.kind && it.parentId == parent }
            categoryMap[c.id] = if (same != null) same.id else {
                val order = (existingCategories.filter { it.kind == c.kind && it.parentId == parent }.maxOfOrNull { it.sortOrder } ?: -1) + 1
                val copy = c.copy(id = 0, parentId = parent, sortOrder = order)
                val id = db.categories().insert(copy)
                existingCategories += copy.copy(id = id)
                addedCategories++
                id
            }
        }

        // 手填汇率：同一天同一对币种以备份为准
        if (b.manualRates.isNotEmpty()) db.exchangeRates().upsert(b.manualRates.map { it.copy(updatedAt = now) })

        // 交易：类型、金额、币种、时间（到毫秒）、账户都一样就算已有
        val seen = HashMap<String, Long>()
        db.transactions().all().forEach { seen.putIfAbsent(it.restoreKey(), it.id) }
        var added = 0
        var skipped = 0
        // 备份里的交易 id → 手机上的 id（跳过的重复交易对到手机上已有的那笔），最后用来接上冲减关系
        val txMap = HashMap<Long, Long>()
        val newOffsets = mutableListOf<TransactionEntity>()
        b.transactions.forEach { t ->
            val mapped = t.copy(
                id = 0,
                accountId = accountMap.getValue(t.accountId),
                toAccountId = t.toAccountId?.let { accountMap.getValue(it) },
                categoryId = t.categoryId?.let { categoryMap[it] },
                rawCaptureId = null,
                offsetOfId = null,
                offsetMinor = null,
            )
            val key = mapped.restoreKey()
            val existing = seen[key]
            if (existing == null) {
                val id = db.transactions().insert(mapped)
                seen[key] = id
                txMap[t.id] = id
                if (t.offsetOfId != null) newOffsets += t.copy(id = id)
                added++
            } else {
                txMap[t.id] = existing
                skipped++
            }
        }
        // 只给新加进来的收入接冲减；接上以后超过那笔支出的（手机上已经冲减过）就不接
        newOffsets.forEach { t ->
            val target = txMap[t.offsetOfId!!] ?: return@forEach
            val expense = db.transactions().get(target)?.takeIf { it.kind == TxKind.EXPENSE } ?: return@forEach
            val minor = t.offsetMinor ?: return@forEach
            if (db.transactions().offsetTotal(target, excludeId = t.id) + minor <= expense.amountMinor) {
                db.transactions().setOffset(t.id, target, minor)
            }
        }

        // 记忆：已经有的不覆盖（现在手机上的更新）
        b.merchantMemories.forEach { m ->
            if (db.merchantMemories().findExact(m.merchantKey, m.sourceId) == null) {
                db.merchantMemories().upsert(m.copy(
                    id = 0,
                    categoryId = m.categoryId?.let { categoryMap[it] },
                    accountId = m.accountId?.let { accountMap[it] },
                ))
            }
        }
        b.cardAccounts.forEach { c ->
            if (db.cardAccounts().find(c.sourceId, c.card) == null) {
                db.cardAccounts().upsert(c.copy(id = 0, accountId = accountMap.getValue(c.accountId)))
            }
        }

        // 待确认：同来源、同金额、同时间的已经在了就跳过
        val openKeys = db.pending().all().filter { it.status == PendingStatus.PENDING }
            .mapTo(HashSet()) { it.restoreKey() }
        var addedPending = 0
        b.pending.forEach { p ->
            if (openKeys.add(p.restoreKey())) {
                insertPending(p, now)
                addedPending++
            }
        }
        return RestoreResult(added, skipped, addedAccounts, addedCategories, addedPending)
    }

    private suspend fun insertPending(p: PendingTransaction, now: Long) {
        val raw = db.rawCaptures().insert(RawCapture(
            packageName = RESTORED_PACKAGE,
            notificationKey = "restore:$now:${p.sourceId}:${p.occurredAt}:${p.amountMinor}",
            title = null,
            text = PLACEHOLDER_TEXT,
            bigText = null,
            subText = null,
            postedAt = p.occurredAt,
            receivedAt = now,
            status = CaptureStatus.PARSED,
            sourceId = p.sourceId,
            detail = p.patternId,
        ))
        db.pending().insert(p.copy(id = 0, rawCaptureId = raw, status = PendingStatus.PENDING,
            possibleDuplicateTxId = null, possibleDuplicatePendingId = null, transactionId = null))
    }

    companion object {
        /** 占位通知记录的「包名」：不是真的 app */
        const val RESTORED_PACKAGE = "app.veksel.restored"
        const val PLACEHOLDER_TEXT = "（从备份恢复：备份不含通知原文）"

        private fun TransactionEntity.restoreKey() =
            listOf(kind, amountMinor, currency, occurredAt, accountId, toAccountId, toAmountMinor).joinToString("|")

        private fun PendingTransaction.restoreKey() =
            listOf(sourceId, kind, amountMinor, currency, occurredAt).joinToString("|")
    }
}
