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

    @Test fun prefilledDialogSupportsExpressionsAndAliases() {
        val req = SchemeRouter.parse(
            scheme = "veksel",
            host = "api",
            path = "/dialog",
            params = mapOf(
                "type" to "支出",
                "amount" to "35.5-5",
                "currency" to "cny",
                "shopName" to "全家便利店",
                "accountName" to "支付宝",
                "category" to "超市",
                "remark" to "扫码早餐",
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

    @Test fun compatibleWithXxjzCreateAndTransfer() {
        val req = SchemeRouter.parse(
            scheme = "xxjz",
            host = "api",
            path = "/create",
            params = mapOf(
                "type" to "2",
                "money" to "1000",
                "currencyCode" to "DKK",
                "accountName" to "Revolut",
                "account2Name" to "支付宝",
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
        // 未知币种或未知 scheme
        assertNull(SchemeRouter.parse("veksel", "dialog", null, mapOf("currency" to "ZZZ")))
        assertNull(SchemeRouter.parse("http", "dialog", null, emptyMap()))
        assertNull(SchemeRouter.parse("veksel", "unknown", null, emptyMap()))
    }
}
