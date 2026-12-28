package app.veksel.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

/** 金额一律用“最小单位”的整数保存（DKK 的øre、CNY 的分），避免浮点误差。 */
object Money {
    /** 币种的小数位数：DKK/CNY/EUR 是 2，JPY 是 0。不认识的代码按 2 位处理。 */
    fun fractionDigits(currency: String): Int =
        runCatching { Currency.getInstance(currency.uppercase()).defaultFractionDigits }
            .getOrNull()?.takeIf { it >= 0 } ?: 2

    fun isKnownCurrency(code: String): Boolean =
        code.length == 3 && runCatching { Currency.getInstance(code.uppercase()) }.isSuccess

    /** 小数位超过币种允许的位数时返回 null（不悄悄四舍五入）。 */
    fun toMinor(amount: BigDecimal, currency: String): Long? {
        val digits = fractionDigits(currency)
        val scaled = runCatching { amount.setScale(digits, RoundingMode.UNNECESSARY) }.getOrNull() ?: return null
        return runCatching { scaled.movePointRight(digits).longValueExact() }.getOrNull()
    }

    fun fromMinor(minor: Long, currency: String): BigDecimal =
        BigDecimal.valueOf(minor).movePointLeft(fractionDigits(currency))

    /** 显示用：1234.5 DKK → "1,234.50"，不带币种。 */
    fun format(minor: Long, currency: String): String {
        val digits = fractionDigits(currency)
        val value = fromMinor(minor, currency).setScale(digits)
        return String.format(java.util.Locale.ROOT, "%,.${digits}f", value)
    }
}
