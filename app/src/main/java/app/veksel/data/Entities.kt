package app.veksel.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.veksel.core.FallbackExtractor
import app.veksel.core.FxLeg

/**
 * 支出 / 收入 / 转账（含还花呗、还信用卡、跨币种换汇）/ 余额调整。金额字段一律是正数，方向看这个；
 * 唯一的例外是 [ADJUST]：校准余额时记的差额，金额带正负号（正的加到余额，负的扣掉），不算收支。
 */
enum class TxKind { EXPENSE, INCOME, TRANSFER, ADJUST }

/** 算不算收支（统计、月度汇总只看这两种；转账和余额调整都不算）。冲减用的收入另外排除，见 [TransactionRow.statMinor] */
val TxKind.isFlow: Boolean get() = this == TxKind.EXPENSE || this == TxKind.INCOME

/** 交易从哪来 */
enum class TxOrigin { MANUAL, NOTIFICATION, QUICK_PANEL, SCREENSHOT_OCR, IMPORT, RECURRING }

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
    /** 自选图标（一个 emoji）；空的话按名字找默认图标 */
    val icon: String? = null,
)

/**
 * 汇率：1 [base] = [rate] [quote]（十进制字符串），[date] 这天有效（yyyy-MM-dd）。
 * 联网取的是欧洲央行参考汇率（base 都是 EUR）；[isManual] 的是用户手填的。
 */
