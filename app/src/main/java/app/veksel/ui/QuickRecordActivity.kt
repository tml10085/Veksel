package app.veksel.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import app.veksel.core.SchemeMode
import app.veksel.core.SchemeRequest
import app.veksel.core.SchemeRouter
import app.veksel.data.Account
import app.veksel.data.Category
import app.veksel.data.QuickDraft
import app.veksel.data.TransactionEntity
import app.veksel.data.TxKind
import app.veksel.data.TxOrigin
import app.veksel.vekselApp
import kotlinx.coroutines.launch
import java.math.BigDecimal

/**
 * 半透明底部弹窗速记 / 外部 Scheme 确认面板（无需 SYSTEM_ALERT_WINDOW 悬浮窗权限）：
 * - 从控制中心磁贴拉起：空白面板（自动恢复 30 分钟内未提交的草稿，记住上次选的账户）；
 * - 从 veksel://dialog 或 xxjz://api/dialog 拉起：预填金额/商户/账户/分类，点一下「记一笔」即入账并退回原应用。
 */
class QuickRecordActivity : ComponentActivity() {
    private var incomingUri by mutableStateOf<Uri?>(null)
    private var launchSeq by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        incomingUri = intent?.data
        setContent {
            VekselTheme {
                QuickRecordSheet(
                    uri = incomingUri,
                    launchSeq = launchSeq,
                    onDismiss = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingUri = intent.data
        launchSeq++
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
private fun QuickRecordSheet(uri: Uri?, launchSeq: Int, onDismiss: () -> Unit) {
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

    // 初始化：有 URI 参数时按 URI 预填，否则尝试恢复 30 分钟内的草稿或默认上次账户
    LaunchedEffect(launchSeq, accounts, categories) {
        if (accounts.isEmpty()) return@LaunchedEffect
        if (initializedSeq == launchSeq) return@LaunchedEffect
        skipDraftSave = false

        val req = parseIncomingUri(uri)
        if (req != null) {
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
                    categories.firstOrNull { it.kind == kind && it.name.equals(target, ignoreCase = true) }
                } ?: repo.suggestForMerchant(merchant, kind, req.sourceId, currency).category
                categoryId = matchedCategory?.id ?: 0L
                userPickedCategory = req.categoryName != null && matchedCategory != null
            }

            // veksel://create?silent=1 且参数齐全时直接静默入账
            val reqAmount = req.amount
            if (req.mode == SchemeMode.CREATE && uri?.getQueryParameter("silent") == "1" && reqAmount != null) {
                val minor = Money.toMinor(reqAmount, currency)
                if (minor != null && minor > 0L && (kind != TxKind.TRANSFER || toAccountId > 0L)) {
                    val toAcc = accounts.firstOrNull { it.id == toAccountId }
                    val cross = kind == TxKind.TRANSFER && toAcc != null && !toAcc.currency.equals(currency, ignoreCase = true)
                    val toMinor = if (!cross) minor else req.toAmount?.let { Money.toMinor(it, toAcc!!.currency) }
                    if (!cross || toMinor != null) {
                        skipDraftSave = true
                        repo.saveTransaction(
                            TransactionEntity(
                                kind = kind,
                                amountMinor = minor,
                                currency = currency,
                                accountId = accountId,
                                toAccountId = if (kind == TxKind.TRANSFER) toAccountId else null,
                                toAmountMinor = if (kind == TxKind.TRANSFER) toMinor else null,
                                categoryId = if (kind == TxKind.TRANSFER) null else categoryId.takeIf { it > 0L },
                                merchant = merchant.trim().ifEmpty { null },
                                note = note.trim().ifEmpty { null },
                                occurredAt = System.currentTimeMillis(),
                                origin = TxOrigin.QUICK_PANEL,
                                sourceId = req.sourceId,
                            )
                        )
                        repo.settings.lastQuickAccountId = accountId
                        Toast.makeText(context, "已记一笔：${Fmt.signed(kind, minor, currency)}", Toast.LENGTH_SHORT).show()
                        onDismiss()
                        return@LaunchedEffect
                    }
                }
            }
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
        if (!userPickedCategory && kind != TxKind.TRANSFER && merchant.isNotBlank()) {
            val suggested = repo.suggestForMerchant(merchant, kind, currency = currency)
            if (suggested.category != null) categoryId = suggested.category.id
        }
    }

    // 切后台、滑回桌面或收起面板时立即暂存未保存草稿（外部 URI 临时调用不覆盖手写草稿）
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (!skipDraftSave && uri == null) {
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.25f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 顶部：类型切换 + 草稿恢复提示 / 关闭
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = kind == TxKind.EXPENSE,
                        onClick = { kind = TxKind.EXPENSE; activeField = "FROM"; categoryId = 0; userPickedCategory = false },
                        label = { Text("支出") },
                    )
                    FilterChip(
                        selected = kind == TxKind.INCOME,
                        onClick = { kind = TxKind.INCOME; activeField = "FROM"; categoryId = 0; userPickedCategory = false },
                        label = { Text("收入") },
                    )
                    FilterChip(
                        selected = kind == TxKind.TRANSFER,
                        onClick = {
                            kind = TxKind.TRANSFER
                            fromAccount?.let { currency = it.currency }
                            if (toAccountId == 0L || toAccountId == accountId) {
                                toAccountId = accounts.firstOrNull { it.id != accountId }?.id ?: 0L
                            }
                        },
                        label = { Text("转账") },
                    )
                    Spacer(Modifier.weight(1f))
                    if (restoredFromDraft) {
                        TextButton(
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            onClick = {
                                amountExpr = ""
                                toAmountExpr = ""
                                merchant = ""
                                note = ""
                                categoryId = 0L
                                restoredFromDraft = false
                                repo.settings.clearQuickDraft()
                            },
                        ) { Text("清草稿") }
                    }
                    TextButton(
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        onClick = onDismiss,
                    ) { Text("收起") }
                }

                // 金额大字显示区
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { activeField = "FROM" },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = effectiveCurrency.ifBlank { "DKK" },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = amountExpr.ifEmpty { "0" },
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.End,
                            )
                        }
                        if (AmountExpr.hasOperator(amountExpr)) {
                            Text(
                                text = if (evaluatedMain != null) "= ${evaluatedMain.toPlainString()} $effectiveCurrency" else "等待输入下一个数字…",
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.End,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                // 一键横滑选账户（无需打开二级下拉框）
                AccountChipsRow(
                    label = if (kind == TxKind.TRANSFER) "转出" else "账户",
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
                        label = "转入",
                        accounts = accounts.filter { it.id != accountId },
                        selectedId = toAccountId,
                        onSelect = { a -> toAccountId = a.id; error = null },
                    )
                    if (isCrossCurrencyTransfer && toAccount != null) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { activeField = "TO" },
                            shape = RoundedCornerShape(12.dp),
                            color = if (activeField == "TO") {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("到账（${toAccount.currency}）", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    toAmountExpr.ifEmpty { "点此输入到账金额" },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (toAmountExpr.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            CategoryPicker(categories.filter { it.kind == kind }, categoryId) {
                                categoryId = it
                                userPickedCategory = true
                            }
                        }
                        OutlinedButton(onClick = { showDetails = !showDetails }) {
                            Text(if (showDetails) "收起备注" else "商户/备注")
                        }
                    }
                }

                if (showDetails || kind == TxKind.TRANSFER) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = merchant,
                            onValueChange = { merchant = it },
                            label = { Text(if (kind == TxKind.TRANSFER) "用途（如还花呗）" else "商户") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it },
                            label = { Text("备注") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                // 4x4 速记运算数字键盘
                val targetCur = if (activeField == "TO" && toAccount != null) toAccount.currency else effectiveCurrency
                val maxDecimals = Money.fractionDigits(targetCur.ifBlank { "DKK" })
                fun onKey(k: String) {
                    error = null
                    if (activeField == "TO" && isCrossCurrencyTransfer) {
                        toAmountExpr = AmountExpr.appendKey(toAmountExpr, k, maxDecimals)
                    } else {
                        amountExpr = AmountExpr.appendKey(amountExpr, k, maxDecimals)
                    }
                }

                QuickKeypad(
                    hasOperator = AmountExpr.hasOperator(if (activeField == "TO" && isCrossCurrencyTransfer) toAmountExpr else amountExpr),
                    onKey = ::onKey,
                    onEvaluate = {
                        if (activeField == "TO" && isCrossCurrencyTransfer) {
                            AmountExpr.evaluate(toAmountExpr)?.let { toAmountExpr = it.stripTrailingZeros().toPlainString() }
                                ?: run { error = "算式还没输完" }
                        } else {
                            AmountExpr.evaluate(amountExpr)?.let { amountExpr = it.stripTrailingZeros().toPlainString() }
                                ?: run { error = "算式还没输完" }
                        }
                    },
                    onSubmit = {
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
                            accounts.none { it.id == accountId } -> "请先选择账户"
                            !Money.isKnownCurrency(cur) -> "币种不对"
                            value == null -> "请输入正确的金额或算式"
                            value <= BigDecimal.ZERO -> "金额必须大于 0"
                            minor == null -> "$cur 最多 ${Money.fractionDigits(cur)} 位小数"
                            kind == TxKind.TRANSFER && (toAccount == null || toAccount.id == accountId) -> "请选择不同的转入账户"
                            isCrossCurrencyTransfer && targetMinor == null -> "请点「到账」输入 ${toAccount?.currency} 到账金额"
                            else -> null
                        }
                        if (error != null || minor == null) return@QuickKeypad

                        skipDraftSave = true
                        repo.settings.clearQuickDraft()
                        repo.settings.lastQuickAccountId = accountId

                        val req = parseIncomingUri(uri)
                        scope.launch {
                            repo.saveTransaction(
                                TransactionEntity(
                                    kind = kind,
                                    amountMinor = minor,
                                    currency = cur,
                                    accountId = accountId,
                                    toAccountId = if (kind == TxKind.TRANSFER) toAccountId else null,
                                    toAmountMinor = if (kind == TxKind.TRANSFER) targetMinor else null,
                                    categoryId = if (kind == TxKind.TRANSFER) null else categoryId.takeIf { it > 0L },
                                    merchant = merchant.trim().ifEmpty { null },
                                    note = note.trim().ifEmpty { null },
                                    occurredAt = System.currentTimeMillis(),
                                    origin = TxOrigin.QUICK_PANEL,
                                    sourceId = req?.sourceId,
                                )
                            )
                            val accName = fromAccount?.name.orEmpty()
                            Toast.makeText(
                                context,
                                "已记：${Fmt.signed(kind, minor, cur)}（$accName）",
                                Toast.LENGTH_SHORT,
                            ).show()
                            onDismiss()
                        }
                    },
                )
            }
        }
    }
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
        Text("$label：", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        accounts.forEach { a ->
            FilterChip(
                selected = a.id == selectedId,
                onClick = { onSelect(a) },
                label = { Text("${a.name} (${a.currency})") },
            )
        }
    }
}

@Composable
private fun QuickKeypad(
    hasOperator: Boolean,
    onKey: (String) -> Unit,
    onEvaluate: () -> Unit,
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
                    val label = if (k == "BACKSPACE") "⌫" else k
                    FilledTonalButton(
                        onClick = { onKey(k) },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(label, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalButton(
                onClick = { onKey("CLEAR") },
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(12.dp),
            ) { Text("C", style = MaterialTheme.typography.titleMedium) }
            FilledTonalButton(
                onClick = { onKey("0") },
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(12.dp),
            ) { Text("0", style = MaterialTheme.typography.titleMedium) }
            FilledTonalButton(
                onClick = { onKey(".") },
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(12.dp),
            ) { Text(".", style = MaterialTheme.typography.titleMedium) }
            Button(
                onClick = { if (hasOperator) onEvaluate() else onSubmit() },
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (hasOperator) "=" else "记一笔", style = MaterialTheme.typography.titleSmall)
            }
        }
        if (hasOperator) {
            Button(
                onClick = onSubmit,
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("直接按计算结果记一笔")
            }
        }
    }
}
