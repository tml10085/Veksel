package app.veksel.ui

import app.veksel.tr

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.veksel.core.FxCost
import app.veksel.core.Money
import app.veksel.data.FxCostItem
import app.veksel.data.FxCostSummary
import app.veksel.data.TxKind
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** 明细默认只列这么多笔，多的点「全部」 */
private const val FX_DETAIL_PREVIEW = 5

/**
 * 统计页的换汇成本：这段时间换汇（跨币种转账、填了账户实际扣款的外币消费）比中间价多花了多少，
 * 按渠道（付钱的账户）分开，下面列明细。换汇成本不算进支出。
 */
@Composable
internal fun FxCostPanel(summary: FxCostSummary, base: String, label: String, onOpen: (Long) -> Unit) {
    val c = V.colors
    val items = summary.items
    val counted = items.filter { it.costBase != null && it.paidBase != null }
    val total = counted.sumOf { it.costBase!! }
    val paid = counted.sumOf { it.paidBase!! }
    var showAll by rememberSaveable { mutableStateOf(false) }
    if (!V.hyper) {
        MdFxCost(summary, base, label, counted, total, paid, onOpen)
        return
    }

    VPanel(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
        Text(tr("$label 换汇成本 · 折合 $base", "$label FX cost · in $base"), color = c.muted, fontSize = 12.sp)
        if (items.isEmpty()) {
            Text(tr("这段时间的换汇都还没有当天中间价，暂时算不出来", "None of the conversions in this period have a mid-market rate yet, so the cost can't be worked out"), color = c.muted, fontSize = 13.sp)
        } else {
            AmountText(Money.format(kotlin.math.abs(total), base), base, if (total > 0) c.expense else c.income, 24.sp, weight = FontWeight.Bold)
            Text(
                tr("${items.size} 笔换汇", "${items.size} conversions") + (ratio(total, paid)?.let {
                    if (total >= 0) tr(" · 平均比中间价多花 ${FxCost.percent(it)}", " · on average ${FxCost.percent(it)} above mid-market") else tr(" · 整体比中间价还省了 ${FxCost.percent(it.negate())}", " · overall ${FxCost.percent(it.negate())} better than mid-market")
                } ?: ""),
                color = c.muted, fontSize = 12.sp,
            )

            // 按渠道：付钱的那个账户
            val channels = counted.groupBy { app.veksel.accName(it.row.accountName) }
                .map { (name, list) -> Triple(name, list, list.sumOf { it.costBase!! }) }
                .sortedByDescending { it.third }
            if (channels.size > 1 || items.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    channels.forEach { (name, list, cost) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(name, color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    tr("${list.size} 笔", "${list.size}") + (ratio(cost, list.sumOf { it.paidBase!! })?.let { tr(" · 平均 ${FxCost.percent(it)}", " · avg ${FxCost.percent(it)}") } ?: ""),
                                    color = c.faint, fontSize = 11.sp,
                                )
                            }
                            Text(money(costText(cost, base)), color = c.text, fontSize = 14.sp, style = Tnum)
                        }
                    }
                }
            }

            VRowDivider(0.dp)
            val shown = if (showAll) items else items.take(FX_DETAIL_PREVIEW)
            shown.forEach { FxCostRow(it, onOpen) }
            if (items.size > FX_DETAIL_PREVIEW) {
                TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) tr("收起", "Less") else tr("全部 ${items.size} 笔", "All ${items.size}")) }
            }
        }
        if (summary.missingRate > 0) {
            Text(tr("${summary.missingRate} 笔换汇还没有当天的中间价，没算进去", "${summary.missingRate} conversions have no mid-market rate for the day yet and are left out"), color = c.warnText, fontSize = 12.sp)
        }
        Text(
            tr("换汇成本 = 实际付出 − 按当天欧洲央行中间价换算的价值，包含手续费和汇率加价；不算进支出。", "FX cost = what you actually paid − the value at that day's ECB mid-market rate, fees and markup included; not counted as spending. ") +
                tr("外币刷卡要在那笔交易里填「账户实际扣款」才算得出来。", "For foreign card payments, fill in the amount the account was actually charged."),
            color = c.faint, fontSize = 11.sp, lineHeight = 15.sp,
        )
    }
}

