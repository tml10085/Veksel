package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MerchantMemoryKeyTest {
    @Test fun walletAndRevolutNamesForTheSameShopMatch() {
        // samples/notifications/googlewallet 和 samples/notifications/revolut 里的真实商户名
        assertEquals(MerchantMemoryKey.normalize("Netto"), MerchantMemoryKey.normalize("NETTO 7103 CORT"))
        assertEquals("netto", MerchantMemoryKey.normalize("NETTO 7103 CORT"))
    }

    @Test fun storeNumberAndShortSuffixAreRemoved() {
        assertEquals("7-eleven", MerchantMemoryKey.normalize("7-Eleven 1234"))
        assertEquals("føtex", MerchantMemoryKey.normalize("Føtex 042 KBH K"))
        assertEquals("全家便利店", MerchantMemoryKey.normalize("全家便利店 1234"))
    }

    @Test fun digitsInsideTheNameAreKept() {
        assertEquals("rema1000", MerchantMemoryKey.normalize("REMA1000"))
        assertEquals("7-eleven østerbro", MerchantMemoryKey.normalize("7-Eleven Østerbro"))
        // 只有一位数字不当门店编号
        assertEquals("bus 5", MerchantMemoryKey.normalize("Bus 5"))
    }

    @Test fun nameMadeOfOnlyDigitsIsKept() {
        assertEquals("1234 5678", MerchantMemoryKey.normalize("1234 5678"))
    }
}
