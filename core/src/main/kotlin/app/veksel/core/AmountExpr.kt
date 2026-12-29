package app.veksel.core

import java.math.BigDecimal

/**
 * 速记数字键盘的加减表达式求值与按键输入处理（例如 "128.50 - 20"、"50+12.5"）。
 * 纯函数，不依赖 Android，方便单测覆盖所有边界。
 */
object AmountExpr {
    private val operatorChars = charArrayOf('+', '-', '−')

    /** 是否包含二元加减运算符（不含开头的正负号），用于界面展示实时计算预览 */
    fun hasOperator(expr: String): Boolean {
        val trimmed = expr.trim()
        if (trimmed.length <= 1) return false
        return trimmed.drop(1).any { it in operatorChars }
    }

    /**
     * 计算加减表达式的结果。
     * - 单纯数字走 [AmountParser.parse]，保留千位与逗号小数点识别；
     * - 含加减号时逐项用 [AmountParser.parse] 解析后求和/差；
     * - 空串、末尾悬挂运算符（"50+"）、连续二元运算符（"50++5"）或非法字符返回 null。
     */
    fun evaluate(expr: String, separator: DecimalSeparator = DecimalSeparator.AUTO): BigDecimal? {
        val raw = expr.trim()
        if (raw.isEmpty()) return null
        if (!hasOperator(raw)) return AmountParser.parse(raw, separator)

        val terms = mutableListOf<Pair<Int, String>>()
        var sign = 1
        var i = 0
        val n = raw.length

        // 允许首项带单个正负号
        while (i < n && raw[i].isWhitespace()) i++
        if (i < n && raw[i] in operatorChars) {
            sign = if (raw[i] == '+') 1 else -1
            i++
        }

        var termStart = i
        while (i < n) {
            val c = raw[i]
            if (c in operatorChars) {
                val part = raw.substring(termStart, i).trim()
                if (part.isEmpty()) return null
                terms += sign to part
                sign = if (c == '+') 1 else -1
                termStart = i + 1
            }
            i++
        }
        val lastPart = raw.substring(termStart).trim()
        if (lastPart.isEmpty()) return null
        terms += sign to lastPart

        var total = BigDecimal.ZERO
        for ((s, part) in terms) {
            // 每一项内部不再允许前导符号
            if (part.first() in operatorChars) return null
            val parsed = AmountParser.parse(part, separator) ?: return null
            total = if (s >= 0) total.add(parsed) else total.subtract(parsed)
        }
        return total
    }

    /**
     * 处理速记键盘的一次按键，返回更新后的表达式字符串（固定以 '.' 作为小数点）。
     * 支持按键："0".."9"、"."、"+"、"-"、"BACKSPACE"、"CLEAR"。
     */
    fun appendKey(current: String, key: String, maxFractionDigits: Int = 2): String {
        return when (key) {
            "CLEAR" -> ""
            "BACKSPACE" -> if (current.isEmpty()) "" else current.dropLast(1)
            "+", "-" -> {
                if (current.isEmpty()) return ""
                val base = when {
                    current.last() in operatorChars -> current.dropLast(1)
                    current.last() == '.' -> current.dropLast(1)
                    else -> current
                }
                if (base.isEmpty()) "" else base + key
            }
            "." -> {
                if (maxFractionDigits <= 0) return current
                val term = currentTerm(current)
                when {
                    '.' in term -> current
                    term.isEmpty() -> current + "0."
                    else -> current + "."
                }
            }
            else -> {
                if (key.length != 1 || !key[0].isDigit()) return current
                val digit = key[0]
                val term = currentTerm(current)
                val dotIndex = term.indexOf('.')
                if (dotIndex >= 0) {
                    val decimals = term.length - dotIndex - 1
                    if (decimals >= maxFractionDigits) return current
                    current + digit
                } else {
                    if (term == "0") {
                        // "0" + "5" -> "5"；"10+0" + "5" -> "10+5"；"0" + "0" -> "0"
                        if (digit == '0') current else current.dropLast(1) + digit
                    } else {
                        // 防止单个整数超长溢出 Long
                        if (term.length >= 10) current else current + digit
                    }
                }
            }
        }
    }

    private fun currentTerm(expr: String): String {
        val idx = expr.lastIndexOfAny(operatorChars)
        return if (idx < 0) expr else expr.substring(idx + 1)
    }
}
