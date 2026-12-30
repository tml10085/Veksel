package app.veksel.ui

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

    VPanel(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
        Text("$label 换汇成本 · 折合 $base", color = c.muted, fontSize = 12.sp)
        if (items.isEmpty()) {
            Text("这段时间的换汇都还没有当天中间价，暂时算不出来", color = c.muted, fontSize = 13.sp)
        } else {
            AmountText(Money.format(kotlin.math.abs(total), base), base, if (total > 0) c.expense else c.income, 24.sp, weight = FontWeight.Bold)
            Text(
                "${items.size} 笔换汇" + (ratio(total, paid)?.let {
                    if (total >= 0) " · 平均比中间价多花 ${FxCost.percent(it)}" else " · 整体比中间价还省了 ${FxCost.percent(it.negate())}"
                } ?: ""),
                color = c.muted, fontSize = 12.sp,
            )

            // 按渠道：付钱的那个账户
            val channels = counted.groupBy { it.row.accountName }
                .map { (name, list) -> Triple(name, list, list.sumOf { it.costBase!! }) }
                .sortedByDescending { it.third }
            if (channels.size > 1 || items.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    channels.forEach { (name, list, cost) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(name, color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${list.size} 笔" + (ratio(cost, list.sumOf { it.paidBase!! })?.let { " · 平均 ${FxCost.percent(it)}" } ?: ""),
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
                TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "收起" else "全部 ${items.size} 笔") }
            }
        }
        if (summary.missingRate > 0) {
            Text("${summary.missingRate} 笔换汇还没有当天的中间价，没算进去", color = c.warnText, fontSize = 12.sp)
        }
        Text(
            "换汇成本 = 实际付出 − 按当天欧洲央行中间价换算的价值，包含手续费和汇率加价；不算进支出。" +
                "外币刷卡要在那笔交易里填「账户实际扣款」才算得出来。",
            color = c.faint, fontSize = 11.sp, lineHeight = 15.sp,
        )
    }
}

@Composable
private fun FxCostRow(item: FxCostItem, onOpen: (Long) -> Unit) {
    val c = V.colors
    val r = item.row
    val leg = item.leg
    val title = when (r.kind) {
        TxKind.TRANSFER -> "${r.accountName} → ${r.toAccountName ?: "?"}"
        else -> r.merchant ?: r.categoryName ?: if (r.kind == TxKind.EXPENSE) "外币消费" else "外币收入"
    }
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(r.id) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${Fmt.day(r.occurredAt)} · $title", color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                money("${Fmt.amount(leg.paidMinor, leg.paidCurrency)} → ${Fmt.amount(leg.gotMinor, leg.gotCurrency)}") +
                    " · 汇率 ${FxCost.rateText(item.result.effectiveRate)}（中间价 ${FxCost.rateText(item.result.midRate)}）",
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
    if (minor >= 0) Money.format(minor, currency) else "省 " + Money.format(-minor, currency)
