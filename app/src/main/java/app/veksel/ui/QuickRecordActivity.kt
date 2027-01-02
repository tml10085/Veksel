package app.veksel.ui

import app.veksel.tr

import android.app.Activity
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import java.util.Calendar
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.veksel.core.AmountExpr
import app.veksel.core.Money
import app.veksel.core.SchemeKind
import app.veksel.core.SchemeRequest
import app.veksel.core.SchemeRouter
import app.veksel.data.Account
import app.veksel.data.Category
import app.veksel.data.QuickDraft
import app.veksel.data.TransactionEntity
import app.veksel.data.TxKind
import app.veksel.data.TxOrigin
import app.veksel.data.PendingStatus
import app.veksel.data.needsReview
import app.veksel.vekselApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.math.BigDecimal

/**
 * 半透明底部弹窗速记 / 外部 Scheme 确认面板（无需 SYSTEM_ALERT_WINDOW 悬浮窗权限）：
 * - 从控制中心磁贴拉起：空白面板（自动恢复 30 分钟内未提交的草稿，记住上次选的账户）；
 * - 从 veksel://dialog 或 veksel://create 拉起：只预填金额/商户/账户/分类，用户点「记一笔」才入账，然后退回原应用。
 */
class QuickRecordActivity : ComponentActivity() {
    private var incomingUri by mutableStateOf<Uri?>(null)
    private var launchSeq by mutableIntStateOf(0)
    /** 截图识别带过来的时间（0 = 没有，用保存时的时间）和来源标记 */
    private var incomingTime by mutableLongStateOf(0L)
    private var fromScreenshot by mutableStateOf(false)
    /** 从确认通知的「修改」来：核对这条待确认交易（0 = 不是） */
    private var incomingPendingId by mutableLongStateOf(0L)

    private fun readExtras(i: Intent?) {
        incomingTime = i?.getLongExtra(EXTRA_OCCURRED_AT, 0L) ?: 0L
        fromScreenshot = i?.getBooleanExtra(EXTRA_FROM_SCREENSHOT, false) ?: false
        incomingPendingId = i?.getLongExtra(EXTRA_PENDING_ID, 0L) ?: 0L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        app.veksel.Lang.refresh(this)
        // 面板自己做进出动画，窗口不再叠加系统的打开/关闭动画（不然点遮罩后要多等一下）
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        incomingUri = intent?.data
        readExtras(intent)
        setContent {
            VekselTheme {
                QuickRecordSheet(
                    uri = incomingUri,
                    launchSeq = launchSeq,
                    occurredAt = incomingTime,
                    fromScreenshot = fromScreenshot,
                    pendingId = incomingPendingId,
                    onDismiss = { finish() },
                )
            }
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 34) overridePendingTransition(0, 0)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingUri = intent.data
        readExtras(intent)
        launchSeq++
    }

