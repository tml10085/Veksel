package app.veksel.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 一个来源（一个 app）的解析规则，存成 JSON（app/src/main/assets/rules/<id>.json）。
 * 银行改了通知格式时只改 JSON，不改代码。
 *
 * 匹配时用的文字是“标题 + 换行 + 正文”（正文优先用展开后的长文本）。
 * 正则里用命名分组取字段：
 * - amount（必须）金额文字，例如 "1.234,56"
 * - currency（可选）币种代码或符号，例如 "DKK"、"kr."、"¥"，用 [Pattern.currencySymbols] 换成代码
 * - merchant（可选）商户名
 * - card（可选）付款用的卡，例如「Revolut Mastercard ••1234」。钱包 app 里有多张卡时用它记住卡 → 账户，不要按卡分别写规则
 */
@Serializable
data class SourceRules(
    /** 来源 ID，例如 "revolut"。同时用作“来源”显示和账户默认绑定。 */
    val id: String,
    /** 显示名，例如 "Revolut" */
    val name: String,
    /** 监听哪些包名的通知 */
    val packages: List<String>,
    /** 规则版本号，改规则时加 1。入账时记下版本，方便以后排查 */
    val version: Int = 1,
    /** 这份规则的说明（样本来源、已知限制等），只给人看 */
    val notes: String = "",
    /**
     * 只保存匹配这个正则的通知（匹配“标题\n正文”）。不写就全部保存。
     * 微信这种包名下大部分是聊天消息的来源必须写，免得把聊天内容存进数据库。
     */
    val captureIf: String? = null,
    val patterns: List<Pattern> = emptyList(),
)

@Serializable
data class Pattern(
    val id: String,
    /** expense（支出）或 income（收入） */
    val direction: Direction = Direction.EXPENSE,
    /** 用来匹配“标题\n正文”的正则，必须有 amount 命名分组 */
    val regex: String,
    /** 先检查这个正则：匹配上就不算交易（例如退款失败、营销通知） */
    val ignoreIf: String? = null,
    /** 正则没取到 currency 时用的币种 */
    val defaultCurrency: String? = null,
    /** 符号 → 币种代码，例如 {"kr.": "DKK", "¥": "CNY"} */
    val currencySymbols: Map<String, String> = emptyMap(),
    val decimalSeparator: DecimalSeparator = DecimalSeparator.AUTO,
)

@Serializable
enum class Direction {
    @SerialName("expense") EXPENSE,
    @SerialName("income") INCOME,
}

object RuleJson {
    val json = Json { ignoreUnknownKeys = false; prettyPrint = true; encodeDefaults = false }

    fun decode(text: String): SourceRules = json.decodeFromString(SourceRules.serializer(), text)
}
