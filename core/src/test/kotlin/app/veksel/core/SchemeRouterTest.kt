package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class SchemeRouterTest {
    @Test fun emptyDialogOpensQuickPanel() {
        val req = SchemeRouter.parse("veksel", "dialog", null, emptyMap())
        assertNotNull(req)
        assertEquals(SchemeMode.DIALOG, req!!.mode)
        assertEquals(SchemeKind.EXPENSE, req.kind)
        assertNull(req.amount)
        assertNull(req.currency)
    }

    @Test fun prefilledDialogSupportsExpressions() {
        val req = SchemeRouter.parse(
            scheme = "veksel",
            host = "dialog",
            path = null,
            params = mapOf(
                "kind" to "支出",
                "amount" to "35.5-5",
                "currency" to "cny",
                "merchant" to "全家便利店",
                "account" to "支付宝",
                "category" to "超市",
                "note" to "扫码早餐",
                "source" to "alipay",
            ),
        )!!
        assertEquals(SchemeMode.DIALOG, req.mode)
        assertEquals(SchemeKind.EXPENSE, req.kind)
        assertEquals(BigDecimal("30.5"), req.amount)
        assertEquals("CNY", req.currency)
        assertEquals("全家便利店", req.merchant)
        assertEquals("支付宝", req.accountName)
        assertEquals("超市", req.categoryName)
        assertEquals("扫码早餐", req.note)
        assertEquals("alipay", req.sourceId)
    }

    @Test fun createTransfer() {
        val req = SchemeRouter.parse(
            scheme = "veksel",
            host = "create",
            path = null,
            params = mapOf(
                "kind" to "transfer",
                "amount" to "1000",
                "currency" to "DKK",
                "account" to "Revolut",
                "toAccount" to "支付宝",
                "toAmount" to "1050",
            ),
        )!!
        assertEquals(SchemeMode.CREATE, req.mode)
        assertEquals(SchemeKind.TRANSFER, req.kind)
        assertEquals(BigDecimal("1000"), req.amount)
        assertEquals("Revolut", req.accountName)
        assertEquals("支付宝", req.toAccountName)
        assertEquals(BigDecimal("1050"), req.toAmount)
    }

    @Test fun rejectsInvalidRequests() {
        // create 必须带正数金额
        assertNull(SchemeRouter.parse("veksel", "create", null, emptyMap()))
        assertNull(SchemeRouter.parse("veksel", "create", null, mapOf("amount" to "0")))
        assertNull(SchemeRouter.parse("veksel", "dialog", null, mapOf("amount" to "10-20")))
        // 未知币种、未知类型、未知动作
        assertNull(SchemeRouter.parse("veksel", "dialog", null, mapOf("currency" to "ZZZ")))
        assertNull(SchemeRouter.parse("veksel", "dialog", null, mapOf("kind" to "2")))
        assertNull(SchemeRouter.parse("veksel", "unknown", null, emptyMap()))
        // 只认 veksel://，不再兼容 xxjz://
        assertNull(SchemeRouter.parse("http", "dialog", null, emptyMap()))
        assertNull(SchemeRouter.parse("xxjz", "api", "/dialog", emptyMap()))
    }
}
