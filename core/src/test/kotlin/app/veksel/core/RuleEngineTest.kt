package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 测规则引擎本身的行为。这里的通知文字是**人为构造的**，只用来测引擎，
 * 不代表任何 app 的真实通知格式；真实规则的测试在 SampleNotificationsTest（用 samples/ 里的样本）。
 */
class RuleEngineTest {
    private val rules = SourceRules(
        id = "test",
        name = "Test",
        packages = listOf("com.example.bank"),
        version = 3,
        captureIf = "Payment|Refund|Declined",
        patterns = listOf(
            Pattern(
                id = "declined",
                regex = "Declined (?<amount>[0-9.,]+)",
                ignoreIf = "Declined",
            ),
            Pattern(
                id = "pay",
                regex = """Payment (?<amount>[0-9.,]+) (?<currency>[A-Za-z.¥]+) at (?<merchant>.+)""",
                currencySymbols = mapOf("kr." to "DKK", "¥" to "CNY"),
                decimalSeparator = DecimalSeparator.COMMA,
            ),
            Pattern(
                id = "refund",
                direction = Direction.INCOME,
                regex = """Refund (?<amount>[0-9.,]+)""",
                defaultCurrency = "dkk",
            ),
        ),
    )
    private val engine = RuleEngine(listOf(rules))

    private fun n(title: String?, text: String?, pkg: String = "com.example.bank", big: String? = null) =
        NotificationText(pkg, title, text, big)

    @Test fun parsesNamedGroups() {
        val r = engine.parse(n("Bank", "Payment 1.234,50 kr. at Netto")) as ParseResult.Parsed
        assertEquals(123450L, r.tx.amountMinor)
        assertEquals("DKK", r.tx.currency)
        assertEquals("Netto", r.tx.merchant)
        assertEquals(Direction.EXPENSE, r.tx.direction)
        assertEquals(3, r.tx.ruleVersion)
        assertEquals("pay", r.tx.patternId)
    }

    @Test fun currencyCodeIsAcceptedDirectly() {
        val r = engine.parse(n(null, "Payment 20,00 eur at Shop")) as ParseResult.Parsed
        assertEquals("EUR", r.tx.currency)
    }

    @Test fun defaultCurrencyAndIncome() {
        val r = engine.parse(n("Refund 99,95", null)) as ParseResult.Parsed
        assertEquals(Direction.INCOME, r.tx.direction)
        assertEquals("DKK", r.tx.currency)
        assertEquals(9995L, r.tx.amountMinor)
    }

    @Test fun bigTextPreferredOverText() {
        val r = engine.parse(n("Bank", "Payment…", big = "Payment 5,00 ¥ at 超市")) as ParseResult.Parsed
        assertEquals("CNY", r.tx.currency)
        assertEquals("超市", r.tx.merchant)
    }

    @Test fun ignoreIfWins() {
        assertTrue(engine.parse(n("Bank", "Declined 10,00")) is ParseResult.Ignored)
    }

    @Test fun unknownCurrencyFails() {
        val r = engine.parse(n("Bank", "Payment 5,00 xx at A"))
        assertTrue(r is ParseResult.Failed)
    }

    @Test fun noMatchAndUnknownPackage() {
        assertEquals(ParseResult.NoMatch("test"), engine.parse(n("Bank", "Payment pending")))
        assertEquals(ParseResult.UnknownPackage, engine.parse(n("Bank", "Payment 1,00 kr. at A", pkg = "other")))
    }

    @Test fun captureFilter() {
        assertTrue(engine.shouldCapture(n("Bank", "Payment 1,00 kr. at A")))
        assertFalse(engine.shouldCapture(n("Alice", "see you at 7")))
        assertFalse(engine.shouldCapture(n("Bank", "Payment", pkg = "other")))
        assertTrue(engine.watchedPackages.contains("com.example.bank"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun ruleWithoutAmountGroupIsRejected() {
        RuleEngine(listOf(rules.copy(patterns = listOf(Pattern(id = "bad", regex = "x(?<sum>\\d+)")))))
    }

    @Test fun ruleJsonRoundTrip() {
        val text = """
            {"id":"x","name":"X","packages":["p"],"patterns":[
              {"id":"a","direction":"income","regex":"(?<amount>\\d+)","decimalSeparator":"COMMA"}
            ]}
        """.trimIndent()
        val r = RuleJson.decode(text)
        assertEquals(Direction.INCOME, r.patterns.single().direction)
        assertEquals(DecimalSeparator.COMMA, r.patterns.single().decimalSeparator)
    }

    @Test fun invisibleCharactersAreCleanedBeforeMatching() {
        assertEquals("Z sent you 931 kr.", NotificationText.cleanForMatching("\u2068Z\u2069 sent you 931\u00A0kr.\u200B"))
        assertEquals("1 234,50 kr", NotificationText.cleanForMatching("1\u202F234,50\u2009kr"))
        assertEquals("a\nb", NotificationText.cleanForMatching("a\nb"))
    }
}
