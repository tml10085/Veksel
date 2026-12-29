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
 * 解析外部拉起 URI：`veksel://dialog` 和 `veksel://create`。两种都只预填速记面板，由用户点「记一笔」才入账。
 *
 * 参数：`kind`（expense / income / transfer，或 支出 / 收入 / 转账 / 还款）、`amount`（可以是加减算式）、
 * `currency`、`merchant`、`account`、`toAccount`、`toAmount`、`category`、`note`、`source`。
 *
 * 纯函数，只接收拆好的 scheme / host / path / queryMap，不依赖 android.net.Uri，可直接跑 JVM 单测。
 */
object SchemeRouter {
    private const val SCHEME = "veksel"

    fun parse(
        scheme: String?,
        host: String?,
        path: String?,
        params: Map<String, String?>,
    ): SchemeRequest? {
        if (scheme?.trim()?.lowercase() != SCHEME) return null

        val mode = when (resolveAction(host, path)) {
            "dialog" -> SchemeMode.DIALOG
            "create" -> SchemeMode.CREATE
            else -> return null
        }

        val kind = when (param(params, "kind").orEmpty().lowercase()) {
            "", "expense", "支出" -> SchemeKind.EXPENSE
            "income", "收入" -> SchemeKind.INCOME
            "transfer", "转账", "还款" -> SchemeKind.TRANSFER
            else -> return null
        }

        val amountRaw = param(params, "amount")
        val amount = if (amountRaw == null) {
            if (mode == SchemeMode.CREATE) return null else null
        } else {
            positiveAmount(amountRaw) ?: return null
        }

        val currencyRaw = param(params, "currency")?.uppercase()
        val currency = if (currencyRaw == null) {
            null
        } else {
            if (!Money.isKnownCurrency(currencyRaw)) return null
            currencyRaw
        }

        val toAmountRaw = param(params, "toAmount")
        val toAmount = if (toAmountRaw == null) null else positiveAmount(toAmountRaw) ?: return null

        return SchemeRequest(
            mode = mode,
            kind = kind,
            amount = amount,
            currency = currency,
            merchant = param(params, "merchant"),
            accountName = param(params, "account"),
            toAccountName = param(params, "toAccount"),
            toAmount = toAmount,
            categoryName = param(params, "category"),
            note = param(params, "note"),
            sourceId = param(params, "source"),
        )
    }

    private fun positiveAmount(raw: String): BigDecimal? =
        AmountExpr.evaluate(raw)?.takeIf { it > BigDecimal.ZERO }

    /** veksel://dialog（host 是动作）或 veksel:dialog / veksel:///dialog（path 是动作） */
    private fun resolveAction(host: String?, path: String?): String? {
        val h = host?.trim()?.lowercase().orEmpty()
        val p = path?.trim()?.trim('/')?.lowercase().orEmpty()
        return when {
            h.isNotEmpty() && p.isEmpty() -> h
            h.isEmpty() && p.isNotEmpty() -> p
            else -> null
        }
    }

    private fun param(params: Map<String, String?>, key: String): String? =
        params[key]?.trim()?.takeIf { it.isNotEmpty() }
}
