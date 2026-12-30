package app.veksel.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE archived = 0 ORDER BY sortOrder, id")
    fun observeActive(): Flow<List<Account>>

    @Query("SELECT * FROM accounts WHERE archived = 0 ORDER BY sortOrder, id")
    suspend fun active(): List<Account>

    @Query("SELECT * FROM accounts ORDER BY archived, sortOrder, id")
    fun observeAll(): Flow<List<Account>>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun get(id: Long): Account?

    @Insert suspend fun insert(a: Account): Long
    @Update suspend fun update(a: Account)

    @Query("SELECT COUNT(*) FROM transactions WHERE accountId = :id OR toAccountId = :id")
    suspend fun transactionCount(id: Long): Int

    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun count(): Int

    @Query("SELECT * FROM accounts ORDER BY id")
    suspend fun all(): List<Account>

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun delete(id: Long)

    /** 只给「替换恢复」用：先删完引用它的交易、记忆 */
    @Query("DELETE FROM accounts")
    suspend fun deleteAll()

    /**
     * 各账户余额：
     * - 支出 / 转出扣减 [TransactionEntity.amountMinor]；余额调整按自带的正负号加；收入增加 [TransactionEntity.amountMinor]；
     *   外币支出 / 收入按 [TransactionEntity.accountAmountMinor]（账户实际扣款 / 入账）算，没填的不算进余额，计入 otherCurrencyCount；
     * - 作为转账目标账户（[TransactionEntity.toAccountId]）时，增加 [TransactionEntity.toAmountMinor]（同币种未填时取 amountMinor）。
     */
    @Query(
        """
        SELECT a.id AS accountId,
               a.initialBalanceMinor
                 + COALESCE((
                     SELECT SUM(CASE WHEN t.kind IN ('INCOME', 'ADJUST') THEN 1 ELSE -1 END
                                * (CASE WHEN t.currency = a.currency THEN t.amountMinor ELSE t.accountAmountMinor END))
                     FROM transactions t
                     WHERE t.accountId = a.id
                       AND (t.currency = a.currency OR (t.kind IN ('EXPENSE', 'INCOME') AND t.accountAmountMinor IS NOT NULL))
                   ), 0)
                 + COALESCE((
                     SELECT SUM(COALESCE(t.toAmountMinor, t.amountMinor))
                     FROM transactions t
                     WHERE t.kind = 'TRANSFER' AND t.toAccountId = a.id
                       AND (t.toAmountMinor IS NOT NULL OR t.currency = a.currency)
                   ), 0) AS balanceMinor,
               (SELECT COUNT(*) FROM transactions t2 WHERE t2.accountId = a.id AND t2.currency != a.currency
                  AND NOT (t2.kind IN ('EXPENSE', 'INCOME') AND t2.accountAmountMinor IS NOT NULL)) AS otherCurrencyCount
        FROM accounts a
        """
    )
    fun observeBalances(): Flow<List<AccountBalance>>
}

data class KindTotal(val kind: TxKind, val currency: String, val totalMinor: Long)

data class FxLegCurrencies(val occurredAt: Long, val currency: String, val otherCurrency: String)

data class AccountBalance(val accountId: Long, val balanceMinor: Long, val otherCurrencyCount: Int)

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE archived = 0 ORDER BY kind, parentId IS NOT NULL, sortOrder, id")
    fun observeActive(): Flow<List<Category>>

    @Query("SELECT * FROM categories WHERE archived = 0 ORDER BY kind, parentId IS NOT NULL, sortOrder, id")
    suspend fun active(): List<Category>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun get(id: Long): Category?

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    @Query("SELECT * FROM categories ORDER BY id")
    suspend fun all(): List<Category>

    /** 分类管理页和统计用：包括归档的 */
    @Query("SELECT * FROM categories ORDER BY kind, parentId IS NOT NULL, sortOrder, id")
    fun observeAll(): Flow<List<Category>>

    @Query("SELECT COUNT(*) FROM transactions WHERE categoryId = :id")
    suspend fun transactionCount(id: Long): Int

    @Query("SELECT COUNT(*) FROM categories WHERE parentId = :id")
    suspend fun childCount(id: Long): Int

    @Insert suspend fun insert(c: Category): Long
    @Update suspend fun update(c: Category)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM categories")
    suspend fun deleteAll()
}

