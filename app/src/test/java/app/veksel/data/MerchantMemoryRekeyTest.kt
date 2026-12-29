package app.veksel.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MerchantMemoryRekeyTest {
    private fun m(id: Long, key: String, src: String = "", cat: Long? = null, acc: Long? = null, hits: Int = 1, at: Long) =
        MerchantMemory(id = id, merchantKey = key, sourceId = src, categoryId = cat, accountId = acc, hitCount = hits, updatedAt = at)

    @Test fun collidingKeysAreMergedIntoTheNewestRow() {
        val plan = MerchantMemoryRekey.plan(
            listOf(
                m(1, "netto", cat = 10, acc = null, hits = 3, at = 100),
                m(2, "netto 7103 cort", cat = null, acc = 7, hits = 2, at = 200),
            )
        )
        assertEquals(listOf(1L), plan.delete)
        val kept = plan.update.single()
        assertEquals(2L, kept.id)
        assertEquals("netto", kept.merchantKey)
        assertEquals(10L, kept.categoryId) // 最新那条没有分类，从旧的补
        assertEquals(7L, kept.accountId)
        assertEquals(5, kept.hitCount)
    }

    @Test fun differentSourcesStaySeparate() {
        val plan = MerchantMemoryRekey.plan(
            listOf(
                m(1, "netto", src = "revolut", at = 100),
                m(2, "netto 7103 cort", src = "googlewallet", at = 200),
            )
        )
        assertTrue(plan.delete.isEmpty())
        assertEquals(listOf(2L to "netto"), plan.update.map { it.id to it.merchantKey })
    }

    @Test fun alreadyNormalizedRowsAreLeftAlone() {
        val plan = MerchantMemoryRekey.plan(listOf(m(1, "netto", at = 1), m(2, "瑞幸咖啡", at = 2)))
        assertTrue(plan.delete.isEmpty())
        assertTrue(plan.update.isEmpty())
    }
}
