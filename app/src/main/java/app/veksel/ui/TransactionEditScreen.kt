package app.veksel.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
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
import app.veksel.core.AmountParser
import app.veksel.core.Money
import app.veksel.data.Account
import app.veksel.data.Category
import app.veksel.data.PendingTransaction
import app.veksel.data.RawCapture
import app.veksel.data.TransactionEntity
import app.veksel.data.TxKind
import app.veksel.vekselApp
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * 记一笔 / 改一笔 / 核对一条待确认。
 * - txId > 0：修改已有交易
 * - pendingId > 0：从待确认来，保存即入账
 * - 都是 0：手动新建
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditScreen(txId: Long, pendingId: Long, onDone: () -> Unit) {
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
    var categoryId by rememberSaveable { mutableLongStateOf(0L) }
    var merchant by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var time by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }

    var existing by remember { mutableStateOf<TransactionEntity?>(null) }
    var pending by remember { mutableStateOf<PendingTransaction?>(null) }
    var raw by remember { mutableStateOf<RawCapture?>(null) }
    var missing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(txId, pendingId) {
        if (txId > 0) {
            val t = repo.transactions.get(txId) ?: run { missing = true; return@LaunchedEffect }
            existing = t
            t.rawCaptureId?.let { raw = repo.rawCaptures.get(it) }
            if (!loaded) {
                kind = t.kind; amountText = Fmt.editable(t.amountMinor, t.currency); currency = t.currency
                accountId = t.accountId; categoryId = t.categoryId ?: 0; merchant = t.merchant.orEmpty()
                note = t.note.orEmpty(); time = t.occurredAt
            }
        } else if (pendingId > 0) {
            val p = repo.pending.get(pendingId) ?: run { missing = true; return@LaunchedEffect }
            pending = p
            raw = repo.rawCaptures.get(p.rawCaptureId)
            if (!loaded) {
                kind = p.kind; amountText = Fmt.editable(p.amountMinor, p.currency); currency = p.currency
                accountId = repo.defaultAccountFor(p)?.id ?: 0; merchant = p.merchant.orEmpty(); time = p.occurredAt
            }
        }
        loaded = true
    }
    // 新建时默认用第一个账户和它的币种
    LaunchedEffect(allAccounts, loaded) {
        val first = allAccounts.firstOrNull { !it.archived }
        if (loaded && accountId == 0L && txId == 0L && pendingId == 0L && first != null) {
            accountId = first.id
            if (currency.isEmpty()) currency = first.currency
        }
    }

    // 可选账户：未归档的，加上这笔交易当前所在的账户（可能已归档）
    val accounts = allAccounts.filter { !it.archived || it.id == accountId }

    val title = when {
        txId > 0 -> "修改"
        pendingId > 0 -> "确认这笔交易"
        else -> "记一笔"
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
            actions = {
                if (existing != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "删除") }
            },
        )
    }) { padding ->
        if (missing) {
            Text("找不到这条记录（可能已经删除）", Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        val p = pending
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (p != null && p.status.name != "PENDING") {
                Text(if (p.status.name == "CONFIRMED") "这笔已经入账了" else "这笔已经忽略了",
                    color = MaterialTheme.colorScheme.error)
            }
            if (p != null && (p.possibleDuplicateTxId != null || p.possibleDuplicatePendingId != null)) {
                Text("⚠ 可能和另一笔重复：同金额、同币种、时间相差 ${repo.settings.duplicateWindowMinutes} 分钟以内。确认不是同一笔再记。",
                    color = MaterialTheme.colorScheme.error)
            }
            raw?.let { RawPreview(it, repo.rules.sourceName(p?.sourceId ?: existing?.sourceId)) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = kind == TxKind.EXPENSE, onClick = { kind = TxKind.EXPENSE; categoryId = 0 }, label = { Text("支出") })
                FilterChip(selected = kind == TxKind.INCOME, onClick = { kind = TxKind.INCOME; categoryId = 0 }, label = { Text("收入") })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = amountText, onValueChange = { amountText = it; error = null },
                    label = { Text("金额") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = currency, onValueChange = { currency = it.uppercase().take(3); error = null },
                    label = { Text("币种") }, singleLine = true, modifier = Modifier.weight(0.6f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("DKK", "CNY", "EUR").forEach { c ->
                    FilterChip(selected = currency == c, onClick = { currency = c }, label = { Text(c) })
                }
            }

            AccountPicker(accounts, accountId) { a ->
                accountId = a.id
                if (txId == 0L && pendingId == 0L) currency = a.currency
            }
            CategoryPicker(categories.filter { it.kind == kind }, categoryId) { categoryId = it }

            OutlinedTextField(merchant, { merchant = it }, label = { Text("商户") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(note, { note = it }, label = { Text("备注") }, modifier = Modifier.fillMaxWidth())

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
                    }, modifier = Modifier.weight(1f)) { Text("忽略") }
                }
                Button(
                    enabled = loaded && (p == null || p.status.name == "PENDING"),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val cur = currency.trim().uppercase()
                        val amount = AmountParser.parse(amountText)
                        val minor = amount?.let { Money.toMinor(it.abs(), cur) }
                        error = when {
                            !Money.isKnownCurrency(cur) -> "币种代码不对（例如 DKK、CNY）"
                            amount == null -> "金额格式不对"
                            minor == null -> "$cur 最多 ${Money.fractionDigits(cur)} 位小数"
                            minor == 0L -> "金额不能为 0"
                            accounts.none { it.id == accountId } -> "请选择账户"
                            else -> null
                        }
                        if (error != null || minor == null) return@Button
                        val draft = (existing ?: TransactionEntity(kind = kind, amountMinor = 0, currency = cur, accountId = 0, occurredAt = time))
                            .copy(
                                kind = kind, amountMinor = minor, currency = cur, accountId = accountId,
                                categoryId = categoryId.takeIf { it > 0 }, merchant = merchant.trim().ifEmpty { null },
                                note = note.trim().ifEmpty { null }, occurredAt = time,
                            )
                        scope.launch {
                            if (p != null) {
                                repo.confirm(p, draft)
                                app.notifier.cancel(p.id)
                            } else repo.saveTransaction(draft)
                            onDone()
                        }
                    },
                ) { Text(if (p != null) "记一笔" else "保存") }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这笔交易？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { repo.deleteTransaction(txId); onDone() }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun RawPreview(raw: RawCapture, sourceName: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("$sourceName 的通知 · ${Fmt.full(raw.postedAt)}", style = MaterialTheme.typography.labelMedium)
            raw.title?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            (raw.bigText ?: raw.text)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun AccountPicker(accounts: List<Account>, selected: Long, onPick: (Account) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = accounts.firstOrNull { it.id == selected }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(current?.let { "账户：${it.name}（${it.currency}）" } ?: "选择账户")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            accounts.forEach { a ->
                DropdownMenuItem(text = { Text("${a.name}（${a.currency}）") }, onClick = { open = false; onPick(a) })
            }
        }
    }
}

@Composable
private fun CategoryPicker(categories: List<Category>, selected: Long, onPick: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val byId = categories.associateBy { it.id }
    fun label(c: Category): String = c.parentId?.let { byId[it] }?.let { "${it.name} / ${c.name}" } ?: c.name
    val current = byId[selected]
    // 一级分类后面紧跟它的二级分类
    val ordered = categories.filter { it.parentId == null }.flatMap { parent ->
        listOf(parent) + categories.filter { it.parentId == parent.id }
    }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(current?.let { "分类：${label(it)}" } ?: "选择分类（可不选）")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("不分类") }, onClick = { open = false; onPick(0) })
            ordered.forEach { c ->
                DropdownMenuItem(
                    text = { Text(if (c.parentId == null) c.name else "    ${c.name}") },
                    onClick = { open = false; onPick(c.id) },
                )
            }
        }
    }
}
