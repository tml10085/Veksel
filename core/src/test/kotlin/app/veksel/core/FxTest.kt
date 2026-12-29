package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class FxTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun eur(date: String, quote: String, rate: String) = FxRate(d(date), "EUR", quote, BigDecimal(rate), manual = false)

    private val book = RateBook(listOf(
        eur("2026-12-23", "DKK", "7.4600"), eur("2026-12-23", "CNY", "7.8000"),
        eur("2026-12-24", "DKK", "7.4610"), eur("2026-12-24", "CNY", "7.7000"),
    ))

    @Test fun sameCurrencyIsOne() {
        assertEquals(BigDecimal.ONE, book.rate("dkk", "DKK", d("2000-01-01")))
    }

    @Test fun crossRateViaEuro() {
        // 1 CNY = 7.46 / 7.8 DKK
        val r = book.rate("CNY", "DKK", d("2026-12-23"))!!
        assertEquals("0.9564102564", Fx.rateString(r))
        assertEquals("7.46", Fx.rateString(book.rate("EUR", "DKK", d("2026-12-23"))!!))
    }

    @Test fun weekendUsesLastBusinessDay() {
        // 12-26 / 12-27 没有数据，用 12-24 的
        assertEquals(book.rate("CNY", "DKK", d("2026-12-24")), book.rate("CNY", "DKK", d("2026-12-27")))
    }

    @Test fun tooFarFromAnyRateIsMissing() {
        assertNull(book.rate("CNY", "DKK", d("2027-02-01")))
        assertNull(book.rate("CNY", "DKK", d("2026-10-01")))
        assertNull(book.rate("TWD", "DKK", d("2026-12-23")))
    }

    @Test fun dayBeforeFirstRateLooksForward() {
        assertEquals("7.46", Fx.rateString(book.rate("EUR", "DKK", d("2026-12-20"))!!))
    }

    @Test fun manualRateBothDirectionsAndLatestBefore() {
        val m = RateBook(listOf(
            FxRate(d("2026-01-01"), "TWD", "DKK", BigDecimal("0.20"), manual = true),
            FxRate(d("2026-06-01"), "DKK", "TWD", BigDecimal("4"), manual = true),
        ))
        assertEquals(BigDecimal("0.20"), m.rate("TWD", "DKK", d("2026-03-01")))
        assertEquals("0.25", Fx.rateString(m.rate("TWD", "DKK", d("2026-07-01"))!!))
        // 比所有手动汇率都早：用最早那条
        assertEquals(BigDecimal("0.20"), m.rate("TWD", "DKK", d("2025-01-01")))
        assertEquals("5", Fx.rateString(m.rate("DKK", "TWD", d("2026-03-01"))!!))
    }

    @Test fun fetchedRateWinsOverManual() {
        val m = RateBook(listOf(
            eur("2026-12-23", "DKK", "7.46"),
            FxRate(d("2026-01-01"), "EUR", "DKK", BigDecimal("7"), manual = true),
        ))
        assertEquals("7.46", Fx.rateString(m.rate("EUR", "DKK", d("2026-12-23"))!!))
        // 联网汇率太远了，退回手动
        assertEquals(BigDecimal("7"), m.rate("EUR", "DKK", d("2026-06-01")))
    }

    @Test fun convertRoundsToBaseMinorUnits() {
        val r = book.rate("CNY", "DKK", d("2026-12-23"))!!
        // 100.00 CNY ≈ 95.64 DKK
        assertEquals(9564L, Fx.convertMinor(10000, "CNY", r, "DKK"))
        // 1000 JPY × 0.0425 = 42.50 DKK
        assertEquals(4250L, Fx.convertMinor(1000, "JPY", BigDecimal("0.0425"), "DKK"))
        // 12.34 DKK → JPY（0 位小数）
        assertEquals(290L, Fx.convertMinor(1234, "DKK", BigDecimal("23.5"), "JPY"))
    }

    @Test fun toBaseNeedsMatchingLockedBase() {
        assertEquals(500L, Fx.toBase(500, "DKK", null, null, "DKK"))
        assertEquals(9564L, Fx.toBase(10000, "CNY", "0.9564102564", "DKK", "DKK"))
        assertNull(Fx.toBase(10000, "CNY", "0.9564102564", "DKK", "EUR"))
        assertNull(Fx.toBase(10000, "CNY", null, null, "DKK"))
    }

    @Test fun rateStringIsCompact() {
        assertEquals("7.46", Fx.rateString(BigDecimal("7.460000")))
        assertEquals("100", Fx.rateString(BigDecimal("1E+2")))
        assertNull(Fx.parseRate("0"))
        assertNull(Fx.parseRate("abc"))
        assertEquals(BigDecimal("0.95"), Fx.parseRate(" 0.95 "))
    }

    @Test fun parsesSingleDayAndSeries() {
        val one = Fx.parseFrankfurter("""{"amount":1.0,"base":"EUR","date":"2026-12-24","rates":{"DKK":7.461,"CNY":7.7}}""")
        assertEquals(2, one.size)
        assertEquals(FxRate(d("2026-12-24"), "EUR", "DKK", BigDecimal("7.461"), false), one.first { it.quote == "DKK" })

        val series = Fx.parseFrankfurter(
            """{"amount":1.0,"base":"EUR","start_date":"2026-12-23","end_date":"2026-12-24",
               "rates":{"2026-12-23":{"DKK":7.46},"2026-12-24":{"DKK":7.461}}}"""
        )
        assertEquals(listOf(d("2026-12-23"), d("2026-12-24")), series.map { it.date }.sortedBy { it.toEpochDay() })
    }

    /**
     * 验收：一个月里 DKK、CNY、EUR 混着花，外加一笔还花呗（转账，不算支出）。
     * 折算成 DKK 的月支出和手算一致。
     */
    @Test fun acceptanceMixedMonth() {
        data class Tx(val kind: String, val minor: Long, val cur: String, val day: String)
        val txs = listOf(
            Tx("EXPENSE", 12500, "DKK", "2026-12-23"),   // 125.00 DKK
            Tx("EXPENSE", 10000, "CNY", "2026-12-23"),   // 100 CNY × 7.46/7.8 = 95.64 DKK
            Tx("EXPENSE", 2000, "EUR", "2026-12-24"),    // 20 EUR × 7.461 = 149.22 DKK
            Tx("EXPENSE", 7700, "CNY", "2026-12-26"),    // 周六，用 12-24：77 × 7.461/7.7 = 74.61 DKK
            Tx("TRANSFER", 50000, "CNY", "2026-12-24"),  // 还花呗：不算
        )
        val total = txs.filter { it.kind == "EXPENSE" }.sumOf { t ->
            val rate = book.rate(t.cur, "DKK", d(t.day))!!
            Fx.toBase(t.minor, t.cur, Fx.rateString(rate), "DKK", "DKK")!!
        }
        assertEquals(12500L + 9564L + 14922L + 7461L, total)
    }
}