    companion object {
        const val EXTRA_OCCURRED_AT = "app.veksel.extra.OCCURRED_AT"
        const val EXTRA_FROM_SCREENSHOT = "app.veksel.extra.FROM_SCREENSHOT"
        const val EXTRA_PENDING_ID = "app.veksel.extra.PENDING_ID"

        /**
         * 确认通知的「修改」：打开面板核对一条待确认交易，点「记一笔」才入账。
         * 入口是 exported 的，别的 app 也能带这个 id 拉起，但一样只是显示给用户看、要用户自己点，不会直接写账。
         */
        fun editPending(context: android.content.Context, pendingId: Long): Intent =
            Intent(context, QuickRecordActivity::class.java)
                .setAction("app.veksel.EDIT_PENDING.$pendingId")
                .putExtra(EXTRA_PENDING_ID, pendingId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** 截图识别后打开速记面板预填（照样要用户点「记一笔」） */
        fun prefill(context: android.content.Context, uri: Uri, occurredAt: Long?, fromScreenshot: Boolean): Intent =
            Intent(Intent.ACTION_VIEW, uri, context, QuickRecordActivity::class.java)
                .putExtra(EXTRA_OCCURRED_AT, occurredAt ?: 0L)
                .putExtra(EXTRA_FROM_SCREENSHOT, fromScreenshot)
    }
}

private fun parseIncomingUri(uri: Uri?): SchemeRequest? {
    if (uri == null) return null
    val params = buildMap {
        for (name in uri.queryParameterNames) {
            put(name, uri.getQueryParameter(name))
        }
    }
    return SchemeRouter.parse(uri.scheme, uri.host, uri.path, params)
}

@Composable
private fun QuickRecordSheet(uri: Uri?, launchSeq: Int, occurredAt: Long, fromScreenshot: Boolean, pendingId: Long, onDismiss: () -> Unit) {
    // 面板显示状态：收起时先播放滑下动画，播完再 onDismiss（关掉窗口）
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val dismiss: () -> Unit = { shown.targetState = false }
    LaunchedEffect(shown.currentState, shown.isIdle) {
        if (shown.isIdle && !shown.currentState && !shown.targetState) onDismiss()
    }
    BackHandler { dismiss() }
    val context = LocalContext.current
    val repo = context.vekselApp.repo
    val scope = rememberCoroutineScope()

    val accounts by remember { repo.accounts.observeActive() }.collectAsState(initial = emptyList())
    val categories by remember { repo.categories.observeActive() }.collectAsState(initial = emptyList())

    var initializedSeq by rememberSaveable { mutableIntStateOf(-1) }
    var kind by rememberSaveable { mutableStateOf(TxKind.EXPENSE) }
    var amountExpr by rememberSaveable { mutableStateOf("") }
    var currency by rememberSaveable { mutableStateOf("") }
    var accountId by rememberSaveable { mutableLongStateOf(0L) }
    var toAccountId by rememberSaveable { mutableLongStateOf(0L) }
    var toAmountExpr by rememberSaveable { mutableStateOf("") }
    var activeField by rememberSaveable { mutableStateOf("FROM") } // FROM 或 TO（跨币种转账时切换键盘目标）
    var categoryId by rememberSaveable { mutableLongStateOf(0L) }
    var userPickedCategory by rememberSaveable { mutableStateOf(false) }
    var merchant by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var restoredFromDraft by rememberSaveable { mutableStateOf(false) }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var skipDraftSave by remember { mutableStateOf(false) }
    // 正在保存：连点「记一笔」时只记一笔
    var saving by remember { mutableStateOf(false) }
    // 手动改过的时间（0 = 没改：用带进来的时间，没有就用保存时的时间）
    var pickedTime by rememberSaveable { mutableLongStateOf(0L) }
    // 待确认交易的原始时间（核对模式）
    var pendingTime by rememberSaveable { mutableLongStateOf(0L) }
    val baseTime = if (pendingId > 0L) pendingTime else occurredAt
    // 核对模式显示用：来源、提示、原文（不存 saveable，重建后重新读）
    var pendingInfo by remember { mutableStateOf<PendingInfo?>(null) }
    LaunchedEffect(pendingId, launchSeq) {
        pendingInfo = if (pendingId > 0L) repo.pending.get(pendingId)?.let { p ->
            PendingInfo(
                source = repo.rules.sourceName(p.sourceId),
                needsReview = p.needsReview,
                duplicate = p.possibleDuplicateTxId != null || p.possibleDuplicatePendingId != null,
                newCard = p.card?.takeIf { repo.defaultAccountFor(p) == null },
                rawText = if (p.needsReview) repo.rawCaptures.get(p.rawCaptureId)?.text else null,
            )
        } else null
    }

    // 初始化：有 URI 参数时按 URI 预填，否则尝试恢复 30 分钟内的草稿或默认上次账户
    LaunchedEffect(launchSeq, accounts, categories) {
        if (accounts.isEmpty()) return@LaunchedEffect
        if (initializedSeq == launchSeq) return@LaunchedEffect
        skipDraftSave = false
        pickedTime = 0L
        pendingTime = 0L

        val req = parseIncomingUri(uri)
        val pendingTx = if (pendingId > 0L) repo.pending.get(pendingId) else null
        if (pendingId > 0L) {
            // 核对待确认交易：按识别结果预填；已经记过/忽略过的直接关掉
            if (pendingTx == null || pendingTx.status != PendingStatus.PENDING) {
                Toast.makeText(context, tr("这笔已经处理过了", "This one has already been handled"), Toast.LENGTH_SHORT).show()
                skipDraftSave = true
                initializedSeq = launchSeq
                dismiss()
                return@LaunchedEffect
            }
            restoredFromDraft = false
            kind = pendingTx.kind
            amountExpr = Money.fromMinor(pendingTx.amountMinor, pendingTx.currency).stripTrailingZeros().toPlainString()
            toAmountExpr = ""
            activeField = "FROM"
            currency = pendingTx.currency
            accountId = repo.defaultAccountFor(pendingTx)?.id ?: 0L
            toAccountId = accounts.firstOrNull { it.id != accountId }?.id ?: 0L
            categoryId = repo.defaultCategoryFor(pendingTx)?.id ?: 0L
            userPickedCategory = false
            merchant = pendingTx.merchant.orEmpty()
            note = ""
            showDetails = merchant.isNotBlank()
            pendingTime = pendingTx.occurredAt
        } else if (req != null) {
            restoredFromDraft = false
            kind = when (req.kind) {
                SchemeKind.EXPENSE -> TxKind.EXPENSE
                SchemeKind.INCOME -> TxKind.INCOME
                SchemeKind.TRANSFER -> TxKind.TRANSFER
            }
            amountExpr = req.amount?.stripTrailingZeros()?.toPlainString().orEmpty()
            toAmountExpr = req.toAmount?.stripTrailingZeros()?.toPlainString().orEmpty()
            merchant = req.merchant.orEmpty()
            note = req.note.orEmpty()
            showDetails = merchant.isNotBlank() || note.isNotBlank()

            val matchedAccount = req.accountName?.let { target ->
                accounts.firstOrNull { it.name.equals(target, ignoreCase = true) }
            } ?: req.sourceId?.let { src ->
                accounts.firstOrNull { src in it.sources() && (req.currency == null || it.currency == req.currency) }
                    ?: accounts.firstOrNull { src in it.sources() }
            } ?: req.currency?.let { cur ->
                accounts.firstOrNull { it.id == repo.settings.lastQuickAccountId && it.currency == cur }
                    ?: accounts.firstOrNull { it.currency == cur }
            } ?: accounts.firstOrNull { it.id == repo.settings.lastQuickAccountId } ?: accounts.first()

            accountId = matchedAccount.id
            currency = req.currency ?: matchedAccount.currency

            if (kind == TxKind.TRANSFER) {
                val matchedTo = req.toAccountName?.let { target ->
                    accounts.firstOrNull { it.id != accountId && it.name.equals(target, ignoreCase = true) }
                } ?: accounts.firstOrNull { it.id != accountId }
                toAccountId = matchedTo?.id ?: 0L
            } else {
                val matchedCategory = req.categoryName?.let { target ->
                    categories.firstOrNull { it.kind == kind && (it.name.equals(target, ignoreCase = true) || app.veksel.catName(it.name).equals(target, ignoreCase = true)) }
                } ?: repo.suggestForMerchant(merchant, kind, req.sourceId, currency).category
                categoryId = matchedCategory?.id ?: 0L
                userPickedCategory = req.categoryName != null && matchedCategory != null
            }
            // 外部拉起（dialog / create）一律只预填，必须由用户点「记一笔」才入账：
            // 这个入口是 exported + BROWSABLE，任何网页或 app 都能拉起，不能让它们直接写账。
        } else {
            val draft = repo.settings.loadQuickDraft()
            if (draft != null) {
                restoredFromDraft = true
                kind = draft.kind
                amountExpr = draft.amountExpr
                val acc = accounts.firstOrNull { it.id == draft.accountId }
                    ?: accounts.firstOrNull { it.id == repo.settings.lastQuickAccountId }
                    ?: accounts.first()
                accountId = acc.id
                currency = draft.currency.ifBlank { acc.currency }
                toAccountId = draft.toAccountId.takeIf { id -> accounts.any { it.id == id && it.id != accountId } }
                    ?: accounts.firstOrNull { it.id != accountId }?.id ?: 0L
                toAmountExpr = draft.toAmountExpr
                categoryId = draft.categoryId
                merchant = draft.merchant
                note = draft.note
                showDetails = merchant.isNotBlank() || note.isNotBlank()
            } else {
                restoredFromDraft = false
                val acc = accounts.firstOrNull { it.id == repo.settings.lastQuickAccountId } ?: accounts.first()
                accountId = acc.id
                currency = acc.currency
                toAccountId = accounts.firstOrNull { it.id != acc.id }?.id ?: 0L
            }
        }
        initializedSeq = launchSeq
    }

    // 输入商户时自动带出历史记忆分类
    LaunchedEffect(merchant, kind) {
        // 等输入停下 300ms 再查（LaunchedEffect 换 key 会取消上一次，相当于防抖）
        delay(MERCHANT_LOOKUP_DEBOUNCE_MILLIS)
        if (!userPickedCategory && kind != TxKind.TRANSFER && merchant.isNotBlank()) {
            val suggested = repo.suggestForMerchant(merchant, kind, currency = currency)
            if (suggested.category != null) categoryId = suggested.category.id
        }
    }

    // 切后台、滑回桌面或收起面板时立即暂存未保存草稿（外部 URI 临时调用不覆盖手写草稿）
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (!skipDraftSave && uri == null && pendingId <= 0L) {
            repo.settings.saveQuickDraft(
                QuickDraft(
                    kind = kind,
                    amountExpr = amountExpr,
                    currency = currency,
                    accountId = accountId,
                    toAccountId = toAccountId,
                    toAmountExpr = toAmountExpr,
                    categoryId = categoryId,
                    merchant = merchant,
                    note = note,
                    savedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    val fromAccount = accounts.firstOrNull { it.id == accountId }
    val toAccount = accounts.firstOrNull { it.id == toAccountId }
    val isCrossCurrencyTransfer = kind == TxKind.TRANSFER &&
        fromAccount != null && toAccount != null &&
        !fromAccount.currency.equals(toAccount.currency, ignoreCase = true)

    val effectiveCurrency = if (kind == TxKind.TRANSFER && fromAccount != null) fromAccount.currency else currency
    val evaluatedMain = AmountExpr.evaluate(amountExpr)

    val c = V.colors
    val crossTo = activeField == "TO" && isCrossCurrencyTransfer
    val targetCur = if (crossTo && toAccount != null) toAccount.currency else effectiveCurrency
    val maxDecimals = Money.fractionDigits(targetCur.ifBlank { "DKK" })

    fun onKey(k: String) {
        error = null
        if (crossTo) {
            toAmountExpr = AmountExpr.appendKey(toAmountExpr, k, maxDecimals)
        } else {
            amountExpr = AmountExpr.appendKey(amountExpr, k, maxDecimals)
        }
    }

    fun onEvaluate() {
        if (crossTo) {
            AmountExpr.evaluate(toAmountExpr)?.let { toAmountExpr = it.stripTrailingZeros().toPlainString() }
                ?: run { error = tr("算式还没输完", "The sum isn't finished") }
        } else {
            AmountExpr.evaluate(amountExpr)?.let { amountExpr = it.stripTrailingZeros().toPlainString() }
                ?: run { error = tr("算式还没输完", "The sum isn't finished") }
        }
    }

    fun submit() {
            if (saving) return
            val cur = effectiveCurrency.trim().uppercase()
            val value = AmountExpr.evaluate(amountExpr)
            val minor = value?.takeIf { it > BigDecimal.ZERO }?.let { Money.toMinor(it, cur) }
            val targetMinor = if (kind != TxKind.TRANSFER) {
                null
            } else if (!isCrossCurrencyTransfer) {
                minor
            } else {
                val toCur = toAccount?.currency.orEmpty()
                AmountExpr.evaluate(toAmountExpr)?.takeIf { it > BigDecimal.ZERO }?.let { Money.toMinor(it, toCur) }
            }

            error = when {
                accounts.none { it.id == accountId } -> tr("请先选择账户", "Please pick an account first")
                !Money.isKnownCurrency(cur) -> tr("币种不对", "Unknown currency")
                value == null -> tr("请输入正确的金额或算式", "Please enter a valid amount or sum")
                value <= BigDecimal.ZERO -> tr("金额必须大于 0", "Amount must be above 0")
                minor == null -> tr("$cur 最多 ${Money.fractionDigits(cur)} 位小数", "$cur allows at most ${Money.fractionDigits(cur)} decimals")
                kind == TxKind.TRANSFER && (toAccount == null || toAccount.id == accountId) -> tr("请选择不同的转入账户", "Please pick a different destination account")
                isCrossCurrencyTransfer && targetMinor == null -> tr("请点「到账」输入 ${toAccount?.currency} 到账金额", "Tap Received and enter the ${toAccount?.currency} amount")
                else -> null
            }
            if (error != null || minor == null) return

            saving = true
            val req = parseIncomingUri(uri)
            scope.launch {
                try {
                    val draft = TransactionEntity(
                        kind = kind,
                        amountMinor = minor,
                        currency = cur,
                        accountId = accountId,
                        toAccountId = if (kind == TxKind.TRANSFER) toAccountId else null,
                        toAmountMinor = if (kind == TxKind.TRANSFER) targetMinor else null,
                        categoryId = if (kind == TxKind.TRANSFER) null else categoryId.takeIf { it > 0L },
                        merchant = merchant.trim().ifEmpty { null },
                        note = note.trim().ifEmpty { null },
                        occurredAt = pickedTime.takeIf { it > 0L } ?: baseTime.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        origin = if (fromScreenshot) TxOrigin.SCREENSHOT_OCR else TxOrigin.QUICK_PANEL,
                        sourceId = req?.sourceId,
                    )
                    if (pendingId > 0L) {
                        // 待确认交易：按用户改过的内容入账（来源字段由 confirm 填），收掉通知
                        val p = repo.pending.get(pendingId)
                            ?: throw IllegalStateException(tr("这条待确认已经不在了", "This pending item no longer exists"))
                        repo.confirm(p, draft)
                        context.vekselApp.notifier.cancel(pendingId)
                    } else {
                        repo.saveTransaction(draft)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 没保存成功：留在面板上，草稿不清，可以改了再点
                    Log.e("QuickRecord", "保存失败", e)
                    error = tr("没保存成功：${e.message ?: e.javaClass.simpleName}", "Couldn't save: ${e.message ?: e.javaClass.simpleName}")
                    saving = false
                    return@launch
                }
                skipDraftSave = true
                if (pendingId <= 0L) {
                    repo.settings.clearQuickDraft()
                    repo.settings.lastQuickAccountId = accountId
                }
                val accName = app.veksel.accName(fromAccount?.name).orEmpty()
                Toast.makeText(
                    context,
                    tr("已记：${Fmt.signed(kind, minor, cur)}（$accName）", "Recorded: ${Fmt.signed(kind, minor, cur)} ($accName)"),
                    Toast.LENGTH_SHORT,
                ).show()
                dismiss()
            }
    }

    fun switchKind(k: TxKind) {
        if (k == kind) return
        kind = k
        if (k == TxKind.TRANSFER) {
            fromAccount?.let { currency = it.currency }
            if (toAccountId == 0L || toAccountId == accountId) {
                toAccountId = accounts.firstOrNull { it.id != accountId }?.id ?: 0L
            }
        } else {
            activeField = "FROM"
            categoryId = 0
            userPickedCategory = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 遮罩：淡入淡出；点一下收起面板
        AnimatedVisibility(shown, Modifier.fillMaxSize(), enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = dismiss,
                ),
            )
        }
        // 面板：从底部滑上来，收起时快速滑下去，滑完再关窗口（不等系统的窗口关闭动画）
        AnimatedVisibility(
            shown,
            Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            enter = slideInVertically(tween(240)) { it },
            exit = slideOutVertically(tween(170)) { it },
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .vSurface(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp), c.raised)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 拖动条
            Box(
                Modifier.align(Alignment.CenterHorizontally).size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp)).background(c.divider),
            )

            // 顶部：支出/收入/转账 + 清草稿 / 收起
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                VSegmented(
                    listOf(TxKind.EXPENSE to tr("支出", "Expense"), TxKind.INCOME to tr("收入", "Income"), TxKind.TRANSFER to tr("转账", "Transfer")),
                    kind, ::switchKind, Modifier.weight(1f),
                )
                if (restoredFromDraft) {
                    SmallTextButton(tr("清草稿", "Clear draft")) {
                        amountExpr = ""
                        toAmountExpr = ""
                        merchant = ""
                        note = ""
                        categoryId = 0L
                        restoredFromDraft = false
                        repo.settings.clearQuickDraft()
                    }
                }
                if (pendingId > 0L) {
                    SmallTextButton(tr("忽略", "Ignore")) {
                        skipDraftSave = true
                        scope.launch {
                            repo.dismiss(pendingId)
                            context.vekselApp.notifier.cancel(pendingId)
                            dismiss()
                        }
                    }
                }
                SmallTextButton(tr("收起", "Close"), dismiss)
            }

            // 核对待确认交易：来源和提示，需要冲减/账户实际扣款等再打开完整编辑页
            if (pendingId > 0L) {
                PendingBanner(pendingInfo) {
                    context.startActivity(
                        Intent(context, MainActivity::class.java)
                            .setAction("app.veksel.OPEN_PENDING.$pendingId")
                            .putExtra(MainActivity.EXTRA_PENDING_ID, pendingId)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    )
                    skipDraftSave = true
                    dismiss()
                }
            }

            // 金额大字：左边币种标签，右边金额，下面一行算式结果
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { activeField = "FROM" }
                    .background(if (isCrossCurrencyTransfer && activeField == "FROM") c.primarySoft else Color.Transparent)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        effectiveCurrency.ifBlank { "DKK" },
                        color = c.primary, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.primarySoft)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        amountExpr.ifEmpty { "0" },
                        color = if (amountExpr.isEmpty()) c.faint else amountColor(kind).takeIf { kind != TxKind.EXPENSE } ?: c.text,
                        // 位数多了字号跟着变小，不会撑出一行
                        fontSize = amountFontSize(amountExpr.length), fontWeight = FontWeight.Bold, style = Tnum, maxLines = 1,
                        letterSpacing = (-0.5).sp, textAlign = TextAlign.End,
                    )
                }
                if (AmountExpr.hasOperator(amountExpr)) {
                    Text(
                        if (evaluatedMain != null) "= ${evaluatedMain.toPlainString()} $effectiveCurrency" else tr("等待输入下一个数字…", "Waiting for the next number…"),
                        Modifier.fillMaxWidth(), color = c.faint, fontSize = 12.sp, style = Tnum, textAlign = TextAlign.End,
                    )
                }
            }

            // 时间：直接显示年月日和时分（带进来的时间，没有就是现在）；点日期或时间改
            val fixedTime = pickedTime.takeIf { it > 0L } ?: baseTime.takeIf { it > 0L }
            // 没有固定时间时跟着现在走，面板开久了也不会显示旧时间
            var nowTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(fixedTime == null) {
                while (fixedTime == null) { nowTick = System.currentTimeMillis(); delay(15_000) }
            }
            val shownTime = fixedTime ?: nowTick
            val ctx = LocalContext.current
            // 面板窗口是深色透明主题，弹窗主题跟着 app 的深浅色走
            val dlgTheme = if (c.dark) android.R.style.Theme_Material_Dialog else android.R.style.Theme_Material_Light_Dialog
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.bg)
                    .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text((if (fromScreenshot) tr("截图 · ", "Screenshot · ") else "") + tr("时间", "Time"), Modifier.weight(1f), color = c.muted, fontSize = 13.sp)
                TimeField(Fmt.dayWithYear(shownTime)) {
                    val base = shownTime
                    val cal = Calendar.getInstance().apply { timeInMillis = base }
                    DatePickerDialog(ctx, dlgTheme, { _, y, m, d ->
                        pickedTime = Calendar.getInstance().apply { timeInMillis = base; set(y, m, d) }.timeInMillis
                    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
                        datePicker.maxDate = System.currentTimeMillis()
                    }.show()
                }
                TimeField(Fmt.time(shownTime)) {
                    val base = shownTime
                    val cal = Calendar.getInstance().apply { timeInMillis = base }
                    TimePickerDialog(ctx, dlgTheme, { _, h, min ->
                        pickedTime = Calendar.getInstance().apply {
                            timeInMillis = base; set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, min); set(Calendar.SECOND, 0)
                        }.timeInMillis
                    }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
                }
            }
            if (fromScreenshot && occurredAt <= 0L && pickedTime <= 0L) {
                Text(tr("截图上没认出日期，默认记成现在；不是今天的请点日期改", "No date found on the screenshot, so it's set to now; tap the date if it wasn't today"), color = c.warnText, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 4.dp))
            }
            if (fromScreenshot && LastScreenshot.pages.isNotEmpty()) {
                Text(tr("认错了？复制识别结果为样本", "Wrong? Copy the recognition result as a sample"), color = c.faint, fontSize = 12.sp,
                    modifier = Modifier
                        .clickable { copySample(ctx, LastScreenshot.pages, LastScreenshot.found) }
                        .padding(horizontal = 4.dp, vertical = 2.dp))
            }

            // 账户：一排点一下就选
            AccountChipsRow(
                label = if (kind == TxKind.TRANSFER) tr("转出", "From") else tr("账户", "Account"),
                accounts = accounts,
                selectedId = accountId,
                onSelect = { a ->
                    accountId = a.id
                    currency = a.currency
                    error = null
                    if (kind == TxKind.TRANSFER && toAccountId == a.id) {
                        toAccountId = accounts.firstOrNull { it.id != a.id }?.id ?: 0L
                    }
                },
            )

            if (kind == TxKind.TRANSFER) {
                AccountChipsRow(
                    label = tr("转入", "To"),
                    accounts = accounts.filter { it.id != accountId },
                    selectedId = toAccountId,
                    onSelect = { a -> toAccountId = a.id; error = null },
                )
                if (isCrossCurrencyTransfer && toAccount != null) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (activeField == "TO") c.primarySoft else c.bg)
                            .clickable { activeField = "TO" }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tr("到账（${toAccount.currency}）", "Received (${toAccount.currency})"), Modifier.weight(1f), color = c.muted, fontSize = 13.sp)
                        Text(
                            toAmountExpr.ifEmpty { tr("点这里输入到账金额", "Tap to enter the amount received") },
                            color = if (toAmountExpr.isEmpty()) c.faint else c.text,
                            fontSize = if (toAmountExpr.isEmpty()) 13.sp else 18.sp,
                            fontWeight = FontWeight.SemiBold, style = Tnum,
                        )
                    }
                }
            } else {
                CategoryRows(categories.filter { it.kind == kind }, categoryId) {
                    categoryId = it
                    userPickedCategory = true
                }
            }

            if (kind != TxKind.TRANSFER) {
                SmallTextButton(if (showDetails) tr("收起商户/备注", "Hide merchant/note") else tr("＋ 商户/备注", "+ Merchant/note")) { showDetails = !showDetails }
            }

            if (showDetails || kind == TxKind.TRANSFER) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = merchant,
                        onValueChange = { merchant = it },
                        label = { Text(if (kind == TxKind.TRANSFER) tr("用途（如还花呗）", "Purpose (e.g. card repayment)") else tr("商户", "Merchant")) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text(tr("备注", "Note")) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }

            QuickKeypad(
                hasOperator = AmountExpr.hasOperator(if (crossTo) toAmountExpr else amountExpr),
                onKey = ::onKey,
                onEvaluate = ::onEvaluate,
                submitEnabled = !saving,
                onSubmit = ::submit,
            )
        }
        }
    }
}

