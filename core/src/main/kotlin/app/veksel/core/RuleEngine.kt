package app.veksel.core

/** 一条通知的原文 */
data class NotificationText(
    val packageName: String,
    val title: String?,
    val text: String?,
    /** 展开后的长文本（BigTextStyle），有就优先用 */
    val bigText: String? = null,
) {
    /**
     * 规则匹配用的文字：标题 + 换行 + 正文，再清理掉看不见的字符（见 [cleanForMatching]）。
     * 只影响匹配，存进数据库的原文不变。
     */
    fun matchInput(): String = cleanForMatching(listOfNotNull(
        title?.takeIf { it.isNotBlank() },
        (bigText?.takeIf { it.isNotBlank() } ?: text)?.takeIf { it.isNotBlank() },
    ).joinToString("\n"))

    companion object {
        /** 零宽字符、软连字符、方向控制符（Android 拼字符串时常在名字和金额两边加 U+2068/U+2069） */
        private val invisible = Regex("""[\u00AD\u200B-\u200F\u202A-\u202E\u2060-\u2069\uFEFF]""")
        /** 各种看起来像空格的字符：不换行空格（"931\u00A0kr."）、窄不换行空格、数字空格、全角空格等 */
        private val spaces = Regex("""[\u00A0\u2000-\u200A\u202F\u205F\u3000]""")

        /**
         * 通知里金额和「kr.」之间常是不换行空格，名字两边常有方向控制符，肉眼和复制出来的样本都看不出来，
         * 规则里的普通空格和 \s 却不认。匹配前统一：看不见的删掉，像空格的换成普通空格。
         */
        fun cleanForMatching(s: String): String = s.replace(invisible, "").replace(spaces, " ")
    }
}

data class ParsedTransaction(
    val sourceId: String,
    val patternId: String,
    val ruleVersion: Int,
    val direction: Direction,
    /** 金额（最小单位，正数） */
    val amountMinor: Long,
    val currency: String,
    val merchant: String?,
    /**
     * 付款用的卡（规则里的 card 分组，例如「Revolut Mastercard ••1234」）。
     * 一个钱包 app 里绑了多张卡时，用它记住「哪张卡记到哪个账户」，不用按卡写规则。
     */
    val card: String? = null,
)

sealed interface ParseResult {
    data class Parsed(val tx: ParsedTransaction) : ParseResult
    /** 匹配到 ignoreIf：确认不是交易 */
    data class Ignored(val sourceId: String, val patternId: String) : ParseResult
    /** 包名在白名单里，但没有一条规则匹配 */
    data class NoMatch(val sourceId: String) : ParseResult
    /** 正则匹配了，但金额或币种读不出来 */
    data class Failed(val sourceId: String, val patternId: String, val reason: String) : ParseResult
    /** 没有任何规则关心这个包名 */
    data object UnknownPackage : ParseResult
}

class RuleEngine(sources: List<SourceRules>) {
    private class Compiled(val pattern: Pattern, val regex: Regex, val ignore: Regex?)
    private class CompiledSource(val rules: SourceRules, val patterns: List<Compiled>, val capture: Regex?)

    private val byPackage: Map<String, List<CompiledSource>>

    val sources: List<SourceRules> = sources

    init {
        val compiled = sources.map { src ->
            CompiledSource(src, src.patterns.map { p ->
                val regex = Regex(p.regex, setOf(RegexOption.DOT_MATCHES_ALL))
                require("(?<amount>" in p.regex) { "规则 ${src.id}/${p.id} 缺少 amount 命名分组" }
                Compiled(p, regex, p.ignoreIf?.let { Regex(it, setOf(RegexOption.DOT_MATCHES_ALL)) })
            }, src.captureIf?.let { Regex(it, setOf(RegexOption.DOT_MATCHES_ALL)) })
        }
        byPackage = buildMap<String, MutableList<CompiledSource>> {
            compiled.forEach { cs -> cs.rules.packages.forEach { getOrPut(it) { mutableListOf() }.add(cs) } }
        }
    }

    val watchedPackages: Set<String> get() = byPackage.keys

    fun sourceForPackage(pkg: String): SourceRules? = byPackage[pkg]?.firstOrNull()?.rules

    /** 这条通知该不该存原文：包名在白名单里，并且通过来源的 captureIf 过滤 */
    fun shouldCapture(n: NotificationText): Boolean {
        val sources = byPackage[n.packageName] ?: return false
        val input = n.matchInput()
        return sources.any { it.capture == null || it.capture.containsMatchIn(input) }
    }

    fun parse(n: NotificationText): ParseResult {
        val sources = byPackage[n.packageName] ?: return ParseResult.UnknownPackage
        val input = n.matchInput()
        var failure: ParseResult.Failed? = null
        for (cs in sources) {
            for (c in cs.patterns) {
                if (c.ignore?.containsMatchIn(input) == true) return ParseResult.Ignored(cs.rules.id, c.pattern.id)
                val m = c.regex.find(input) ?: continue
                when (val r = extract(cs.rules, c.pattern, m)) {
                    is ParseResult.Parsed -> return r
                    is ParseResult.Failed -> if (failure == null) failure = r
                    else -> {}
                }
            }
        }
        return failure ?: ParseResult.NoMatch(sources.first().rules.id)
    }

    private fun extract(src: SourceRules, p: Pattern, m: MatchResult): ParseResult {
        fun group(name: String): String? = runCatching { m.groups[name]?.value }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }

        val amountText = group("amount") ?: return ParseResult.Failed(src.id, p.id, "没取到金额")
        val currencyRaw = group("currency")
        val currency = resolveCurrency(currencyRaw, p)
            ?: return ParseResult.Failed(src.id, p.id, "认不出币种：${currencyRaw ?: "（没有）"}")
        val amount = AmountParser.parse(amountText, p.decimalSeparator)
            ?: return ParseResult.Failed(src.id, p.id, "读不出金额：$amountText")
        val minor = Money.toMinor(amount.abs(), currency)
            ?: return ParseResult.Failed(src.id, p.id, "金额小数位不对：$amountText $currency")
        if (minor == 0L) return ParseResult.Failed(src.id, p.id, "金额为 0")
        return ParseResult.Parsed(
            ParsedTransaction(
                sourceId = src.id,
                patternId = p.id,
                ruleVersion = src.version,
                direction = p.direction,
                amountMinor = minor,
                currency = currency,
                merchant = group("merchant"),
                card = group("card"),
            )
        )
    }

    private fun resolveCurrency(raw: String?, p: Pattern): String? {
        if (raw == null) return p.defaultCurrency?.uppercase()
        p.currencySymbols[raw]?.let { return it.uppercase() }
        val upper = raw.uppercase()
        return upper.takeIf { Money.isKnownCurrency(it) }
    }
}
