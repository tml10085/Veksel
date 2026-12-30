package app.veksel.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.veksel.core.Direction
import app.veksel.core.NotificationText
import app.veksel.core.Pattern
import app.veksel.core.SourceRules
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 通知 → 原文入库 → 解析 → 查重 → 待确认 → 入账 的整条流程，以及转账、商户历史记忆和数据库升级迁移测试。
 * 规则和通知文字是**人为构造的**，只测流程，不代表任何 app 的真实通知格式。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RepositoryTest {
    private lateinit var ctx: Context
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
    /** 一个钱包 app 里绑了多张卡：通知里带卡名 */
    private val cardWallet = SourceRules(
        id = "gw", name = "CardWallet", packages = listOf("com.example.gw"),
        patterns = listOf(Pattern(id = "spent", regex = """(?<merchant>.+)\n(?<card>.+?) spent (?<currency>[A-Z]{3}) (?<amount>[0-9.,]+)""")),
    )
    private val chat = SourceRules(id = "chat", name = "Chat", packages = listOf("com.example.chat"), captureIf = "Payment")

    private val t0 = 1_700_000_000_000L

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, Settings(ctx), RuleStore(listOf(bank, wallet, cardWallet, chat)))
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

    @Test fun sameNotificationRepostedOrRemovedIsSkipped() = runTest {
        assertNotNull(post("com.example.bank", "Bank", "Paid 10,00 DKK at A", t0, key = "x"))
        assertNull(post("com.example.bank", "Bank", "Paid 10,00 DKK at A", t0 + 25_000, key = "x"))
        // 同 key 但内容变了：是新的一条
        assertNotNull(post("com.example.bank", "Bank", "Paid 11,00 DKK at A", t0 + 120_000, key = "x"))
    }

    @Test fun merchantMemoryAutoSuggestsCategoryOnSubsequentConfirmation() = runTest {
        val acc = db.accounts().insert(Account(name = "Revolut", currency = "DKK", sourceIds = "bank"))
        val food = db.categories().insert(Category(name = "餐饮", kind = TxKind.EXPENSE))
        val supermarket = db.categories().insert(Category(name = "超市", kind = TxKind.EXPENSE, parentId = food))

        // 第一次在 Netto 消费：用户手动选了「超市」分类入账
        val firstPending = post("com.example.bank", "Bank", "Paid 80,00 DKK at Netto", t0)!!.created!!
        repo.confirm(
            firstPending,
            TransactionEntity(
                kind = TxKind.EXPENSE,
                amountMinor = 8_000,
                currency = "DKK",
                accountId = acc,
                categoryId = supermarket,
                merchant = "Netto",
                occurredAt = t0,
            ),
        )

        // 第二次收到 Netto（大小写/空格略有变化）的通知：点通知「记一笔」直接带上「超市」分类
        val secondPending = post("com.example.bank", "Bank", "Paid 45,00 DKK at  NETTO ", t0 + 3_600_000)!!.created!!
        assertEquals(supermarket, repo.defaultCategoryFor(secondPending)?.id)
        val secondTxId = repo.quickConfirm(secondPending.id)!!
        assertEquals(supermarket, db.transactions().get(secondTxId)!!.categoryId)
    }

    @Test fun editingTransactionUpdatesMemoryWithoutCountingAnotherUse() = runTest {
        val acc = db.accounts().insert(Account(name = "现金", currency = "DKK"))
        val food = db.categories().insert(Category(name = "餐饮", kind = TxKind.EXPENSE))
        val coffee = db.categories().insert(Category(name = "咖啡饮料", kind = TxKind.EXPENSE, parentId = food))
        val txId = repo.saveTransaction(
            TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 4_500, currency = "DKK", accountId = acc,
                categoryId = food, merchant = "Espresso House", occurredAt = t0)
        )
        // 只改备注和分类：记忆里的分类跟着改，但不算又用了一次
        repo.saveTransaction(db.transactions().get(txId)!!.copy(note = "和同事", categoryId = coffee))
        val m = db.merchantMemories().findExact("espresso house", "")!!
        assertEquals(1, m.hitCount)
        assertEquals(coffee, m.categoryId)
    }

    @Test fun sameAndCrossCurrencyTransfersUpdateBothBalancesAndLockCurrency() = runTest {
        val bankCny = db.accounts().insert(Account(name = "工商银行", currency = "CNY", initialBalanceMinor = 100_000))
        val alipayCny = db.accounts().insert(Account(name = "支付宝/花呗", currency = "CNY", initialBalanceMinor = -30_000))
        val revolutDkk = db.accounts().insert(Account(name = "Revolut DKK", currency = "DKK", initialBalanceMinor = 50_000))

        // 1. 同币种还花呗 300.00 CNY
        repo.saveTransaction(
            TransactionEntity(
                kind = TxKind.TRANSFER,
                amountMinor = 30_000,
                currency = "CNY",
                accountId = bankCny,
                toAccountId = alipayCny,
                merchant = "还花呗",
                occurredAt = t0,
            )
        )
        // 2. 跨币种换汇：700.00 CNY -> 670.00 DKK
        repo.saveTransaction(
            TransactionEntity(
                kind = TxKind.TRANSFER,
                amountMinor = 70_000,
                currency = "CNY",
                accountId = bankCny,
                toAccountId = revolutDkk,
                toAmountMinor = 67_000,
                occurredAt = t0 + 1_000,
            )
        )

        val balances = db.accounts().observeBalances().first().associateBy { it.accountId }
        assertEquals(0L, balances[bankCny]!!.balanceMinor)
        assertEquals(0L, balances[alipayCny]!!.balanceMinor)
        assertEquals(117_000L, balances[revolutDkk]!!.balanceMinor)

        // 只作为转入目标账户的账户也锁定币种、删除时归档
        assertEquals(
            Repository.AccountSaveResult.CurrencyLocked,
            repo.saveAccount(db.accounts().get(revolutDkk)!!.copy(currency = "EUR")),
        )
        val rows = db.transactions().observeRows(10).first()
        assertEquals("Revolut DKK", rows.first().toAccountName)
        assertEquals(67_000L, rows.first().toAmountMinor)
    }

    @Test fun crossCurrencyTransferWithoutReceivedAmountIsRejected() = runTest {
        val bankCny = db.accounts().insert(Account(name = "工商银行", currency = "CNY"))
        val revolutDkk = db.accounts().insert(Account(name = "Revolut DKK", currency = "DKK"))
        val before = db.transactions().observeRows(100).first().size
        val result = runCatching {
            repo.saveTransaction(
                TransactionEntity(
                    kind = TxKind.TRANSFER,
                    amountMinor = 70_000,
                    currency = "CNY",
                    accountId = bankCny,
                    toAccountId = revolutDkk,
                    occurredAt = t0,
                )
            )
        }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertEquals(before, db.transactions().observeRows(100).first().size)
    }

    @Test fun quickDraftPersistsWithinTtlAndExpiresAfterward() {
        val settings = Settings(ctx)
        settings.saveQuickDraft(
            QuickDraft(
                kind = TxKind.EXPENSE,
                amountExpr = "50-5",
                currency = "CNY",
                accountId = 2L,
                merchant = "便利店",
                savedAt = t0,
            )
        )
        val loaded = settings.loadQuickDraft(nowMillis = t0 + 5 * 60_000L)
        assertNotNull(loaded)
        assertEquals("50-5", loaded!!.amountExpr)
        assertEquals("便利店", loaded.merchant)

        // 超过 30 分钟自动过期清空
        assertNull(settings.loadQuickDraft(nowMillis = t0 + 31 * 60_000L))
    }

    @Test fun migrationsFromV1PreserveDataAndValidateRoomSchema() = runTest {
        val dbFile = File(ctx.cacheDir, "mig_test_${System.nanoTime()}.db")
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { raw ->
            raw.execSQL("CREATE TABLE IF NOT EXISTS `accounts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `currency` TEXT NOT NULL, `initialBalanceMinor` INTEGER NOT NULL, `sourceIds` TEXT NOT NULL, `archived` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `categories` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, `parentId` INTEGER, `sortOrder` INTEGER NOT NULL, `archived` INTEGER NOT NULL)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_categories_parentId` ON `categories` (`parentId`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `currency` TEXT NOT NULL, `rateToBase` TEXT, `baseCurrency` TEXT, `accountId` INTEGER NOT NULL, `categoryId` INTEGER, `merchant` TEXT, `note` TEXT, `occurredAt` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `origin` TEXT NOT NULL, `rawCaptureId` INTEGER, `sourceId` TEXT, `ruleVersion` INTEGER, FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_accountId` ON `transactions` (`accountId`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_categoryId` ON `transactions` (`categoryId`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_occurredAt` ON `transactions` (`occurredAt`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_rawCaptureId` ON `transactions` (`rawCaptureId`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `raw_captures` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `packageName` TEXT NOT NULL, `notificationKey` TEXT NOT NULL, `title` TEXT, `text` TEXT, `bigText` TEXT, `subText` TEXT, `postedAt` INTEGER NOT NULL, `receivedAt` INTEGER NOT NULL, `status` TEXT NOT NULL, `sourceId` TEXT, `detail` TEXT)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_raw_captures_receivedAt` ON `raw_captures` (`receivedAt`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_raw_captures_packageName` ON `raw_captures` (`packageName`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS `pending` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `rawCaptureId` INTEGER NOT NULL, `sourceId` TEXT NOT NULL, `patternId` TEXT NOT NULL, `ruleVersion` INTEGER NOT NULL, `kind` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `currency` TEXT NOT NULL, `merchant` TEXT, `occurredAt` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `status` TEXT NOT NULL, `possibleDuplicateTxId` INTEGER, `possibleDuplicatePendingId` INTEGER, `transactionId` INTEGER, FOREIGN KEY(`rawCaptureId`) REFERENCES `raw_captures`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_rawCaptureId` ON `pending` (`rawCaptureId`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_status` ON `pending` (`status`)")
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_occurredAt` ON `pending` (`occurredAt`)")
            raw.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            raw.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '96582b2c9c380cae1fa60398af0abc8a')")

            raw.execSQL("INSERT INTO `accounts` VALUES(1, 'Revolut', 'DKK', 0, 'revolut', 0, 0)")
            raw.execSQL("INSERT INTO `transactions` VALUES(1, 'EXPENSE', 2900, 'DKK', NULL, NULL, 1, NULL, 'Netto', NULL, $t0, $t0, 'NOTIFICATION', NULL, 'revolut', 2)")
            // 旧版 captureIf 误存的微信聊天（v3 要删掉）和真正的微信支付通知（要留下）
            raw.execSQL("INSERT INTO `raw_captures` VALUES(1, 'com.tencent.mm', 'k1', '张三', '我用微信支付给你转了', NULL, NULL, $t0, $t0, 'NO_MATCH', 'wechat', NULL)")
            raw.execSQL("INSERT INTO `raw_captures` VALUES(2, 'com.tencent.mm', 'k2', '微信支付', '已支付¥123.00', NULL, NULL, $t0, $t0, 'PARSED', 'wechat', 'paid')")
            raw.execSQL("INSERT INTO `raw_captures` VALUES(3, 'com.revolut.revolut', 'k3', 'Netto', 'You spent DKK29', NULL, NULL, $t0, $t0, 'PARSED', 'revolut', 'card-spent')")
            raw.version = 1
        }

        val migrated = Room.databaseBuilder(ctx, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            val tx = migrated.transactions().get(1)
            assertNotNull(tx)
            assertEquals(2900L, tx!!.amountMinor)
            assertNull(tx.toAccountId)
            assertNull(migrated.merchantMemories().findExact("netto", "revolut"))
            // v3：误存的微信聊天删掉，微信支付通知和其他来源的通知留着，新列有默认值
            assertNull(migrated.rawCaptures().get(1))
            assertEquals("微信支付", migrated.rawCaptures().get(2)?.title)
            assertEquals(false, migrated.rawCaptures().get(3)?.dismissed)
            assertTrue(migrated.cardAccounts().all().isEmpty())
            // v4：汇率表是空的；旧交易没锁汇率
            assertTrue(migrated.exchangeRates().all().isEmpty())
            assertNull(tx.rateToBase)
            // v5：冲减字段是空的
            assertNull(tx.offsetOfId)
            assertNull(tx.offsetMinor)
            // v6：账户实际扣款是空的
            assertNull(tx.accountAmountMinor)
        } finally {
            migrated.close()
            dbFile.delete()
        }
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

    @Test fun unmatchedWatchedNotificationBecomesPendingThatNeedsReview() = runTest {
        db.accounts().insert(Account(name = "Bank DKK", currency = "DKK", sourceIds = "bank"))
        val out = post("com.example.bank", "Bank", "Refund 12,00 DKK from Netto", t0)!!
        assertEquals(CaptureStatus.NO_MATCH, db.rawCaptures().get(out.captureId)!!.status)
        val p = out.created!!
        assertTrue(p.needsReview)
        assertEquals(1_200L, p.amountMinor)
        assertEquals("DKK", p.currency)
        assertEquals(TxKind.INCOME, p.kind)
        assertNull(p.merchant)
        // 兜底猜的不能一键记账，必须点开核对
        assertNull(repo.quickConfirm(p.id))
        assertEquals(PendingStatus.PENDING, db.pending().get(p.id)!!.status)
        // 有待确认的就不出现在「没认出来的通知」里
        assertTrue(repo.observeUnrecognized().first().isEmpty())
    }

    @Test fun unmatchedNotificationWithoutSingleAmountIsListedAsUnrecognized() = runTest {
        val out = post("com.example.bank", "Bank", "Paid? balance 100,00 DKK, charge 12,00 DKK", t0)!!
        assertNull(out.created)
        // 时间用当前时间附近的，observeUnrecognized 只看最近 7 天
        val recent = repo.capture(NotificationText("com.example.bank", "Bank", "Card blocked"), "k", null,
            postedAt = System.currentTimeMillis(), receivedAt = System.currentTimeMillis())!!
        assertEquals(listOf(recent.captureId), repo.observeUnrecognized().first().map { it.id })
        repo.dismissUnrecognized(recent.captureId)
        assertTrue(repo.observeUnrecognized().first().isEmpty())
    }

    @Test fun reparseReplacesGuessWhenRuleNowMatches() = runTest {
        val out = post("com.example.bank", "Bank", "Refund 12,00 DKK from Netto", t0)!!
        val guess = out.created!!
        val refund = Pattern(id = "refund", direction = Direction.INCOME,
            regex = """Refund (?<amount>[0-9.,]+) (?<currency>[A-Z]{3}) from (?<merchant>.+)""")
        val newRepo = Repository(db, Settings(ctx), RuleStore(listOf(bank.copy(patterns = bank.patterns + refund))))
        val upgraded = newRepo.reparse(out.captureId)!!.created!!
        assertEquals(guess.id, upgraded.id)
        assertFalse(upgraded.needsReview)
        assertEquals("refund", upgraded.patternId)
        assertEquals("Netto", upgraded.merchant)
        assertEquals(1, db.pending().forCapture(out.captureId).size)
        assertEquals(CaptureStatus.PARSED, db.rawCaptures().get(out.captureId)!!.status)
    }

    @Test fun newCardAsksForAccountOnceThenIsRemembered() = runTest {
        // 绑定了来源的账户也不直接用：同一个钱包里可能有好几张卡
        db.accounts().insert(Account(name = "其他卡", currency = "DKK", sourceIds = "gw"))
        val revolut = db.accounts().insert(Account(name = "Revolut", currency = "DKK"))
        val first = post("com.example.gw", null, "Netto\nRevolut ••1234 spent DKK 80.00", t0)!!.created!!
        assertEquals("Revolut ••1234", first.card)
        assertNull(repo.defaultAccountFor(first))
        assertNull(repo.quickConfirm(first.id))

        repo.confirm(first, TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 8_000, currency = "DKK",
            accountId = revolut, merchant = "Netto", occurredAt = t0))
        assertEquals(revolut, db.cardAccounts().find("gw", "Revolut ••1234")!!.accountId)

        val second = post("com.example.gw", null, "Lidl\nRevolut ••1234 spent DKK 20.00", t0 + 3_600_000)!!.created!!
        assertEquals(revolut, repo.defaultAccountFor(second)?.id)
        val txId = repo.quickConfirm(second.id)!!
        assertEquals(revolut, db.transactions().get(txId)!!.accountId)
        assertEquals(1, db.cardAccounts().all().size)

        // 解除后又要重新选
        repo.forgetCard(db.cardAccounts().all().single().id)
        val third = post("com.example.gw", null, "Føtex\nRevolut ••1234 spent DKK 5.00", t0 + 7_200_000)!!.created!!
        assertNull(repo.defaultAccountFor(third))
    }

    @Test fun merchantMemoryIgnoresStoreNumber() = runTest {
        val acc = db.accounts().insert(Account(name = "Revolut", currency = "DKK"))
        val groceries = db.categories().insert(Category(name = "超市", kind = TxKind.EXPENSE))
        repo.saveTransaction(TransactionEntity(kind = TxKind.EXPENSE, amountMinor = 5_000, currency = "DKK",
            accountId = acc, categoryId = groceries, merchant = "NETTO 7103 CORT", occurredAt = t0))
        assertEquals(groceries, repo.suggestForMerchant("Netto", TxKind.EXPENSE).category?.id)
        assertEquals(groceries, repo.suggestForMerchant("Netto 4410", TxKind.EXPENSE).category?.id)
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

    @Test fun upgradeAddsMissingDefaultCategoriesOnceWithoutTouchingExisting() = runTest {
        // 老版本的数据库：只有一部分分类，其中一个用户自己改过名、一个归档了
        val food = db.categories().insert(Category(name = "餐饮", kind = TxKind.EXPENSE, sortOrder = 0))
        db.categories().insert(Category(name = "超市", kind = TxKind.EXPENSE, parentId = food, sortOrder = 0))
        db.categories().insert(Category(name = "我的咖啡", kind = TxKind.EXPENSE, parentId = food, sortOrder = 1))
        val subs = db.categories().insert(Category(name = "订阅", kind = TxKind.EXPENSE, sortOrder = 6))
        db.categories().insert(Category(name = "游戏", kind = TxKind.EXPENSE, archived = true, sortOrder = 9))
        db.categories().insert(Category(name = "工资", kind = TxKind.INCOME))

        repo.seedIfEmpty()
        val all = db.categories().all()
        fun find(name: String, parent: Long?) = all.filter { it.name == name && it.parentId == parent }

        assertEquals(1, find("超市", food).size)
        assertEquals(1, find("我的咖啡", food).size)
        assertEquals(1, find("工资", null).size)
        // 新加的子分类挂在已有的一级分类下面，排在最后
        val ai = find("AI 服务", subs).single()
        assertEquals(0, ai.sortOrder)
        // 餐饮下已有 超市(0)、我的咖啡(1)，依次补上 外卖、餐厅、咖啡饮料、零食酒水
        assertEquals(5, find("零食酒水", food).single().sortOrder)
        // 归档的「游戏」是一级分类，默认表里「游戏」在「娱乐」下面，所以会新加一个；归档的那个保持归档
        assertTrue(all.single { it.name == "游戏" && it.parentId == null }.archived)
        assertEquals(1, find("影音制品", all.single { it.name == "娱乐" && it.parentId == null }.id).size)

        // 再启动一次不会重复加（版本已记下）
        val n = db.categories().count()
        repo.seedIfEmpty()
        assertEquals(n, db.categories().count())
        // 没有账户的话会补上默认账户
        assertEquals(DefaultData.accounts.size, db.accounts().count())
    }
}
