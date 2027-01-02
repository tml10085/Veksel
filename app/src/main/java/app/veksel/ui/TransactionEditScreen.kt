package app.veksel.ui

import app.veksel.tr

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.veksel.core.AmountExpr
import app.veksel.core.FxCost
import app.veksel.core.FxCostResult
import app.veksel.core.FxLeg
import app.veksel.core.Money
import app.veksel.data.Account
import app.veksel.data.Category
import app.veksel.data.PendingTransaction
import app.veksel.data.RawCapture
import app.veksel.data.TransactionEntity
import app.veksel.data.TransactionRow
import app.veksel.data.TxKind
import app.veksel.vekselApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.util.Calendar

/**
 * 记一笔 / 改一笔 / 核对一条待确认。
 * - txId > 0：修改已有交易
 * - pendingId > 0：从待确认来，保存即入账
 * - 都是 0：手动新建
 * - [openOffset]：一打开就弹出「选被冲减的支出」
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditScreen(txId: Long, pendingId: Long, openOffset: Boolean = false, onDone: () -> Unit) {
    val app = LocalContext.current.vekselApp
    val repo = app.repo
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val allAccounts by remember { repo.accounts.observeAll() }.collectAsState(initial = emptyList())
    val categories by remember { repo.categories.observeActive() }.collectAsState(initial = emptyList())

    // 表单字段（rememberSaveable：转屏不丢）
    var loaded by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf(TxKind.EXPENSE) }
    var amountText by rememberSaveable { mutableStateOf("") }
    var currency by rememberSaveable { mutableStateOf("") }
    var accountId by rememberSaveable { mutableLongStateOf(0L) }
    var toAccountId by rememberSaveable { mutableLongStateOf(0L) }
    var toAmountText by rememberSaveable { mutableStateOf("") }
    // 外币支出 / 收入：账户实际扣款或入账（账户币种），可以不填
    var accountAmountText by rememberSaveable { mutableStateOf("") }
    var categoryId by rememberSaveable { mutableLongStateOf(0L) }
    var userPickedCategory by rememberSaveable { mutableStateOf(false) }
    var merchant by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var time by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    // 冲减（只有收入用）：被冲减的支出 id；跨币种时冲减多少（那笔支出的币种）
    var offsetOfId by rememberSaveable { mutableLongStateOf(0L) }
    var offsetText by rememberSaveable { mutableStateOf("") }
    var pickOffset by rememberSaveable { mutableStateOf(false) }
    var offsetTarget by remember { mutableStateOf<TransactionRow?>(null) }

    var existing by remember { mutableStateOf<TransactionEntity?>(null) }
    var pending by remember { mutableStateOf<PendingTransaction?>(null) }
    var raw by remember { mutableStateOf<RawCapture?>(null) }
    var missing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    // 正在保存：连点「保存 / 记一笔」时只保存一次
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(txId, pendingId) {
        if (txId > 0) {
            val t = repo.transactions.get(txId) ?: run { missing = true; return@LaunchedEffect }
            existing = t
            t.rawCaptureId?.let { raw = repo.rawCaptures.get(it) }
            if (!loaded) {
                kind = t.kind
                amountText = Fmt.editable(t.amountMinor, t.currency)
                currency = t.currency
                accountId = t.accountId
                toAccountId = t.toAccountId ?: 0L
                val toAccCur = t.toAccountId?.let { repo.accounts.get(it)?.currency } ?: t.currency
                toAmountText = t.toAmountMinor?.let { Fmt.editable(it, toAccCur) }.orEmpty()
                val accCur = repo.accounts.get(t.accountId)?.currency ?: t.currency
                accountAmountText = t.accountAmountMinor?.let { Fmt.editable(it, accCur) }.orEmpty()
                categoryId = t.categoryId ?: 0L
                userPickedCategory = t.categoryId != null
                merchant = t.merchant.orEmpty()
                note = t.note.orEmpty()
                time = t.occurredAt
                offsetOfId = t.offsetOfId ?: 0L
                t.offsetOfId?.let { repo.offsetTarget(it) }?.let { e ->
                    if (!e.currency.equals(t.currency, ignoreCase = true)) offsetText = t.offsetMinor?.let { Fmt.editable(it, e.currency) }.orEmpty()
                }
            }
        } else if (pendingId > 0) {
            val p = repo.pending.get(pendingId) ?: run { missing = true; return@LaunchedEffect }
            pending = p
            raw = repo.rawCaptures.get(p.rawCaptureId)
            if (!loaded) {
                kind = p.kind
                amountText = Fmt.editable(p.amountMinor, p.currency)
                currency = p.currency
                accountId = repo.defaultAccountFor(p)?.id ?: 0L
                categoryId = repo.defaultCategoryFor(p)?.id ?: 0L
                merchant = p.merchant.orEmpty()
                time = p.occurredAt
                if (openOffset && p.kind == TxKind.INCOME) pickOffset = true
            }
        }
        loaded = true
    }

    LaunchedEffect(offsetOfId) {
        offsetTarget = if (offsetOfId > 0) repo.offsetTarget(offsetOfId) else null
    }
    // 这笔是被冲减过的支出：列出冲减它的收入
    val offsets by remember(txId) { repo.observeOffsetsOf(txId) }.collectAsState(initial = emptyList())

    // 新建时默认用第一个账户和它的币种
    LaunchedEffect(allAccounts, loaded) {
        val activeList = allAccounts.filter { !it.archived }
        val first = activeList.firstOrNull()
        if (loaded && accountId == 0L && txId == 0L && pendingId == 0L && first != null) {
            accountId = first.id
            if (currency.isEmpty()) currency = first.currency
        }
        if (loaded && kind == TxKind.TRANSFER && toAccountId == 0L) {
            toAccountId = activeList.firstOrNull { it.id != accountId }?.id ?: 0L
        }
    }

    // 新建或确认时，若用户还没手动挑分类，输入商户自动匹配历史记忆分类
    LaunchedEffect(merchant, kind, loaded) {
        delay(MERCHANT_LOOKUP_DEBOUNCE_MILLIS) // 等输入停下再查，相当于防抖
        if (loaded && txId == 0L && !userPickedCategory && kind != TxKind.TRANSFER && merchant.isNotBlank()) {
            val suggested = repo.suggestForMerchant(merchant, kind, pending?.sourceId, currency)
            if (suggested.category != null) categoryId = suggested.category.id
        }
    }

    // 可选账户：未归档的，加上这笔交易当前所在的账户（可能已归档）
    val accounts = allAccounts.filter { !it.archived || it.id == accountId || it.id == toAccountId }
    val fromAccount = accounts.firstOrNull { it.id == accountId }
    val toAccount = accounts.firstOrNull { it.id == toAccountId }
    val isCrossCurrencyTransfer = kind == TxKind.TRANSFER &&
        fromAccount != null && toAccount != null &&
        !fromAccount.currency.equals(toAccount.currency, ignoreCase = true)

    // 外币支出 / 收入：交易币种和账户币种不一样
    val isForeignFlow = (kind == TxKind.EXPENSE || kind == TxKind.INCOME) && fromAccount != null &&
        currency.isNotBlank() && !fromAccount.currency.equals(currency.trim(), ignoreCase = true)
    // 这笔里的换汇（边填边算换汇成本）
    val fxLeg: FxLeg? = when {
        isCrossCurrencyTransfer -> {
            val paid = minorOf(amountText, fromAccount!!.currency)
            val got = minorOf(toAmountText, toAccount!!.currency)
            if (paid != null && got != null) FxLeg(paid, fromAccount.currency, got, toAccount.currency) else null
        }
        isForeignFlow -> {
            val cur = currency.trim().uppercase()
            val tx = minorOf(amountText, cur)
            val acc = minorOf(accountAmountText, fromAccount!!.currency)
            if (tx == null || acc == null) null
            else if (kind == TxKind.EXPENSE) FxLeg(acc, fromAccount.currency, tx, cur)
            else FxLeg(tx, cur, acc, fromAccount.currency)
        }
        else -> null
    }
    var fxCheck by remember { mutableStateOf<Pair<FxLeg, FxCostResult?>?>(null) }
    LaunchedEffect(fxLeg, time) {
        if (fxLeg == null) return@LaunchedEffect
        delay(MERCHANT_LOOKUP_DEBOUNCE_MILLIS)
        fxCheck = fxLeg to repo.fxCostOf(fxLeg, time)
    }

    val title = when {
        txId > 0 -> tr("修改", "Edit")
        pendingId > 0 -> tr("确认这笔交易", "Confirm transaction")
        else -> tr("记一笔", "Record")
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = { IconButton(onClick = onDone) { Icon(VIcons.ChevronLeft, tr("返回", "Back"), Modifier.size(22.dp)) } },
            actions = {
                if (existing != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, tr("删除", "Delete")) }
            },
        )
    }) { padding ->
        if (missing) {
            Text(tr("找不到这条记录（可能已经删除）", "Entry not found (it may have been deleted)"), Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        // 余额调整不能当普通交易改：只看、可以删
        val adj = existing
        if (adj != null && adj.kind == TxKind.ADJUST) {
            Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("余额调整", "Balance adjustment"), style = MaterialTheme.typography.titleMedium)
                Text(Fmt.signed(adj.kind, adj.amountMinor, adj.currency), style = MaterialTheme.typography.headlineSmall)
                Text(Fmt.full(adj.occurredAt) + " · " + (app.veksel.accName(allAccounts.firstOrNull { it.id == adj.accountId }?.name) ?: ""),
                    style = MaterialTheme.typography.bodyMedium)
                Text(tr("校准账户余额时自动记的差额，不算支出也不算收入。不对的话删掉，再到账户里重新校准。", "The difference recorded when the account balance was adjusted; it's neither spending nor income. If it's wrong, delete it and adjust the account again."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }
        val p = pending
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (p != null && p.status.name != "PENDING") {
                Text(if (p.status.name == "CONFIRMED") tr("这笔已经入账了", "Already recorded") else tr("这笔已经忽略了", "Already ignored"),
                    color = MaterialTheme.colorScheme.error)
            }
            if (p != null && (p.possibleDuplicateTxId != null || p.possibleDuplicatePendingId != null)) {
                Text(tr("⚠ 可能和另一笔重复：同金额、同币种、时间相差 ${repo.settings.duplicateWindowMinutes} 分钟以内。确认不是同一笔再记。", "⚠ Possible duplicate: same amount and currency within ${repo.settings.duplicateWindowMinutes} minutes. Make sure it's not the same payment before recording."),
                    color = MaterialTheme.colorScheme.error)
            }
            raw?.let { RawPreview(it, repo.rules.sourceName(p?.sourceId ?: existing?.sourceId)) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = kind == TxKind.EXPENSE,
                    onClick = { kind = TxKind.EXPENSE; categoryId = 0; userPickedCategory = false },
                    label = { Text(tr("支出", "Expense")) },
                )
                FilterChip(
                    selected = kind == TxKind.INCOME,
                    onClick = { kind = TxKind.INCOME; categoryId = 0; userPickedCategory = false },
                    label = { Text(tr("收入", "Income")) },
                )
                FilterChip(
                    selected = kind == TxKind.TRANSFER,
                    onClick = {
                        kind = TxKind.TRANSFER
                        categoryId = 0
                        fromAccount?.let { currency = it.currency }
                        if (toAccountId == 0L || toAccountId == accountId) {
                            toAccountId = accounts.firstOrNull { it.id != accountId }?.id ?: 0L
                        }
                    },
                    label = { Text(tr("转账 / 还款", "Transfer")) },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = amountText, onValueChange = { amountText = it; error = null },
                    label = { Text(if (kind == TxKind.TRANSFER) tr("转出金额（支持加减，如 50-5）", "Amount sent") else tr("金额（支持加减，如 50-5）", "Amount")) },
                    singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                )
                OutlinedTextField(
                    value = currency,
                    onValueChange = { if (kind != TxKind.TRANSFER) { currency = it.uppercase().take(3); error = null } },
                    readOnly = kind == TxKind.TRANSFER,
                    label = { Text(tr("币种", "Currency")) }, singleLine = true, modifier = Modifier.weight(0.55f),
                )
            }

            if (AmountExpr.hasOperator(amountText)) {
                val evaluated = AmountExpr.evaluate(amountText)
                if (evaluated != null) {
                    Text("= ${evaluated.toPlainString()} ${currency.ifBlank { "" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary)
                }
            }

            if (kind != TxKind.TRANSFER) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("DKK", "CNY", "EUR").forEach { c ->
                        FilterChip(selected = currency == c, onClick = { currency = c }, label = { Text(c) })
                    }
                }
            }

            AccountPicker(
                labelPrefix = if (kind == TxKind.TRANSFER) tr("转出账户", "From account") else tr("账户", "Account"),
                accounts = accounts,
                selected = accountId,
            ) { a ->
                accountId = a.id
                if (kind == TxKind.TRANSFER || (txId == 0L && pendingId == 0L)) currency = a.currency
                if (kind == TxKind.TRANSFER && toAccountId == a.id) {
                    toAccountId = accounts.firstOrNull { it.id != a.id }?.id ?: 0L
                }
            }

            if (isForeignFlow) {
                val accCur = fromAccount!!.currency
                OutlinedTextField(
                    value = accountAmountText,
                    onValueChange = { accountAmountText = it; error = null },
                    label = { Text(if (kind == TxKind.EXPENSE) tr("账户实际扣款（$accCur，可不填）", "Amount charged to account ($accCur, optional)") else tr("账户实际入账（$accCur，可不填）", "Amount credited to account ($accCur, optional)")) },
                    supportingText = { Text(tr("账单或 app 里看到的 $accCur 金额。填了才算进账户余额，也能算出这笔的换汇成本", "The $accCur amount on your statement or in the app. Needed for the account balance and to work out the FX cost")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                )
            }

            if (kind == TxKind.TRANSFER) {
                AccountPicker(
                    labelPrefix = tr("转入账户", "To account"),
                    accounts = accounts.filter { it.id != accountId },
                    selected = toAccountId,
                ) { a ->
                    toAccountId = a.id
                }
                // 转入账户不能和转出账户相同：同一个账户里挪钱（例如余额宝转到余额）余额不变，不用记
                Text(
                    tr("转给自己同一个账户（例如余额宝转到支付宝余额）余额不变，不用记（待确认的点「忽略」，已经记了的删掉）；想把余额宝分开记，先在账户页加一个「余额宝」账户。转给别人的钱请选「支出」。", "Moving money within the same account doesn't change its balance, so there's nothing to record (ignore it if pending, delete it if recorded). To track a sub-account separately, add it as its own account first. Money sent to someone else is an Expense."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (isCrossCurrencyTransfer && toAccount != null) {
                    OutlinedTextField(
                        value = toAmountText,
                        onValueChange = { toAmountText = it; error = null },
                        label = { Text(tr("转入到账金额（${toAccount.currency}）", "Amount received (${toAccount.currency})")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                }
            } else if (!(kind == TxKind.INCOME && offsetOfId > 0)) {
                CategoryPicker(categories.filter { it.kind == kind }, categoryId) {
                    categoryId = it
                    userPickedCategory = true
                }
            }

            if (fxLeg != null) FxCostLine(fxLeg, fxCheck?.takeIf { it.first == fxLeg }?.let { it.second to true } ?: (null to false))

            if (kind == TxKind.INCOME) {
                OffsetSection(
                    target = offsetTarget.takeIf { offsetOfId > 0 },
                    incomeCurrency = currency.trim().uppercase(),
                    ownOffsetMinor = existing?.takeIf { it.offsetOfId == offsetOfId }?.offsetMinor ?: 0L,
                    offsetText = offsetText,
                    onOffsetText = { offsetText = it; error = null },
                    onPick = { pickOffset = true },
                    onClear = { offsetOfId = 0L; offsetText = "" },
                )
            }
            if (existing?.kind == TxKind.EXPENSE && kind == TxKind.EXPENSE && offsets.isNotEmpty()) {
                OffsetsOfExpense(existing!!, offsets)
            }

            OutlinedTextField(
                merchant,
                { merchant = it },
                label = { Text(if (kind == TxKind.TRANSFER) tr("标题 / 用途（可选，如还花呗）", "Title / purpose (optional, e.g. card repayment)") else tr("商户", "Merchant")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(note, { note = it }, label = { Text(tr("备注", "Note")) }, modifier = Modifier.fillMaxWidth())

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val c = Calendar.getInstance().apply { timeInMillis = time }
                    DatePickerDialog(context, { _, y, m, d ->
                        time = Calendar.getInstance().apply { timeInMillis = time; set(y, m, d) }.timeInMillis
                    }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
                }) { Text(Fmt.day(time)) }
                OutlinedButton(onClick = {
                    val c = Calendar.getInstance().apply { timeInMillis = time }
                    TimePickerDialog(context, { _, h, min ->
                        time = Calendar.getInstance().apply {
                            timeInMillis = time; set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, min)
                        }.timeInMillis
                    }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show()
                }) { Text(Fmt.time(time)) }
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (p != null && p.status.name == "PENDING") {
                    OutlinedButton(onClick = {
                        scope.launch { repo.dismiss(p.id); app.notifier.cancel(p.id); onDone() }
                    }, modifier = Modifier.weight(1f)) { Text(tr("忽略", "Ignore")) }
                }
                Button(
                    enabled = loaded && !saving && (p == null || p.status.name == "PENDING"),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (saving) return@Button
                        val cur = if (kind == TxKind.TRANSFER && fromAccount != null) fromAccount.currency else currency.trim().uppercase()
                        val amount = AmountExpr.evaluate(amountText)
                        val minor = amount?.takeIf { it > BigDecimal.ZERO }?.let { Money.toMinor(it, cur) }

                        val offsetOn = kind == TxKind.INCOME && offsetOfId > 0
                        val offsetCross = offsetOn && offsetTarget != null && !offsetTarget!!.currency.equals(cur, ignoreCase = true)
                        val offsetMinor: Long? = if (offsetCross) {
                            val oc = offsetTarget!!.currency
                            AmountExpr.evaluate(offsetText)?.takeIf { it > BigDecimal.ZERO }?.let { Money.toMinor(it, oc) }
                        } else null
                        val targetMinor: Long? = if (kind != TxKind.TRANSFER) {
                            null
                        } else if (!isCrossCurrencyTransfer) {
                            minor
                        } else {
                            val toCur = toAccount?.currency.orEmpty()
                            AmountExpr.evaluate(toAmountText)?.takeIf { it > BigDecimal.ZERO }?.let { Money.toMinor(it, toCur) }
                        }

                        val foreign = isForeignFlow && fromAccount != null && !fromAccount.currency.equals(cur, ignoreCase = true)
                        val accountAmountMinor: Long? = if (foreign) minorOf(accountAmountText, fromAccount!!.currency) else null
                        error = when {
                            !Money.isKnownCurrency(cur) -> tr("币种代码不对（例如 DKK、CNY）", "Unknown currency code (e.g. DKK, CNY)")
                            foreign && accountAmountText.isNotBlank() && accountAmountMinor == null ->
                                tr("账户实际${if (kind == TxKind.EXPENSE) "扣款" else "入账"}的格式不对（${fromAccount?.currency}）", "The amount ${if (kind == TxKind.EXPENSE) "charged" else "credited"} isn't valid (${fromAccount?.currency})")
                            amount == null -> tr("金额格式不对", "Not a valid amount")
                            amount <= BigDecimal.ZERO -> tr("金额必须大于 0", "Amount must be above 0")
                            minor == null -> tr("$cur 最多 ${Money.fractionDigits(cur)} 位小数", "$cur allows at most ${Money.fractionDigits(cur)} decimals")
                            accounts.none { it.id == accountId } -> tr("请选择账户", "Please pick an account")
                            kind == TxKind.TRANSFER && (toAccount == null || toAccount.id == accountId) -> tr("请选择不同的转入账户", "Please pick a different destination account")
                            isCrossCurrencyTransfer && targetMinor == null -> tr("请填写正确的跨币种转入金额（${toAccount?.currency}）", "Please enter a valid amount received (${toAccount?.currency})")
                            offsetCross && offsetMinor == null -> tr("请填冲减多少（${offsetTarget?.currency}）", "Please enter how much it offsets (${offsetTarget?.currency})")
                            else -> null
                        }
                        if (error != null || minor == null) return@Button
                        val draft = (existing ?: TransactionEntity(kind = kind, amountMinor = 0, currency = cur, accountId = 0, occurredAt = time))
                            .copy(
                                kind = kind,
                                amountMinor = minor,
                                currency = cur,
                                accountId = accountId,
                                toAccountId = if (kind == TxKind.TRANSFER) toAccountId else null,
                                toAmountMinor = if (kind == TxKind.TRANSFER) targetMinor else null,
                                categoryId = if (kind == TxKind.TRANSFER || offsetOn) null else categoryId.takeIf { it > 0 },
                                offsetOfId = if (offsetOn) offsetOfId else null,
                                offsetMinor = offsetMinor,
                                accountAmountMinor = accountAmountMinor,
                                merchant = merchant.trim().ifEmpty { null },
                                note = note.trim().ifEmpty { null },
                                occurredAt = time,
                            )
                        saving = true
                        scope.launch {
                            try {
                                if (p != null) {
                                    repo.confirm(p, draft)
                                    app.notifier.cancel(p.id)
                                } else repo.saveTransaction(draft)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                // 没保存成功：留在这一页，显示原因，可以改了再保存
                                Log.e("TransactionEdit", "保存失败", e)
                                error = tr("没保存成功：${e.message ?: e.javaClass.simpleName}", "Couldn't save: ${e.message ?: e.javaClass.simpleName}")
                                saving = false
                                return@launch
                            }
                            onDone()
                        }
                    },
                ) { Text(if (p != null) tr("记一笔", "Record") else tr("保存", "Save")) }
            }
        }
    }

    if (pickOffset) {
        OffsetPickerDialog(
            incomeAt = time,
            incomeMinor = AmountExpr.evaluate(amountText)?.takeIf { it > BigDecimal.ZERO }?.let { Money.toMinor(it, currency.trim().uppercase()) },
            incomeCurrency = currency.trim().uppercase(),
            onDismiss = { pickOffset = false },
        ) { e ->
            pickOffset = false
            kind = TxKind.INCOME
            offsetOfId = e.id
            offsetTarget = e
            error = null
            val cur = currency.trim().uppercase()
            if (!e.currency.equals(cur, ignoreCase = true)) {
                // 跨币种：按收入那天的汇率先换算一个参考值，可以改
                scope.launch {
                    val m = AmountExpr.evaluate(amountText)?.takeIf { it > BigDecimal.ZERO }?.let { Money.toMinor(it, cur) }
                    val s = m?.let { repo.suggestOffsetMinor(it, cur, time, e.currency) }
                    val left = e.amountMinor - e.offsetTotalMinor
                    offsetText = s?.coerceAtMost(left)?.let { Fmt.editable(it, e.currency) }.orEmpty()
                }
            } else offsetText = ""
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(if (offsets.isNotEmpty()) tr("删除这笔支出？冲减它的 ${offsets.size} 笔收入会变回普通收入", "Delete this expense? The ${offsets.size} income entries offsetting it become normal income") else tr("删除这笔交易？", "Delete this transaction?")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { repo.deleteTransaction(txId); onDone() }
                }) { Text(tr("删除", "Delete")) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("取消", "Cancel")) } },
        )
    }
}

@Composable
private fun RawPreview(raw: RawCapture, sourceName: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tr("$sourceName 的通知 · ${Fmt.full(raw.postedAt)}", "$sourceName notification · ${Fmt.full(raw.postedAt)}"), style = MaterialTheme.typography.labelMedium)
            raw.title?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            (raw.bigText ?: raw.text)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun AccountPicker(labelPrefix: String, accounts: List<Account>, selected: Long, onPick: (Account) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = accounts.firstOrNull { it.id == selected }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(current?.let { tr("$labelPrefix：${app.veksel.accName(it.name)}（${it.currency}）", "$labelPrefix: ${app.veksel.accName(it.name)} (${it.currency})") } ?: tr("选择$labelPrefix", "Choose $labelPrefix"))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            accounts.forEach { a ->
                DropdownMenuItem(text = { Text(tr("${app.veksel.accName(a.name)}（${a.currency}）", "${app.veksel.accName(a.name)} (${a.currency})")) }, onClick = { open = false; onPick(a) })
            }
        }
    }
}

@Composable
fun CategoryPicker(categories: List<Category>, selected: Long, onPick: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val byId = categories.associateBy { it.id }
    fun label(c: Category): String = c.parentId?.let { byId[it] }?.let { "${app.veksel.catName(it.name)} / ${app.veksel.catName(c.name)}" } ?: app.veksel.catName(c.name)
    val current = byId[selected]
    // 一级分类后面紧跟它的二级分类
    val ordered = categories.filter { it.parentId == null }.flatMap { parent ->
        listOf(parent) + categories.filter { it.parentId == parent.id }
    }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(current?.let { tr("分类：${label(it)}", "Category: ${label(it)}") } ?: tr("选择分类（可不选）", "Choose category (optional)"))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(tr("不分类", "No category")) }, onClick = { open = false; onPick(0) })
            ordered.forEach { c ->
                DropdownMenuItem(
                    text = { Text(if (c.parentId == null) app.veksel.catName(c.name) else "    ${app.veksel.catName(c.name)}") },
                    onClick = { open = false; onPick(c.id) },
                )
            }
        }
    }
}

/** 收入上的「冲减」：选了被冲减的支出以后，这笔不算收入，从那笔支出里扣掉 */
@Composable
private fun OffsetSection(
    target: TransactionRow?,
    incomeCurrency: String,
    ownOffsetMinor: Long,
    offsetText: String,
    onOffsetText: (String) -> Unit,
    onPick: () -> Unit,
    onClear: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (target == null) {
                Text(tr("是退款、报销，或者别人还我的钱？", "A refund, reimbursement or someone paying you back?"), style = MaterialTheme.typography.titleSmall)
                Text(tr("选上原来那笔支出：这笔就不算收入，改成从那笔支出里扣掉（扣在支出那个月、那个分类）。账户余额照常加。", "Pick the original expense: this then isn't income but is deducted from that expense (in its month and category). The account balance still goes up."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = onPick) { Text(tr("选被冲减的支出", "Pick the expense")) }
            } else {
                val name = target.merchant ?: app.veksel.catName(target.categoryName) ?: tr("支出", "Expense")
                // 还没冲减的：不算这笔自己原来冲减的部分
                val left = (target.amountMinor - target.offsetTotalMinor + ownOffsetMinor).coerceAtLeast(0)
                Text(tr("冲减：$name", "Offsets: $name"), style = MaterialTheme.typography.titleSmall)
                Text("${Fmt.day(target.occurredAt)} · ${app.veksel.accName(target.accountName)} · -${Fmt.amount(target.amountMinor, target.currency)}" +
                    (if (left != target.amountMinor) tr(" · 还没冲减的 ${Fmt.amount(left, target.currency)}", " · ${Fmt.amount(left, target.currency)} not yet offset") else ""),
                    style = MaterialTheme.typography.bodySmall)
                if (!target.currency.equals(incomeCurrency, ignoreCase = true)) {
                    OutlinedTextField(
                        value = offsetText, onValueChange = onOffsetText,
                        label = { Text(tr("冲减多少（${target.currency}）", "Amount to offset (${target.currency})")) },
                        supportingText = { Text(tr("那笔支出是 ${target.currency}，这笔是 $incomeCurrency：填相当于那笔支出的多少", "That expense is in ${target.currency}, this one in $incomeCurrency: enter the equivalent in the expense's currency")) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPick) { Text(tr("换一笔", "Pick another")) }
                    TextButton(onClick = onClear) { Text(tr("不冲减了", "Don't offset")) }
                }
            }
        }
    }
}

