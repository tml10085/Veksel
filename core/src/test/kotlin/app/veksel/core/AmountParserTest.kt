package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class AmountParserTest {
    private fun auto(s: String) = AmountParser.parse(s)

    @Test fun plainNumbers() {
        assertEquals(BigDecimal("12"), auto("12"))
        assertEquals(BigDecimal("12.50"), auto("12.50"))
        assertEquals(BigDecimal("12.50"), auto("12,50"))
    }

    @Test fun groupingAndDecimal() {
        assertEquals(BigDecimal("1234.56"), auto("1.234,56"))
        assertEquals(BigDecimal("1234.56"), auto("1,234.56"))
        assertEquals(BigDecimal("1234.56"), auto("1 234,56"))
        assertEquals(BigDecimal("1234.56"), auto("1\u00A0234,56"))
        assertEquals(BigDecimal("1234567.8"), auto("1.234.567,8"))
    }

    @Test fun singleSeparatorWithThreeDigitsIsGrouping() {
        assertEquals(BigDecimal("1234"), auto("1.234"))
        assertEquals(BigDecimal("1234"), auto("1,234"))
        assertEquals(BigDecimal("1234567"), auto("1.234.567"))
    }

    @Test fun explicitSeparatorWins() {
        assertEquals(BigDecimal("1.234"), AmountParser.parse("1.234", DecimalSeparator.DOT))
        assertEquals(BigDecimal("1234.5"), AmountParser.parse("1.234,5", DecimalSeparator.COMMA))
        assertNull(AmountParser.parse("1.2.3", DecimalSeparator.DOT))
    }

    @Test fun signs() {
        assertEquals(BigDecimal("-5.00"), auto("-5.00"))
        assertEquals(BigDecimal("-5.00"), auto("−5,00"))
        assertEquals(BigDecimal("5.00"), auto("+5.00"))
    }

    @Test fun rejectsJunk() {
        assertNull(auto(""))
        assertNull(auto("abc"))
        assertNull(auto("12.50 kr"))
        assertNull(auto("1,"))
        assertNull(auto(".5"))
    }
}
