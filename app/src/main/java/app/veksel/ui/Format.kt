package app.veksel.ui

import app.veksel.core.Money
import app.veksel.data.TxKind
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Fmt {
    private val day = SimpleDateFormat("M月d日 EEE", Locale.CHINA)
    private val dayYear = SimpleDateFormat("yyyy年M月d日 EEE", Locale.CHINA)
    private val time = SimpleDateFormat("HH:mm", Locale.CHINA)
    private val full = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)

    fun day(ms: Long): String {
        val now = Calendar.getInstance()
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        return if (c.get(Calendar.YEAR) == now.get(Calendar.YEAR)) day.format(Date(ms)) else dayYear.format(Date(ms))
    }

    fun time(ms: Long): String = time.format(Date(ms))
    fun full(ms: Long): String = full.format(Date(ms))

    fun dayKey(ms: Long): Int {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
    }

    /** "-125.00 DKK" / "+3,000.00 CNY" */
    fun signed(kind: TxKind, minor: Long, currency: String): String =
        (if (kind == TxKind.EXPENSE) "-" else "+") + Money.format(minor, currency) + " " + currency

    fun amount(minor: Long, currency: String): String = Money.format(minor, currency) + " " + currency

    /** 编辑框里显示的金额："1234.5"（不带千位分隔，方便改） */
    fun editable(minor: Long, currency: String): String =
        Money.fromMinor(minor, currency).toPlainString()
}
