package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SampleMaskerTest {
    private fun masker(seed: Int = 1) = SampleMasker(Random(seed))

    /** 把数字都换成 # 以后的样子：用来比较格式有没有变 */
    private fun shape(s: String) = s.replace(Regex("[0-9]"), "#")

    @Test fun digitsChangeButFormatStays() {
        val src = "Revolut Mastercard ••1234 有一笔 DKK12.25的支出，余额 1,234.50 DKK"
        val out = masker().mask(src)!!
        assertEquals(shape(src), shape(out))
        assertNotEquals(src, out)
        assertTrue(out.startsWith("Revolut Mastercard ••"))
        assertTrue(out.contains("有一笔 DKK"))
    }

    @Test fun timesAndDatesAreKept() {
        val src = "12月29日 18:51 付款 ¥39.00，2026-12-29 08:22:05，29.12.2026"
        val out = masker().mask(src)!!
        assertTrue(out.startsWith("12月29日 18:51 付款 ¥"))
        assertTrue(out.contains("，2026-12-29 08:22:05，29.12.2026"))
        assertFalse(out.contains("¥39.00"))
        assertEquals(shape(src), shape(out))
    }

    @Test fun amountWithColonLikeDecimalIsNotMistakenForTime() {
        // 「12.25」不是时间，要换
        val out = masker().mask("DKK12.25")!!
        assertNotEquals("DKK12.25", out)
    }

    @Test fun sameNumberMapsToSameReplacementAcrossFields() {
        val m = masker()
        val title = m.mask("¥39.00")!!
        val text = m.mask("你已支付 ¥39.00")!!
        assertEquals("你已支付 $title", text)
    }

    @Test fun leadingZeroKeptAndOtherRunsDoNotGainOne() {
        repeat(50) { seed ->
            val out = masker(seed).mask("0.50 和 905")!!
            assertTrue(out, out.startsWith("0."))
            assertFalse(out, out.substring(7).startsWith("0"))
        }
    }

    @Test fun nullStaysNull() {
        assertNull(masker().mask(null))
    }

    @Test fun transferHints() {
        assertTrue(SampleMasker.looksLikeTransfer(null, "张三向你转账 ¥10.00"))
        assertTrue(SampleMasker.looksLikeTransfer("Anna har sendt dig 50,00 kr."))
        assertTrue(SampleMasker.looksLikeTransfer("收到红包"))
        assertFalse(SampleMasker.looksLikeTransfer("微信支付", "你已支付 ¥39.00"))
    }
}
