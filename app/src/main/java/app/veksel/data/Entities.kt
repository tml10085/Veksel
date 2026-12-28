package app.veksel.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** 支出 / 收入。金额字段一律是正数，方向看这个。 */
enum class TxKind { EXPENSE, INCOME }

/** 交易从哪来 */
enum class TxOrigin { MANUAL, NOTIFICATION, IMPORT }

@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** 币种代码。账户有交易之后不能再改（Repository 里检查）。 */
    val currency: String,
    val initialBalanceMinor: Long = 0,
    /** 绑定的来源（规则 id，逗号分隔，例如 "revolut,googlewallet"）：确认通知时默认记到这个账户 */
    val sourceIds: String = "",
    val archived: Boolean = false,
    val sortOrder: Int = 0,
) {
    fun sources(): Set<String> = sourceIds.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}

/** 两级分类：parentId 为空的是一级分类 */
@Entity(
    tableName = "categories",
    indices = [Index("parentId")],
)
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: TxKind,
    val parentId: Long? = null,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
)

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(entity = Account::class, parentColumns = ["id"], childColumns = ["accountId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("accountId"), Index("categoryId"), Index("occurredAt"), Index("rawCaptureId")],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: TxKind,
    /** 金额（最小单位，正数），币种见 [currency] */
    val amountMinor: Long,
    val currency: String,
    /**
     * 记账时 1 单位 [currency] 折合多少主币种（十进制字符串）。阶段 2 开始填写；
     * 记下当时的汇率，历史数据不随汇率变化。
     */
    val rateToBase: String? = null,
    /** [rateToBase] 对应的主币种 */
    val baseCurrency: String? = null,
    val accountId: Long,
    val categoryId: Long? = null,
    val merchant: String? = null,
    val note: String? = null,
    val occurredAt: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val origin: TxOrigin = TxOrigin.MANUAL,
    /** 来自通知时：原始通知的 id */
    val rawCaptureId: Long? = null,
    /** 来自通知时：规则来源 id 和版本 */
    val sourceId: String? = null,
    val ruleVersion: Int? = null,
)

enum class CaptureStatus {
    /** 解析出交易，已进待确认 */
    PARSED,
    /** 规则明确说不是交易（ignoreIf） */
    IGNORED,
    /** 白名单里的 app，但没有规则匹配 */
    NO_MATCH,
    /** 规则匹配了，但金额或币种读不出来 */
    FAILED,
    /** 调试模式下记录的其他 app 的通知 */
    UNWATCHED,
}

/** 收到的通知原文。每条都留着，方便排查和改了规则以后重新解析。 */
@Entity(
    tableName = "raw_captures",
    indices = [Index("receivedAt"), Index("packageName")],
)
data class RawCapture(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    /** StatusBarNotification.key：同一条通知被更新时 key 不变 */
    val notificationKey: String,
    val title: String?,
    val text: String?,
    val bigText: String?,
    val subText: String?,
    /** 通知自己的时间（Notification.when / postTime） */
    val postedAt: Long,
    val receivedAt: Long,
    val status: CaptureStatus,
    val sourceId: String? = null,
    /** 匹配到的规则 id，或者失败原因 */
    val detail: String? = null,
)

enum class PendingStatus { PENDING, CONFIRMED, DISMISSED }

/** 从通知识别出来、等用户确认的交易 */
@Entity(
    tableName = "pending",
    foreignKeys = [
        ForeignKey(entity = RawCapture::class, parentColumns = ["id"], childColumns = ["rawCaptureId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("rawCaptureId"), Index("status"), Index("occurredAt")],
)
data class PendingTransaction(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rawCaptureId: Long,
    val sourceId: String,
    val patternId: String,
    val ruleVersion: Int,
    val kind: TxKind,
    val amountMinor: Long,
    val currency: String,
    val merchant: String?,
    val occurredAt: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val status: PendingStatus = PendingStatus.PENDING,
    /** 可能和这笔已入账的交易重复（同金额同币种，几分钟内） */
    val possibleDuplicateTxId: Long? = null,
    /** 可能和这条待确认重复 */
    val possibleDuplicatePendingId: Long? = null,
    /** 确认后生成的交易 */
    val transactionId: Long? = null,
)

/** 交易列表用：带上账户名和分类名 */
data class TransactionRow(
    val id: Long,
    val kind: TxKind,
    val amountMinor: Long,
    val currency: String,
    val merchant: String?,
    val note: String?,
    val occurredAt: Long,
    val origin: TxOrigin,
    val accountName: String,
    val categoryName: String?,
)
