package app.veksel.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate

/**
 * 一条汇率：1 [base] = [rate] [quote]，当天 [date] 有效。
 * - 联网取的（欧洲央行参考汇率，经 frankfurter）都是 base = EUR；
 * - 手动填的 [manual] = true，base/quote 是用户选的两种币种。
 */
data class FxRate(
    val date: LocalDate,
    val base: String,
    val quote: String,
    val rate: BigDecimal,
    val manual: Boolean,
)

/**
 * 查某一天两种币种之间的汇率。
 *
 * 1. 同币种：1；
 * 2. 联网汇率：用欧元交叉换算 r(EUR→to) / r(EUR→from)。周末、节假日没有数据，往前找最近一天
 *    （最多 [LOOKBACK_DAYS] 天），前面找不到再往后找同样天数；
 * 3. 手动汇率（联网关着、或者这种币种欧洲央行不报价时）：正反两个方向都能用，取当天或之前最近的一条，
 *    都在之后就取最早的一条。
 */
class RateBook(rates: List<FxRate>) {
    /** 联网汇率：币种 → 按日期排好的 (日期, 1 EUR 折合多少该币种) */
    private val eur: Map<String, List<Pair<LocalDate, BigDecimal>>> = rates
        .filter { !it.manual && it.base.equals(EUR, true) && it.rate.signum() > 0 }
        .groupBy { it.quote.uppercase() }
        .mapValues { (_, list) -> list.map { it.date to it.rate }.sortedBy { it.first.toEpochDay() } }

    private val manual: List<FxRate> = rates.filter { it.manual && it.rate.signum() > 0 }

    /** 1 [from] 在 [day] 这天折合多少 [to]；查不到返回 null */
    fun rate(from: String, to: String, day: LocalDate): BigDecimal? {
        val f = from.uppercase()
        val t = to.uppercase()
        if (f == t) return BigDecimal.ONE
        val ef = eurRate(f, day)
        val et = eurRate(t, day)
        if (ef != null && et != null) return et.divide(ef, MC)
        return manualRate(f, t, day)
    }

    /** 1 EUR 折合多少 [currency] */
    private fun eurRate(currency: String, day: LocalDate): BigDecimal? {
        if (currency == EUR) return BigDecimal.ONE
        val list = eur[currency] ?: return null
        val before = list.lastOrNull { !it.first.isAfter(day) }
        if (before != null && !before.first.isBefore(day.minusDays(LOOKBACK_DAYS))) return before.second
        val after = list.firstOrNull { it.first.isAfter(day) }
        if (after != null && !after.first.isAfter(day.plusDays(LOOKBACK_DAYS))) return after.second
        return null
    }

    private fun manualRate(from: String, to: String, day: LocalDate): BigDecimal? {
        // 统一成「1 from = ? to」
        val candidates = manual.mapNotNull { r ->
            val b = r.base.uppercase()
            val q = r.quote.uppercase()
            when {
                b == from && q == to -> r.date to r.rate
                b == to && q == from -> r.date to BigDecimal.ONE.divide(r.rate, MC)
                else -> null
            }
        }
        if (candidates.isEmpty()) return null
        val before = candidates.filter { !it.first.isAfter(day) }.maxByOrNull { it.first.toEpochDay() }
        return (before ?: candidates.minBy { it.first.toEpochDay() }).second
    }

    /** 最近一条联网汇率的日期（没有就是 null） */
    fun latestFetchedDate(currency: String): LocalDate? =
        if (currency.equals(EUR, true)) null else eur[currency.uppercase()]?.lastOrNull()?.first

    companion object {
        const val EUR = "EUR"
        const val LOOKBACK_DAYS = 7L
        private val MC = MathContext(16, RoundingMode.HALF_EVEN)
    }
}

object Fx {
    /**
     * 欧洲央行（frankfurter）报价的币种。不在里面的（例如 TWD、AED）只能手动填汇率。
     * 名单会变；请求时只问这些，免得一个不认识的代码让整个请求失败。
     */
    val ECB_CURRENCIES: Set<String> = setOf(
        "AUD", "BGN", "BRL", "CAD", "CHF", "CNY", "CZK", "DKK", "EUR", "GBP", "HKD", "HUF", "IDR", "ILS",
        "INR", "ISK", "JPY", "KRW", "MXN", "MYR", "NOK", "NZD", "PHP", "PLN", "RON", "SEK", "SGD", "THB",
        "TRY", "USD", "ZAR",
    )

    /** 存进数据库的汇率写法：最多 10 位小数，去掉末尾的 0 */
    fun rateString(rate: BigDecimal): String {
        val r = rate.setScale(10, RoundingMode.HALF_EVEN).stripTrailingZeros()
        return if (r.signum() == 0) "0" else r.toPlainString()
    }

    fun parseRate(s: String?): BigDecimal? =
        s?.trim()?.takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }

    /** [amountMinor]（[currency] 的最小单位）乘汇率，换成 [base] 的最小单位，四舍六入五成双 */
    fun convertMinor(amountMinor: Long, currency: String, rate: BigDecimal, base: String): Long =
        Money.fromMinor(amountMinor, currency).multiply(rate)
            .setScale(Money.fractionDigits(base), RoundingMode.HALF_EVEN)
            .movePointRight(Money.fractionDigits(base))
            .longValueExact()

    /**
     * 一笔交易折成主币种 [base] 是多少；没锁汇率（或者锁的是别的主币种）返回 null。
     * 同币种直接返回原金额，不需要汇率。
     */
    fun toBase(amountMinor: Long, currency: String, rateToBase: String?, rateBase: String?, base: String): Long? {
        if (currency.equals(base, true)) return amountMinor
        if (rateBase == null || !rateBase.equals(base, true)) return null
        val r = parseRate(rateToBase) ?: return null
        return convertMinor(amountMinor, currency, r, base)
    }

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 解析 frankfurter 的返回（base 必须是 EUR）：
     * - 单日 `{"base":"EUR","date":"2026-12-28","rates":{"DKK":7.46}}`
     * - 区间 `{"base":"EUR","start_date":…,"rates":{"2026-12-28":{"DKK":7.46},…}}`
     */
    fun parseFrankfurter(body: String): List<FxRate> {
        val root = json.parseToJsonElement(body).jsonObject
        val base = root["base"]?.jsonPrimitive?.contentOrNull?.uppercase()
        require(base == RateBook.EUR) { "汇率接口返回的基准币种不是 EUR：$base" }
        val rates = root["rates"]?.jsonObject ?: return emptyList()
        val single = root["date"]?.jsonPrimitive?.contentOrNull
        return if (single != null) {
            dayRates(LocalDate.parse(single), rates)
        } else {
            rates.flatMap { (d, v) -> dayRates(LocalDate.parse(d), v.jsonObject) }
        }
    }

    private fun dayRates(date: LocalDate, obj: JsonObject): List<FxRate> = obj.mapNotNull { (code, v) ->
        val r = v.jsonPrimitive.contentOrNull?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return@mapNotNull null
        FxRate(date, RateBook.EUR, code.uppercase(), r, manual = false)
    }
}
