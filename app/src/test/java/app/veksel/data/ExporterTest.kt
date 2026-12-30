package app.veksel.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ExporterTest {
    private lateinit var db: AppDatabase
    private val t0 = 1_767_000_000_000L // 2025-12-29 09:20 UTC

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun tearDown() = db.close()

    private suspend fun fill(): Long {
        val dkk = db.accounts().insert(Account(name = "Revolut", currency = "DKK", sourceIds = "revolut"))
        val cny = db.accounts().insert(Account(name = "支付宝", currency = "CNY"))
        val food = db.categories().insert(Category(name = "餐饮", kind = TxKind.EXPENSE))
        val coffee = db.categories().insert(Category(name = "咖啡", kind = TxKind.EXPENSE, parentId = food))
        db.transactions().insert(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 4_550, currency = "DKK",
            accountId = dkk, categoryId = coffee, merchant = "Café, \"Lille\"", note = "=1+1", occurredAt = t0,
            origin = TxOrigin.NOTIFICATION, sourceId = "revolut", ruleVersion = 2))
        db.transactions().insert(TransactionEntity(kind = TxKind.TRANSFER, amountMinor = 10_000, currency = "DKK",
            accountId = dkk, toAccountId = cny, toAmountMinor = 10_520, occurredAt = t0 + 60_000))
        db.cardAccounts().upsert(CardAccount(sourceId = "googlewallet", card = "Revolut ••1234", accountId = dkk))
        val raw = db.rawCaptures().insert(RawCapture(packageName = "com.revolut.revolut", notificationKey = "k",
            title = "SECRET-TITLE", text = "Balance 99999 DKK", bigText = null, subText = null,
            postedAt = t0, receivedAt = t0, status = CaptureStatus.PARSED, sourceId = "revolut"))
        db.pending().insert(PendingTransaction(rawCaptureId = raw, sourceId = "revolut", patternId = "pay", ruleVersion = 2,
            kind = TxKind.EXPENSE, amountMinor = 1_000, currency = "DKK", merchant = "Netto", occurredAt = t0))
        return dkk
    }

    @Test fun jsonHasEverythingButRawNotifications() = runTest {
        fill()
        val text = Exporter(db).json(now = t0)
        val root = JSONObject(text)
        assertEquals(Exporter.FORMAT_VERSION, root.getInt("formatVersion"))
        assertEquals(t0, root.getLong("exportedAt"))
        assertEquals(2, root.getJSONArray("accounts").length())
        assertEquals(2, root.getJSONArray("categories").length())
        assertEquals(2, root.getJSONArray("transactions").length())
        assertEquals(1, root.getJSONArray("cardAccounts").length())
        assertEquals(1, root.getJSONArray("pending").length())
        val tx = root.getJSONArray("transactions").getJSONObject(1)
        assertEquals("TRANSFER", tx.getString("kind"))
        assertEquals(10_520L, tx.getLong("toAmountMinor"))
        // 通知原文不能进备份
        assertFalse(root.has("rawCaptures"))
        assertFalse(text.contains("SECRET-TITLE"))
        assertFalse(text.contains("99999"))
        assertFalse(root.getJSONArray("pending").getJSONObject(0).has("rawCaptureId"))
    }

    @Test fun csvIsExcelFriendlyAndEscaped() = runTest {
        fill()
        val csv = Exporter(db).csv(ZoneOffset.UTC)
        assertTrue(csv.startsWith("\uFEFF"))
        val lines = csv.removePrefix("\uFEFF").split("\r\n").filter { it.isNotEmpty() }
        assertEquals(3, lines.size)
        assertEquals(Exporter.CSV_HEADER.joinToString(","), lines[0])
        assertEquals("2025-12-29 09:20,支出,45.50,DKK,Revolut,,,餐饮/咖啡,\"Café, \"\"Lille\"\"\",'=1+1,通知,,", lines[1])
        assertEquals("2025-12-29 09:21,转账,100.00,DKK,Revolut,支付宝,105.20,,,,手动,,", lines[2])
        assertFalse(csv.contains("SECRET-TITLE"))
    }

    @Test fun escapeHandlesQuotesNewlinesAndFormulas() {
        assertEquals("plain", Exporter.escape("plain"))
        assertEquals("\"a\nb\"", Exporter.escape("a\nb"))
        assertEquals("'+45 1234", Exporter.escape("+45 1234"))
        assertEquals("\"'=HYPERLINK(\"\"x\"\")\"", Exporter.escape("=HYPERLINK(\"x\")"))
    }
}
