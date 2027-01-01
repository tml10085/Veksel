package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 通用截图解析。这里的版面是照着常见的付款页、账单页自己摆的（不是真实截图）：
 * 等有了 samples/screenshots/ 的真实样本，再补按样本的测试。
 */
class ScreenshotParserTest {
    private val today = LocalDate.of(2026, 12, 30)
    private val w = 1080
    private val h = 2400

    /** 一行字：x、y 是左上角，size 是字高 */
    private fun line(text: String, x: Int, y: Int, size: Int = 40, width: Int = text.length * size) =
        OcrLine(text, x, y, x + width, y + size)

    private fun page(vararg lines: OcrLine) = OcrPage(w, h, lines.toList())

    @Test fun paymentSuccessPage() {
        val p = page(
            line("14:21", 40, 20, 30), // 状态栏
            line("支付成功", 420, 300, 48),
            line("瑞幸咖啡（深圳湾店）", 300, 420, 40),
            line("-¥ 18.90", 330, 500, 110),
            line("支付方式", 60, 800), line("花呗", 800, 800),
            line("支付时间", 60, 880), line("2026-12-29 09:41:05", 560, 880, 36, 460),
        )
        val tx = ScreenshotParser.parse(p, today).single()
        assertEquals(Direction.EXPENSE, tx.direction)
        assertEquals(BigDecimal("18.90"), tx.amount)
        assertEquals("CNY", tx.currency)
        assertEquals("瑞幸咖啡（深圳湾店）", tx.merchant)
        assertEquals(LocalDateTime.of(2026, 12, 29, 9, 41, 5), tx.occurredAt)
        assertEquals("alipay", tx.sourceId)
    }

    @Test fun labeledMerchantWinsOverNearbyText() {
        val p = page(
            line("账单详情", 420, 200, 48),
            line("当前状态", 60, 300), line("交易成功", 800, 300),
            line("-25.00", 380, 420, 100),
            line("商户名称", 60, 700), line("Lawson罗森", 600, 700),
            line("创建时间", 60, 780), line("2026年12月28日 18:02", 560, 780, 36, 460),
            line("微信支付", 60, 900),
        )
        val tx = ScreenshotParser.parse(p, today).single()
        assertEquals("Lawson罗森", tx.merchant)
        assertEquals(BigDecimal("25.00"), tx.amount)
        assertEquals(LocalDateTime.of(2026, 12, 28, 18, 2), tx.occurredAt)
        assertEquals("wechat", tx.sourceId)
        assertNull(tx.currency) // 没有 ¥ / 元：用账户的币种
    }

    @Test fun incomeByPlusSignOrPageWords() {
        val plus = page(line("+200.00", 380, 500, 100), line("张三", 450, 400))
        assertEquals(Direction.INCOME, ScreenshotParser.parse(plus, today).single().direction)

        val words = page(line("收款成功", 420, 300, 48), line("¥200.00", 380, 500, 100))
        assertEquals(Direction.INCOME, ScreenshotParser.parse(words, today).single().direction)
    }

    @Test fun danishAmountsAndKroner() {
        val p = page(line("Netto", 450, 400), line("45,50 kr.", 380, 500, 100))
        val tx = ScreenshotParser.parse(p, today).single()
        assertEquals(BigDecimal("45.50"), tx.amount)
        assertEquals("DKK", tx.currency)
        assertEquals("Netto", tx.merchant)
    }

    @Test fun billListIsSplitIntoRows() {
        val p = page(
            line("账单", 480, 150, 48),
            line("12月", 40, 260),
            line("美团外卖", 160, 340), line("-36.50", 860, 340, 40, 180),
            line("今天 12:31", 160, 395, 30),
            line("滴滴出行", 160, 480), line("-22.00", 860, 480, 40, 180),
            line("12-29 08:15", 160, 535, 30),
            line("退款-美团外卖", 160, 620), line("+8.00", 880, 620, 40, 160),
            line("12-28 19:40", 160, 675, 30),
            line("余额宝", 160, 900, 30),
        )
        val txs = ScreenshotParser.parse(p, today)
        assertEquals(3, txs.size)
        assertEquals(listOf("美团外卖", "滴滴出行", "退款-美团外卖"), txs.map { it.merchant })
        assertEquals(listOf(Direction.EXPENSE, Direction.EXPENSE, Direction.INCOME), txs.map { it.direction })
        assertEquals(LocalDateTime.of(2026, 12, 30, 12, 31), txs[0].occurredAt)
        assertEquals(LocalDateTime.of(2026, 12, 29, 8, 15), txs[1].occurredAt)
        assertEquals("alipay", txs[0].sourceId)
    }

    @Test fun ignoresYearsOrderNumbersAndStatusBar() {
        val p = page(
            line("12:30", 40, 20, 60), // 状态栏里的大字
            line("订单号", 60, 600), line("4200001234567890", 500, 600),
            line("2026", 500, 700),
        )
        assertTrue(ScreenshotParser.parse(p, today).isEmpty())
    }

