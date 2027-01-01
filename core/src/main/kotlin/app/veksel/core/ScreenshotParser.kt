package app.veksel.core

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** OCR 认出来的一行字和它在图上的位置（像素） */
data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val height: Int get() = bottom - top
    val centerY: Int get() = (top + bottom) / 2
}

/**
 * 一张截图的 OCR 结果。
 * [appHint]：从图片文件名看出的来源（alipay / wechat）。小米 / HyperOS 等系统的截图文件名带前台 app 的包名，
 * 比看图里的字可靠；看不出为空。
 */
data class OcrPage(val width: Int, val height: Int, val lines: List<OcrLine>, val appHint: String? = null)

/** 从截图里认出来的一笔（都要用户确认才入账） */
data class ScreenshotTx(
    val direction: Direction,
    /** 正数 */
    val amount: BigDecimal,
    /** 看不出币种时为空（用账户的币种） */
    val currency: String?,
    val merchant: String?,
    /** 截图上的时间（没有时区，按手机时区算）；看不出就为空 */
    val occurredAt: LocalDateTime?,
    /** 看出是哪个 app 的截图：alipay / wechat；看不出为空 */
    val sourceId: String?,
)

/**
 * 截图识别的通用解析（不针对某一个 app 的版面）：
 *
 * - **单笔页**（付款成功页、账单详情页）：字最大的那个金额就是这笔的金额；商户优先看「商户名称 / 收款方」这类标签，
 *   没有就取金额上面（或下面）最近的一行字；时间找完整的「年-月-日 时:分」。
 * - **账单列表**（支付宝 / 微信账单长截图）：右半边有两行以上带 +/- 号的金额，就按列表拆：每个金额同一行左边是商户，
 *   下面一行是时间（「12-29 14:20」「今天 14:20」「昨天 14:20」都认）。
 *
 * 还没有用真实截图样本校过（样本放 `samples/screenshots/`），认错的地方用户在确认时改；
 * 有了样本以后再按 app 加专门的版面解析。
 */
object ScreenshotParser {

    fun parse(page: OcrPage, today: LocalDate): List<ScreenshotTx> {
        // 去掉状态栏（时间、电量）那一条
        val lines = page.lines
            .map { it.copy(text = normalize(it.text)) }
            .filter { it.text.isNotBlank() && it.top >= page.height * STATUS_BAR_FRACTION }
        if (lines.isEmpty()) return emptyList()
        val all = lines.joinToString("\n") { it.text }
        val source = page.appHint ?: guessSource(all)
        val pageCurrency = when {
            CNY_HINT.containsMatchIn(all) -> "CNY"
            else -> null
        }

        val list = parseList(lines, page, today, source, pageCurrency)
        if (list.size >= 2) return list
        return listOfNotNull(parseSingle(lines, today, source, pageCurrency))
    }

    // ------------------------------------------------------------ 单笔页

    private fun parseSingle(lines: List<OcrLine>, today: LocalDate, source: String?, pageCurrency: String?): ScreenshotTx? {
        // 大字号金额 OCR 常被拆成两段（「-200」「.00」），拼起来的行也算候选
        val candidates = lines + mergedRows(lines)
        val biggest = compareBy<Pair<OcrLine, AmountMatch>> { it.first.height }.thenBy { -it.first.top }
        val strict = candidates.mapNotNull { l -> parseAmountLine(l.text)?.let { l to it } }
        // 都没认出时退一步：带 +/- 号的整数（「-200」），只取全页字最大的那行
        val tallest = lines.maxOf { it.height }
        val relaxed = if (strict.isNotEmpty()) emptyList() else candidates.mapNotNull { l ->
            if (l.height < tallest * 0.8) return@mapNotNull null
            parseAmountLine(l.text, allowSignedInteger = true)?.let { l to it }
        }
        val (line, amt) = (strict.ifEmpty { relaxed }).maxWithOrNull(biggest) ?: return null
        val all = lines.joinToString("\n") { it.text }
        val direction = when {
            amt.sign == '+' -> Direction.INCOME
            amt.sign == '-' -> Direction.EXPENSE
            INCOME_PAGE.containsMatchIn(all) && !EXPENSE_PAGE.containsMatchIn(all) -> Direction.INCOME
            else -> Direction.EXPENSE
        }
        val merchant = labeledValue(lines, MERCHANT_LABELS) ?: redPacketFrom(lines) ?: nearbyMerchant(lines, line)
        val time = labeledTime(lines, today) ?: lines.firstNotNullOfOrNull { parseFullTime(it.text) }
        return ScreenshotTx(direction, amt.value, amt.currency ?: pageCurrency, merchant, time, source)
    }

