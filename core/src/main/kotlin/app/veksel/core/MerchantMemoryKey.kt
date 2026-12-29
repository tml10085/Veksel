package app.veksel.core

import java.util.Locale

/**
 * 商户名规范化：用于「商户 → 分类 / 账户」历史记忆的匹配键。只用来匹配，交易里显示的商户名不变。
 *
 * 1. 去掉首尾空白、合并连续空白、统一转小写（保留中文和丹麦语字母 æ/ø/å）；
 * 2. 去掉末尾的门店编号和跟在编号后面的短缩写：同一家店，Google Wallet 给的是「NETTO 7103 CORT」，
 *    Revolut 给的是「Netto」，两边都变成「netto」才能共用记忆。
 *    只去「空格 + 至少两位数字」开头的结尾部分，并且前面还要剩下名字：
 *    「7-Eleven」「REMA1000」这种数字连在名字里的不受影响，只有数字的名字也不去。
 */
object MerchantMemoryKey {
    private val spaces = Regex("""\s+""")

    /** 「 7103」「 7103 cort」「 042 kbh k」：空格 + 两位以上数字（可带字母），后面最多跟两个短词 */
    private val storeSuffix = Regex("""\s+\d{2,}[\p{L}\d]*(?:\s+[\p{L}.]{1,12}){0,2}$""")

    fun normalize(merchant: String?): String? {
        val cleaned = merchant?.trim()?.replace(spaces, " ")?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() } ?: return null
        // 反复去到不再变化，保证 normalize(normalize(x)) == normalize(x)（数据库升级时重算旧键要用到）
        var stripped = cleaned
        while (true) {
            val next = storeSuffix.replace(stripped, "").trim()
            if (next == stripped) break
            stripped = next
        }
        // 去完以后至少还要有一个字母或汉字，否则保留原样（例如名字本身就是「1234 5678」）
        return if (stripped.any { it.isLetter() }) stripped else cleaned
    }
}