@Dao
interface ExchangeRateDao {
    @Query("SELECT * FROM exchange_rates")
    suspend fun all(): List<ExchangeRate>

    /** 联网汇率某段日期的，加上全部手动汇率（存交易时查当天前后几天用） */
    @Query("SELECT * FROM exchange_rates WHERE isManual = 1 OR (date >= :from AND date <= :to)")
    suspend fun around(from: String, to: String): List<ExchangeRate>

    @Query("SELECT * FROM exchange_rates WHERE isManual = 1 ORDER BY base, quote, date DESC")
    fun observeManual(): Flow<List<ExchangeRate>>

    @Query("SELECT MAX(date) FROM exchange_rates WHERE isManual = 0")
    fun observeLatestFetchedDate(): Flow<String?>

    @Query("SELECT COUNT(*) FROM exchange_rates WHERE isManual = 0")
    suspend fun fetchedCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rates: List<ExchangeRate>)

    @Query("DELETE FROM exchange_rates WHERE isManual = 1 AND date = :date AND base = :base AND quote = :quote")
    suspend fun deleteManual(date: String, base: String, quote: String)

    @Query("DELETE FROM exchange_rates WHERE isManual = 1")
    suspend fun deleteAllManual()
}

@Dao
interface TransactionDao {
    @Query(
        """
        SELECT t.id, t.kind, t.amountMinor, t.currency,
               t.toAccountId, a2.name AS toAccountName, a2.currency AS toAccountCurrency, t.toAmountMinor,
               t.accountAmountMinor, a.currency AS accountCurrency,
               t.merchant, t.note, t.occurredAt, t.origin,
               a.name AS accountName, c.name AS categoryName,
               t.accountId, t.categoryId, t.rateToBase, t.baseCurrency, c.icon AS categoryIcon,
               t.offsetOfId, COALESCE(te.merchant, tc.name) AS offsetTargetName,
               COALESCE((SELECT SUM(o.offsetMinor) FROM transactions o WHERE o.offsetOfId = t.id), 0) AS offsetTotalMinor
        FROM transactions t
        JOIN accounts a ON a.id = t.accountId
        LEFT JOIN accounts a2 ON a2.id = t.toAccountId
        LEFT JOIN categories c ON c.id = t.categoryId
        LEFT JOIN transactions te ON te.id = t.offsetOfId
        LEFT JOIN categories tc ON tc.id = te.categoryId
        ORDER BY t.occurredAt DESC, t.id DESC
        LIMIT :limit
        """
    )
    fun observeRows(limit: Int): Flow<List<TransactionRow>>

    /** 某段时间（如一个月）的流水，新的在前 */
    @Query(
        """
        SELECT t.id, t.kind, t.amountMinor, t.currency,
               t.toAccountId, a2.name AS toAccountName, a2.currency AS toAccountCurrency, t.toAmountMinor,
               t.accountAmountMinor, a.currency AS accountCurrency,
               t.merchant, t.note, t.occurredAt, t.origin,
               a.name AS accountName, c.name AS categoryName,
               t.accountId, t.categoryId, t.rateToBase, t.baseCurrency, c.icon AS categoryIcon,
               t.offsetOfId, COALESCE(te.merchant, tc.name) AS offsetTargetName,
               COALESCE((SELECT SUM(o.offsetMinor) FROM transactions o WHERE o.offsetOfId = t.id), 0) AS offsetTotalMinor
        FROM transactions t
        JOIN accounts a ON a.id = t.accountId
        LEFT JOIN accounts a2 ON a2.id = t.toAccountId
        LEFT JOIN categories c ON c.id = t.categoryId
        LEFT JOIN transactions te ON te.id = t.offsetOfId
        LEFT JOIN categories tc ON tc.id = te.categoryId
        WHERE t.occurredAt >= :from AND t.occurredAt < :to
        ORDER BY t.occurredAt DESC, t.id DESC
        """
    )
    fun observeRowsBetween(from: Long, to: Long): Flow<List<TransactionRow>>

