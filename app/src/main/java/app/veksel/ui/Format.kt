package app.veksel.ui

import app.veksel.Lang
import app.veksel.core.Money
import app.veksel.data.TxKind
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Fmt {
    private val day = SimpleDateFormat("M月d日 EEE", Locale.CHINA)
    private val dayYear = SimpleDateFormat("yyyy年M月d日 EEE", Locale.CHINA)
    private val dayEn = SimpleDateFormat("EEE, MMM d", Locale.ENGLISH)
    private val dayYearEn = SimpleDateFormat("EEE, MMM d, yyyy", Locale.ENGLISH)
    private val monthsEn = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** 英文月份缩写（1..12） */
    fun monthName(month: Int): String = monthsEn[(month - 1).coerceIn(0, 11)]

    /** 「2026年12月」/「Dec 2026」 */
    fun yearMonth(year: Int, month: Int): String = if (Lang.english) "${monthName(month)} $year" else "${year}年${month}月"

    /** 「12月29日」/「Dec 29」 */
    fun monthDay(month: Int, day: Int): String = if (Lang.english) "${monthName(month)} $day" else "${month}月${day}日"
    private val time = SimpleDateFormat("HH:mm", Locale.CHINA)
    private val full = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)

    fun day(ms: Long): String {
        val now = Calendar.getInstance()
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        val sameYear = c.get(Calendar.YEAR) == now.get(Calendar.YEAR)
        return if (Lang.english) (if (sameYear) dayEn else dayYearEn).format(Date(ms))
        else (if (sameYear) day else dayYear).format(Date(ms))
    }

    /** 总是带年份的日期（速记面板的时间行） */
    fun dayWithYear(ms: Long): String = (if (Lang.english) dayYearEn else dayYear).format(Date(ms))

    fun time(ms: Long): String = time.format(Date(ms))
    fun full(ms: Long): String = full.format(Date(ms))

    fun dayKey(ms: Long): Int {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
    }

    /** "-125.00 DKK" / "+3,000.00 CNY" / "500.00 CNY"（转账不带正负号） */
    fun signed(kind: TxKind, minor: Long, currency: String): String {
        val prefix = when (kind) {
            TxKind.EXPENSE -> "-"
            TxKind.INCOME -> "+"
            TxKind.TRANSFER -> ""
            TxKind.ADJUST -> if (minor < 0) "-" else "+"
        }
        return prefix + Money.format(kotlin.math.abs(minor), currency) + " " + currency
    }

    fun transferAmount(
        fromMinor: Long,
        fromCurrency: String,
        toMinor: Long?,
        toCurrency: String?,
    ): String {
        val left = amount(fromMinor, fromCurrency)
        if (toCurrency == null || toCurrency.equals(fromCurrency, ignoreCase = true) || toMinor == null) {
            return left
        }
        return "$left → ${amount(toMinor, toCurrency)}"
    }

    fun amount(minor: Long, currency: String): String = Money.format(minor, currency) + " " + currency

    /** 编辑框里显示的金额："1234.5"（不带千位分隔，方便改） */
    fun editable(minor: Long, currency: String): String =
        Money.fromMinor(minor, currency).toPlainString()
}

/** 输入商户名时，停下这么久才去查商户记忆（防抖） */
internal const val MERCHANT_LOOKUP_DEBOUNCE_MILLIS = 300L
