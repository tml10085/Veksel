package app.veksel.data

import app.veksel.core.MerchantMemoryKey

/**
 * 商户记忆的匹配键规则变了（例如开始去掉门店编号）以后，把旧记录换成新键。
 * 换完撞键的（「netto 7103 cort」和「netto」都变成「netto」，来源也相同）合成一条：
 * 留 updatedAt 最新的那条，它没有的分类 / 账户从其他条里按新到旧补上，hitCount 相加。
 */
object MerchantMemoryRekey {
    data class Plan(val delete: List<Long>, val update: List<MerchantMemory>)

    fun plan(rows: List<MerchantMemory>): Plan {
        val delete = mutableListOf<Long>()
        val update = mutableListOf<MerchantMemory>()
        rows.groupBy { (MerchantMemoryKey.normalize(it.merchantKey) ?: it.merchantKey) to it.sourceId }
            .forEach { (group, members) ->
                val newKey = group.first
                val sorted = members.sortedWith(compareByDescending<MerchantMemory> { it.updatedAt }.thenByDescending { it.id })
                val keep = sorted.first()
                val merged = keep.copy(
                    merchantKey = newKey,
                    categoryId = sorted.firstNotNullOfOrNull { it.categoryId },
                    accountId = sorted.firstNotNullOfOrNull { it.accountId },
                    hitCount = members.sumOf { it.hitCount },
                )
                sorted.drop(1).forEach { delete += it.id }
                if (merged != keep) update += merged
            }
        return Plan(delete, update)
    }
}
