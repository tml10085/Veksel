package app.veksel.core

/**
 * 规则没认出来时的兜底：在通知文字里找「币种 + 金额」。
 *
 * 只用于白名单 app 的通知（规则 NoMatch / Failed 时），结果一律标成需要核对（[PATTERN_ID]），
 * 确认通知上不给「记一笔」按钮，必须点开看过才入账。所以这里宁可不猜也不要猜错：
 * - 只认紧挨着币种代码或货币符号的数字（`DKK 29,00`、`¥12.50`、`kr. 1.234,56`、`29,00 kr.`、`12元`）；
 * - 找到**不止一个不同的金额**（例如还带着余额）就放弃，返回 null；
 * - 商户和卡都不猜。
 */
object FallbackExtractor {
    /** 兜底结果的 patternId；待确认里看到它就表示「没认出来，请核对」 */
    const val PATTERN_ID = "fallback"

    private const val AMT = """[0-9](?:[0-9.,]*[0-9])?"""

    /** 币种代码在前：DKK29、DKK 1,234.50（前面不能紧挨字母，免得把单词的一部分当代码） */
    private val codeBefore = Regex("""(?<![A-Za-z])([A-Z]{3})[ \u00A0]?($AMT)""")
    /** 币种代码在后：29,00 DKK */
    private val codeAfter = Regex("""($AMT)[ \u00A0]?([A-Z]{3})(?![A-Za-z])""")
    /** 符号在前：¥12.50、€ 3、kr. 1.234,56 */
    private val symbolBefore = Regex("""(¥|￥|€|£|kr\.?)[ \u00A0]?($AMT)""")
    /** 符号在后：29,00 kr.、12元、3 € */
    private val symbolAfter = Regex("""($AMT)[ \u00A0]?(kr\.?|元|€)(?![A-Za-z])""")

    private val symbols = mapOf(
        "¥" to "CNY", "￥" to "CNY", "元" to "CNY",
        "€" to "EUR", "£" to "GBP",
        // 用户在丹麦：kr / kr. 按丹麦克朗算（瑞典、挪威克朗的通知要写规则）
        "kr" to "DKK", "kr." to "DKK",
    )

    /** 出现这些词时按收入算（方向错了用户在核对时改就行） */
    private val incomeHints = Regex("""收款|到账|收到|退款|refund|received|sent you|got money|modtaget|indbetaling|sendt dig""", RegexOption.IGNORE_CASE)

    private data class Candidate(val amountMinor: Long, val currency: String)

    fun extract(n: NotificationText, sourceId: String, ruleVersion: Int): ParsedTransaction? {
        val input = n.matchInput()
        if (input.isBlank()) return null

        val found = linkedSetOf<Candidate>()
        fun add(currency: String?, amountText: String) {
            val cur = currency ?: return
            val amount = AmountParser.parse(amountText) ?: return
            val minor = Money.toMinor(amount.abs(), cur) ?: return
            if (minor > 0) found += Candidate(minor, cur)
        }
        codeBefore.findAll(input).forEach { m -> add(m.groupValues[1].takeIf(Money::isKnownCurrency), m.groupValues[2]) }
        codeAfter.findAll(input).forEach { m -> add(m.groupValues[2].takeIf(Money::isKnownCurrency), m.groupValues[1]) }
        symbolBefore.findAll(input).forEach { m -> add(symbols[m.groupValues[1]], m.groupValues[2]) }
        symbolAfter.findAll(input).forEach { m -> add(symbols[m.groupValues[2]], m.groupValues[1]) }

        val only = found.singleOrNull() ?: return null
        return ParsedTransaction(
            sourceId = sourceId,
            patternId = PATTERN_ID,
            ruleVersion = ruleVersion,
            direction = if (incomeHints.containsMatchIn(input)) Direction.INCOME else Direction.EXPENSE,
            amountMinor = only.amountMinor,
            currency = only.currency,
            merchant = null,
        )
    }
}
