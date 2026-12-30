package app.veksel.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.time.ZoneOffset

/** 备份恢复：替换、合并、撤销用的安全副本，以及坏文件的拒绝 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RestorerTest {
    private lateinit var ctx: Context
    private lateinit var source: AppDatabase
    private lateinit var target: AppDatabase
    private val t0 = 1_767_000_000_000L

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        source = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        target = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun tearDown() {
        source.close()
        target.close()
    }

    /** 源数据：两个账户、两级分类、一笔消费、一笔跨币种转账、记忆、手填汇率、一条待确认 */
    private suspend fun fill(db: AppDatabase) {
        val dkk = db.accounts().insert(Account(name = "Revolut", currency = "DKK", sourceIds = "revolut", initialBalanceMinor = 50_000))
        val cny = db.accounts().insert(Account(name = "支付宝", currency = "CNY"))
        val food = db.categories().insert(Category(name = "餐饮", kind = TxKind.EXPENSE))
        val coffee = db.categories().insert(Category(name = "咖啡", kind = TxKind.EXPENSE, parentId = food, icon = "☕"))
        db.transactions().insert(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 4_550, currency = "DKK",
            rateToBase = "1", baseCurrency = "DKK", accountId = dkk, categoryId = coffee, merchant = "Lille Kaffe",
            occurredAt = t0, origin = TxOrigin.NOTIFICATION, sourceId = "revolut", ruleVersion = 2))
        db.transactions().insert(TransactionEntity(kind = TxKind.TRANSFER, amountMinor = 10_000, currency = "DKK",
            accountId = dkk, toAccountId = cny, toAmountMinor = 10_520, occurredAt = t0 + 60_000))
        db.merchantMemories().upsert(MerchantMemory(merchantKey = "lille kaffe", sourceId = "revolut", categoryId = coffee, accountId = dkk))
        db.cardAccounts().upsert(CardAccount(sourceId = "googlewallet", card = "Revolut ••1234", accountId = dkk))
        db.exchangeRates().upsert(listOf(ExchangeRate("2025-12-01", "CNY", "DKK", "0.95", isManual = true)))
        val raw = db.rawCaptures().insert(RawCapture(packageName = "com.revolut.revolut", notificationKey = "k",
            title = "t", text = "x", bigText = null, subText = null, postedAt = t0, receivedAt = t0,
            status = CaptureStatus.PARSED, sourceId = "revolut"))
        db.pending().insert(PendingTransaction(rawCaptureId = raw, sourceId = "revolut", patternId = "pay", ruleVersion = 2,
            kind = TxKind.EXPENSE, amountMinor = 1_000, currency = "DKK", merchant = "Netto", card = "••1234", occurredAt = t0 + 120_000))
    }

    private suspend fun backupOf(db: AppDatabase, base: String? = "DKK") = Backup.parse(Exporter(db, base).json(now = t0))

    private suspend fun balances(db: AppDatabase) =
        db.accounts().observeBalances().first().associate { b -> db.accounts().get(b.accountId)!!.name to b.balanceMinor }

    @Test fun replaceIntoFreshInstallGivesSameData() = runTest {
        fill(source)
        // 新装的 app 里已经有默认账户和分类
        target.accounts().insert(Account(name = "现金", currency = "DKK"))
        target.categories().insert(Category(name = "交通", kind = TxKind.EXPENSE))

        val r = Restorer(target).apply(backupOf(source), RestoreMode.REPLACE, now = t0)

        assertEquals(2, r.addedTransactions)
        assertEquals(source.accounts().all(), target.accounts().all())
        assertEquals(source.categories().all(), target.categories().all())
        assertEquals(source.transactions().all(), target.transactions().all())
        assertEquals(balances(source), balances(target))
        assertEquals(1, target.merchantMemories().all().size)
        assertEquals(1, target.cardAccounts().all().size)
        assertEquals("0.95", target.exchangeRates().all().single { it.isManual }.rate)
        // 待确认挂在占位的通知记录上
        val p = target.pending().all().single()
        assertEquals("Netto", p.merchant)
        assertEquals(PendingStatus.PENDING, p.status)
        val raw = target.rawCaptures().get(p.rawCaptureId)!!
        assertEquals(Restorer.RESTORED_PACKAGE, raw.packageName)
        assertEquals(Restorer.PLACEHOLDER_TEXT, raw.text)
    }

    @Test fun mergingTheSameBackupTwiceAddsNothing() = runTest {
        fill(source)
        val b = backupOf(source)
        val r = Restorer(source).apply(b, RestoreMode.MERGE, now = t0)
        assertEquals(0, r.addedTransactions)
        assertEquals(2, r.skippedTransactions)
        assertEquals(0, r.addedAccounts)
        assertEquals(0, r.addedCategories)
        assertEquals(0, r.addedPending)
        assertEquals(2, source.transactions().count())
        assertEquals(1, source.pending().all().size)
    }

    @Test fun mergeMapsAccountsAndCategoriesByName() = runTest {
        fill(source)
        // 目标手机：同名账户但编号不同，另有一笔自己的交易，分类只有「餐饮」
        target.accounts().insert(Account(name = "现金", currency = "DKK"))
        val revolut = target.accounts().insert(Account(name = "Revolut", currency = "DKK"))
        target.categories().insert(Category(name = "交通", kind = TxKind.EXPENSE))
        val food = target.categories().insert(Category(name = "餐饮", kind = TxKind.EXPENSE))
        target.transactions().insert(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 999, currency = "DKK",
            accountId = revolut, occurredAt = t0 + 999_000))

        val r = Restorer(target).apply(backupOf(source), RestoreMode.MERGE, now = t0)

        assertEquals(2, r.addedTransactions)
        assertEquals(1, r.addedAccounts) // 支付宝
        assertEquals(1, r.addedCategories) // 咖啡（餐饮已有）
        assertEquals(3, target.transactions().count())
        val coffeeTx = target.transactions().all().single { it.merchant == "Lille Kaffe" }
        assertEquals(revolut, coffeeTx.accountId)
        val coffee = target.categories().get(coffeeTx.categoryId!!)!!
        assertEquals("咖啡", coffee.name)
        assertEquals(food, coffee.parentId)
        val alipay = target.accounts().all().single { it.name == "支付宝" }
        assertEquals(alipay.id, target.transactions().all().single { it.kind == TxKind.TRANSFER }.toAccountId)
        assertEquals(revolut, target.cardAccounts().all().single().accountId)
    }

    @Test fun repositoryReplaceKeepsSafetyCopyAndRestoresBaseCurrency() = runTest {
        fill(source)
        val settings = Settings(ctx)
        val repo = Repository(target, settings, RuleStore(emptyList()), zone = { ZoneOffset.UTC })
        target.accounts().insert(Account(name = "旧账户", currency = "EUR"))
        val dir = Files.createTempDirectory("veksel-restore").toFile()

        repo.restore(backupOf(source, base = "CNY"), RestoreMode.REPLACE, dir)

        assertEquals("CNY", settings.baseCurrency)
        val copy = SafetyCopies.latest(dir)
        assertNotNull(copy)
        // 安全副本里是恢复前的数据，能原样解析
        val before = Backup.parse(copy!!.readText())
        assertEquals(listOf("旧账户"), before.accounts.map { it.name })
        assertNull(target.accounts().all().firstOrNull { it.name == "旧账户" })

        // 撤销：用安全副本替换回去
        repo.restore(before, RestoreMode.REPLACE, null)
        assertEquals(listOf("旧账户"), target.accounts().all().map { it.name })
        assertEquals(0, target.transactions().count())
        dir.deleteRecursively()
    }

    @Test fun safetyCopiesKeepOnlyTheNewest() {
        val dir = Files.createTempDirectory("veksel-safety").toFile()
        (1..5).forEach { SafetyCopies.write(dir, "{}", now = it * 1000L) }
        assertEquals(listOf(5000L, 4000L, 3000L), SafetyCopies.all(dir).map(SafetyCopies::savedAt))
        dir.deleteRecursively()
    }

    @Test fun failedRestoreChangesNothing() = runTest {
        fill(source)
        target.accounts().insert(Account(name = "现金", currency = "DKK"))
        val b = backupOf(source)
        // 让第二笔交易写入时撞上外键：转入账户编号指向不存在的账户
        val broken = b.copy(transactions = b.transactions.map { if (it.kind == TxKind.TRANSFER) it.copy(toAccountId = 9_999) else it })
        try {
            Restorer(target).apply(broken, RestoreMode.REPLACE, now = t0)
            fail("应该失败")
        } catch (_: Exception) {
        }
        assertEquals(listOf("现金"), target.accounts().all().map { it.name })
        assertEquals(0, target.transactions().count())
    }

    @Test fun rejectsBadFiles() {
        fun rejects(json: String, contains: String) {
            try {
                Backup.parse(json)
                fail("应该拒绝：$json")
            } catch (e: BackupFormatException) {
                assertTrue("「${e.message}」应包含「$contains」", e.message!!.contains(contains))
            }
        }
        rejects("not json", "JSON")
        rejects("""{"app":"Other","formatVersion":1}""", "不是 Veksel")
        rejects("""{"app":"Veksel","formatVersion":99,"accounts":[],"categories":[],"transactions":[]}""", "更新版本")
        rejects("""{"app":"Veksel","formatVersion":2,"accounts":[],"categories":[]}""", "transactions")
        rejects(
            """{"app":"Veksel","formatVersion":2,"accounts":[{"id":1,"name":"A","currency":"DKK"}],"categories":[],
               "transactions":[{"id":1,"kind":"EXPENSE","amountMinor":100,"currency":"DKK","accountId":2,"occurredAt":0}]}""",
            "账户",
        )
        rejects(
            """{"app":"Veksel","formatVersion":2,"accounts":[{"id":1,"name":"A","currency":"XYZ1"}],"categories":[],"transactions":[]}""",
            "币种",
        )
    }

    @Test fun readsVersionOneBackups() {
        // 1.6 时的格式：没有 manualRates、分类没有 icon、没有 baseCurrency
        val v1 = JSONObject("""
            {"app":"Veksel","formatVersion":1,"exportedAt":$t0,
             "accounts":[{"id":1,"name":"Revolut","currency":"DKK","initialBalanceMinor":0,"sourceIds":"revolut","archived":false,"sortOrder":0}],
             "categories":[{"id":1,"name":"餐饮","kind":"EXPENSE","sortOrder":0,"archived":false}],
             "transactions":[{"id":7,"kind":"EXPENSE","amountMinor":100,"currency":"DKK","accountId":1,"categoryId":1,
                              "occurredAt":$t0,"createdAt":$t0,"origin":"QUICK_PANEL"}],
             "merchantMemories":[],"cardAccounts":[],"pending":[]}
        """).toString()
        val b = Backup.parse(v1)
        assertEquals(1, b.formatVersion)
        assertNull(b.baseCurrency)
        assertTrue(b.manualRates.isEmpty())
        assertEquals(TxOrigin.QUICK_PANEL, b.transactions.single().origin)
        assertNull(b.categories.single().icon)
    }

    @Test fun exportRoundTripsThroughParse() = runTest {
        fill(source)
        val b = backupOf(source)
        assertEquals(Exporter.FORMAT_VERSION, b.formatVersion)
        assertEquals("DKK", b.baseCurrency)
        assertEquals(source.transactions().all(), b.transactions)
        assertEquals(source.accounts().all(), b.accounts)
        assertEquals(source.categories().all(), b.categories)
    }
}
