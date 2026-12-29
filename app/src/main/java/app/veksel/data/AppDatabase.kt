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
    ],
    version = 2,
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

        fun open(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "veksel.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
