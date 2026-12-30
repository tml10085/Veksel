package app.veksel.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Account::class,
        Category::class,
        TransactionEntity::class,
        MerchantMemory::class,
        RawCapture::class,
        PendingTransaction::class,
        CardAccount::class,
        ExchangeRate::class,
    ],
    version = 6,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accounts(): AccountDao
    abstract fun categories(): CategoryDao
    abstract fun transactions(): TransactionDao
    abstract fun merchantMemories(): MerchantMemoryDao
    abstract fun rawCaptures(): RawCaptureDao
    abstract fun pending(): PendingDao
    abstract fun cardAccounts(): CardAccountDao
    abstract fun exchangeRates(): ExchangeRateDao

    companion object {
        /**
         * v1 → v2：
         * 1. transactions 增加转账目标字段 toAccountId（带 accounts 外键与索引）与 toAmountMinor；
         *    为兼容 Android 8.0+ 所有 SQLite 版本的外键元数据校验，按 Room 规范重建 transactions 表。
         * 2. 新增 merchant_memories 表，记录「商户 → 分类 / 账户」历史选择。
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `transactions_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `amountMinor` INTEGER NOT NULL,
                        `currency` TEXT NOT NULL,
                        `rateToBase` TEXT,
                        `baseCurrency` TEXT,
                        `accountId` INTEGER NOT NULL,
                        `toAccountId` INTEGER,
                        `toAmountMinor` INTEGER,
                        `categoryId` INTEGER,
                        `merchant` TEXT,
                        `note` TEXT,
                        `occurredAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `origin` TEXT NOT NULL,
                        `rawCaptureId` INTEGER,
                        `sourceId` TEXT,
                        `ruleVersion` INTEGER,
                        FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                        FOREIGN KEY(`toAccountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                        FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `transactions_new` (
                        `id`, `kind`, `amountMinor`, `currency`, `rateToBase`, `baseCurrency`,
                        `accountId`, `toAccountId`, `toAmountMinor`, `categoryId`, `merchant`, `note`,
                        `occurredAt`, `createdAt`, `origin`, `rawCaptureId`, `sourceId`, `ruleVersion`
                    )
                    SELECT
                        `id`, `kind`, `amountMinor`, `currency`, `rateToBase`, `baseCurrency`,
                        `accountId`, NULL, NULL, `categoryId`, `merchant`, `note`,
                        `occurredAt`, `createdAt`, `origin`, `rawCaptureId`, `sourceId`, `ruleVersion`
                    FROM `transactions`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `transactions`")
                db.execSQL("ALTER TABLE `transactions_new` RENAME TO `transactions`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_accountId` ON `transactions` (`accountId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_toAccountId` ON `transactions` (`toAccountId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_categoryId` ON `transactions` (`categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_occurredAt` ON `transactions` (`occurredAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_rawCaptureId` ON `transactions` (`rawCaptureId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `merchant_memories` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `merchantKey` TEXT NOT NULL,
                        `sourceId` TEXT NOT NULL,
                        `categoryId` INTEGER,
                        `accountId` INTEGER,
                        `hitCount` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                        FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_merchant_memories_merchantKey_sourceId` ON `merchant_memories` (`merchantKey`, `sourceId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_merchant_memories_categoryId` ON `merchant_memories` (`categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_merchant_memories_accountId` ON `merchant_memories` (`accountId`)")
            }
        }

        /** 只存标题就是「微信支付」的微信通知之前，被 captureIf 误存进来的微信聊天（见 rules/wechat.json v3） */
        private const val WECHAT_PACKAGE = "com.tencent.mm"
        private const val WECHAT_PAY_TITLE = "微信支付"

        /**
         * v2 → v3（只做加法，外加两项一次性清理）：
         * 1. pending 加 card（规则取出的付款卡）；新表 card_accounts（卡 → 账户记忆）。
         * 2. raw_captures 加 dismissed（「没认出来的通知」里点了「不用管」）。
         * 3. 删掉以前被误存的微信聊天：微信包名下、标题不是「微信支付」、也没有生成待确认或交易的通知原文。
         * 4. 商户记忆换成新的匹配键（去掉门店编号），撞键的合并（[MerchantMemoryRekey]）。
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `pending` ADD COLUMN `card` TEXT")
                db.execSQL("ALTER TABLE `raw_captures` ADD COLUMN `dismissed` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `card_accounts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sourceId` TEXT NOT NULL,
                        `card` TEXT NOT NULL,
                        `accountId` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_card_accounts_sourceId_card` ON `card_accounts` (`sourceId`, `card`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_card_accounts_accountId` ON `card_accounts` (`accountId`)")

                db.execSQL(
                    """
                    DELETE FROM `raw_captures`
                    WHERE `packageName` = ? AND (`title` IS NULL OR `title` != ?)
                      AND `id` NOT IN (SELECT `rawCaptureId` FROM `pending`)
                      AND `id` NOT IN (SELECT `rawCaptureId` FROM `transactions` WHERE `rawCaptureId` IS NOT NULL)
                    """.trimIndent(),
                    arrayOf<Any>(WECHAT_PACKAGE, WECHAT_PAY_TITLE),
                )

                rekeyMerchantMemories(db)
            }
        }

        /**
         * v3 → v4（只做加法）：
         * 1. 新表 exchange_rates（联网取的欧洲央行汇率 + 手填汇率）；
         * 2. categories 加 icon（自选图标）。
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exchange_rates` (
                        `date` TEXT NOT NULL,
                        `base` TEXT NOT NULL,
                        `quote` TEXT NOT NULL,
                        `rate` TEXT NOT NULL,
                        `isManual` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`date`, `base`, `quote`, `isManual`)
                    )
                    """.trimIndent()
                )
                db.execSQL("ALTER TABLE `categories` ADD COLUMN `icon` TEXT")
            }
        }

        /**
         * v4 → v5（只做加法）：transactions 加冲减字段 offsetOfId（冲减哪笔支出）、offsetMinor（冲减多少）和索引。
         * 不加外键（要重建整张表）：删支出时由 Repository 把指向它的冲减清掉。
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `offsetOfId` INTEGER")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `offsetMinor` INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_offsetOfId` ON `transactions` (`offsetOfId`)")
            }
        }

        /**
         * v5 → v6（只做加法）：transactions 加 accountAmountMinor（外币支出 / 收入时账户实际扣款或入账，按账户币种）。
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `accountAmountMinor` INTEGER")
            }
        }

        private fun rekeyMerchantMemories(db: SupportSQLiteDatabase) {
            val rows = mutableListOf<MerchantMemory>()
            db.query("SELECT `id`, `merchantKey`, `sourceId`, `categoryId`, `accountId`, `hitCount`, `updatedAt` FROM `merchant_memories`").use { c ->
                while (c.moveToNext()) {
                    rows += MerchantMemory(
                        id = c.getLong(0),
                        merchantKey = c.getString(1),
                        sourceId = c.getString(2),
                        categoryId = if (c.isNull(3)) null else c.getLong(3),
                        accountId = if (c.isNull(4)) null else c.getLong(4),
                        hitCount = c.getInt(5),
                        updatedAt = c.getLong(6),
                    )
                }
            }
            val plan = MerchantMemoryRekey.plan(rows)
            // 先删被合并掉的，再改键，免得改键时撞上唯一索引
            plan.delete.forEach { db.execSQL("DELETE FROM `merchant_memories` WHERE `id` = ?", arrayOf<Any>(it)) }
            plan.update.forEach { m ->
                db.execSQL(
                    "UPDATE `merchant_memories` SET `merchantKey` = ?, `categoryId` = ?, `accountId` = ?, `hitCount` = ? WHERE `id` = ?",
                    arrayOf<Any?>(m.merchantKey, m.categoryId, m.accountId, m.hitCount, m.id),
                )
            }
        }

        fun open(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "veksel.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build()
    }
}