/** 被冲减过的支出：冲减了多少、实际花了多少、是哪几笔 */
@Composable
private fun OffsetsOfExpense(e: TransactionEntity, offsets: List<TransactionRow>) {
    // observeOffsetsOf 的行里 offsetTotalMinor 是每笔冲减了多少
    val total = offsets.sumOf { it.offsetTotalMinor }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("已冲减 ${Fmt.amount(total, e.currency)} · 实际花了 ${Fmt.amount((e.amountMinor - total).coerceAtLeast(0), e.currency)}", "Offset ${Fmt.amount(total, e.currency)} · actually spent ${Fmt.amount((e.amountMinor - total).coerceAtLeast(0), e.currency)}"),
                style = MaterialTheme.typography.titleSmall)
            offsets.forEach { r ->
                Text("+${Fmt.amount(r.amountMinor, r.currency)} · ${r.merchant ?: app.veksel.accName(r.accountName)} · ${Fmt.day(r.occurredAt)}",
                    style = MaterialTheme.typography.bodySmall)
            }
            Text(tr("统计里这笔按实际花的算。要改，打开那几笔收入。", "Stats count what was actually spent. To change it, open those income entries."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 选被冲减的支出：这笔收入前 180 天到后 7 天、还没冲减完的支出，可以搜商户、分类、备注、金额 */
@Composable
private fun OffsetPickerDialog(
    incomeAt: Long,
    incomeMinor: Long?,
    incomeCurrency: String,
    onDismiss: () -> Unit,
    onPick: (TransactionRow) -> Unit,
) {
    val repo = LocalContext.current.vekselApp.repo
    var all by remember { mutableStateOf<List<TransactionRow>?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(incomeAt) { all = repo.offsetCandidates(incomeAt) }
    val q = query.trim()
    val shown = all.orEmpty().filter { r ->
        q.isEmpty() || listOfNotNull(r.merchant, r.categoryName, r.note, r.accountName, Money.format(r.amountMinor, r.currency))
            .any { it.contains(q, ignoreCase = true) }
    }.let { list ->
        // 金额正好对得上的（同币种、没冲减完的部分 ≥ 这笔收入）排前面：AA 还钱、全额退款最常见
        if (incomeMinor == null) list
        else list.sortedByDescending { it.currency.equals(incomeCurrency, true) && it.amountMinor - it.offsetTotalMinor >= incomeMinor && it.amountMinor - it.offsetTotalMinor <= incomeMinor * 20 }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("冲减哪笔支出？", "Which expense does it offset?")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, label = { Text(tr("搜商户、分类、备注或金额", "Search merchant, category, note or amount")) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                when {
                    all == null -> Text(tr("正在找…", "Searching…"))
                    shown.isEmpty() -> Text(tr("这笔收入前 180 天内没有找到能冲减的支出", "No expense to offset in the 180 days before this income"), style = MaterialTheme.typography.bodySmall)
                    else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(shown, key = { it.id }) { r ->
                            val left = r.amountMinor - r.offsetTotalMinor
                            Column(Modifier.fillMaxWidth().clickable { onPick(r) }.padding(vertical = 8.dp)) {
                                Text(tr("${r.merchant ?: r.categoryName ?: "支出"} · -${Fmt.amount(r.amountMinor, r.currency)}", "${r.merchant ?: app.veksel.catName(r.categoryName) ?: "Expense"} · -${Fmt.amount(r.amountMinor, r.currency)}"),
                                    style = MaterialTheme.typography.bodyMedium)
                                Text(listOfNotNull(Fmt.day(r.occurredAt), app.veksel.catName(r.categoryName).takeIf { r.merchant != null }, app.veksel.accName(r.accountName),
                                    if (left != r.amountMinor) tr("还没冲减的 ${Fmt.amount(left, r.currency)}", "${Fmt.amount(left, r.currency)} not yet offset") else null).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
    )
}

/** 金额输入（支持加减）→ 最小单位；空的、格式不对、不是正数、小数位太多都返回 null */
private fun minorOf(text: String, currency: String): Long? =
    text.takeIf { it.isNotBlank() }?.let { AmountExpr.evaluate(it) }?.takeIf { it > BigDecimal.ZERO }?.let { Money.toMinor(it, currency) }

/**
 * 换汇成本：实际汇率和当天中间价比。[check] 是 (结果, 查完了没有)：查完了还是 null 说明这天没有中间价。
 */
@Composable
private fun FxCostLine(leg: FxLeg, check: Pair<FxCostResult?, Boolean>) {
    val (r, done) = check
    val style = MaterialTheme.typography.bodySmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (r == null) {
        if (done) Text(tr("还没有这天 ${leg.paidCurrency}/${leg.gotCurrency} 的中间价，取到汇率后才能算换汇成本", "No ${leg.paidCurrency}/${leg.gotCurrency} mid-market rate for this day yet; the FX cost appears once it's fetched"), style = style, color = muted)
        return
    }
    Column {
        Text(
            tr("实际汇率 1 ${leg.paidCurrency} = ${FxCost.rateText(r.effectiveRate)} ${leg.gotCurrency} · 中间价 ${FxCost.rateText(r.midRate)}", "Actual rate 1 ${leg.paidCurrency} = ${FxCost.rateText(r.effectiveRate)} ${leg.gotCurrency} · mid ${FxCost.rateText(r.midRate)}"),
            style = style, color = muted,
        )
        Text(
            if (r.costMinor >= 0) tr("换汇成本 ${Fmt.amount(r.costMinor, leg.paidCurrency)}（${FxCost.percent(r.ratio)}）", "FX cost ${Fmt.amount(r.costMinor, leg.paidCurrency)} (${FxCost.percent(r.ratio)})")
            else tr("比中间价还划算 ${Fmt.amount(-r.costMinor, leg.paidCurrency)}（${FxCost.percent(r.ratio.negate())}）", "Better than mid-market by ${Fmt.amount(-r.costMinor, leg.paidCurrency)} (${FxCost.percent(r.ratio.negate())})"),
            style = style,
            color = if (r.costMinor > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
    }
}