    /** 微信收红包详情页的标题「张三的红包」（OCR 常在后面多认出一个图标字，去掉） */
    private fun redPacketFrom(lines: List<OcrLine>): String? =
        lines.firstNotNullOfOrNull { RED_PACKET_FROM.find(it.text) }?.let { "${it.groupValues[1].trim()}的红包" }

    /** 「商户名称  星巴克」「收款方：张三」：同一行冒号后面、同一行右边、或者下一行 */
    private fun labeledValue(lines: List<OcrLine>, labels: List<String>): String? {
        for (label in labels) {
            // 「收款方备注」不是收款方（OCR 还会把「备」认成「各」）
            val l = lines.firstOrNull { it.text.startsWith(label) && !LABEL_NOTE.containsMatchIn(it.text.removePrefix(label)) } ?: continue
            val rest = l.text.removePrefix(label).trimStart(':', '：', ' ').trim()
            if (rest.isNotEmpty()) return cleanMerchant(rest)
            val right = lines.filter { it !== l && it.left > l.right && kotlin.math.abs(it.centerY - l.centerY) < l.height }
                .minByOrNull { it.left }
            if (right != null) return cleanMerchant(right.text)
            val below = lines.filter { it.top >= l.bottom && it.top - l.bottom < l.height * 2 }.minByOrNull { it.top }
            if (below != null) return cleanMerchant(below.text)
        }
        return null
    }

    private fun labeledTime(lines: List<OcrLine>, today: LocalDate): LocalDateTime? {
        for (label in TIME_LABELS) {
            val l = lines.firstOrNull { it.text.startsWith(label) } ?: continue
            parseFullTime(l.text)?.let { return it }
            lines.filter { it !== l && it.left > l.right && kotlin.math.abs(it.centerY - l.centerY) < l.height }
                .minByOrNull { it.left }?.let { r -> parseFullTime(r.text) ?: parseShortTime(r.text, today) }?.let { return it }
        }
        return null
    }

    /**
     * 金额上下最近的一行：支付宝账单详情、微信红包的标题在金额上面，微信扫码付款的「扫二维码付款-给某某」在金额下面；
     * 上下都有就取离金额近的。
     */
    private fun nearbyMerchant(lines: List<OcrLine>, amountLine: OcrLine): String? {
        fun ok(l: OcrLine) = l !== amountLine && !NOT_MERCHANT.containsMatchIn(l.text) &&
            parseAmountLine(l.text) == null && parseFullTime(l.text) == null && l.text.any { it.isLetter() }
        val reach = amountLine.height * 3
        val above = lines.filter { ok(it) && it.bottom <= amountLine.top + amountLine.height / 4 && amountLine.top - it.bottom < reach }
            .maxByOrNull { it.bottom }
        val below = lines.filter { ok(it) && it.top >= amountLine.bottom - amountLine.height / 4 && it.top - amountLine.bottom < reach }
            .minByOrNull { it.top }
        val pick = when {
            above == null -> below
            below == null -> above
            below.top - amountLine.bottom < amountLine.top - above.bottom -> below
            else -> above
        }
        return pick?.let { cleanMerchant(it.text) }
    }

    // ------------------------------------------------------------ 账单列表

    private fun parseList(lines: List<OcrLine>, page: OcrPage, today: LocalDate, source: String?, pageCurrency: String?): List<ScreenshotTx> {
        val rows = lines.mapNotNull { l ->
            val amt = parseAmountLine(l.text) ?: return@mapNotNull null
            // 列表里的金额都带符号、靠右
            if (amt.sign == null || l.left < page.width / 2) return@mapNotNull null
            l to amt
        }.sortedBy { it.first.top }
        if (rows.size < 2) return emptyList()
        return rows.mapIndexed { i, (line, amt) ->
            val nextTop = rows.getOrNull(i + 1)?.first?.top ?: Int.MAX_VALUE
            val left = lines.filter { it.right <= line.left && kotlin.math.abs(it.centerY - line.centerY) < line.height }
                .maxByOrNull { it.right - it.left }
            // 同一条记录里、金额下面的时间
            val time = lines.filter { it.top >= line.bottom - line.height / 2 && it.top < nextTop && it.top - line.bottom < line.height * 3 }
                .sortedBy { it.top }
                .firstNotNullOfOrNull { parseFullTime(it.text) ?: parseShortTime(it.text, today) }
            ScreenshotTx(
                direction = if (amt.sign == '+') Direction.INCOME else Direction.EXPENSE,
                amount = amt.value,
                currency = amt.currency ?: pageCurrency,
                merchant = left?.let { cleanMerchant(it.text) },
                occurredAt = time,
                sourceId = source,
            )
        }
    }

