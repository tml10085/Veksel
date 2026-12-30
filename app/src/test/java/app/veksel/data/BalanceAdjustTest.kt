package app.veksel.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset

/** 余额校准：差额记成 ADJUST，余额对上，月度收支不受影响，备份恢复能带上 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class BalanceAdjustTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val t0 = 1_767_000_000_000L

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, Settings(ctx), RuleStore(emptyList()), zone = { ZoneOffset.UTC })
    }

    @After fun tearDown() = db.close()

    @Test fun calibrateUpAndDown() = runTest {
        val acc = db.accounts().insert(Account(name = "Danske", currency = "DKK", initialBalanceMinor = 100_000))
        repo.saveTransaction(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 25_000, currency = "DKK", accountId = acc, occurredAt = t0))
        assertEquals(75_000L, repo.balanceOf(acc))

        // 银行里其实是 742.50：漏记了 7.50
        assertEquals(-750L, repo.adjustBalance(acc, 74_250, now = t0 + 1000))
        assertEquals(74_250L, repo.balanceOf(acc))

        // 再校准到 800：多出来的记正数
        assertEquals(5_750L, repo.adjustBalance(acc, 80_000, now = t0 + 2000))
        assertEquals(80_000L, repo.balanceOf(acc))

        // 已经对上：什么都不记
        assertNull(repo.adjustBalance(acc, 80_000, now = t0 + 3000))
        assertEquals(3, db.transactions().count())

        // 月度汇总只有那笔 250 的支出，调整不算收支
        val totals = db.transactions().observeTotals(t0 - 1, t0 + 10_000).first()
        assertEquals(listOf(KindTotal(TxKind.EXPENSE, "DKK", 25_000)), totals)
    }

    @Test fun negativeBalanceAllowed() = runTest {
        val card = db.accounts().insert(Account(name = "信用卡", currency = "CNY"))
        assertEquals(-123_400L, repo.adjustBalance(card, -123_400, now = t0))
        assertEquals(-123_400L, repo.balanceOf(card))
    }

    @Test fun adjustmentsSurviveBackupAndRestore() = runTest {
        val acc = db.accounts().insert(Account(name = "Danske", currency = "DKK"))
        repo.adjustBalance(acc, -5_000, now = t0)
        val json = Exporter(db, "DKK").json(now = t0)
        val tx = JSONObject(json).getJSONArray("transactions").getJSONObject(0)
        assertEquals("ADJUST", tx.getString("kind"))
        assertEquals(-5_000L, tx.getLong("amountMinor"))

        val b = Backup.parse(json)
        Restorer(db).apply(b, RestoreMode.REPLACE, now = t0)
        assertEquals(-5_000L, repo.balanceOf(acc))
    }
}
