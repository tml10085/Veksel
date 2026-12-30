package app.veksel.ui

import androidx.compose.foundation.background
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
            VTopBar("账户") { VIconButton(VIcons.Plus, "新账户", onClick = onAdd) }
        }
        if (groups.size > 1) item(key = "networth") {
            var missing = 0
            val total = groupTotals.sumOf { (cur, minor) ->
                val r = rates[cur]
                if (r == null) { missing++; 0L } else Fx.convertMinor(minor, cur, r, base)
            }
            VPanel(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("净资产 · 按今天的汇率折合", Modifier.weight(1f), color = c.muted, fontSize = 12.sp)
                    HideAmountsToggle()
                }
                AmountText(Money.format(total, base), base, c.text, 28.sp, weight = FontWeight.Bold)
                if (missing > 0) Text("$missing 种币种没有汇率，没算进去", color = c.warnText, fontSize = 12.sp)
            }
        }
        if (accounts.isEmpty()) item(key = "empty") {
            Text("还没有账户。点右上角 + 新建一个。", Modifier.padding(24.dp), color = c.muted, fontSize = 14.sp)
        }
        for ((currency, list) in groups) {
            val total = groupTotals.first { it.first == currency }.second
            item(key = "h$currency") {
                SectionHeader(currency, money("合计 ${Money.format(total, currency)} $currency"))
            }
            item(key = "g$currency") {
                VCard {
                    list.forEachIndexed { i, a ->
                        if (i > 0) VRowDivider(iconInset = 16.dp)
                        val b = byId[a.id]
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpen(a.id) }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(a.name, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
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
                                    Text("另有 ${b!!.otherCurrencyCount} 笔外币交易没计入余额：在那笔交易里填「账户实际扣款 / 入账」就会算进来",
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
