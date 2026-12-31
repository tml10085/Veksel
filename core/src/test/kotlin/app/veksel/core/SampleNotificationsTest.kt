package app.veksel.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * 用 samples/notifications/<来源>/ 下各个 .json 里的真实通知原文测试 app 实际用的规则
 * （app/src/main/assets/rules/ 下的 .json）。样本格式见 samples/README.md。
 *
 * 另外检查：每份写了 patterns 的规则都至少有一个样本，没有样本的规则不许上线。
 */
class SampleNotificationsTest {
    @Serializable
    data class Expect(
        val amount: String,
        val currency: String,
        val merchant: String? = null,
        /** 规则取出的卡名；样本里不写就不检查 */
        val card: String? = null,
        val direction: Direction = Direction.EXPENSE,
    )

    @Serializable
    data class Sample(
        val packageName: String,
        val title: String? = null,
        val text: String? = null,
        val bigText: String? = null,
        /** 期望解析出的交易；null 表示这条不是交易（应被忽略或不匹配） */
        val expect: Expect? = null,
        val note: String = "",
    )

    private val json = Json { ignoreUnknownKeys = false }
    private val root = File(System.getProperty("veksel.repoRoot") ?: "..")
    private val rules = File(root, "app/src/main/assets/rules").listFiles { f -> f.extension == "json" }!!
        .sortedBy { it.name }
        .map { RuleJson.decode(it.readText()).also { r -> assertEquals("文件名要和 id 一致", it.nameWithoutExtension, r.id) } }
    private val engine = RuleEngine(rules)

    private fun samples(): List<Pair<File, Sample>> =
        File(root, "samples/notifications").walkTopDown()
            .filter { it.isFile && it.extension == "json" }
            .sortedBy { it.path }
            .map { it to json.decodeFromString(Sample.serializer(), it.readText()) }
            .toList()

    @Test fun rulesLoad() {
        assertTrue(rules.isNotEmpty())
        assertEquals(rules.size, rules.map { it.id }.toSet().size)
    }

    @Test fun everyRuleWithPatternsHasSamples() {
        val sampled = samples().map { it.second.packageName }.toSet()
        for (r in rules.filter { it.patterns.isNotEmpty() }) {
            assertTrue("规则 ${r.id} 没有任何样本（samples/notifications/${r.id}/）", r.packages.any { it in sampled })
        }
    }

    /** 微信包名下大部分是聊天：只有标题就是「微信支付」的通知才保存，聊天里提到这四个字也不存 */
    @Test fun wechatChatsAreNotStored() {
        val pkg = "com.tencent.mm"
        assertTrue(engine.shouldCapture(NotificationText(pkg, "微信支付", "已支付¥123.00")))
        assertFalse(engine.shouldCapture(NotificationText(pkg, "张三", "我用微信支付给你转了")))
        assertFalse(engine.shouldCapture(NotificationText(pkg, "家人群", "李四: 微信支付好了")))
        assertFalse(engine.shouldCapture(NotificationText(pkg, "张三", null, "微信支付\n已支付¥123.00")))
    }

    /**
     * 手机上的 MobilePay 通知：金额和 kr. 之间可能是不换行空格，名字和金额两边可能有方向控制符（U+2068/U+2069）。
     * 复制出来的样本里看不见这些字符，所以在这里补上各种写法。
     */
    @Test fun mobilePayWithInvisibleCharacters() {
        val pkg = "dk.danskebank.mobilepay"
        val variants = listOf(
            "Z sent you 931\u00A0kr. 💰",
            "Z sent you 931\u202Fkr. 💰",
            "\u2068Z\u2069 sent you \u2068931 kr.\u2069 💰",
            "Z\u00A0sent\u00A0you\u00A0931\u00A0kr.",
            "Z sent you 1.234,50\u00A0kr. 💰",
        )
        val expected = listOf(93100L, 93100L, 93100L, 93100L, 123450L)
        variants.zip(expected).forEach { (text, minor) ->
            val tx = (engine.parse(NotificationText(pkg, "You've got money", text, text)) as? ParseResult.Parsed)?.tx
                ?: run { fail("没认出来：${text.map { "%04X".format(it.code) }}"); return }
            assertEquals(text, minor, tx.amountMinor)
            assertEquals(text, "DKK", tx.currency)
            assertEquals(text, "Z", tx.merchant)
            assertEquals(text, Direction.INCOME, tx.direction)
        }
    }

    @Test fun samplesParseAsExpected() {
        for ((file, s) in samples()) {
            val n = NotificationText(s.packageName, s.title, s.text, s.bigText)
            val result = engine.parse(n)
            val name = file.relativeTo(root).path
            val e = s.expect
            if (e == null) {
                if (result is ParseResult.Parsed) fail("$name 不应该被识别成交易，却得到 ${result.tx}")
                continue
            }
            assertTrue("$name 应该被保存（captureIf）", engine.shouldCapture(n))
            val tx = (result as? ParseResult.Parsed)?.tx ?: run { fail("$name 没解析出来：$result"); return }
            val expectedMinor = Money.toMinor(e.amount.toBigDecimal(), e.currency)
            assertEquals("$name 金额", expectedMinor, tx.amountMinor)
            assertEquals("$name 币种", e.currency, tx.currency)
            assertEquals("$name 商户", e.merchant, tx.merchant)
            e.card?.let { assertEquals("$name 卡", it, tx.card) }
            assertEquals("$name 方向", e.direction, tx.direction)
        }
    }
}
