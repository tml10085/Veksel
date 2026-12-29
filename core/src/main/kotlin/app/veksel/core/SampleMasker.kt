package app.veksel.core

import kotlin.random.Random

/**
 * 「复制为样本」时给通知原文打码：样本会放进公开仓库，真实金额、卡号尾号、余额、订单号不能带出去。
 *
 * - 数字随机替换，格式不变：位数、小数点、千位分隔符、符号位置都保留（只换数字本身）；
 * - 时间和日期保留（如 18:51、12月29日、2026-12-29、29.12.2026）；
 * - 同一段数字在一条样本里换成同一个结果（标题和正文里的同一个金额还是一致的）；
 * - 以 0 开头的数字段保留开头的 0（0.50 还是 0.xx），其他数字段开头不会变成 0（位数不变）；
 * - 文字（包括商户名、人名）不改，人名要用户在预览里自己检查。
 */
class SampleMasker(private val random: Random = Random.Default) {
    private val cache = HashMap<String, String>()

    fun mask(text: String?): String? {
        if (text == null) return null
        val keep = protectedRanges(text)
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val inKeep = keep.firstOrNull { i in it }
            if (inKeep != null) {
                out.append(text, i, inKeep.last + 1)
                i = inKeep.last + 1
                continue
            }
            if (!text[i].isAsciiDigit()) {
                out.append(text[i])
                i++
                continue
            }
            var j = i
            while (j < text.length && text[j].isAsciiDigit() && keep.none { j in it }) j++
            val run = text.substring(i, j)
            out.append(cache.getOrPut(run) { replacement(run) })
            i = j
        }
        return out.toString()
    }

    private fun replacement(run: String): String {
        repeat(8) {
            val s = buildString {
                run.forEachIndexed { k, ch ->
                    append(
                        when {
                            k == 0 && ch == '0' -> '0'
                            k == 0 -> '1' + random.nextInt(9)
                            else -> '0' + random.nextInt(10)
                        },
                    )
                }
            }
            // 尽量和原来不一样（单个 0 之类没法换的就算了）
            if (s != run) return s
        }
        return run
    }

    private fun protectedRanges(text: String): List<IntRange> =
        KEEP_PATTERNS.flatMap { p -> p.findAll(text).map { it.range } }.sortedBy { it.first }

    companion object {
        private fun Char.isAsciiDigit() = this in '0'..'9'

        /** 时间、日期：保留原样 */
        private val KEEP_PATTERNS = listOf(
            Regex("""(?<!\d)\d{4}[-/.年]\d{1,2}[-/.月]\d{1,2}日?(?!\d)"""), // 2026-12-29、2026年12月29日
            Regex("""(?<!\d)\d{1,2}[./]\d{1,2}[./]\d{2,4}(?!\d)"""), // 29.12.2026、29/12/26
            Regex("""(?<!\d)\d{1,2}月\d{1,2}日"""), // 12月29日
            Regex("""(?<![\d.,])\d{1,2}:\d{2}(?::\d{2})?(?![\d.,])"""), // 18:51、08:22:05
        )

        /** 看起来像转账、红包、收款：「商户」那里可能是真人的名字 */
        private val TRANSFER_HINTS = Regex(
            """转账|转给|向你转|收到.{0,6}(钱|款)|收款|红包|transfer|sent you|sendt|overf[øo]r|anmodning|betalt dig""",
            RegexOption.IGNORE_CASE,
        )

        /** 预览时要不要提醒用户检查对方名字 */
        fun looksLikeTransfer(vararg texts: String?): Boolean = texts.any { it != null && TRANSFER_HINTS.containsMatchIn(it) }
    }
}
