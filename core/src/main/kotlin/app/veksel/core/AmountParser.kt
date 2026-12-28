package app.veksel.core

import java.math.BigDecimal

/**
 * 把通知里的金额文字转成数字。
 *
 * 各家写法不同：丹麦习惯 "1.234,56"，人民币和 Revolut 英文界面多是 "1,234.56"，
 * 还有用空格或不换行空格分组的 "1 234,56"。规则里能写明小数点是哪个符号时就写明
 * （[DecimalSeparator.DOT] / [DecimalSeparator.COMMA]）；写 [DecimalSeparator.AUTO] 时按下面的办法猜：
 * - 同时有 "." 和 ","：最后出现的那个是小数点；
 * - 只有一种符号，出现多次：是千位分隔符；
 * - 只有一种符号，出现一次，后面正好 3 位数字：当千位分隔符（"1.234" = 1234）；
 * - 其他情况：当小数点。
 */
object AmountParser {
    private val allowed = Regex("""^[+\-−]?[0-9][0-9.,\s\u00A0\u202F']*$""")

    fun parse(raw: String, separator: DecimalSeparator = DecimalSeparator.AUTO): BigDecimal? {
        val text = raw.trim()
        if (text.isEmpty() || !allowed.matches(text)) return null
        val negative = text.startsWith("-") || text.startsWith("−")
        val body = text.trimStart('+', '-', '−').filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' || it == '\'' }
        if (body.isEmpty() || !body.first().isDigit() || !body.last().isDigit()) return null

        val decimal: Char? = when (separator) {
            DecimalSeparator.DOT -> '.'
            DecimalSeparator.COMMA -> ','
            DecimalSeparator.AUTO -> guessDecimal(body)
        }
        val grouping = if (decimal == '.') ',' else if (decimal == ',') '.' else null

        if (decimal != null && body.count { it == decimal } > 1) return null
        val normalized = buildString {
            for (c in body) when (c) {
                decimal -> append('.')
                grouping -> {}
                else -> if (c.isDigit()) append(c) else if (decimal == null && (c == '.' || c == ',')) {} else return null
            }
        }
        val value = normalized.toBigDecimalOrNull() ?: return null
        return if (negative) value.negate() else value
    }

    private fun guessDecimal(body: String): Char? {
        val lastDot = body.lastIndexOf('.')
        val lastComma = body.lastIndexOf(',')
        if (lastDot >= 0 && lastComma >= 0) return if (lastDot > lastComma) '.' else ','
        val sep = when {
            lastDot >= 0 -> '.'
            lastComma >= 0 -> ','
            else -> return null
        }
        if (body.count { it == sep } > 1) return null // 只做千位分隔
        val digitsAfter = body.length - body.lastIndexOf(sep) - 1
        return if (digitsAfter == 3) null else sep
    }
}

enum class DecimalSeparator { AUTO, DOT, COMMA }