/** MD：标题 +「不算进支出」，卡片里先是合计和平均，再按渠道一行一行，点渠道展开它的明细 */
@Composable
private fun MdFxCost(
    summary: FxCostSummary,
    base: String,
    label: String,
    counted: List<FxCostItem>,
    total: Long,
    paid: Long,
    onOpen: (Long) -> Unit,
) {
    val c = V.colors
    val items = summary.items
    var openChannel by rememberSaveable { mutableStateOf<String?>(null) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    MdSectionTitle(tr("换汇成本", "FX cost")) { Text(tr("不算进支出", "not counted as spending"), color = c.faint, fontSize = 12.sp) }
    if (items.isEmpty()) {
        Text(tr("这段时间的换汇都还没有当天中间价，暂时算不出来", "None of the conversions in this period have a mid-market rate yet, so the cost can't be worked out"), color = c.muted, fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 22.dp))
    } else VCard {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
            Column {
                Text(tr("$label 合计", "$label total"), color = c.muted, fontSize = 11.5.sp)
                if (total >= 0) AmountText(Money.format(total, base), base, c.text, 24.sp, weight = FontWeight.Bold)
                else AmountText(tr("省 ", "Saved ") + Money.format(-total, base), base, c.income, 24.sp, weight = FontWeight.Bold)
            }
            ratio(total, paid)?.let { r ->
                Column {
                    Text(tr("平均", "Average"), color = c.muted, fontSize = 11.5.sp)
                    Text(FxCost.percent(r.abs()), color = c.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, style = Tnum)
                }
            }
        }
        val channels = counted.groupBy { app.veksel.accName(it.row.accountName) }
            .map { (name, list) -> Triple(name, list, list.sumOf { it.costBase!! }) }
            .sortedByDescending { it.third }
        channels.forEach { (name, list, cost) ->
            VRowDivider(16.dp)
            val open = openChannel == name
            Row(
                Modifier.fillMaxWidth().clickable { openChannel = if (open) null else name }.padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(name, color = c.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tr("${list.size} 笔", "${list.size}") + (ratio(cost, list.sumOf { it.paidBase!! })?.let { " · ${FxCost.percent(it)}" } ?: ""),
                        color = c.faint, fontSize = 11.5.sp)
                }
                Text(money(costText(cost, base)), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, style = Tnum)
                Text(if (open) "⌄" else "›", color = c.faint, fontSize = 15.sp, modifier = Modifier.padding(start = 8.dp))
            }
            if (open) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) { list.forEach { FxCostRow(it, onOpen) } }
            }
        }
        // 没算进渠道的（缺中间价折主币种）也要能看到明细
        val uncounted = items.filter { it !in counted }
        if (uncounted.isNotEmpty()) {
            VRowDivider(16.dp)
            Row(
                Modifier.fillMaxWidth().clickable { showAll = !showAll }.padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("另外 ${uncounted.size} 笔没法折合 $base", "${uncounted.size} more can't be converted to $base"), Modifier.weight(1f), color = c.muted, fontSize = 13.sp)
                Text(if (showAll) "⌄" else "›", color = c.faint, fontSize = 15.sp)
            }
            if (showAll) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) { uncounted.forEach { FxCostRow(it, onOpen) } }
        }
    }
    if (summary.missingRate > 0) {
        Text(tr("${summary.missingRate} 笔换汇还没有当天的中间价，没算进去", "${summary.missingRate} conversions have no mid-market rate for the day yet and are left out"), color = c.warnText, fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp))
    }
    Text(
        tr("换汇成本 = 实际付出 − 按当天欧洲央行中间价换算的价值，包含手续费和汇率加价。", "FX cost = what you actually paid − the value at that day's ECB mid-market rate, fees and markup included. ") +
            tr("外币刷卡要在那笔交易里填「账户实际扣款」才算得出来。点渠道看明细。", "For foreign card payments, fill in the amount the account was actually charged. Tap a channel for details."),
        color = c.faint, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
    )
}

@Composable
private fun FxCostRow(item: FxCostItem, onOpen: (Long) -> Unit) {
    val c = V.colors
    val r = item.row
    val leg = item.leg
    val title = when (r.kind) {
        TxKind.TRANSFER -> "${app.veksel.accName(r.accountName)} → ${app.veksel.accName(r.toAccountName) ?: "?"}"
        else -> r.merchant ?: app.veksel.catName(r.categoryName) ?: if (r.kind == TxKind.EXPENSE) tr("外币消费", "Foreign spend") else tr("外币收入", "Foreign income")
    }
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(r.id) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${Fmt.day(r.occurredAt)} · $title", color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                money("${Fmt.amount(leg.paidMinor, leg.paidCurrency)} → ${Fmt.amount(leg.gotMinor, leg.gotCurrency)}") +
                    tr(" · 汇率 ${FxCost.rateText(item.result.effectiveRate)}（中间价 ${FxCost.rateText(item.result.midRate)}）", " · rate ${FxCost.rateText(item.result.effectiveRate)} (mid ${FxCost.rateText(item.result.midRate)})"),
                color = c.faint, fontSize = 11.sp, maxLines = 2, style = Tnum,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                money(costText(item.result.costMinor, leg.paidCurrency)) + " " + leg.paidCurrency,
                color = if (item.result.costMinor > 0) c.text else c.income, fontSize = 14.sp, style = Tnum,
            )
            Text(FxCost.percent(item.result.ratio), color = c.faint, fontSize = 11.sp, style = Tnum)
        }
    }
}

/** 成本占付出的比例；付出是 0 时返回 null */
private fun ratio(cost: Long, paid: Long): BigDecimal? =
    if (paid <= 0) null else BigDecimal.valueOf(cost).divide(BigDecimal.valueOf(paid), MathContext(10, RoundingMode.HALF_EVEN))

/** 成本的写法：亏了直接写数，比中间价还划算写「省 x」 */
private fun costText(minor: Long, currency: String): String =
    if (minor >= 0) Money.format(minor, currency) else tr("省 ", "Saved ") + Money.format(-minor, currency)
