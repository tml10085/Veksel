package app.veksel.ui

import app.veksel.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.veksel.core.Money
import app.veksel.data.balanceDelta
import app.veksel.vekselApp
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * 账户详情：余额、这个月的流入流出，下面按天列出这个账户的每一笔（包括转入转出）。
 * 右上角的笔进入原来的编辑页（名称、来源、校准余额）。
 */
@Composable
fun AccountDetailScreen(id: Long, onBack: () -> Unit, onEdit: () -> Unit, onOpen: (Long) -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    val c = V.colors
    val hyper = V.hyper
    val accounts by remember { repo.accounts.observeAll() }.collectAsState(initial = null)
    val balances by remember { repo.accounts.observeBalances() }.collectAsState(initial = emptyList())
    val base by repo.settings.base.collectAsState()
    val converted by repo.settings.summaryConverted.collectAsState()

    val zone = remember { ZoneId.systemDefault() }
    val thisMonth = YearMonth.now(zone)
    var month by rememberSaveable { mutableStateOf(thisMonth) }
    val from = remember(month) { month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() }
    val to = remember(month) { month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() }
    val monthRows by remember(from, to) { repo.transactions.observeRowsBetween(from, to) }.collectAsState(initial = null)

    val account = accounts?.firstOrNull { it.id == id }
    // 账户被删掉了：退回去
    LaunchedEffect(accounts) { if (accounts != null && account == null) onBack() }
    if (account == null) return

    val cur = account.currency
    val bal = balances.firstOrNull { it.accountId == id }
    val rows = monthRows.orEmpty().filter { it.accountId == id || it.toAccountId == id }
    val deltas = rows.map { it.balanceDelta(id) }
    val inflow = deltas.filterNotNull().filter { it > 0 }.sum()
    val outflow = -deltas.filterNotNull().filter { it < 0 }.sum()
    val uncounted = deltas.count { it == null }

    LazyColumn(Modifier.fillMaxSize().background(c.bg), contentPadding = PaddingValues(bottom = subPageBottom())) {
        item(key = "top") {
            VBackBar(app.veksel.accName(account.name), onBack, subtitle = cur) {
                VIconButton(VIcons.Edit, tr("编辑账户", "Edit account"), onClick = onEdit)
            }
        }

        item(key = "balance") {
            Column(Modifier.padding(start = 22.dp, end = 16.dp, top = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("余额 · $cur", "Balance · $cur"), color = c.muted, fontSize = 13.sp)
                    HideAmountsToggle(c.faint)
                }
                AmountText(Money.format(bal?.balanceMinor ?: account.initialBalanceMinor, cur), null, c.text,
                    if (hyper) 36.sp else 42.sp, weight = FontWeight.Bold)
                val sources = account.sources().map { repo.rules.sourceName(it) }
                Text(
                    if (sources.isEmpty()) tr("没有绑定通知来源，只能手动记", "No notification source linked; manual entries only") else tr("自动记账来源：", "Auto sources: ") + sources.joinToString(" · "),
                    color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
                )
                if ((bal?.otherCurrencyCount ?: 0) > 0) {
                    Text(tr("另有 ${bal!!.otherCurrencyCount} 笔外币交易没算进余额：点开那笔填「账户实际扣款 / 入账」就会算进来", "${bal!!.otherCurrencyCount} foreign-currency transactions aren't in the balance: open each and fill in the amount actually charged / credited"),
                        color = c.faint, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }

        item(key = "month") {
            Row(
                Modifier.fillMaxWidth().padding(start = 22.dp, end = 8.dp, top = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("${month.year}年${month.monthValue}月", "${Fmt.monthName(month.monthValue)} ${month.year}"), Modifier.weight(1f), color = c.text, fontSize = 17.sp,
                    fontWeight = FontWeight.Bold)
                VIconButton(VIcons.ChevronLeft, tr("上个月", "Previous month")) { month = month.minusMonths(1) }
                VIconButton(VIcons.ChevronRight, tr("下个月", "Next month"), enabled = month < thisMonth) { if (month < thisMonth) month = month.plusMonths(1) }
            }
            Row(Modifier.padding(start = 22.dp, end = 16.dp, top = 2.dp), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                DetailStat(tr("流入", "In"), "+" + Money.format(inflow, cur), c.income)
                DetailStat(tr("流出", "Out"), "-" + Money.format(outflow, cur), c.text)
                DetailStat(tr("笔数", "Count"), tr("${rows.size} 笔", "${rows.size}"), c.text, maskable = false)
            }
            Text(tr("含转入转出和余额调整", "Includes transfers and balance adjustments"), color = c.faint, fontSize = 11.sp, modifier = Modifier.padding(start = 22.dp, top = 6.dp))
            if (uncounted > 0) {
                Text(tr("其中 $uncounted 笔外币没填账户实际扣款，没算进流入流出", "$uncounted foreign-currency items have no account amount and are left out"), color = c.warnText, fontSize = 11.sp,
                    modifier = Modifier.padding(start = 22.dp, top = 2.dp))
            }
        }

        if (monthRows == null) return@LazyColumn
        if (rows.isEmpty()) item(key = "empty") {
            Text(tr("这个月这个账户没有记录。", "Nothing in this account this month."), Modifier.padding(horizontal = 24.dp, vertical = 24.dp), color = c.muted, fontSize = 14.sp)
        }

        val today = LocalDate.now(zone)
        val days = rows.groupBy { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }
        for ((day, dayRows) in days) {
            item(key = "h$day") {
                val sum = dayRows.mapNotNull { it.balanceDelta(id) }
                val subtotal = if (sum.isEmpty()) null else money(signedBalance(sum.sum(), cur) + " $cur")
                if (hyper) SectionHeader(tr("${day.monthValue}月${day.dayOfMonth}日", "${Fmt.monthName(day.monthValue)} ${day.dayOfMonth}"), subtotal) else MdDayHeader(day, today, subtotal)
            }
            item(key = "d$day") {
                VCard {
                    dayRows.forEachIndexed { i, r ->
                        if (i > 0) TxDivider()
                        TransactionItem(r, base, converted) { onOpen(r.id) }
                    }
                }
            }
        }
        item(key = "end") { Spacer(Modifier.padding(8.dp)) }
    }
}

@Composable
private fun DetailStat(label: String, value: String, color: Color, maskable: Boolean = true) {
    val c = V.colors
    Column {
        Text(label, color = c.muted, fontSize = 11.5.sp)
        Text(if (maskable) money(value) else value, color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            style = Tnum, modifier = Modifier.padding(top = 2.dp))
    }
}
