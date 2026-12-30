package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class FxCostTest {
    /** 1000 DKK 换人民币，中间价 1 DKK = 1.05 CNY，到账 1039.50 CNY：差 10.50 CNY = 10 DKK，1% */
    @Test fun transferCost() {
        val r = FxCost.compute(FxLeg(100000, "DKK", 103950, "CNY"), BigDecimal("1.05"))!!
        assertEquals(1000L, r.costMinor)
        assertEquals("1.00%", FxCost.percent(r.ratio))
        assertEquals("1.0395", FxCost.rateText(r.effectiveRate))
    }

    /** 外币刷卡：账户扣 76.00 DKK，商户收 10.00 EUR，中间价 1 DKK = 0.134 EUR → 10 EUR 值 74.63 DKK，成本 1.37 DKK */
    @Test fun cardSpendCost() {
        val r = FxCost.compute(FxLeg(7600, "DKK", 1000, "EUR"), BigDecimal("0.134"))!!
        assertEquals(137L, r.costMinor)
        assertEquals("1.81%", FxCost.percent(r.ratio))
    }

    /** 比中间价还划算（周末锁价、时间差）：成本是负的 */
    @Test fun betterThanMidIsNegative() {
        val r = FxCost.compute(FxLeg(10000, "EUR", 74650, "DKK"), BigDecimal("7.46"))!!
        assertEquals(-7L, r.costMinor)
        assertEquals("-0.07%", FxCost.percent(r.ratio))
    }

    /** 付出币种没有小数（JPY）：成本按整数日元取整 */
    @Test fun zeroDecimalCurrency() {
        val r = FxCost.compute(FxLeg(10000, "JPY", 6100, "USD"), BigDecimal("0.0062"))!!
        assertEquals(161L, r.costMinor) // 61 USD ÷ 0.0062 = 9838.71 JPY
    }

    @Test fun nothingToCompute() {
        assertNull(FxCost.compute(FxLeg(100, "DKK", 100, "DKK"), BigDecimal.ONE))
        assertNull(FxCost.compute(FxLeg(100, "DKK", 105, "CNY"), null))
        assertNull(FxCost.compute(FxLeg(0, "DKK", 105, "CNY"), BigDecimal("1.05")))
    }

    @Test fun rateText() {
        assertEquals("7.46", FxCost.rateText(BigDecimal("7.4600000")))
        assertEquals("1.05813", FxCost.rateText(BigDecimal("1.058126")))
        assertEquals("1000", FxCost.rateText(BigDecimal("1000.0001")))
    }
}
