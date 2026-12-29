package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class AmountExprTest {
    @Test fun singleNumberDelegatesToAmountParser() {
        assertFalse(AmountExpr.hasOperator("125.50"))
        assertFalse(AmountExpr.hasOperator("-12.5"))
        assertEquals(BigDecimal("125.50"), AmountExpr.evaluate("125.50"))
        assertEquals(BigDecimal("1234.56"), AmountExpr.evaluate("1.234,56"))
    }

    @Test fun evaluatesAdditionAndSubtraction() {
        assertTrue(AmountExpr.hasOperator("50-5"))
        assertEquals(BigDecimal("45"), AmountExpr.evaluate("50-5"))
        assertEquals(BigDecimal("145.00"), AmountExpr.evaluate("128.50 + 20 - 3.50"))
        assertEquals(BigDecimal("90.25"), AmountExpr.evaluate("100,50 − 10,25"))
        assertEquals(BigDecimal("-10"), AmountExpr.evaluate("50 - 60"))
    }

    @Test fun rejectsIncompleteOrMalformedExpressions() {
        assertNull(AmountExpr.evaluate(""))
        assertNull(AmountExpr.evaluate("50+"))
        assertNull(AmountExpr.evaluate("50-"))
        assertNull(AmountExpr.evaluate("50++5"))
        assertNull(AmountExpr.evaluate("50+-5"))
        assertNull(AmountExpr.evaluate("50 + abc"))
    }

    @Test fun keypadSequenceHandlesDecimalsOperatorsAndBackspace() {
        var s = ""
        for (k in listOf("0", "0", "5", "0", ".", "2", "5", "9", "-", "+", ".", "5", "BACKSPACE", "7", "5")) {
            s = AmountExpr.appendKey(s, k, maxFractionDigits = 2)
        }
        assertEquals("50.25+0.75", s)
        assertEquals(BigDecimal("51.00"), AmountExpr.evaluate(s))
        assertEquals("", AmountExpr.appendKey(s, "CLEAR"))
    }

    @Test fun zeroFractionCurrencyIgnoresDot() {
        var s = ""
        for (k in listOf("1", "0", "0", ".", "5")) {
            s = AmountExpr.appendKey(s, k, maxFractionDigits = 0)
        }
        assertEquals("1005", s)
    }

    @Test fun merchantKeyNormalization() {
        assertEquals("netto", MerchantMemoryKey.normalize("  Netto "))
        assertEquals("7-eleven østerbro", MerchantMemoryKey.normalize("7-Eleven   Østerbro"))
        assertEquals("瑞幸咖啡", MerchantMemoryKey.normalize(" 瑞幸咖啡 "))
        assertNull(MerchantMemoryKey.normalize("   "))
        assertNull(MerchantMemoryKey.normalize(null))
    }
}