/** 核对模式顶部要显示的东西 */
private class PendingInfo(
    val source: String,
    val needsReview: Boolean,
    val duplicate: Boolean,
    /** 还没记住账户的新卡 */
    val newCard: String?,
    /** 规则没认出时给用户看的通知原文 */
    val rawText: String?,
)

@Composable
private fun PendingBanner(info: PendingInfo?, onFullEdit: () -> Unit) {
    val c = V.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.bg)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr("核对这笔", "Check this payment") + (info?.source?.let { " · $it" } ?: ""),
                Modifier.weight(1f), color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
            SmallTextButton(tr("完整编辑", "Full edit"), onFullEdit)
        }
        if (info == null) return@Column
        if (info.needsReview) Text(tr("规则没认出这条通知，金额是从原文里找的，请核对", "No rule matched this notification; the amount was picked from the text, please check"), color = c.warnText, fontSize = 12.sp)
        info.newCard?.let { Text(tr("新卡 $it：选一次账户，以后自动记住", "New card $it: pick an account once; it's remembered after that"), color = c.warnText, fontSize = 12.sp) }
        if (info.duplicate) Text(tr("⚠ 可能和另一笔重复", "⚠ Possible duplicate"), color = c.warnText, fontSize = 12.sp)
        info.rawText?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = c.muted, fontSize = 12.sp, maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/** 时间行里可以点的日期/时分：主色数字，点了弹选择器 */
