package app.veksel.core

/**
 * 可能重复的判断：同一金额、同一币种、时间相差 [windowMillis] 以内。
 * 用于 Google Wallet 和 Revolut 对同一笔消费各推一条通知的情况。
 * 只负责找出来，是否丢弃由用户决定。
 */
object Duplicates {
    const val DEFAULT_WINDOW_MILLIS = 5 * 60 * 1000L

    data class Candidate(val id: Long, val amountMinor: Long, val currency: String, val timeMillis: Long)

    fun findPossible(
        amountMinor: Long,
        currency: String,
        timeMillis: Long,
        existing: List<Candidate>,
        windowMillis: Long = DEFAULT_WINDOW_MILLIS,
    ): Candidate? = existing
        .filter { it.amountMinor == amountMinor && it.currency.equals(currency, ignoreCase = true) }
        .filter { kotlin.math.abs(it.timeMillis - timeMillis) <= windowMillis }
        .minByOrNull { kotlin.math.abs(it.timeMillis - timeMillis) }
}
