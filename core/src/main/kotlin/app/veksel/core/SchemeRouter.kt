package app.veksel.core

import java.math.BigDecimal

enum class SchemeMode { DIALOG, CREATE }

enum class SchemeKind { EXPENSE, INCOME, TRANSFER }

data class SchemeRequest(
    val mode: SchemeMode,
    val kind: SchemeKind,
    /** 金额（十进制，可能为空：例如 veksel://dialog 只打开空白速记面板） */
    val amount: BigDecimal?,
    val currency: String?,
    val merchant: String?,
    val accountName: String?,
    val toAccountName: String?,
    val toAmount: BigDecimal?,
    val categoryName: String?,
    val note: String?,
    val sourceId: String?,
)

/**
 * 解析外部拉起 URI（支持 veksel://dialog、veksel://create，并兼容 xxjz://api/dialog、xxjz://api/create 参数名）。
 * 纯函数，只接收拆好的 scheme / host / path / queryMap，不依赖 android.net.Uri，可直接跑 JVM 单测。
 */
object SchemeRouter {
    private val supportedSchemes = setOf("veksel", "xxjz")

    fun parse(
        scheme: String?,
        host: String?,
        path: String?,
        params: Map<String, String?>,
    ): SchemeRequest? {
        val s = scheme?.trim()?.lowercase() ?: return null
        if (s !in supportedSchemes) return null

        val action = resolveAction(host, path) ?: return null
        val mode = when (action) {
            "dialog", "quick" -> SchemeMode.DIALOG
            "create", "add" -> SchemeMode.CREATE
            else -> return null
        }

        val kindRaw = firstNonBlank(params, "kind", "type").orEmpty().lowercase()
        val kind = when (kindRaw) {
            "", "0", "expense", "支出" -> SchemeKind.EXPENSE
            "1", "income", "收入" -> SchemeKind.INCOME
            "2", "transfer", "转账", "还款" -> SchemeKind.TRANSFER
            else -> return null
        }

        val amountRaw = firstNonBlank(params, "amount", "money")
        val amount = if (amountRaw == null) {
            if (mode == SchemeMode.CREATE) return null else null
        } else {
            val evaluated = AmountExpr.evaluate(amountRaw) ?: return null
            if (evaluated <= BigDecimal.ZERO) return null
            evaluated
        }

        val currencyRaw = firstNonBlank(params, "currency", "currencyCode")?.uppercase()
        val currency = if (currencyRaw == null) {
            null
        } else {
            if (!Money.isKnownCurrency(currencyRaw)) return null
            currencyRaw
        }

        val toAmountRaw = firstNonBlank(params, "toAmount", "amount2")
        val toAmount = if (toAmountRaw == null) {
            null
        } else {
            val evaluated = AmountExpr.evaluate(toAmountRaw) ?: return null
            if (evaluated <= BigDecimal.ZERO) return null
            evaluated
        }

        return SchemeRequest(
            mode = mode,
            kind = kind,
            amount = amount,
            currency = currency,
            merchant = firstNonBlank(params, "merchant", "shopName", "shop", "payee"),
            accountName = firstNonBlank(params, "account", "accountName", "asset"),
            toAccountName = firstNonBlank(params, "toAccount", "account2", "account2Name"),
            toAmount = toAmount,
            categoryName = firstNonBlank(params, "category", "categoryName", "childName", "parentName"),
            note = firstNonBlank(params, "note", "remark"),
            sourceId = firstNonBlank(params, "source", "sourceId"),
        )
    }

    private fun resolveAction(host: String?, path: String?): String? {
        val h = host?.trim()?.lowercase().orEmpty()
        val p = path?.trim()?.trim('/')?.lowercase().orEmpty()
        return when {
            h == "api" && p.isNotEmpty() -> p
            h.isNotEmpty() && p.isEmpty() -> h
            h.isEmpty() && p.startsWith("api/") -> p.removePrefix("api/")
            h.isEmpty() && p.isNotEmpty() -> p
            else -> null
        }
    }

    private fun firstNonBlank(params: Map<String, String?>, vararg keys: String): String? {
        for (k in keys) {
            val v = params[k]?.trim()
            if (!v.isNullOrEmpty()) return v
        }
        return null
    }
}