@Composable
private fun TimeField(text: String, onClick: () -> Unit) {
    Text(
        text, color = V.colors.primary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, style = Tnum, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
    )
}

/** 面板顶部的小文字按钮 */
@Composable
private fun SmallTextButton(label: String, onClick: () -> Unit) {
    Text(
        label, color = V.colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    )
}

/** 圆角药丸：选中是主色实心，没选中是浅灰底 */
@Composable
private fun Pill(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = V.colors
    val track = if (c.dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    Text(
        label,
        color = if (selected) c.onPrimary else c.text,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(if (selected) c.primary else track)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun AccountChipsRow(
    label: String,
    accounts: List<Account>,
    selectedId: Long,
    onSelect: (Account) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, color = V.colors.muted, fontSize = 12.sp, modifier = Modifier.padding(end = 2.dp))
        accounts.forEach { a ->
            Pill("${app.veksel.accName(a.name)} · ${a.currency}", a.id == selectedId) { onSelect(a) }
        }
    }
}

/**
 * 分类：第一排是一级分类图标，点一下就选上；选中的一级分类有二级分类时，第二排显示二级分类。
 * 再点一次已选中的分类取消选择（不分类）。
 */
@Composable
private fun CategoryRows(categories: List<Category>, selected: Long, onPick: (Long) -> Unit) {
    val c = V.colors
    val byId = categories.associateBy { it.id }
    val parents = categories.filter { it.parentId == null }
    val current = byId[selected]
    val selectedParent = current?.let { it.parentId ?: it.id }
    val children = selectedParent?.let { p -> categories.filter { it.parentId == p } }.orEmpty()

    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        parents.forEach { p ->
            val on = p.id == selectedParent
            Column(
                Modifier.width(56.dp).clip(RoundedCornerShape(12.dp))
                    .clickable { onPick(if (p.id == selected) 0L else p.id) }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.then(
                        if (on) Modifier.border(2.dp, c.primary, if (V.hyper) CircleShape else RoundedCornerShape(15.dp))
                        else Modifier,
                    ).padding(3.dp),
                ) {
                    CategoryIcon(p.kind, p.name, 38.dp, p.icon)
                }
                Text(
                    app.veksel.catName(p.name), fontSize = 11.sp, maxLines = 1,
                    color = if (on) c.text else c.muted,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
    if (children.isNotEmpty()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            children.forEach { ch ->
                Pill(app.veksel.catName(ch.name), ch.id == selected) { onPick(if (ch.id == selected) selectedParent!! else ch.id) }
            }
        }
    }
}

/** 键盘按键：数字浅灰，运算符主色淡底，「记一笔」主色实心 */
@Composable
private fun Key(
    label: String,
    modifier: Modifier,
    style: KeyStyle = KeyStyle.NUMBER,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = V.colors
    val track = if (c.dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.045f)
    val (bg, fg) = when (style) {
        KeyStyle.NUMBER -> track to c.text
        KeyStyle.OPERATOR -> c.primarySoft to c.primary
        KeyStyle.GO -> c.primary to c.onPrimary
    }
    // 按下时缩小一点 + 轻振动；「记一笔」用确认振动
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, tween(90), label = "key")
    val haptic = LocalHapticFeedback.current
    Box(
        modifier.height(50.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(if (V.hyper) 16.dp else 12.dp))
            .background(if (enabled) bg else bg.copy(alpha = bg.alpha * 0.5f))
            .clickable(interactionSource = source, indication = LocalIndication.current, enabled = enabled) {
                haptic.performHapticFeedback(if (style == KeyStyle.GO) HapticFeedbackType.Confirm else HapticFeedbackType.KeyboardTap)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, color = fg,
            fontSize = if (style == KeyStyle.GO && label.length > 1) 15.sp else 20.sp,
            fontWeight = if (style == KeyStyle.GO) FontWeight.Bold else FontWeight.SemiBold,
            style = Tnum,
        )
    }
}

private enum class KeyStyle { NUMBER, OPERATOR, GO }

/** 速记金额大字的字号：越长越小 */
private fun amountFontSize(length: Int) = when {
    length <= 9 -> 34.sp
    length <= 12 -> 28.sp
    length <= 15 -> 23.sp
    else -> 19.sp
}

@Composable
private fun QuickKeypad(
    hasOperator: Boolean,
    onKey: (String) -> Unit,
    onEvaluate: () -> Unit,
    submitEnabled: Boolean,
    onSubmit: () -> Unit,
) {
    val rows = listOf(
        listOf("7", "8", "9", "BACKSPACE"),
        listOf("4", "5", "6", "-"),
        listOf("1", "2", "3", "+"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { k ->
                    val op = k == "BACKSPACE" || k == "-" || k == "+"
                    Key(
                        if (k == "BACKSPACE") "⌫" else k,
                        Modifier.weight(1f),
                        if (op) KeyStyle.OPERATOR else KeyStyle.NUMBER,
                    ) { onKey(k) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Key("C", Modifier.weight(1f), KeyStyle.OPERATOR) { onKey("CLEAR") }
            Key("0", Modifier.weight(1f)) { onKey("0") }
            Key(".", Modifier.weight(1f)) { onKey(".") }
            Key(
                if (hasOperator) "=" else tr("记一笔", "Record"),
                Modifier.weight(1f),
                if (hasOperator) KeyStyle.OPERATOR else KeyStyle.GO,
                enabled = hasOperator || submitEnabled,
            ) { if (hasOperator) onEvaluate() else onSubmit() }
        }
        if (hasOperator) {
            Key(tr("直接按计算结果记一笔", "Record the result directly"), Modifier.fillMaxWidth(), KeyStyle.GO, enabled = submitEnabled, onClick = onSubmit)
        }
    }
}
