package app.veksel.data

import androidx.room.Dao
import androidx.room.Insert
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

    @Query("SELECT COUNT(*) FROM transactions WHERE accountId = :id")
    suspend fun transactionCount(id: Long): Int

    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun count(): Int

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun delete(id: Long)

    /** 各账户余额（只算同币种的交易；不同币种的交易要等阶段 2 的汇率折算） */
    @Query(
        """
        SELECT a.id AS accountId,
               a.initialBalanceMinor
                 + COALESCE(SUM(CASE WHEN t.kind = 'INCOME' THEN t.amountMinor ELSE -t.amountMinor END), 0) AS balanceMinor,
               (SELECT COUNT(*) FROM transactions t2 WHERE t2.accountId = a.id AND t2.currency != a.currency) AS otherCurrencyCount
        FROM accounts a
        LEFT JOIN transactions t ON t.accountId = a.id AND t.currency = a.currency
        GROUP BY a.id
        """
    )
    fun observeBalances(): Flow<List<AccountBalance>>
}

data class AccountBalance(val accountId: Long, val balanceMinor: Long, val otherCurrencyCount: Int)

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE archived = 0 ORDER BY kind, parentId IS NOT NULL, sortOrder, id")
    fun observeActive(): Flow<List<Category>>

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    @Insert suspend fun insert(c: Category): Long
}

@Dao
interface TransactionDao {
    @Query(
        """
        SELECT t.id, t.kind, t.amountMinor, t.currency, t.merchant, t.note, t.occurredAt, t.origin,
               a.name AS accountName, c.name AS categoryName
        FROM transactions t
        JOIN accounts a ON a.id = t.accountId
        LEFT JOIN categories c ON c.id = t.categoryId
        ORDER BY t.occurredAt DESC, t.id DESC
        LIMIT :limit
        """
    )
    fun observeRows(limit: Int): Flow<List<TransactionRow>>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun get(id: Long): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE amountMinor = :amount AND currency = :currency AND occurredAt BETWEEN :from AND :to")
    suspend fun findSimilar(amount: Long, currency: String, from: Long, to: Long): List<TransactionEntity>

    @Insert suspend fun insert(t: TransactionEntity): Long
    @Update suspend fun update(t: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun delete(id: Long)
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

    @Insert suspend fun insert(p: PendingTransaction): Long
    @Update suspend fun update(p: PendingTransaction)
}
