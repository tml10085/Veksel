package app.veksel.ui

import app.veksel.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import app.veksel.core.AmountParser
import app.veksel.core.Money
import android.widget.Toast
import app.veksel.data.Account
import app.veksel.data.Repository
import app.veksel.data.TxKind
import app.veksel.vekselApp
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AccountEditScreen(id: Long, onDone: () -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    val scope = rememberCoroutineScope()

    var loaded by rememberSaveable { mutableStateOf(id == 0L) }
    var name by rememberSaveable { mutableStateOf("") }
    var currency by rememberSaveable { mutableStateOf("DKK") }
    var initial by rememberSaveable { mutableStateOf("0") }
    var sources by rememberSaveable { mutableStateOf("") }
    var original by remember { mutableStateOf<Account?>(null) }
    var currencyLocked by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }
    var calibrate by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val balances by remember { repo.accounts.observeBalances() }.collectAsState(initial = emptyList())
    val balance = balances.firstOrNull { it.accountId == id }?.balanceMinor

    LaunchedEffect(id) {
        if (id == 0L) return@LaunchedEffect
        val a = repo.accounts.get(id) ?: return@LaunchedEffect
        original = a
        currencyLocked = !repo.canChangeCurrency(id)
        if (!loaded) {
            name = app.veksel.accName(a.name); currency = a.currency; initial = Fmt.editable(a.initialBalanceMinor, a.currency)
            sources = a.sourceIds; loaded = true
        }
    }

    fun save() {
        val cur = currency.trim().uppercase()
        val init = AmountParser.parse(initial.ifBlank { "0" })?.let { Money.toMinor(it, cur) }
        error = when {
            name.isBlank() -> tr("请填写名称", "Please enter a name")
            !Money.isKnownCurrency(cur) -> tr("币种代码不对（例如 DKK、CNY）", "Unknown currency code (e.g. DKK, CNY)")
            init == null -> tr("初始余额格式不对", "Opening balance isn't a valid amount")
            else -> null
        }
        if (error != null || init == null) return
        val a = (original ?: Account(name = "", currency = cur)).copy(
            // 显示的是内置账户的翻译名、没改过时保留原来存的名字
            name = original?.name?.takeIf { app.veksel.accName(it) == name.trim() } ?: name.trim(), currency = cur, initialBalanceMinor = init, sourceIds = sources,
        )
        scope.launch {
            when (repo.saveAccount(a)) {
                is Repository.AccountSaveResult.Saved -> onDone()
                Repository.AccountSaveResult.CurrencyLocked -> error = tr("这个账户已经有交易，币种不能再改", "This account has transactions; its currency can't change")
            }
        }
    }

    if (!V.hyper) {
        val c = V.colors
        val selected = sources.split(',').filter { it.isNotBlank() }.toSet()
        Column(Modifier.fillMaxSize().background(c.bg).imePadding().verticalScroll(rememberScrollState())) {
            VBackBar(if (id == 0L) tr("新账户", "New account") else tr("编辑账户", "Edit account"), onDone) {
                if (original != null) VIconButton(VIcons.Trash, tr("删除账户", "Delete account")) { confirmRemove = true }
            }
            MdGroupTitle(tr("基本", "Basics"))
            MdGroup {
                MdFieldRow(tr("名称", "Name"), name, { name = it; error = null }, tr("比如 Revolut、支付宝", "e.g. Revolut, Alipay"))
                MdPlainDivider()
                MdFieldRow(
                    tr("币种", "Currency"), currency, { currency = it.uppercase().take(3); error = null }, "DKK",
                    enabled = !currencyLocked, sub = if (currencyLocked) tr("已经有交易，不能再改", "Has transactions, can't change") else null,
                )
                MdPlainDivider()
                MdFieldRow(tr("初始余额", "Opening balance"), initial, { initial = it; error = null }, "0", keyboard = KeyboardType.Decimal)
            }

            val acc = original
            if (acc != null && balance != null) {
                MdGroupTitle(tr("余额", "Balance"))
                MdGroup {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Veksel 算出来的余额", "Balance calculated by Veksel"), color = c.muted, fontSize = 12.sp)
                            AmountText(Money.format(balance, acc.currency), acc.currency, c.text, 20.sp, weight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = { calibrate = true }) { Text(tr("校准余额", "Adjust balance"), color = c.text) }
                    }
                }
                Text(tr("和银行 app 对不上时，填实际余额，差额记一笔「余额调整」", "If it doesn't match your bank app, enter the real balance; the difference is recorded as a balance adjustment"), color = c.muted, fontSize = 12.sp,
                    modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 8.dp))
            }

            MdGroupTitle(tr("自动记账来源", "Auto-record sources"))
            MdGroup {
                repo.rules.sources.forEachIndexed { i, s ->
                    if (i > 0) MdPlainDivider()
                    MdCheckRow(app.veksel.sourceLabel(s.name), s.id in selected) {
                        sources = (if (s.id in selected) selected - s.id else selected + s.id).sorted().joinToString(",")
                    }
                }
            }
            Text(tr("识别到这些 app 的付款时，默认记到这个账户", "Payments recognized from these apps go to this account by default"), color = c.muted, fontSize = 12.sp,
                modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 8.dp))

            if (id != 0L) {
                val cards by remember(id) { repo.observeCardsFor(id) }.collectAsState(initial = emptyList())
                if (cards.isNotEmpty()) {
                    MdGroupTitle(tr("记住的卡", "Remembered cards"))
                    MdGroup {
                        cards.forEachIndexed { i, card ->
                            if (i > 0) MdPlainDivider()
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text("${repo.rules.sourceName(card.sourceId)} · ${card.card}", Modifier.weight(1f),
                                    color = c.text, fontSize = 15.sp, style = Tnum)
                                TextButton(onClick = { scope.launch { repo.forgetCard(card.id) } }) { Text(tr("解除", "Remove"), color = c.muted) }
                            }
                        }
                    }
                    Text(tr("这些卡的付款会自动记到这个账户", "Payments with these cards go to this account automatically"), color = c.muted, fontSize = 12.sp,
                        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 8.dp))
                }
            }

            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp,
                    modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 14.dp))
            }
            Button(
                onClick = { save() }, enabled = loaded, shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 22.dp, bottom = subPageBottom()).height(52.dp),
            ) { Text(tr("保存", "Save"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        }
    } else Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (id == 0L) tr("新账户", "New account") else tr("编辑账户", "Edit account")) },
            navigationIcon = { IconButton(onClick = onDone) { Icon(VIcons.ChevronLeft, tr("返回", "Back"), Modifier.size(22.dp)) } },
            actions = { if (original != null) IconButton(onClick = { confirmRemove = true }) { Icon(Icons.Default.Delete, tr("删除", "Delete")) } },
        )
    }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(name, { name = it; error = null }, label = { Text(tr("名称", "Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                currency, { currency = it.uppercase().take(3); error = null },
                label = { Text(tr("币种", "Currency")) }, singleLine = true, enabled = !currencyLocked, modifier = Modifier.fillMaxWidth(),
                supportingText = { if (currencyLocked) Text(tr("这个账户已经有交易，币种不能再改", "This account has transactions; its currency can't change")) },
            )
            OutlinedTextField(
                initial, { initial = it; error = null }, label = { Text(tr("初始余额", "Opening balance")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
            )
            Text(tr("通知来源：识别到这些 app 的付款时，默认记到这个账户", "Notification sources: payments recognized from these apps go to this account by default"), style = MaterialTheme.typography.bodyMedium)
            val selected = sources.split(',').filter { it.isNotBlank() }.toSet()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repo.rules.sources.forEach { s ->
                    FilterChip(
                        selected = s.id in selected,
                        onClick = { sources = (if (s.id in selected) selected - s.id else selected + s.id).sorted().joinToString(",") },
                        label = { Text(app.veksel.sourceLabel(s.name)) },
                    )
                }
            }
            val acc = original
            if (acc != null && balance != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("现在的余额", "Current balance"), style = MaterialTheme.typography.bodyMedium)
                        Text(Fmt.amount(balance, acc.currency), style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(onClick = { calibrate = true }) { Text(tr("校准余额", "Adjust balance")) }
                }
            }
            if (id != 0L) {
                val cards by remember(id) { repo.observeCardsFor(id) }.collectAsState(initial = emptyList())
                if (cards.isNotEmpty()) {
                    Text(tr("记住的卡：这些卡的付款会自动记到这个账户", "Remembered cards: payments with these cards go to this account automatically"), style = MaterialTheme.typography.bodyMedium)
                    cards.forEach { c ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${repo.rules.sourceName(c.sourceId)} · ${c.card}", Modifier.weight(1f))
                            TextButton(onClick = { scope.launch { repo.forgetCard(c.id) } }) { Text(tr("解除", "Remove")) }
                        }
                    }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = loaded, modifier = Modifier.fillMaxWidth(), onClick = { save() }) { Text(tr("保存", "Save")) }
        }
    }

    val acc = original
    if (calibrate && acc != null && balance != null) {
        CalibrateDialog(
            currency = acc.currency,
            current = balance,
            onDismiss = { calibrate = false },
            onSave = { actual ->
                calibrate = false
                scope.launch {
                    val diff = repo.adjustBalance(acc.id, actual)
                    Toast.makeText(context,
                        if (diff == null) tr("余额已经对上了", "Balance already matches") else tr("已校准：记了一笔余额调整 ", "Adjusted: recorded a balance adjustment of ") + Fmt.signed(TxKind.ADJUST, diff, acc.currency),
                        Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(tr("删除账户？", "Delete account?")) },
            text = { Text(tr("没有交易的账户会直接删除；有交易的账户会隐藏起来，交易保留。", "An account without transactions is deleted; one with transactions is hidden and its transactions are kept.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    original?.let { scope.launch { repo.removeAccount(it); onDone() } }
                }) { Text(tr("删除", "Delete")) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(tr("取消", "Cancel")) } },
        )
    }
}

/** MD 表单行：左边标签（可带一行说明），右边靠右的输入框 */
@Composable
private fun MdFieldRow(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    enabled: Boolean = true,
    sub: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    val c = V.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.padding(end = 12.dp)) {
            Text(label, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (sub != null) Text(sub, color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 1.dp))
        }
        BasicTextField(
            value, onChange, Modifier.weight(1f), enabled = enabled, singleLine = true,
            textStyle = TextStyle(color = if (enabled) c.text else c.muted, fontSize = 15.sp, textAlign = TextAlign.End,
                fontFeatureSettings = "tnum"),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            cursorBrush = SolidColor(c.text),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    if (value.isEmpty()) Text(placeholder, color = c.faint, fontSize = 15.sp)
                    inner()
                }
            },
        )
    }
}