    // ------------------------------------------------------------ 金额

    private data class AmountMatch(val value: BigDecimal, val sign: Char?, val currency: String?)

    /** 同一行上左右挨着的几段字拼成一行（只拼字高差不多、间隔不到两个字宽的） */
    private fun mergedRows(lines: List<OcrLine>): List<OcrLine> {
        val out = mutableListOf<OcrLine>()
        val sorted = lines.sortedBy { it.left }
        for (first in sorted) {
            var cur = first
            var merged = false
            while (true) {
                val next = sorted.filter {
                    it.left >= cur.right - cur.height / 4 && it.left - cur.right < cur.height * 2 &&
                        kotlin.math.abs(it.centerY - cur.centerY) < cur.height / 2 &&
                        it.height > cur.height / 3
                }.minByOrNull { it.left } ?: break
                cur = OcrLine(cur.text + next.text, cur.left, minOf(cur.top, next.top), next.right, maxOf(cur.bottom, next.bottom))
                merged = true
            }
            if (merged) out += cur
        }
        return out
    }

    /**
     * 整行只有一个金额（可带 +/-、货币符号或单位）才算；要有两位小数或货币符号，免得把年份、单号当金额。
     * [allowSignedInteger]：带 +/- 号的整数也算（只在别的都没认出时、对全页最大的字用）。
     */
    private fun parseAmountLine(text: String, allowSignedInteger: Boolean = false): AmountMatch? {
        val m = AMOUNT_LINE.matchEntire(fixOcrAmount(text)) ?: return null
        val sign = (m.groupValues[1] + m.groupValues[3]).firstOrNull()
        val symbol = m.groupValues[2].ifEmpty { m.groupValues[5] }
        val number = m.groupValues[4]
        val hasDecimals = Regex("""[.,]\d{2}$""").containsMatchIn(number)
        if (!hasDecimals && symbol.isEmpty() && !(allowSignedInteger && sign != null)) return null
        val currency = SYMBOLS[symbol.lowercase().trimEnd('.')]
        // 45,50（丹麦）和 1,234.56（人民币）都有：按 AmountParser 的规则猜小数点
        val value = AmountParser.parse(number)?.abs() ?: return null
        if (value.signum() <= 0) return null
        return AmountMatch(value, sign, currency)
    }

    /**
     * 中文 OCR 认大号金额时常见的错：负号认成「一」「ー」「_」「~」，加号认成「十」，0 认成字母 O。
     * 只改「看起来就是一个金额」的行，别的行原样返回。
     */
    fun fixOcrAmount(text: String): String {
        var t = text.replace(" ", "")
        t = OCR_MINUS.replace(t, "-")
        t = OCR_PLUS.replace(t, "+")
        if (OCR_LETTER_ZERO.matches(t) && t.any { it.isDigit() }) t = t.replace('O', '0').replace('o', '0')
        return t
    }

    // ------------------------------------------------------------ 时间

    /** 2026-12-29 14:20(:05)、2026/12/29 14:20、2026年12月29日 14:20 */
    fun parseFullTime(text: String): LocalDateTime? {
        val m = FULL_TIME.find(text) ?: return null
        val (y, mo, d, h, mi) = m.destructured
        return runCatching {
            LocalDateTime.of(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt(), m.groupValues[6].ifEmpty { "0" }.toInt())
        }.getOrNull()
    }

    /** 12-29 14:20、12月29日 14:20、今天 14:20、昨天 14:20（没有年份：比今天晚就算去年） */
    fun parseShortTime(text: String, today: LocalDate): LocalDateTime? {
        RELATIVE_TIME.find(text)?.let { m ->
            val day = if (m.groupValues[1] == "今天") today else today.minusDays(1)
            return runCatching { day.atTime(LocalTime.of(m.groupValues[2].toInt(), m.groupValues[3].toInt())) }.getOrNull()
        }
        val m = SHORT_TIME.find(text) ?: return null
        return runCatching {
            var date = LocalDate.of(today.year, m.groupValues[1].toInt(), m.groupValues[2].toInt())
            if (date.isAfter(today)) date = date.minusYears(1)
            date.atTime(m.groupValues[3].toInt(), m.groupValues[4].toInt())
        }.getOrNull()
    }

    // ------------------------------------------------------------ 杂项

    /** 截图文件名里的包名 → 来源，例如 Screenshot_2027-01-01-01-10-22-123_com.eg.android.AlipayGphone.jpg */
    fun sourceFromFileName(name: String?): String? {
        if (name == null) return null
        return APP_PACKAGES.entries.firstOrNull { (pkg, _) -> name.contains(pkg, ignoreCase = true) }?.value
    }

