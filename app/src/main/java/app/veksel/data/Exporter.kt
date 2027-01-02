package app.veksel.data

import androidx.room.withTransaction
import app.veksel.core.Money
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 导出备份。**不带通知原文**（raw_captures）：原文里可能有余额、卡号、聊天内容，备份文件又容易被随手分享。
 *
 * - JSON：完整备份（账户、分类、交易、商户记忆、卡→账户记忆、待确认、手填汇率），以后做导入用；
 * - CSV：给表格软件看的交易流水（UTF-8 带 BOM，Excel 直接打开不乱码）。
 */
class Exporter(
    private val db: AppDatabase,
    /** 主币种：替换恢复时一起恢复，交易里锁的汇率才对得上 */
    private val baseCurrency: String? = null,
) {

    suspend fun json(now: Long = System.currentTimeMillis()): String = db.withTransaction {
        val root = JSONObject()
        root.put("app", "Veksel")
        root.put("formatVersion", FORMAT_VERSION)
        root.put("exportedAt", now)
        root.putOpt("baseCurrency", baseCurrency)
        root.put("accounts", db.accounts().all().toJsonArray { a ->
            JSONObject()
                .put("id", a.id).put("name", a.name).put("currency", a.currency)
                .put("initialBalanceMinor", a.initialBalanceMinor).put("sourceIds", a.sourceIds)
                .put("archived", a.archived).put("sortOrder", a.sortOrder)
        })
        root.put("categories", db.categories().all().toJsonArray { c ->
            JSONObject()
                .put("id", c.id).put("name", c.name).put("kind", c.kind.name)
                .putOpt("parentId", c.parentId).put("sortOrder", c.sortOrder).put("archived", c.archived)
                .putOpt("icon", c.icon)
        })
        // 只带手填的汇率：联网取的是公开数据，随时能重新取；每笔交易锁定的汇率已经在交易里
        root.put("manualRates", db.exchangeRates().all().filter { it.isManual }.toJsonArray { r ->
            JSONObject().put("date", r.date).put("base", r.base).put("quote", r.quote).put("rate", r.rate)
        })
        root.put("transactions", db.transactions().all().toJsonArray { t ->
            JSONObject()
                .put("id", t.id).put("kind", t.kind.name)
                .put("amountMinor", t.amountMinor).put("currency", t.currency)
                .putOpt("rateToBase", t.rateToBase).putOpt("baseCurrency", t.baseCurrency)
                .put("accountId", t.accountId).putOpt("toAccountId", t.toAccountId).putOpt("toAmountMinor", t.toAmountMinor)
                .putOpt("categoryId", t.categoryId).putOpt("merchant", t.merchant).putOpt("note", t.note)
                .put("occurredAt", t.occurredAt).put("createdAt", t.createdAt).put("origin", t.origin.name)
                .putOpt("sourceId", t.sourceId).putOpt("ruleVersion", t.ruleVersion)
                .putOpt("offsetOfId", t.offsetOfId).putOpt("offsetMinor", t.offsetMinor)
                .putOpt("accountAmountMinor", t.accountAmountMinor)
        })
        root.put("merchantMemories", db.merchantMemories().all().toJsonArray { m ->
            JSONObject()
                .put("merchantKey", m.merchantKey).put("sourceId", m.sourceId)
                .putOpt("categoryId", m.categoryId).putOpt("accountId", m.accountId)
                .put("hitCount", m.hitCount).put("updatedAt", m.updatedAt)
        })
        root.put("cardAccounts", db.cardAccounts().all().toJsonArray { c ->
            JSONObject()
                .put("sourceId", c.sourceId).put("card", c.card).put("accountId", c.accountId).put("updatedAt", c.updatedAt)
        })
        root.put("pending", db.pending().all().filter { it.status == PendingStatus.PENDING }.toJsonArray { p ->
            JSONObject()
                .put("id", p.id).put("sourceId", p.sourceId).put("patternId", p.patternId).put("ruleVersion", p.ruleVersion)
                .put("kind", p.kind.name).put("amountMinor", p.amountMinor).put("currency", p.currency)
                .putOpt("merchant", p.merchant).putOpt("card", p.card)
                .put("occurredAt", p.occurredAt).put("createdAt", p.createdAt)
        })
        root.toString(2)
    }

    suspend fun csv(zone: ZoneId = ZoneId.systemDefault()): String = db.withTransaction {
        val accounts = db.accounts().all().associateBy { it.id }
        val categories = db.categories().all().associateBy { it.id }
        fun categoryPath(id: Long?): String {
            val c = id?.let { categories[it] } ?: return ""
            val parent = c.parentId?.let { categories[it] }
            return if (parent != null) "${app.veksel.catName(parent.name)}/${app.veksel.catName(c.name)}" else app.veksel.catName(c.name)
        }
        val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone)
        val sb = StringBuilder("\uFEFF")
        sb.appendRow(CSV_HEADER)
        val all = db.transactions().all()
        val byId = all.associateBy { it.id }
        all.forEach { t ->
            val toAccount = t.toAccountId?.let { accounts[it] }
            sb.appendRow(listOf(
                dateFmt.format(Instant.ofEpochMilli(t.occurredAt)),
                KIND_LABELS.getValue(t.kind),
                plain(t.amountMinor, t.currency),
                t.currency,
                app.veksel.accName(accounts[t.accountId]?.name).orEmpty(),
                app.veksel.accName(toAccount?.name).orEmpty(),
                if (toAccount != null && t.toAmountMinor != null) plain(t.toAmountMinor, toAccount.currency) else "",
                categoryPath(t.categoryId),
                t.merchant.orEmpty(),
                t.note.orEmpty(),
                ORIGIN_LABELS[t.origin] ?: t.origin.name,
                // 冲减：表格里自己算收支时，这几笔收入要从对应的支出里扣，不能当收入
                t.offsetOfId?.let { byId[it] }?.let { e ->
                    app.veksel.tr("冲减 ", "Offsets ") + dateFmt.format(Instant.ofEpochMilli(e.occurredAt)) + " " + (e.merchant ?: categoryPath(e.categoryId)).trim() +
                        " " + plain(t.offsetMinor ?: t.amountMinor, e.currency) + " " + e.currency
                }.orEmpty(),
                // 外币消费 / 收入：账户实际扣了（入账）多少，按账户币种
                t.accountAmountMinor?.let { m -> accounts[t.accountId]?.let { plain(m, it.currency) } }.orEmpty(),
            ))
        }
        sb.toString()
    }

    private fun plain(minor: Long, currency: String): String =
        Money.fromMinor(minor, currency).toPlainString()

    private fun StringBuilder.appendRow(cells: List<String>) {
        cells.joinTo(this, ",") { escape(it) }
        append("\r\n")
    }

    companion object {
        /**
         * 2：分类加 icon，加 manualRates；3：加 baseCurrency；4：交易类型可以是 ADJUST（余额调整，金额带正负号）；
         * 5：交易加 offsetOfId / offsetMinor（冲减）；6：交易加 accountAmountMinor（外币消费时账户实际扣款）
         */
        const val FORMAT_VERSION = 6

        /** CSV 表头和类型、来源的文字跟着界面语言走（JSON 备份不受影响） */
        val CSV_HEADER: List<String> get() = if (app.veksel.Lang.english) listOf(
            "Date", "Type", "Amount", "Currency", "Account", "To account", "Amount received", "Category", "Merchant", "Note",
            "Origin", "Offsets", "Account amount",
        ) else listOf("日期", "类型", "金额", "币种", "账户", "转入账户", "转入金额", "分类", "商户", "备注", "来源", "冲减", "账户实际扣款/入账")

        private val KIND_LABELS: Map<TxKind, String> get() = if (app.veksel.Lang.english)
            mapOf(TxKind.EXPENSE to "Expense", TxKind.INCOME to "Income", TxKind.TRANSFER to "Transfer", TxKind.ADJUST to "Balance adjustment")
        else mapOf(TxKind.EXPENSE to "支出", TxKind.INCOME to "收入", TxKind.TRANSFER to "转账", TxKind.ADJUST to "余额调整")
        private val ORIGIN_LABELS: Map<TxOrigin, String> get() = if (app.veksel.Lang.english) mapOf(
            TxOrigin.MANUAL to "Manual", TxOrigin.NOTIFICATION to "Notification", TxOrigin.QUICK_PANEL to "Quick record",
            TxOrigin.SCREENSHOT_OCR to "Screenshot", TxOrigin.IMPORT to "Imported", TxOrigin.RECURRING to "Recurring",
        ) else mapOf(
            TxOrigin.MANUAL to "手动", TxOrigin.NOTIFICATION to "通知", TxOrigin.QUICK_PANEL to "速记",
            TxOrigin.SCREENSHOT_OCR to "截图", TxOrigin.IMPORT to "导入", TxOrigin.RECURRING to "周期",
        )

        /** RFC 4180：含逗号、引号、换行的加引号，引号写两遍。开头是 = + - @ 的前面加 '，防止表格软件当公式执行。 */
        fun escape(value: String): String {
            val safe = if (value.isNotEmpty() && value[0] in "=+-@\t\r") "'$value" else value
            return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
                "\"" + safe.replace("\"", "\"\"") + "\""
            } else safe
        }

        fun defaultFileName(ext: String, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String =
            "veksel-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmm").withZone(zone).format(Instant.ofEpochMilli(now)) + ".$ext"
    }
}

private inline fun <T> List<T>.toJsonArray(f: (T) -> JSONObject): JSONArray =
    JSONArray().also { arr -> forEach { arr.put(f(it)) } }
