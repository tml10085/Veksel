package app.veksel.ui

import app.veksel.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import app.veksel.data.Account
import app.veksel.data.AccountBalance
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.veksel.core.Fx
import app.veksel.core.Money
import java.math.BigDecimal
import java.time.LocalDate
import app.veksel.vekselApp

/** 账户：同币种放一组，组头显示合计；每个账户显示余额和绑定的通知来源 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AccountsTab(onOpen: (Long) -> Unit, onAdd: () -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    val c = V.colors
    val hyper = V.hyper
    val accounts by remember { repo.accounts.observeActive() }.collectAsState(initial = emptyList())
    val balances by remember { repo.accounts.observeBalances() }.collectAsState(initial = emptyList())
    val byId = balances.associateBy { it.accountId }
    val base by repo.settings.base.collectAsState()
    val groups = accounts.groupBy { it.currency }.entries.sortedBy { if (it.key == base) 0 else 1 }
    val groupTotals = groups.map { (cur, list) -> cur to list.sumOf { byId[it.id]?.balanceMinor ?: it.initialBalanceMinor } }

    // 净资产：各币种合计按今天的汇率折成主币种
    var rates by remember { mutableStateOf<Map<String, BigDecimal?>>(emptyMap()) }
    val currencyKeys = groups.map { it.key }
    LaunchedEffect(currencyKeys, base) {
        val today = LocalDate.now()
        rates = currencyKeys.associateWith { repo.rateFor(it, today) }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = navClearance())) {
        item(key = "top") {
            VTopBar(tr("账户", "Accounts")) { VIconButton(VIcons.Plus, tr("新账户", "New account"), onClick = onAdd) }
        }
        // 净资产：各币种合计按今天的汇率折成主币种
        val converted = groupTotals.map { (cur, minor) -> cur to rates[cur]?.let { Fx.convertMinor(minor, cur, it, base) } }
        val missing = converted.count { it.second == null }
        val total = converted.sumOf { it.second ?: 0L }
        if (!hyper && accounts.isNotEmpty()) item(key = "networth") {
            MdNetWorth(total, base, converted, missing, multi = groups.size > 1)
        } else if (groups.size > 1) item(key = "networth") {
            VPanel(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("净资产 · 按今天的汇率折合", "Net worth · at today's rates"), Modifier.weight(1f), color = c.muted, fontSize = 12.sp)
                    HideAmountsToggle()
                }
                AmountText(Money.format(total, base), base, c.text, 28.sp, weight = FontWeight.Bold)
                if (missing > 0) Text(tr("$missing 种币种没有汇率，没算进去", "$missing currencies have no rate and are left out"), color = c.warnText, fontSize = 12.sp)
            }
        }
        if (accounts.isEmpty()) item(key = "empty") {
            Text(tr("还没有账户。点右上角 + 新建一个。", "No accounts yet. Tap + at the top right to add one."), Modifier.padding(24.dp), color = c.muted, fontSize = 14.sp)
        }
        for ((currency, list) in groups) {
            val total = groupTotals.first { it.first == currency }.second
            item(key = "h$currency") {
                if (hyper) SectionHeader(currency, money(tr("合计 ${Money.format(total, currency)} $currency", "Total ${Money.format(total, currency)} $currency")))
                else {
                    val approx = converted.firstOrNull { it.first == currency }?.second?.takeIf { currency != base }
                    MdGroupHeader(currency, money(tr("合计 ${Money.format(total, currency)}", "Total ${Money.format(total, currency)}") + (approx?.let { tr(" · 约 ${Money.format(it, base)} $base", " · ≈ ${Money.format(it, base)} $base") } ?: "")))
                }
            }
            item(key = "g$currency") {
                VCard {
                    list.forEachIndexed { i, a ->
                        val b = byId[a.id]
                        if (!hyper) {
                            if (i > 0) TxDivider()
                            MdAccountRow(a, b, a.sources().map { repo.rules.sourceName(it) }) { onOpen(a.id) }
                            return@forEachIndexed
                        }
                        if (i > 0) VRowDivider(iconInset = 16.dp)
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpen(a.id) }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(app.veksel.accName(a.name), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sources = a.sources().map { repo.rules.sourceName(it) }
                                if (sources.isNotEmpty()) {
                                    // 字号大时放不下就换到下一排，标签本身不折行
                                    FlowRow(
                                        Modifier.padding(top = 5.dp),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        sources.forEach { s ->
                                            Text(s, color = c.primary, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false,
                                                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(c.primarySoft)
                                                    .padding(horizontal = 6.dp, vertical = 1.dp))
                                        }
                                    }
                                }
                                if ((b?.otherCurrencyCount ?: 0) > 0) {
                                    Text(tr("另有 ${b!!.otherCurrencyCount} 笔外币交易没计入余额：在那笔交易里填「账户实际扣款 / 入账」就会算进来", "${b!!.otherCurrencyCount} foreign-currency transactions aren't in the balance yet: fill in the amount the account was actually charged / credited"),
                                        color = c.faint, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                            AmountText(
                                Money.format(b?.balanceMinor ?: a.initialBalanceMinor, a.currency), a.currency,
                                c.text, 18.sp, Modifier.padding(start = 12.dp), weight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- MD

/** 灰阶：币种占比条不用彩色，免得和分类颜色抢 */
private val SHARE_ALPHAS = listOf(1f, 0.5f, 0.26f, 0.14f)