    private val APP_PACKAGES = mapOf(
        "com.eg.android.AlipayGphone" to "alipay",
        "com.tencent.mm" to "wechat",
    )

    private fun guessSource(all: String): String? = when {
        ALIPAY_HINT.containsMatchIn(all) -> "alipay"
        WECHAT_HINT.containsMatchIn(all) -> "wechat"
        else -> null
    }

    /**
     * 去掉箭头；微信账单标题「扫二维码付款-给张三」只留「张三」；
     * 支付宝「对方账户  张三(张*) 185******83」去掉后面打了星号的手机号 / 账号。
     */
    private fun cleanMerchant(s: String): String? =
        s.trim().trim('>', '›', ' ').replace(PAY_TO_PREFIX, "").replace(MASKED_ACCOUNT, "").trim().takeIf { it.isNotEmpty() }

    /** 全角转半角，常见的 OCR 混淆：全角符号、中文冒号旁的空格 */
    fun normalize(s: String): String = buildString(s.length) {
        for (c in s) append(
            when (c) {
                '－', '—', '–', '−' -> '-'
                '＋' -> '+'
                '，' -> ','
                '．', '。' -> if (isNotEmpty() && last().isDigit()) '.' else c
                in '０'..'９' -> '0' + (c - '０')
                else -> c
            },
        )
    }.trim()

    private const val STATUS_BAR_FRACTION = 0.05

    private val AMOUNT_LINE = Regex(
        """^([+-]?)(¥|￥|€|\$|£|kr\.?|DKK|CNY|RMB|EUR|USD)?([+-]?)(\d{1,3}(?:[,.]\d{3})*(?:[.,]\d{1,2})?|\d+(?:[.,]\d{1,2})?)(元|kr\.?|DKK|CNY|EUR)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val OCR_MINUS = Regex("""^[一ー_~〜](?=[¥￥€$£]?[\dOo])""")
    private val OCR_PLUS = Regex("""^十(?=[¥￥€$£]?[\dOo])""")
    private val OCR_LETTER_ZERO = Regex("""^[+-]?[¥￥€$£]?[\dOo]+(?:[.,][\dOo]{1,2})?(?:元)?$""")
    private val SYMBOLS = mapOf(
        "¥" to "CNY", "￥" to "CNY", "元" to "CNY", "cny" to "CNY", "rmb" to "CNY",
        "€" to "EUR", "eur" to "EUR", "$" to "USD", "usd" to "USD", "£" to "GBP",
        "kr" to "DKK", "dkk" to "DKK",
    )
    private val FULL_TIME = Regex("""(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})日?\s*(\d{1,2}):(\d{2})(?::(\d{2}))?""")
    private val SHORT_TIME = Regex("""(?<![\d-])(\d{1,2})[-/月](\d{1,2})日?\s+(\d{1,2}):(\d{2})""")
    private val RELATIVE_TIME = Regex("""(今天|昨天)\s*(\d{1,2}):(\d{2})""")

    private val MERCHANT_LABELS = listOf("商户名称", "商户全称", "收款方", "收款人", "对方账户", "交易对象", "商品说明", "商品", "付款给")
    private val LABEL_NOTE = Regex("""^[:：\s]*(?:备注|各注|备註|留言)""")
    private val PAY_TO_PREFIX = Regex("""^(?:扫二维码付款|二维码付款|付款)\s*-?\s*给\s*""")
    private val MASKED_ACCOUNT = Regex("""\s*\d*\*{2,}\d*$""")
    private val TIME_LABELS = listOf("支付时间", "付款时间", "交易时间", "创建时间", "转账时间", "到账时间")

    // 「已存入零钱」：微信收红包详情页（OCR 常把「已」认成「己」）
    private val INCOME_PAGE = Regex("""收款成功|已收款|已收钱|收入|退款成功|已到账|到账成功|[已己]存入""")
    private val RED_PACKET_FROM = Regex("""^(.{1,24}?)的红包""")
    private val EXPENSE_PAGE = Regex("""支付成功|付款成功|已支付|支出|交易成功""")
    private val NOT_MERCHANT = Regex(
        """支付成功|付款成功|交易成功|收款成功|已支付|已收款|账单详情|交易详情|当前状态|完成|返回|更多|^\d|订单|账单分类|备注|主页|留言|交易详情|存入零钱|零钱通|回复表情|手气最佳|被抢光""",
    )
    private val CNY_HINT = Regex("""¥|￥|元|人民币""")
    private val ALIPAY_HINT = Regex("""支付宝|花呗|余额宝|蚂蚁""")
    private val WECHAT_HINT = Regex("""微信|零钱通|零钱|财付通""")
}