    /**
     * 某段时间按类型和币种汇总的支出/收入（不含转账和余额调整，不折算汇率）。
     * 支出扣掉被冲减的部分；冲减用的收入不算（和 [statMinor] 同一个口径）。
     */
    @Query(
        """
        SELECT t.kind AS kind, t.currency AS currency,
               SUM(MAX(0, t.amountMinor - COALESCE((SELECT SUM(o.offsetMinor) FROM transactions o WHERE o.offsetOfId = t.id), 0))) AS totalMinor
        FROM transactions t
        WHERE t.occurredAt >= :from AND t.occurredAt < :to AND t.kind IN ('EXPENSE', 'INCOME') AND t.offsetOfId IS NULL
        GROUP BY t.kind, t.currency
        """
    )
    fun observeTotals(from: Long, to: Long): Flow<List<KindTotal>>

    /** 冲减：选被冲减的支出用。一段时间里的支出，新的在前 */
    @Query(
        """
        SELECT t.id, t.kind, t.amountMinor, t.currency,
               t.toAccountId, a2.name AS toAccountName, a2.currency AS toAccountCurrency, t.toAmountMinor,
               t.accountAmountMinor, a.currency AS accountCurrency,
               t.merchant, t.note, t.occurredAt, t.origin,
               a.name AS accountName, c.name AS categoryName,
               t.accountId, t.categoryId, t.rateToBase, t.baseCurrency, c.icon AS categoryIcon,
               t.offsetOfId, NULL AS offsetTargetName,
               COALESCE((SELECT SUM(o.offsetMinor) FROM transactions o WHERE o.offsetOfId = t.id), 0) AS offsetTotalMinor
        FROM transactions t
        JOIN accounts a ON a.id = t.accountId
        LEFT JOIN accounts a2 ON a2.id = t.toAccountId
        LEFT JOIN categories c ON c.id = t.categoryId
        WHERE t.kind = 'EXPENSE' AND t.occurredAt >= :from AND t.occurredAt < :to
        ORDER BY t.occurredAt DESC, t.id DESC
        LIMIT 500
        """
    )
    suspend fun expensesBetween(from: Long, to: Long): List<TransactionRow>

    /** 一笔支出（带已冲减多少） */
    @Query(
        """
        SELECT t.id, t.kind, t.amountMinor, t.currency,
               t.toAccountId, a2.name AS toAccountName, a2.currency AS toAccountCurrency, t.toAmountMinor,
               t.accountAmountMinor, a.currency AS accountCurrency,
               t.merchant, t.note, t.occurredAt, t.origin,
               a.name AS accountName, c.name AS categoryName,
               t.accountId, t.categoryId, t.rateToBase, t.baseCurrency, c.icon AS categoryIcon,
               t.offsetOfId, NULL AS offsetTargetName,
               COALESCE((SELECT SUM(o.offsetMinor) FROM transactions o WHERE o.offsetOfId = t.id), 0) AS offsetTotalMinor
        FROM transactions t
        JOIN accounts a ON a.id = t.accountId
        LEFT JOIN accounts a2 ON a2.id = t.toAccountId
        LEFT JOIN categories c ON c.id = t.categoryId
        WHERE t.id = :id AND t.kind = 'EXPENSE'
        """
    )
    suspend fun expenseRow(id: Long): TransactionRow?

    /** 冲减了这笔支出的收入。这里的 offsetTotalMinor 是每笔冲减了多少（按支出的币种） */
    @Query(
        """
        SELECT t.id, t.kind, t.amountMinor, t.currency,
               t.toAccountId, a2.name AS toAccountName, a2.currency AS toAccountCurrency, t.toAmountMinor,
               t.accountAmountMinor, a.currency AS accountCurrency,
               t.merchant, t.note, t.occurredAt, t.origin,
               a.name AS accountName, c.name AS categoryName,
               t.accountId, t.categoryId, t.rateToBase, t.baseCurrency, c.icon AS categoryIcon,
               t.offsetOfId, NULL AS offsetTargetName, COALESCE(t.offsetMinor, 0) AS offsetTotalMinor
        FROM transactions t
        JOIN accounts a ON a.id = t.accountId
        LEFT JOIN accounts a2 ON a2.id = t.toAccountId
        LEFT JOIN categories c ON c.id = t.categoryId
        WHERE t.offsetOfId = :expenseId
        ORDER BY t.occurredAt, t.id
        """
    )
    fun observeOffsetsOf(expenseId: Long): Flow<List<TransactionRow>>

