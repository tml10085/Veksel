package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class MoneyTest {
    @Test fun minorUnits() {
        assertEquals(123456L, Money.toMinor(BigDecimal("1234.56"), "DKK"))
        assertEquals(1200L, Money.toMinor(BigDecimal("12"), "CNY"))
        assertEquals(500L, Money.toMinor(BigDecimal("500"), "JPY"))
        assertNull(Money.toMinor(BigDecimal("1.005"), "DKK"))
        assertNull(Money.toMinor(BigDecimal("1.5"), "JPY"))
    }

    @Test fun formatting() {
        assertEquals("1,234.56", Money.format(123456, "DKK"))
        assertEquals("0.05", Money.format(5, "CNY"))
        assertEquals("-12.00", Money.format(-1200, "EUR"))
        assertEquals("500", Money.format(500, "JPY"))
    }
}
