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
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset

/** 冲减：退款、报销、AA 还钱从对应支出里扣，不算收入；余额照常加 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class OffsetTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val t0 = 1_767_000_000_000L
    private val day = 24 * 60 * 60_000L
    private var acc = 0L

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, Settings(ctx), RuleStore(emptyList()), zone = { ZoneOffset.UTC })
        kotlinx.coroutines.runBlocking { acc = db.accounts().insert(Account(name = "Danske", currency = "DKK")) }
    }

    @After fun tearDown() = db.close()

    private suspend fun expense(minor: Long, at: Long = t0, currency: String = "DKK", merchant: String = "晚饭") =
        repo.saveTransaction(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = minor, currency = currency, accountId = acc,
            merchant = merchant, occurredAt = at))

    private suspend fun income(minor: Long, at: Long, offsetOf: Long?, currency: String = "DKK", offsetMinor: Long? = null) =
        repo.saveTransaction(TransactionEntity(kind = TxKind.INCOME, amountMinor = minor, currency = currency, accountId = acc,
            occurredAt = at, offsetOfId = offsetOf, offsetMinor = offsetMinor))

    private suspend fun totals(from: Long, to: Long) = db.transactions().observeTotals(from, to).first()

    private suspend fun expectFailure(block: suspend () -> Unit) {
        try { block(); fail("应该失败") } catch (_: IllegalArgumentException) {}
    }

    @Test fun dinnerHalfRepaidShowsHalfSpentAndNoIncome() = runTest {
        val dinner = expense(10_000)
        income(5_000, t0 + 3_600_000, dinner)

        // 当月支出 50，收入不变（0）
        assertEquals(listOf(KindTotal(TxKind.EXPENSE, "DKK", 5_000)), totals(t0 - 1, t0 + day))
        val rows = db.transactions().observeRowsBetween(t0 - 1, t0 + day).first()
        val e = rows.first { it.id == dinner }
        val i = rows.first { it.kind == TxKind.INCOME }
        assertEquals(5_000L, e.offsetTotalMinor)
        assertEquals(5_000L, e.statMinor)
        assertNull(i.statMinor)
        assertEquals("晚饭", i.offsetTargetName)
        // 钱确实到账了：余额 -100 + 50
        assertEquals(-5_000L, repo.balanceOf(acc))
    }

    @Test fun refundNextMonthReducesTheExpenseMonth() = runTest {
        val jan = expense(30_000)
        income(30_000, t0 + 40 * day, jan)
        assertEquals(listOf(KindTotal(TxKind.EXPENSE, "DKK", 0)), totals(t0 - 1, t0 + day))
        assertTrue(totals(t0 + 39 * day, t0 + 41 * day).isEmpty())
    }

    @Test fun cannotOffsetMoreThanTheExpense() = runTest {
        val dinner = expense(10_000)
        income(5_000, t0 + 1, dinner)
        expectFailure { income(6_000, t0 + 2, dinner) }
        // 正好冲完可以
        income(5_000, t0 + 3, dinner)
        assertTrue(repo.offsetCandidates(t0 + 4).none { it.id == dinner })
    }

    @Test fun crossCurrencyNeedsAmountInExpenseCurrency() = runTest {
        val dinner = expense(20_000) // 200 DKK
        expectFailure { income(10_000, t0 + 1, dinner, currency = "CNY") }
        val id = income(10_000, t0 + 1, dinner, currency = "CNY", offsetMinor = 9_500)
        assertEquals(9_500L, db.transactions().get(id)!!.offsetMinor)
        assertEquals(listOf(KindTotal(TxKind.EXPENSE, "DKK", 10_500)), totals(t0 - 1, t0 + day))
    }

    @Test fun onlyIncomeCanOffsetAnExpense() = runTest {
        val dinner = expense(10_000)
        val other = expense(1_000, merchant = "咖啡")
        // 支出上带冲减字段：直接去掉
        val id = repo.saveTransaction(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 500, currency = "DKK", accountId = acc,
            occurredAt = t0, offsetOfId = dinner, offsetMinor = 500))
        assertNull(db.transactions().get(id)!!.offsetOfId)
        // 冲减对象不是支出
        val inc = income(1_000, t0, null)
        expectFailure { income(100, t0, inc) }
        assertEquals(2, repo.offsetCandidates(t0).count { it.id == dinner || it.id == other })
    }

    @Test fun deletingTheExpenseTurnsOffsetsBackIntoIncome() = runTest {
        val dinner = expense(10_000)
        val back = income(5_000, t0 + 1, dinner)
        repo.deleteTransaction(dinner)
        assertNull(db.transactions().get(back)!!.offsetOfId)
        assertEquals(listOf(KindTotal(TxKind.INCOME, "DKK", 5_000)), totals(t0 - 1, t0 + day))
    }

    @Test fun editingTheExpenseKeepsOffsetsConsistent() = runTest {
        val dinner = expense(10_000)
        val back = income(5_000, t0 + 1, dinner)
        val e = db.transactions().get(dinner)!!
        expectFailure { repo.saveTransaction(e.copy(amountMinor = 4_000)) }
        expectFailure { repo.saveTransaction(e.copy(currency = "EUR")) }
        repo.saveTransaction(e.copy(amountMinor = 12_000))
        // 改成转账：冲减它的收入变回普通收入
        val other = db.accounts().insert(Account(name = "Revolut", currency = "DKK"))
        repo.saveTransaction(db.transactions().get(dinner)!!.copy(kind = TxKind.TRANSFER, toAccountId = other))
        assertNull(db.transactions().get(back)!!.offsetOfId)
    }

    @Test fun offsetsSurviveReplaceAndMerge() = runTest {
        val dinner = expense(10_000)
        income(5_000, t0 + 1, dinner)
        val b = Backup.parse(Exporter(db, "DKK").json(now = t0))

        Restorer(db).apply(b, RestoreMode.REPLACE, now = t0)
        assertEquals(listOf(KindTotal(TxKind.EXPENSE, "DKK", 5_000)), totals(t0 - 1, t0 + day))

        // 合并到另一个手机（id 不一样）：关系照样接上
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val other = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            other.accounts().insert(Account(name = "先有的", currency = "EUR"))
            other.transactions().insert(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 1, currency = "EUR",
                accountId = 1, occurredAt = t0 - day))
            Restorer(other).apply(b, RestoreMode.MERGE, now = t0)
            assertEquals(listOf(KindTotal(TxKind.EXPENSE, "DKK", 5_000)),
                other.transactions().observeTotals(t0 - 1, t0 + day).first())
            // 再合并一次：不会多出记录，也不会冲减两次
            Restorer(other).apply(b, RestoreMode.MERGE, now = t0)
            assertEquals(3, other.transactions().count())
            assertEquals(listOf(KindTotal(TxKind.EXPENSE, "DKK", 5_000)),
                other.transactions().observeTotals(t0 - 1, t0 + day).first())
        } finally {
            other.close()
        }
    }

    @Test fun brokenOffsetInBackupIsDroppedNotRejected() = runTest {
        val json = """
            {"app":"Veksel","formatVersion":5,"accounts":[{"id":1,"name":"A","currency":"DKK","initialBalanceMinor":0,"sourceIds":"","archived":false,"sortOrder":0}],"categories":[],
             "transactions":[{"id":7,"kind":"INCOME","amountMinor":500,"currency":"DKK","accountId":1,"occurredAt":$t0,
               "origin":"MANUAL","offsetOfId":99,"offsetMinor":500}]}
        """.trimIndent()
        val b = Backup.parse(json)
        assertNull(b.transactions.single().offsetOfId)
    }
}
