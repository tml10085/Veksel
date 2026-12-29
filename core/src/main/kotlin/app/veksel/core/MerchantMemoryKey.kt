package app.veksel.core

import java.util.Locale

/**
 * 商户名规范化：用于「商户 → 分类 / 账户」历史记忆的匹配键。
 * 去掉首尾空白、合并连续空白并统一转小写（保留中文和丹麦语字母 æ/ø/å）。
 */
object MerchantMemoryKey {
    private val spaces = Regex("""\s+""")

    fun normalize(merchant: String?): String? {
        val cleaned = merchant?.trim()?.replace(spaces, " ")?.lowercase(Locale.ROOT)
        return cleaned?.takeIf { it.isNotEmpty() }
    }
}