/** MD 净资产：大数字放在底色上，下面一条灰阶的币种占比条（只有一种币种时不画） */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MdNetWorth(total: Long, base: String, byCurrency: List<Pair<String, Long?>>, missing: Int, multi: Boolean) {
    val c = V.colors
    val number = Money.format(total, base)
    Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (multi) tr("净资产 · 按今天的汇率折合 $base", "Net worth · in $base at today's rates") else tr("净资产 · $base", "Net worth · $base"), color = c.muted, fontSize = 13.sp)
            HideAmountsToggle(c.faint)
        }
        AmountText(number, null, c.text, if (number.length > 9) 38.sp else 46.sp, weight = FontWeight.Bold)
        val parts = byCurrency.mapNotNull { (cur, v) -> v?.takeIf { it > 0 }?.let { cur to it } }
        val sum = parts.sumOf { it.second }
        if (multi && sum > 0 && parts.size > 1) {
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp).height(8.dp).clip(RoundedCornerShape(4.dp)),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                parts.forEachIndexed { i, (_, v) ->
                    Box(Modifier.weight(v.toFloat()).fillMaxHeight()
                        .background(c.text.copy(alpha = SHARE_ALPHAS[i.coerceAtMost(SHARE_ALPHAS.lastIndex)])))
                }
            }
            FlowRow(
                Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                parts.forEachIndexed { i, (cur, v) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(CircleShape)
                            .background(c.text.copy(alpha = SHARE_ALPHAS[i.coerceAtMost(SHARE_ALPHAS.lastIndex)])))
                        Text(cur, color = c.muted, fontSize = 11.5.sp, modifier = Modifier.padding(start = 5.dp))
                        Text("${Math.round(v * 100.0 / sum)}%", color = c.text, fontSize = 11.5.sp, style = Tnum,
                            modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
        }
        if (missing > 0) Text(tr("$missing 种币种没有汇率，没算进去", "$missing currencies have no rate and are left out"), color = c.warnText, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/** MD 币种组头：币种代码 + 右边合计 */
@Composable
private fun MdGroupHeader(currency: String, trailing: String) {
    val c = V.colors
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)) {
        Text(currency, Modifier.alignByBaseline(), color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text(trailing, Modifier.alignByBaseline().padding(start = 8.dp), color = c.muted, fontSize = 12.sp, style = Tnum, maxLines = 1)
    }
}

/** MD 账户行：首字方块、名称、来源（灰字），右边余额 */
@Composable
private fun MdAccountRow(a: Account, b: AccountBalance?, sources: List<String>, onClick: () -> Unit) {
    val c = V.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(13.dp)).background(c.text.copy(alpha = if (c.dark) 0.08f else 0.055f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(app.veksel.accName(a.name).trim().take(1).uppercase(), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f)) {
            Text(app.veksel.accName(a.name), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (sources.isEmpty()) tr("手动记账", "Manual") else sources.joinToString(" · "), color = c.muted, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
            if ((b?.otherCurrencyCount ?: 0) > 0) {
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(c.warnDot))
                    Text(tr("另有 ${b!!.otherCurrencyCount} 笔外币没算进余额", "${b!!.otherCurrencyCount} foreign-currency items not in balance"), color = c.faint, fontSize = 11.sp,
                        modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
        AmountText(Money.format(b?.balanceMinor ?: a.initialBalanceMinor, a.currency), null, c.text, 16.sp)
    }
}
