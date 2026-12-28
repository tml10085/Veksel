package app.veksel.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.veksel.core.NotificationText
import app.veksel.core.Pattern
import app.veksel.core.SourceRules
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 通知 → 原文入库 → 解析 → 查重 → 待确认 → 入账 的整条流程。
 * 规则和通知文字是**人为构造的**，只测流程，不代表任何 app 的真实通知格式。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    private val bank = SourceRules(
        id = "bank", name = "Bank", packages = listOf("com.example.bank"),
        patterns = listOf(Pattern(id = "pay", regex = """Paid (?<amount>[0-9.,]+) (?<currency>[A-Z]{3}) at (?<merchant>.+)""")),
    )
    private val wallet = SourceRules(
        id = "wallet", name = "Wallet", packages = listOf("com.example.wallet"),
        patterns = listOf(Pattern(id = "pay", regex = """(?<merchant>.+)\n(?<currency>[A-Z]{3}) (?<amount>[0-9.,]+)""")),
    )
    private val chat = SourceRules(id = "chat", name = "Chat", packages = listOf("com.example.chat"), captureIf = "Payment")

    private val t0 = 1_700_000_000_000L

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, Settings(ctx), RuleStore(listOf(bank, wallet, chat)))
    }

    @After fun tearDown() = db.close()

    private suspend fun post(pkg: String, title: String?, text: String?, time: Long, key: String = "k$time") =
        repo.capture(NotificationText(pkg, title, text), key, null, postedAt = time, receivedAt = time)

    @Test fun parsedNotificationBecomesPendingAndCanBeConfirmed() = runTest {
        val acc = db.accounts().insert(Account(name = "Bank DKK", currency = "DKK", sourceIds = "bank"))
        val out = post("com.example.bank", "Bank", "Paid 125,50 DKK at Netto", t0)!!
        val p = out.created!!
        assertEquals(12550L, p.amountMinor)
        assertEquals("Netto", p.merchant)
        assertEquals(CaptureStatus.PARSED, db.rawCaptures().get(out.captureId)!!.status)

        val txId = repo.quickConfirm(p.id)!!
        val tx = db.transactions().get(txId)!!
        assertEquals(acc, tx.accountId)
        assertEquals(TxOrigin.NOTIFICATION, tx.origin)
        assertEquals(out.captureId, tx.rawCaptureId)
        assertEquals(PendingStatus.CONFIRMED, db.pending().get(p.id)!!.status)
        // 再点一次不会记两笔
        assertEquals(txId, repo.quickConfirm(p.id))
        assertEquals(1, db.transactions().findSimilar(12550, "DKK", 0, Long.MAX_VALUE).size)
    }

    @Test fun sameNotificationRepostedIsSkipped() = runTest {
        assertNotNull(post("com.example.bank", "Bank", "Paid 10,00 DKK at A", t0, key = "x"))
        assertNull(post("com.example.bank", "Bank", "Paid 10,00 DKK at A", t0 + 60_000, key = "x"))
        // 同 key 但内容变了：是新的一条
        assertNotNull(post("com.example.bank", "Bank", "Paid 11,00 DKK at A", t0 + 120_000, key = "x"))
    }

    @Test fun twoSourcesForSamePaymentAreFlaggedNotDropped() = runTest {
        val a = post("com.example.bank", "Bank", "Paid 49,95 DKK at Shop", t0)!!.created!!
        val b = post("com.example.wallet", "Wallet", "Shop\nDKK 49,95", t0 + 90_000)!!.created!!
        assertNull(a.possibleDuplicatePendingId)
        assertEquals(a.id, b.possibleDuplicatePendingId)
        assertEquals(2, db.pending().observeOpen().first().size)

        // 已入账以后再来一条：标记为和那笔交易重复
        db.accounts().insert(Account(name = "A", currency = "DKK", sourceIds = "bank,wallet"))
        val txId = repo.quickConfirm(a.id)!!
        repo.dismiss(b.id)
        val c = post("com.example.wallet", "Wallet", "Shop\nDKK 49,95", t0 + 120_000, key = "other")!!.created!!
        assertEquals(txId, c.possibleDuplicateTxId)
        // 隔得太久就不算
        val d = post("com.example.wallet", "Wallet", "Shop\nDKK 49,95", t0 + 60 * 60_000)!!.created!!
        assertNull(d.possibleDuplicateTxId)
        assertNull(d.possibleDuplicatePendingId)
    }

    @Test fun defaultAccountPrefersSameCurrency() = runTest {
        db.accounts().insert(Account(name = "DKK", currency = "DKK", sourceIds = "bank"))
        val eur = db.accounts().insert(Account(name = "EUR", currency = "EUR", sourceIds = "bank"))
        val p = post("com.example.bank", "Bank", "Paid 3,00 EUR at Café", t0)!!.created!!
        assertEquals(eur, repo.defaultAccountFor(p)?.id)
    }

    @Test fun noBoundAccountMeansNoQuickConfirm() = runTest {
        val p = post("com.example.bank", "Bank", "Paid 3,00 DKK at X", t0)!!.created!!
        assertNull(repo.quickConfirm(p.id))
        assertEquals(PendingStatus.PENDING, db.pending().get(p.id)!!.status)
    }

    @Test fun filteredAndUnknownNotificationsAreNotStored() = runTest {
        assertNull(post("com.example.chat", "Alice", "see you at 7", t0))
        assertNull(post("com.other.app", "Hi", "hello", t0))
        val noMatch = post("com.example.chat", "Payment", "something", t0)!!
        assertEquals(CaptureStatus.NO_MATCH, db.rawCaptures().get(noMatch.captureId)!!.status)
        assertNull(noMatch.created)
    }

    @Test fun captureAllRecordsOtherAppsButStillHidesFilteredOnes() = runTest {
        repo.settings.setCaptureAll(true)
        try {
            val other = post("com.other.app", "Hi", "hello", t0)!!
            assertEquals(CaptureStatus.UNWATCHED, db.rawCaptures().get(other.captureId)!!.status)
            // 白名单里的 app 仍按 captureIf 过滤（微信聊天不会因为调试模式被记下来）
            assertNull(post("com.example.chat", "Alice", "see you at 7", t0))
            assertEquals(1, db.rawCaptures().deleteUnwatched())
        } finally {
            repo.settings.setCaptureAll(false)
        }
    }

    @Test fun reparseDoesNotCreateSecondPending() = runTest {
        val out = post("com.example.bank", "Bank", "Paid 1,00 DKK at X", t0)!!
        assertNull(repo.reparse(out.captureId)!!.created)
    }

    @Test fun accountCurrencyLockedOnceUsed() = runTest {
        val id = db.accounts().insert(Account(name = "A", currency = "DKK"))
        assertEquals(Repository.AccountSaveResult.Saved(id), repo.saveAccount(db.accounts().get(id)!!.copy(currency = "EUR")))
        repo.saveTransaction(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 100, currency = "EUR", accountId = id, occurredAt = t0))
        assertEquals(Repository.AccountSaveResult.CurrencyLocked, repo.saveAccount(db.accounts().get(id)!!.copy(currency = "DKK")))
        // 名称还能改
        assertEquals(Repository.AccountSaveResult.Saved(id), repo.saveAccount(db.accounts().get(id)!!.copy(name = "B")))
        // 有交易的账户只归档
        repo.removeAccount(db.accounts().get(id)!!)
        assertEquals(true, db.accounts().get(id)!!.archived)
    }

    @Test fun balanceCountsOnlySameCurrency() = runTest {
        val id = db.accounts().insert(Account(name = "A", currency = "DKK", initialBalanceMinor = 10_000))
        repo.saveTransaction(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 2_500, currency = "DKK", accountId = id, occurredAt = t0))
        repo.saveTransaction(TransactionEntity(kind = TxKind.INCOME, amountMinor = 1_000, currency = "DKK", accountId = id, occurredAt = t0))
        repo.saveTransaction(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 999, currency = "EUR", accountId = id, occurredAt = t0))
        val b = db.accounts().observeBalances().first().single { it.accountId == id }
        assertEquals(8_500L, b.balanceMinor)
        assertEquals(1, b.otherCurrencyCount)
    }

    @Test fun seedingIsIdempotent() = runTest {
        repo.seedIfEmpty()
        val n = db.categories().count()
        repo.seedIfEmpty()
        assertEquals(n, db.categories().count())
        assertEquals(DefaultData.accounts.size, db.accounts().count())
    }
}