/** MD 勾选行：整行可点 */
@Composable
private fun MdCheckRow(title: String, checked: Boolean, onClick: () -> Unit) {
    val c = V.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), color = c.text, fontSize = 15.sp)
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
    }
}

/** 没有图标的行之间的分隔线 */
@Composable
private fun MdPlainDivider() {
    HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 1.dp, color = V.colors.divider)
}

/** 校准余额：输入银行 app 里看到的真实余额，差额记一笔余额调整 */
@Composable
private fun CalibrateDialog(currency: String, current: Long, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var text by remember { mutableStateOf("") }
    // 允许负数（信用卡、透支）：开头的负号单独处理，后面的照常支持 50-5 这样的算式
    val actual: Long? = text.trim().let { t ->
        val negative = t.startsWith("-")
        val body = t.removePrefix("-").trim()
        if (body.isEmpty()) null
        else AmountParser.parse(body)?.let { Money.toMinor(it, currency) }?.let { if (negative) -it else it }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("校准余额", "Adjust balance")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Veksel 算出来是 ${Fmt.amount(current, currency)}。填上银行 app 里看到的实际余额，差额会记一笔「余额调整」，不算支出或收入，以前的账不动。", "Veksel calculates ${Fmt.amount(current, currency)}. Enter the real balance from your bank app; the difference is recorded as a balance adjustment — not spending or income — and past entries stay as they are."),
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    text, { text = it }, label = { Text(tr("实际余额（$currency）", "Actual balance ($currency)")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = text.isNotBlank() && actual == null,
                    supportingText = {
                        when {
                            text.isBlank() -> {}
                            actual == null -> Text(tr("金额格式不对", "Not a valid amount"))
                            else -> Text(tr("差额 ", "Difference ") + Fmt.signed(TxKind.ADJUST, actual - current, currency))
                        }
                    },
                )
            }
        },
        confirmButton = { TextButton(enabled = actual != null, onClick = { actual?.let(onSave) }) { Text(tr("校准", "Adjust")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
    )
}
