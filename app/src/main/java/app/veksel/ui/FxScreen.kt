package app.veksel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.veksel.core.Fx
import app.veksel.core.Money
import app.veksel.data.ExchangeRate
import app.veksel.vekselApp
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate

/** 白底圆角面板（设置项一组） */
@Composable
internal fun VPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(V.colors.card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

/** 汇率显示：5 位有效数字，"0.95641" / "7.4610" → "7.461" */
internal fun showRate(r: BigDecimal): String = r.round(MathContext(5, RoundingMode.HALF_EVEN)).stripTrailingZeros().toPlainString()

/** 汇率与主币种：主币种、首页汇总方式、联网开关、手填汇率 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FxScreen(onBack: () -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    val settings = repo.settings
    val c = V.colors
    val scope = rememberCoroutineScope()

    val base by settings.base.collectAsState()
    val online by settings.fxOnline.collectAsState()
    val converted by settings.summaryConverted.collectAsState()
    val status by settings.fxStatus.collectAsState()
    val accounts by remember { repo.accounts.observeActive() }.collectAsState(initial = emptyList())
    val latest by remember { repo.exchangeRates.observeLatestFetchedDate() }.collectAsState(initial = null)
    val manual by remember { repo.exchangeRates.observeManual() }.collectAsState(initial = emptyList())
    val unlocked by remember(base) { repo.observeUnlockedCount() }.collectAsState(initial = 0)

    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var pendingBase by remember { mutableStateOf<String?>(null) }
    var otherBase by remember { mutableStateOf(false) }
    var addManual by remember { mutableStateOf(false) }

    val currencies = remember(accounts, base) { (listOf(base) + accounts.map { it.currency.uppercase() }).distinct() }
    val today = LocalDate.now()

    // 今天的参考汇率（主币种以外的每个账户币种）
    var refRates by remember { mutableStateOf<List<Pair<String, BigDecimal?>>>(emptyList()) }
    LaunchedEffect(currencies, base, latest, manual) {
        refRates = currencies.filter { it != base }.map { it to repo.rateFor(it, today) }
    }

    Column(Modifier.fillMaxSize().background(c.bg).imePadding().verticalScroll(rememberScrollState())) {
        VBackBar("汇率与主币种", onBack)
        Column(
            Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = subPageBottom()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            VPanel {
                Text("主币种", color = c.muted, fontSize = 12.sp)
                Text("统计和首页汇总都折算成主币种。每笔外币按发生当天的汇率锁定，以后汇率变了也不影响旧账。",
                    color = c.muted, fontSize = 12.sp, lineHeight = 17.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    currencies.forEach { cur ->
                        FilterChip(selected = cur == base, onClick = { if (cur != base) pendingBase = cur }, label = { Text(cur) })
                    }
                    FilterChip(selected = false, onClick = { otherBase = true }, label = { Text("其他…") })
                }
                Text("首页本月汇总", color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                VSegmented(listOf(true to "折成 $base 一个数", false to "按币种分开"), converted, settings::setSummaryConverted)
            }

            VPanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("联网取汇率", color = c.text, fontSize = 15.sp)
                        Text("只访问 api.frankfurter.dev（欧洲央行参考汇率），请求里只有日期和币种代码。关掉以后只用下面手填的汇率。",
                            color = c.muted, fontSize = 12.sp, lineHeight = 17.sp)
                    }
                    Switch(checked = online, onCheckedChange = {
                        settings.setFxOnline(it)
                        if (it) repo.requestRateSync(force = true)
                    }, modifier = Modifier.padding(start = 8.dp))
                }
                if (online) {
                    Text(
                        "最新汇率日期：" + (latest ?: "还没有") +
                            (if (status.fetchedAt > 0) "\n上次更新：" + Fmt.full(status.fetchedAt) else "") +
                            (status.error?.let { "\n上次失败：$it" } ?: ""),
                        color = if (status.error != null) c.warnText else c.muted, fontSize = 12.sp, lineHeight = 17.sp,
                    )
                }
                if (refRates.isNotEmpty()) {
                    Text("今天的参考汇率", color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                    refRates.forEach { (cur, r) ->
                        Text(if (r != null) "1 $cur = ${showRate(r)} $base" else "1 $cur = ？ $base（没有汇率）",
                            color = if (r != null) c.text else c.warnText, fontSize = 14.sp, style = Tnum)
                    }
                }
                if (unlocked > 0) {
                    Text("$unlocked 笔外币还没有汇率，统计里没算进去。" + if (online) "可以点「立即更新」，或者手填汇率。" else "手填汇率后会自动补上。",
                        color = c.warnText, fontSize = 13.sp)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (online) OutlinedButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            val r = repo.syncRates(force = true)
                            message = r.error?.let { "更新失败：$it" } ?: "取到 ${r.fetched} 条汇率，补上 ${r.locked} 笔"
                            busy = false
                        }
                    }) { Text(if (busy) "更新中…" else "立即更新") }
                    OutlinedButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            val n = repo.relockAllRates()
                            message = "已按现在的汇率表重新折算，$n 笔有汇率"
                            busy = false
                        }
                    }) { Text("全部重新折算") }
                }
                message?.let { Text(it, color = c.muted, fontSize = 12.sp) }
                Text("「全部重新折算」会把所有账单按汇率表里当天的汇率重新锁一遍（改了手填汇率、想让旧账也用新汇率时用）。",
                    color = c.faint, fontSize = 11.sp, lineHeight = 15.sp)
            }

            VPanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("手填汇率", Modifier.weight(1f), color = c.text, fontSize = 15.sp)
                    TextButton(onClick = { addManual = true }) { Text("添加") }
                }
                Text("联网关着、或者欧洲央行不报价的币种（例如 TWD）用这里的。从生效日期起一直有效，直到下一条。",
                    color = c.muted, fontSize = 12.sp, lineHeight = 17.sp)
                if (manual.isEmpty()) Text("还没有", color = c.faint, fontSize = 13.sp)
                manual.forEach { r -> ManualRateRow(r) { scope.launch { repo.deleteManualRate(r) } } }
            }
        }
    }

    pendingBase?.let { code ->
        AlertDialog(
            onDismissRequest = { pendingBase = null },
            title = { Text("主币种改成 $code？") },
            text = { Text("所有账单会按发生当天 $code 的汇率重新折算。缺的汇率会自动去取（联网开着时）。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingBase = null
                    scope.launch { repo.changeBaseCurrency(code) }
                }) { Text("改") }
            },
            dismissButton = { TextButton(onClick = { pendingBase = null }) { Text("取消") } },
        )
    }

    if (otherBase) {
        var code by remember { mutableStateOf("") }
        val valid = code.length == 3 && Money.isKnownCurrency(code)
        AlertDialog(
            onDismissRequest = { otherBase = false },
            title = { Text("其他主币种") },
            text = {
                OutlinedTextField(
                    code, { code = it.uppercase().filter { ch -> ch in 'A'..'Z' }.take(3) },
                    label = { Text("币种代码，例如 EUR") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    supportingText = { if (code.length == 3 && !valid) Text("不认识这个币种代码") },
                )
            },
            confirmButton = {
                TextButton(enabled = valid && code != base, onClick = { otherBase = false; pendingBase = code }) { Text("下一步") }
            },
            dismissButton = { TextButton(onClick = { otherBase = false }) { Text("取消") } },
        )
    }

    if (addManual) {
        ManualRateDialog(
            base = base,
            suggestions = currencies.filter { it != base },
            onDismiss = { addManual = false },
            onSave = { day, cur, rate ->
                addManual = false
                scope.launch { repo.saveManualRate(day, cur, base, rate) }
            },
        )
    }
}

@Composable
private fun ManualRateRow(r: ExchangeRate, onDelete: () -> Unit) {
    val c = V.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("1 ${r.base} = ${Fx.parseRate(r.rate)?.let(::showRate) ?: r.rate} ${r.quote}", color = c.text, fontSize = 14.sp,
                fontWeight = FontWeight.Medium, style = Tnum)
            Text("${r.date} 起", color = c.faint, fontSize = 11.sp)
        }
        TextButton(onClick = onDelete) { Text("删除") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualRateDialog(
    base: String,
    suggestions: List<String>,
    onDismiss: () -> Unit,
    onSave: (LocalDate, String, BigDecimal) -> Unit,
) {
    var cur by remember { mutableStateOf(suggestions.firstOrNull() ?: "") }
    var rate by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    val day = runCatching { LocalDate.parse(date.trim()) }.getOrNull()
    val r = Fx.parseRate(rate.replace(',', '.'))
    val curOk = cur.length == 3 && Money.isKnownCurrency(cur) && cur != base
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手填汇率") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (suggestions.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.forEach { s -> FilterChip(selected = s == cur, onClick = { cur = s }, label = { Text(s) }) }
                    }
                }
                OutlinedTextField(
                    cur, { cur = it.uppercase().filter { ch -> ch in 'A'..'Z' }.take(3) },
                    label = { Text("外币") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                )
                OutlinedTextField(
                    rate, { rate = it }, label = { Text("1 ${cur.ifEmpty { "外币" }} = 多少 $base") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    date, { date = it }, label = { Text("生效日期（yyyy-MM-dd）") }, singleLine = true,
                    supportingText = { if (day == null) Text("日期格式不对") },
                )
            }
        },
        confirmButton = {
            TextButton(enabled = curOk && r != null && day != null, onClick = { onSave(day!!, cur, r!!) }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