@Entity(tableName = "exchange_rates", primaryKeys = ["date", "base", "quote", "isManual"])
data class ExchangeRate(
    val date: String,
    val base: String,
    val quote: String,
    val rate: String,
    val isManual: Boolean,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(entity = Account::class, parentColumns = ["id"], childColumns = ["accountId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = Account::class, parentColumns = ["id"], childColumns = ["toAccountId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index("accountId"),
        Index("toAccountId"),
        Index("categoryId"),
        Index("occurredAt"),
        Index("rawCaptureId"),
        Index("offsetOfId"),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: TxKind,
    /** 金额（最小单位，正数），币种见 [currency]。转账时表示从 [accountId] 转出的金额。 */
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
    /** 转账/还款的目标账户（仅 [TxKind.TRANSFER] 使用） */
    val toAccountId: Long? = null,
    /** 转入目标账户的金额（最小单位，币种为目标账户币种；同币种转账时与 [amountMinor] 相同） */
    val toAmountMinor: Long? = null,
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
    /**
     * 冲减：这笔收入（退款、报销、别人还我的钱）冲减的是哪笔支出。只有 [TxKind.INCOME] 用。
     * 冲减用的收入不算收入，统计时从那笔支出里扣掉（扣在支出所在的月份和分类上）；账户余额照常加。
     */
    val offsetOfId: Long? = null,
    /** 冲减多少：按被冲减那笔支出的币种（最小单位，正数）。同币种时等于这笔收入的金额 */
    val offsetMinor: Long? = null,
    /**
     * 外币支出 / 收入：账户实际扣了（或入账）多少，按账户的币种（最小单位，正数）。
     * 只在 [TxKind.EXPENSE] / [TxKind.INCOME] 且交易币种和账户币种不同时用，其他情况是 null。
     * 填了才算进账户余额，并用来算换汇成本（见 [fxLeg]）。
     */
    val accountAmountMinor: Long? = null,
)

/**
 * 商户 → 分类 / 账户历史记忆：确认通知或手动记账后自动记录，下次遇到同一商户默认预选。
 * [sourceId] 无特定来源时存空串 ""（避免 SQLite UNIQUE 索引中 NULL 不判等的问题）。
 */
@Entity(
    tableName = "merchant_memories",
    foreignKeys = [
        ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = Account::class, parentColumns = ["id"], childColumns = ["accountId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["merchantKey", "sourceId"], unique = true),
        Index("categoryId"),
        Index("accountId"),
    ],
)
data class MerchantMemory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val merchantKey: String,
    val sourceId: String = "",
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val hitCount: Int = 1,
    val updatedAt: Long = System.currentTimeMillis(),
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
    /** 用户在「没认出来的通知」里点了「不用管」：不再出现在待确认页（调试页照常显示） */
    @ColumnInfo(defaultValue = "0")
    val dismissed: Boolean = false,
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
    /** 规则取出的付款卡（例如「Revolut Mastercard ••1234」），用来按卡记住账户，见 [CardAccount] */
    val card: String? = null,
)

/** 规则没认出来、靠兜底猜的金额：必须点开核对，不能直接「记一笔」（放在类外面，Room 不会把它当成列） */
val PendingTransaction.needsReview: Boolean get() = patternId == FallbackExtractor.PATTERN_ID

/**
 * 卡 → 账户记忆：一个钱包 app（例如 Google Wallet）里绑了多张卡时，记住每张卡记到哪个账户。
 * 第一次遇到一张卡要用户选一次账户，确认后自动记下。
 */
@Entity(
    tableName = "card_accounts",
    foreignKeys = [
        ForeignKey(entity = Account::class, parentColumns = ["id"], childColumns = ["accountId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["sourceId", "card"], unique = true), Index("accountId")],
)
data class CardAccount(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: String,
    val card: String,
    val accountId: Long,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** 交易列表用：带上账户名（含转账目标账户）和分类名 */
data class TransactionRow(
    val id: Long,
    val kind: TxKind,
    val amountMinor: Long,
    val currency: String,
    val toAccountId: Long?,
    val toAccountName: String?,
    val toAccountCurrency: String?,
    val toAmountMinor: Long?,
    val merchant: String?,
    val note: String?,
    val occurredAt: Long,
    val origin: TxOrigin,
    val accountName: String,
    val categoryName: String?,
    val accountId: Long,
    val categoryId: Long?,
    val rateToBase: String?,
    val baseCurrency: String?,
    val categoryIcon: String?,
    /** 这笔收入冲减的是哪笔支出 */
    val offsetOfId: Long? = null,
    /** 被冲减那笔支出的商户（没有商户时是分类名） */
    val offsetTargetName: String? = null,
    /** 这笔支出已经被冲减了多少（本币种），没被冲减是 0 */
    val offsetTotalMinor: Long = 0,
    /** 外币支出 / 收入时账户实际扣款或入账（账户币种），见 [TransactionEntity.accountAmountMinor] */
    val accountAmountMinor: Long? = null,
    /** 账户的币种 */
    val accountCurrency: String? = null,
)

/**
 * 这笔交易里的换汇（算换汇成本用）；不涉及换汇返回 null：
 * - 跨币种转账：付出转出金额，换到转入金额；
 * - 外币支出：付出账户实际扣款，换到交易金额；
 * - 外币收入：付出交易金额，换到账户实际入账。
 */
fun TransactionRow.fxLeg(): FxLeg? = when (kind) {
    TxKind.TRANSFER -> {
        val toCur = toAccountCurrency
        val toMinor = toAmountMinor
        if (toCur != null && toMinor != null && !toCur.equals(currency, ignoreCase = true)) FxLeg(amountMinor, currency, toMinor, toCur) else null
    }
    TxKind.EXPENSE, TxKind.INCOME -> {
        val accCur = accountCurrency
        val accMinor = accountAmountMinor
        if (accCur == null || accMinor == null || accCur.equals(currency, ignoreCase = true)) null
        else if (kind == TxKind.EXPENSE) FxLeg(accMinor, accCur, amountMinor, currency)
        else FxLeg(amountMinor, currency, accMinor, accCur)
    }
    TxKind.ADJUST -> null
}

/**
 * 统计口径的金额（原币种）：支出扣掉被冲减的部分（不会小于 0）；冲减用的收入不算收入；
 * 转账和余额调整不算（返回 null）。统计、月度汇总、日历、当日小计都用它。
 */
val TransactionRow.statMinor: Long? get() = when (kind) {
    TxKind.EXPENSE -> (amountMinor - offsetTotalMinor).coerceAtLeast(0)
    TxKind.INCOME -> if (offsetOfId == null) amountMinor else null
    TxKind.TRANSFER, TxKind.ADJUST -> null
}

/** 算不算进统计（见 [statMinor]） */
val TransactionRow.inStats: Boolean get() = statMinor != null

/**
 * 这笔交易让 [accountId] 这个账户的余额变了多少（账户币种，带正负号），和余额查询（AccountDao.observeBalances）同一套算法：
 * - 本账户付出的同币种支出 / 转出扣减，收入加，余额调整按自带的正负号加；
 * - 外币支出 / 收入按「账户实际扣款 / 入账」算，没填返回 null（不算进余额）；
 * - 转入本账户的加转入金额（同币种没填时取转出金额）。
 * 和这个账户无关的交易也返回 null。
 */
fun TransactionRow.balanceDelta(accountId: Long): Long? {
    if (this.accountId == accountId) {
        val sign = if (kind == TxKind.INCOME || kind == TxKind.ADJUST) 1 else -1
        val accCur = accountCurrency
        return when {
            accCur == null || currency == accCur -> sign * amountMinor
            (kind == TxKind.EXPENSE || kind == TxKind.INCOME) && accountAmountMinor != null -> sign * accountAmountMinor
            else -> null
        }
    }
    if (kind == TxKind.TRANSFER && toAccountId == accountId) {
        return toAmountMinor ?: amountMinor.takeIf { toAccountCurrency == null || currency == toAccountCurrency }
    }
    return null
}