    /** 这笔支出已经被冲减了多少（不算 [excludeId] 这笔，改一笔冲减时用） */
    @Query("SELECT COALESCE(SUM(offsetMinor), 0) FROM transactions WHERE offsetOfId = :expenseId AND id != :excludeId")
    suspend fun offsetTotal(expenseId: Long, excludeId: Long): Long

    /** 支出删掉或改成别的类型时：冲减它的收入变回普通收入 */
    @Query("UPDATE transactions SET offsetOfId = NULL, offsetMinor = NULL WHERE offsetOfId = :expenseId")
    suspend fun clearOffsetsTo(expenseId: Long)

    @Query("UPDATE transactions SET offsetOfId = :target, offsetMinor = :minor WHERE id = :id")
    suspend fun setOffset(id: Long, target: Long?, minor: Long?)

    /** 涉及换汇的交易用到的两种币种和时间（取汇率时补上这些天的中间价，算换汇成本要用） */
    @Query(
        """
        SELECT t.occurredAt AS occurredAt, t.currency AS currency,
               CASE WHEN t.kind = 'TRANSFER' THEN a2.currency ELSE a.currency END AS otherCurrency
        FROM transactions t
        JOIN accounts a ON a.id = t.accountId
        LEFT JOIN accounts a2 ON a2.id = t.toAccountId
        WHERE (t.kind = 'TRANSFER' AND t.toAmountMinor IS NOT NULL AND a2.currency != t.currency)
           OR (t.kind IN ('EXPENSE', 'INCOME') AND t.accountAmountMinor IS NOT NULL AND a.currency != t.currency)
        """
    )
    suspend fun fxLegCurrencies(): List<FxLegCurrencies>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun get(id: Long): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE amountMinor = :amount AND currency = :currency AND occurredAt BETWEEN :from AND :to")
    suspend fun findSimilar(amount: Long, currency: String, from: Long, to: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions ORDER BY occurredAt, id")
    suspend fun all(): List<TransactionEntity>

    @Query("SELECT COUNT(*) FROM transactions")
    suspend fun count(): Int

    /** 还没折算到当前主币种的（没锁汇率、或者锁的是以前的主币种），同币种的不用管 */
    @Query("SELECT * FROM transactions WHERE currency != :base AND (rateToBase IS NULL OR baseCurrency IS NULL OR baseCurrency != :base)")
    suspend fun unlocked(base: String): List<TransactionEntity>

    @Query("SELECT COUNT(*) FROM transactions WHERE currency != :base AND (rateToBase IS NULL OR baseCurrency IS NULL OR baseCurrency != :base)")
    fun observeUnlockedCount(base: String): Flow<Int>

    @Query("SELECT DISTINCT currency FROM transactions")
    suspend fun currencies(): List<String>

    @Query("UPDATE transactions SET rateToBase = :rate, baseCurrency = :base WHERE id = :id")
    suspend fun setRate(id: Long, rate: String?, base: String?)

    @Insert suspend fun insert(t: TransactionEntity): Long
    @Update suspend fun update(t: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()
}

@Dao
interface MerchantMemoryDao {
    @Query("SELECT * FROM merchant_memories WHERE merchantKey = :key AND sourceId = :sourceId LIMIT 1")
    suspend fun findExact(key: String, sourceId: String): MerchantMemory?

    @Query("SELECT * FROM merchant_memories WHERE merchantKey = :key ORDER BY updatedAt DESC, id DESC")
    suspend fun findAllForMerchant(key: String): List<MerchantMemory>

    @Query("SELECT * FROM merchant_memories ORDER BY id")
    suspend fun all(): List<MerchantMemory>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(m: MerchantMemory): Long

    @Update
    suspend fun update(m: MerchantMemory)

    @Query("DELETE FROM merchant_memories")
    suspend fun deleteAll()
}

@Dao
interface CardAccountDao {
    @Query("SELECT * FROM card_accounts WHERE sourceId = :sourceId AND card = :card LIMIT 1")
    suspend fun find(sourceId: String, card: String): CardAccount?

    @Query("SELECT * FROM card_accounts WHERE accountId = :accountId ORDER BY sourceId, card")
    fun observeForAccount(accountId: Long): Flow<List<CardAccount>>

    @Query("SELECT * FROM card_accounts ORDER BY sourceId, card")
    suspend fun all(): List<CardAccount>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(c: CardAccount): Long

    @Query("DELETE FROM card_accounts WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM card_accounts")
    suspend fun deleteAll()
}

@Dao
interface RawCaptureDao {
    @Query("SELECT * FROM raw_captures ORDER BY receivedAt DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<RawCapture>>

    @Query("SELECT * FROM raw_captures WHERE id = :id")
    suspend fun get(id: Long): RawCapture?

    @Query("SELECT * FROM raw_captures WHERE id = :id")
    fun observe(id: Long): Flow<RawCapture?>

    /**
     * 同一条通知再次出现时用它跳过：同 key、同内容，并且是同一次推送（postedAt 相同，
     * 例如监听重连后扫描通知栏）或者在 [since] 之后收到过（app 更新通知但内容没变）。
     */
    @Query(
        """
        SELECT COUNT(*) FROM raw_captures
        WHERE packageName = :pkg AND notificationKey = :key
          AND (postedAt = :postedAt OR receivedAt >= :since)
          AND title IS :title AND text IS :text AND bigText IS :bigText
        """
    )
    suspend fun countSame(pkg: String, key: String, title: String?, text: String?, bigText: String?, postedAt: Long, since: Long): Int

    @Insert suspend fun insert(r: RawCapture): Long
    @Update suspend fun update(r: RawCapture)

    @Query("DELETE FROM raw_captures WHERE status = 'UNWATCHED'")
    suspend fun deleteUnwatched(): Int

    /**
     * 「没认出来的通知」：白名单 app 的通知，规则没匹配上（或匹配了但读不出金额），兜底也没猜出金额
     * （猜出来的已经进了待确认，有 pending 记录），用户也没点过「不用管」。
     */
    @Query(
        """
        SELECT * FROM raw_captures r
        WHERE r.status IN ('NO_MATCH', 'FAILED') AND r.sourceId IS NOT NULL AND r.dismissed = 0
          AND r.receivedAt >= :since
          AND NOT EXISTS (SELECT 1 FROM pending p WHERE p.rawCaptureId = r.id)
        ORDER BY r.receivedAt DESC, r.id DESC
        """
    )
    fun observeUnrecognized(since: Long): Flow<List<RawCapture>>

    @Query("UPDATE raw_captures SET dismissed = 1 WHERE id = :id")
    suspend fun dismiss(id: Long)

    @Query("DELETE FROM raw_captures WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface PendingDao {
    @Query("SELECT * FROM pending WHERE status = 'PENDING' ORDER BY occurredAt DESC, id DESC")
    fun observeOpen(): Flow<List<PendingTransaction>>

    @Query("SELECT COUNT(*) FROM pending WHERE status = 'PENDING'")
    fun observeOpenCount(): Flow<Int>

    @Query("SELECT * FROM pending WHERE id = :id")
    suspend fun get(id: Long): PendingTransaction?

    @Query("SELECT * FROM pending WHERE rawCaptureId = :rawId")
    suspend fun forCapture(rawId: Long): List<PendingTransaction>

    @Query("SELECT * FROM pending WHERE status = 'PENDING' AND amountMinor = :amount AND currency = :currency AND occurredAt BETWEEN :from AND :to")
    suspend fun findSimilarOpen(amount: Long, currency: String, from: Long, to: Long): List<PendingTransaction>

    @Query("SELECT * FROM pending ORDER BY id")
    suspend fun all(): List<PendingTransaction>

    @Insert suspend fun insert(p: PendingTransaction): Long

    @Query("DELETE FROM pending")
    suspend fun deleteAll()
    @Update suspend fun update(p: PendingTransaction)
}
