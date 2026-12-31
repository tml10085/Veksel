package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 兜底提取。文字是**人为构造的**，只测「币种 + 金额」的找法，不代表任何 app 的真实通知格式；
 * 真实格式一律写规则 + 样本。
 */
class FallbackExtractorTest {
    private fun extract(title: String?, text: String?) =
        FallbackExtractor.extract(NotificationText("pkg", title, text), "src", 1)

    @Test fun codeBeforeAmount() {
        val tx = extract("NETTO 7103 CORT", "Revolut Mastercard ••1234 有一笔 DKK12.25的支出")!!
        assertEquals(1225L, tx.amountMinor)
        assertEquals("DKK", tx.currency)
        assertEquals(FallbackExtractor.PATTERN_ID, tx.patternId)
        assertEquals(Direction.EXPENSE, tx.direction)
        assertNull(tx.merchant)
        assertNull(tx.card)
    }

    @Test fun symbolsAndDanishFormat() {
        assertEquals(2900L to "DKK", extract("MobilePay", "Du har betalt 29,00 kr. til Netto")!!.let { it.amountMinor to it.currency })
        assertEquals(123456L to "DKK", extract("Bank", "Køb kr. 1.234,56 hos Føtex")!!.let { it.amountMinor to it.currency })
        assertEquals(5850L to "CNY", extract("支付宝", "付款成功 ¥58.50")!!.let { it.amountMinor to it.currency })
        assertEquals(1200L to "CNY", extract("账单", "消费 12元")!!.let { it.amountMinor to it.currency })
        assertEquals(2900L to "DKK", extract("Bank", "Paid 29,00 DKK")!!.let { it.amountMinor to it.currency })
    }

    @Test fun sameAmountTwiceIsStillOneCandidate() {
        assertEquals(2900L, extract("DKK 29,00", "Betaling DKK 29,00")!!.amountMinor)
    }

    @Test fun severalDifferentAmountsMeansNoGuess() {
        // 还带着余额：不知道哪个是这笔交易
        assertNull(extract("Netto", "You spent DKK29\nDKK balance: DKK1,234.10"))
        assertNull(extract("账单", "本月账单 12元，最低还款 1元"))
    }

    @Test fun amountAndCurrencyOnDifferentLinesDoNotPair() {
        assertNull(extract("Order 50", "EUR rates updated"))
    }

    @Test fun numbersWithoutCurrencyAreIgnored() {
        assertNull(extract("验证码", "你的验证码是 482913，5 分钟内有效"))
        assertNull(extract("Card", "Kort ••1234 er spærret"))
        // 三个大写字母但不是币种代码
        assertNull(extract("PIN", "PIN 1234"))
    }

    @Test fun incomeWordsFlipDirection() {
        assertEquals(Direction.INCOME, extract("微信支付", "收款到账¥5.00")!!.direction)
        assertEquals(Direction.INCOME, extract("Revolut", "Refund EUR 3.50")!!.direction)
        assertEquals(Direction.INCOME, extract("You've got money", "Z sent you 931\u00A0kr.")!!.direction)
    }
}
