package app.veksel.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.veksel.core.Fx
import app.veksel.core.FxRate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset

/** 汇率锁定、补锁、换主币种、离线手填汇率，以及分类管理 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FxRepositoryTest {
    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var settings: Settings
    private lateinit var repo: Repository

    /** 假的汇率接口：记下被问了什么，返回固定的欧洲央行汇率 */
    private val asked = mutableListOf<Triple<LocalDate, LocalDate, Set<String>>>()
    private var failNext = false
    private val ecb = mapOf(
        "2026-12-23" to mapOf("DKK" to "7.46", "CNY" to "7.8"),
        "2026-12-24" to mapOf("DKK" to "7.461", "CNY" to "7.7"),
    )
    private val fetcher = RateFetcher { start, end, symbols ->
        asked += Triple(start, end, symbols)
        if (failNext) { failNext = false; throw java.io.IOException("offline") }
        ecb.flatMap { (d, m) ->
            val day = LocalDate.parse(d)
            if (day.isBefore(start) || day.isAfter(end)) emptyList()
            else m.filterKeys { it in symbols }.map { (q, r) -> FxRate(day, "EUR", q, BigDecimal(r), false) }
        }
    }

    private fun ms(day: String, hour: Int = 12) =
        LocalDate.parse(day).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private val today = LocalDate.parse("2026-12-28")

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        settings = Settings(ctx)
        repo = Repository(db, settings, RuleStore(emptyList()), fetcher = fetcher, zone = { ZoneOffset.UTC })
    }

    @After fun tearDown() = db.close()

    private suspend fun account(name: String, cur: String) = db.accounts().insert(Account(name = name, currency = cur))

    private suspend fun expense(acc: Long, minor: Long, cur: String, day: String) = repo.saveTransaction(
        TransactionEntity(kind = TxKind.EXPENSE, amountMinor = minor, currency = cur, accountId = acc, occurredAt = ms(day)),
    )

    /** 验收：DKK、CNY、EUR 混着花，再加一笔还花呗；月支出折成 DKK 和手算一致，转账不算 */
    @Test fun mixedMonthConvertsAndExcludesTransfer() = runTest {
        val dkk = account("Revolut", "DKK")
        val cny = account("支付宝", "CNY")
        val huabei = account("花呗", "CNY")
        val eur = account("EUR", "EUR")

        expense(dkk, 12500, "DKK", "2026-12-23")
        val c1 = expense(cny, 10000, "CNY", "2026-12-23")
        expense(eur, 2000, "EUR", "2026-12-24")
        expense(cny, 7700, "CNY", "2026-12-26")
        repo.saveTransaction(TransactionEntity(
            kind = TxKind.TRANSFER, amountMinor = 50000, currency = "CNY", accountId = cny, toAccountId = huabei,
            occurredAt = ms("2026-12-24"),
        ))
        // 还没有汇率：外币的先空着
        assertNull(db.transactions().get(c1)!!.rateToBase)
        assertEquals("1", db.transactions().observeRowsBetween(0, Long.MAX_VALUE).first().first { it.currency == "DKK" }.rateToBase)

        val r = repo.syncRates(force = true, today = today)
        assertEquals(null, r.error)
        assertEquals(4, r.locked) // 3 笔外币支出 + 1 笔外币转账
        // 只问欧洲央行有的币种，从最早缺汇率的那天往前 7 天开始
        assertEquals(setOf("CNY", "DKK"), asked.single().third)
        assertEquals(LocalDate.parse("2026-12-16"), asked.single().first)
        assertEquals("0.9564102564", db.transactions().get(c1)!!.rateToBase)

        val rows = db.transactions().observeRowsBetween(ms("2026-12-01", 0), ms("2027-01-01", 0)).first()
        val total = rows.filter { it.kind == TxKind.EXPENSE }
            .sumOf { Fx.toBase(it.amountMinor, it.currency, it.rateToBase, it.baseCurrency, "DKK")!! }
        assertEquals(12500L + 9564L + 14922L + 7461L, total)
    }

    @Test fun newTransactionLocksImmediatelyWhenRatesAreCached() = runTest {
        val cny = account("支付宝", "CNY")
        account("Revolut", "DKK")
        repo.syncRates(force = true, today = LocalDate.parse("2026-12-24"))
        val id = expense(cny, 10000, "CNY", "2026-12-24")
        assertEquals("DKK", db.transactions().get(id)!!.baseCurrency)
        assertEquals(Fx.rateString(BigDecimal("7.461").divide(BigDecimal("7.7"), java.math.MathContext.DECIMAL64)),
            db.transactions().get(id)!!.rateToBase)
    }

    @Test fun lockedRateDoesNotChangeWhenNewRatesArrive() = runTest {
        val cny = account("支付宝", "CNY")
        account("Revolut", "DKK")
        db.exchangeRates().upsert(listOf(
            ExchangeRate("2026-12-23", "EUR", "DKK", "7.46", false),
            ExchangeRate("2026-12-23", "EUR", "CNY", "7.8", false),
        ))
        val id = expense(cny, 10000, "CNY", "2026-12-27")
        val locked = db.transactions().get(id)!!.rateToBase
        assertNotNull(locked)
        // 后来取到了更近一天的汇率：已经锁好的不动
        repo.syncRates(force = true, today = today)
        assertEquals(locked, db.transactions().get(id)!!.rateToBase)
    }

    @Test fun offlineSwitchUsesManualRatesAndNeverFetches() = runTest {
        settings.setFxOnline(false)
        val cny = account("支付宝", "CNY")
        account("Revolut", "DKK")
        val id = expense(cny, 10000, "CNY", "2026-12-23")
        repo.syncRates(force = true, today = today)
        assertTrue(asked.isEmpty())
        assertNull(db.transactions().get(id)!!.rateToBase)

        repo.saveManualRate(LocalDate.parse("2026-01-01"), "CNY", "DKK", BigDecimal("0.95"))
        assertEquals("0.95", db.transactions().get(id)!!.rateToBase)
        assertEquals(0, repo.observeUnlockedCount().first())
    }

    @Test fun fetchFailureIsReportedAndKeepsWorking() = runTest {
        val cny = account("支付宝", "CNY")
        account("Revolut", "DKK")
        expense(cny, 10000, "CNY", "2026-12-23")
        failNext = true
        val r = repo.syncRates(force = true, today = today)
        assertEquals("offline", r.error)
        assertEquals("offline", settings.fxStatus.value.error)
        assertEquals(1, repo.observeUnlockedCount().first())
        val ok = repo.syncRates(force = true, today = today)
        assertNull(ok.error)
        assertNull(settings.fxStatus.value.error)
        assertEquals(0, repo.observeUnlockedCount().first())
    }

    @Test fun changingBaseRelocksEverything() = runTest {
        val cny = account("支付宝", "CNY")
        val dkk = account("Revolut", "DKK")
        repo.syncRates(force = true, today = LocalDate.parse("2026-12-24"))
        val a = expense(cny, 7700, "CNY", "2026-12-24")
        val b = expense(dkk, 7461, "DKK", "2026-12-24")
        repo.changeBaseCurrency("CNY")
        assertEquals("CNY", settings.baseCurrency)
        assertEquals("1", db.transactions().get(a)!!.rateToBase)
        val tb = db.transactions().get(b)!!
        assertEquals("CNY", tb.baseCurrency)
        // 74.61 DKK × (7.7 / 7.461) = 77.00 CNY
        assertEquals(7700L, Fx.toBase(tb.amountMinor, tb.currency, tb.rateToBase, tb.baseCurrency, "CNY"))
    }

    @Test fun singleCurrencyUserNeverGoesOnline() = runTest {
        val dkk = account("Revolut", "DKK")
        db.accounts().all().filter { it.id != dkk }.forEach { db.accounts().delete(it.id) }
        expense(dkk, 100, "DKK", "2026-12-23")
        repo.syncRates(force = true, today = today)
        assertTrue(asked.isEmpty())
    }

    @Test fun categoryManagement() = runTest {
        val food = repo.saveCategory(Category(name = " 餐饮 ", kind = TxKind.EXPENSE, icon = "🍜"))
        val coffee = repo.saveCategory(Category(name = "咖啡", kind = TxKind.EXPENSE, parentId = food))
        val tea = repo.saveCategory(Category(name = "奶茶", kind = TxKind.EXPENSE, parentId = food))
        assertEquals("餐饮", db.categories().get(food)!!.name)
        assertEquals("🍜", db.categories().get(food)!!.icon)
        assertEquals(1, db.categories().get(tea)!!.sortOrder)

        repo.moveCategory(db.categories().get(tea)!!, up = true)
        assertEquals(0, db.categories().get(tea)!!.sortOrder)
        assertEquals(1, db.categories().get(coffee)!!.sortOrder)

        // 没用过的子分类直接删
        assertEquals(Repository.CategoryRemoval.DELETED, repo.removeCategory(db.categories().get(tea)!!))
        assertNull(db.categories().get(tea))

        // 用过的归档，连同子分类
        val acc = account("Revolut", "DKK")
        repo.saveTransaction(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 100, currency = "DKK", accountId = acc,
            categoryId = coffee, occurredAt = ms("2026-12-23")))
        assertEquals(Repository.CategoryRemoval.ARCHIVED, repo.removeCategory(db.categories().get(food)!!))
        assertTrue(db.categories().get(food)!!.archived)
        assertTrue(db.categories().get(coffee)!!.archived)

        repo.restoreCategory(db.categories().get(coffee)!!)
        assertEquals(false, db.categories().get(coffee)!!.archived)
        assertEquals(false, db.categories().get(food)!!.archived)
    }
}
