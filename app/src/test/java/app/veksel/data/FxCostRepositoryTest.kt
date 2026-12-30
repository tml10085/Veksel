package app.veksel.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

/** 换汇成本：外币消费的账户实际扣款（余额、清理）、跨币种转账和外币刷卡的成本汇总 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FxCostRepositoryTest {
    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    private fun ms(day: String, hour: Int = 12) =
        LocalDate.parse(day).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, Settings(ctx), RuleStore(emptyList()), zone = { ZoneOffset.UTC })
    }

    @After fun tearDown() = db.close()

    private suspend fun rates(day: String, dkk: String, cny: String) = db.exchangeRates().upsert(listOf(
        ExchangeRate(day, "EUR", "DKK", dkk, isManual = false),
        ExchangeRate(day, "EUR", "CNY", cny, isManual = false),
    ))

    private suspend fun balanceOf(id: Long) = db.accounts().observeBalances().first().first { it.accountId == id }

    /** 外币消费填了账户实际扣款才算进余额；没填的照旧只提示 */
    @Test fun accountAmountCountsInBalance() = runTest {
        val dkk = db.accounts().insert(Account(name = "Revolut", currency = "DKK", initialBalanceMinor = 100000))
        repo.saveTransaction(TransactionEntity(
            kind = TxKind.EXPENSE, amountMinor = 1000, currency = "EUR", accountId = dkk, occurredAt = ms("2026-12-23"),
            accountAmountMinor = 7600,
        ))
        repo.saveTransaction(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 500, currency = "EUR", accountId = dkk, occurredAt = ms("2026-12-23")))
        repo.saveTransaction(TransactionEntity(
            kind = TxKind.INCOME, amountMinor = 200, currency = "EUR", accountId = dkk, occurredAt = ms("2026-12-24"),
            accountAmountMinor = 1480,
        ))
        val b = balanceOf(dkk)
        assertEquals(100000L - 7600 + 1480, b.balanceMinor)
        assertEquals(1, b.otherCurrencyCount)
    }

    /** 同币种的支出、转账上带的账户实际扣款没有意义：存的时候去掉 */
    @Test fun accountAmountOnlyKeptForForeignFlows() = runTest {
        val dkk = db.accounts().insert(Account(name = "Revolut", currency = "DKK"))
        val cny = db.accounts().insert(Account(name = "支付宝", currency = "CNY"))
        val same = repo.saveTransaction(TransactionEntity(
            kind = TxKind.EXPENSE, amountMinor = 1000, currency = "DKK", accountId = dkk, occurredAt = ms("2026-12-23"), accountAmountMinor = 999,
        ))
        assertNull(db.transactions().get(same)!!.accountAmountMinor)
        val tr = repo.saveTransaction(TransactionEntity(
            kind = TxKind.TRANSFER, amountMinor = 1000, currency = "DKK", accountId = dkk, toAccountId = cny, toAmountMinor = 1040,
            occurredAt = ms("2026-12-23"), accountAmountMinor = 999,
        ))
        assertNull(db.transactions().get(tr)!!.accountAmountMinor)
        // 改成同币种：去掉
        val foreign = repo.saveTransaction(TransactionEntity(
            kind = TxKind.EXPENSE, amountMinor = 1000, currency = "EUR", accountId = dkk, occurredAt = ms("2026-12-23"), accountAmountMinor = 7600,
        ))
        assertEquals(7600L, db.transactions().get(foreign)!!.accountAmountMinor)
        repo.saveTransaction(db.transactions().get(foreign)!!.copy(currency = "DKK"))
        assertNull(db.transactions().get(foreign)!!.accountAmountMinor)
    }

    /**
     * 验收：1000 DKK 换人民币到账 1039.50 CNY，当天 1 EUR = 7.46 DKK = 7.8 CNY →
     * 1039.50 CNY 值 994.19 DKK，成本 5.81 DKK；刷卡 10 EUR 扣 76 DKK，10 EUR 值 74.60 DKK，成本 1.40 DKK。
     * 同币种转账不算；没有中间价的单独计数。
     */
    @Test fun summaryOfMonth() = runTest {
        val dkk = db.accounts().insert(Account(name = "Revolut", currency = "DKK"))
        val cny = db.accounts().insert(Account(name = "支付宝", currency = "CNY"))
        val dkk2 = db.accounts().insert(Account(name = "Danske", currency = "DKK"))
        rates("2026-12-23", "7.46", "7.8")
        repo.saveTransaction(TransactionEntity(
            kind = TxKind.TRANSFER, amountMinor = 100000, currency = "DKK", accountId = dkk, toAccountId = cny, toAmountMinor = 103950,
            occurredAt = ms("2026-12-23"),
        ))
        repo.saveTransaction(TransactionEntity(
            kind = TxKind.EXPENSE, amountMinor = 1000, currency = "EUR", accountId = dkk, occurredAt = ms("2026-12-23", 15),
            accountAmountMinor = 7600, merchant = "Café",
        ))
        repo.saveTransaction(TransactionEntity(
            kind = TxKind.TRANSFER, amountMinor = 5000, currency = "DKK", accountId = dkk2, toAccountId = dkk, occurredAt = ms("2026-12-23"),
        ))
        // 一个多月以前，没有汇率
        repo.saveTransaction(TransactionEntity(
            kind = TxKind.TRANSFER, amountMinor = 10000, currency = "DKK", accountId = dkk, toAccountId = cny, toAmountMinor = 10400,
            occurredAt = ms("2026-11-01"),
        ))

        val rows = db.transactions().observeRowsBetween(ms("2026-11-01", 0), ms("2027-01-01", 0)).first()
        val s = repo.fxCosts(rows)
        assertEquals(1, s.missingRate)
        assertEquals(2, s.items.size)
        val card = s.items[0]
        assertEquals("Café", card.row.merchant)
        assertEquals(140L, card.result.costMinor)
        assertEquals(140L, card.costBase)
        assertEquals(7600L, card.paidBase)
        val transfer = s.items[1]
        assertEquals(TxKind.TRANSFER, transfer.row.kind)
        assertEquals(581L, transfer.result.costMinor)
        assertEquals(581L, transfer.costBase)
        assertTrue(s.items.all { it.leg.paidCurrency == "DKK" })
    }

    @Test fun exportCarriesAccountAmount() = runTest {
        val dkk = db.accounts().insert(Account(name = "Revolut", currency = "DKK"))
        repo.saveTransaction(TransactionEntity(
            kind = TxKind.EXPENSE, amountMinor = 1000, currency = "EUR", accountId = dkk, occurredAt = ms("2026-12-23"), accountAmountMinor = 7600,
        ))
        val json = Exporter(db).json()
        assertTrue(json.contains("\"accountAmountMinor\": 7600"))
        val csv = Exporter(db).csv(ZoneOffset.UTC)
        assertTrue(csv.lines()[1].endsWith(",76.00\r") || csv.lines()[1].endsWith(",76.00"))
    }
}
