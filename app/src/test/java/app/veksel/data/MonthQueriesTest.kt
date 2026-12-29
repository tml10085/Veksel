package app.veksel.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 首页本月汇总、按月流水用的两个查询 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MonthQueriesTest {
    private lateinit var db: AppDatabase
    private val from = 1_764_547_200_000L // 2025-12-01 00:00 UTC
    private val to = 1_767_225_600_000L // 2026-01-01 00:00 UTC

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun tearDown() = db.close()

    private suspend fun tx(kind: TxKind, minor: Long, currency: String, account: Long, at: Long, to: Long? = null) =
        db.transactions().insert(TransactionEntity(kind = kind, amountMinor = minor, currency = currency,
            accountId = account, toAccountId = to, occurredAt = at))

    @Test fun totalsAreSplitByKindAndCurrencyAndSkipTransfersAndOtherMonths() = runTest {
        val dkk = db.accounts().insert(Account(name = "Revolut", currency = "DKK"))
        val cny = db.accounts().insert(Account(name = "支付宝", currency = "CNY"))
        tx(TxKind.EXPENSE, 4_800, "DKK", dkk, from + 1)
        tx(TxKind.EXPENSE, 2_500, "DKK", dkk, to - 1)
        tx(TxKind.INCOME, 1_840_000, "DKK", dkk, from + 2)
        tx(TxKind.EXPENSE, 3_900, "CNY", cny, from + 3)
        tx(TxKind.TRANSFER, 10_000, "DKK", dkk, from + 4, to = cny)
        tx(TxKind.EXPENSE, 99_900, "DKK", dkk, from - 1) // 上个月
        tx(TxKind.EXPENSE, 99_900, "DKK", dkk, to) // 下个月

        val totals = db.transactions().observeTotals(from, to).first()
            .associate { (it.kind to it.currency) to it.totalMinor }
        assertEquals(
            mapOf(
                (TxKind.EXPENSE to "DKK") to 7_300L,
                (TxKind.INCOME to "DKK") to 1_840_000L,
                (TxKind.EXPENSE to "CNY") to 3_900L,
            ),
            totals,
        )

        val rows = db.transactions().observeRowsBetween(from, to).first()
        assertEquals(5, rows.size)
        assertEquals(to - 1, rows.first().occurredAt)
        assertEquals(from + 1, rows.last().occurredAt)
    }
}