    @Test fun shortDatesInTheFutureMeanLastYear() {
        assertEquals(LocalDateTime.of(2025, 12, 31, 23, 50), ScreenshotParser.parseShortTime("12-31 23:50", LocalDate.of(2026, 1, 2)))
        assertEquals(LocalDateTime.of(2026, 1, 1, 10, 0), ScreenshotParser.parseShortTime("昨天 10:00", LocalDate.of(2026, 1, 2)))
        assertNull(ScreenshotParser.parseShortTime("2026-12-31 23:50", today)) // 完整日期交给 parseFullTime
    }

    @Test fun fullWidthCharactersAreNormalized() {
        val p = page(line("－１８．９０", 380, 500, 100), line("便利店", 450, 400))
        assertEquals(BigDecimal("18.90"), ScreenshotParser.parse(p, today).single().amount)
    }

    /** 微信「发出群红包」账单详情：大号负号被中文 OCR 认成「一」 */
    @Test fun wechatRedPacketMinusReadAsChineseOne() {
        val p = page(
            line("00:10", 80, 50, 40),
            line("微信红包-发出群红包", 370, 530, 44),
            line("一200.00", 445, 660, 70, 310),
            line("当前状态", 90, 970), line("支付成功", 340, 970),
            line("红包详情", 90, 1050), line("查看", 340, 1050),
            line("支付时间", 90, 1130), line("2027年1月1日 00:02:02", 340, 1130, 40, 420),
            line("支付方式", 90, 1210), line("中国银行储蓄卡(1234)", 340, 1210, 40, 410),
        )
        val tx = ScreenshotParser.parse(p, today).single()
        assertEquals(Direction.EXPENSE, tx.direction)
        assertEquals(BigDecimal("200.00"), tx.amount)
        assertEquals("微信红包-发出群红包", tx.merchant)
        assertEquals(LocalDateTime.of(2027, 1, 1, 0, 2, 2), tx.occurredAt)
        assertEquals("wechat", tx.sourceId)
    }

    /** 大号金额被拆成「-200」「.00」两段 */
    @Test fun amountSplitIntoTwoPieces() {
        val p = page(
            line("微信红包-发出群红包", 370, 530, 44),
            line("-200", 445, 660, 70, 200),
            line(".00", 650, 660, 70, 100),
            line("支付时间", 90, 1130), line("2027年1月1日 00:02:02", 340, 1130, 40, 420),
        )
        val tx = ScreenshotParser.parse(p, today).single()
        assertEquals(BigDecimal("200.00"), tx.amount)
        assertEquals(Direction.EXPENSE, tx.direction)
    }

    /** 小数点没认出来，只剩带负号的整数：取全页最大的字 */
    @Test fun signedIntegerWhenNothingElse() {
        val p = page(
            line("微信红包-发出群红包", 370, 530, 44),
            line("-20000", 445, 660, 70, 300),
            line("支付时间", 90, 1130), line("2027年1月1日 00:02:02", 340, 1130, 40, 420),
        )
        assertEquals(BigDecimal("20000"), ScreenshotParser.parse(p, today).single().amount)
    }

    @Test fun ocrAmountFixes() {
        assertEquals("-200.00", ScreenshotParser.fixOcrAmount("一200.00"))
        assertEquals("-¥18.90", ScreenshotParser.fixOcrAmount("ー¥ 18.90"))
        assertEquals("+88.00", ScreenshotParser.fixOcrAmount("十88.00"))
        assertEquals("-200.00", ScreenshotParser.fixOcrAmount("-2O0.0O"))
        // 普通文字不动
        assertEquals("一点点奶茶", ScreenshotParser.fixOcrAmount("一点点奶茶"))
        assertEquals("Oslo", ScreenshotParser.fixOcrAmount("Oslo"))
    }

    @Test fun sourceFromScreenshotFileName() {
        assertEquals("alipay", ScreenshotParser.sourceFromFileName("Screenshot_2027-01-01-01-10-22-123_com.eg.android.AlipayGphone.jpg"))
        assertEquals("wechat", ScreenshotParser.sourceFromFileName("Screenshot_2027-01-01-00-10-02-456_com.tencent.mm.jpg"))
        assertNull(ScreenshotParser.sourceFromFileName("IMG_20270101_001002.jpg"))
        assertNull(ScreenshotParser.sourceFromFileName(null))
    }

    /** 文件名看出是支付宝：图里有「零钱」也不算微信 */
    @Test fun appHintWinsOverPageWords() {
        val p = OcrPage(w, h, listOf(line("转账到零钱", 300, 420), line("-0.01", 380, 500, 100)), appHint = "alipay")
        assertEquals("alipay", ScreenshotParser.parse(p, today).single().sourceId)
    }
}
