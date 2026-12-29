package app.veksel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.veksel.core.Fx
import app.veksel.core.Money
import app.veksel.data.KindTotal
import app.veksel.data.TransactionRow
import app.veksel.data.TxKind
import app.veksel.data.TxOrigin
import app.veksel.vekselApp
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** 左右滑动超过这么多像素切换月份 */
private const val MONTH_SWIPE_PX = 120f

/** 账单（首页）：本月汇总、待确认横幅、按天分组的流水 */
@Composable
fun TransactionsTab(
    onOpen: (Long) -> Unit,
    onSetup: () -> Unit,
    pendingCount: Int,
    onOpenPending: () -> Unit,
    onReport: () -> Unit,
) {
    val repo = LocalContext.current.vekselApp.repo
    val c = V.colors
    val hyper = V.hyper
    val zone = remember { ZoneId.systemDefault() }
    val thisMonth = YearMonth.now(zone)
    var month by rememberSaveable { mutableStateOf(thisMonth) }
    val from = remember(month) { month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() }
    val to = remember(month) { month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() }
    val rows by remember(from, to) { repo.transactions.observeRowsBetween(from, to) }.collectAsState(initial = null)
    val totals by remember(from, to) { repo.transactions.observeTotals(from, to) }.collectAsState(initial = emptyList())
    val anyTx by remember { repo.transactions.observeRows(1) }.collectAsState(initial = emptyList())
    val base by repo.settings.base.collectAsState()
    val converted by repo.settings.summaryConverted.collectAsState()
    val status = rememberSetupStatus()
    var reminderTick by remember { mutableIntStateOf(0) }

    val canNext = month < thisMonth
    val prev = { month = month.minusMonths(1) }
    val next = { if (month < thisMonth) month = month.plusMonths(1) }

    LazyColumn(
        Modifier.fillMaxSize().pointerInput(month) {
            var drag = 0f
            detectHorizontalDragGestures(
                onDragStart = { drag = 0f },
                onDragEnd = {
                    if (drag > MONTH_SWIPE_PX) prev() else if (drag < -MONTH_SWIPE_PX) next()
                },
            ) { _, d -> drag += d }
        },
        contentPadding = PaddingValues(bottom = navClearance(extra = 56.dp)),
    ) {
        item(key = "top") {
            val monthLabel = "${month.monthValue} 月"
            VTopBar(
                title = if (hyper) "账单" else monthLabel,
                subtitle = if (hyper) "${month.year} 年 ${month.monthValue} 月" else "${month.year}",
            ) {
                VIconButton(VIcons.Chart, "统计", onClick = onReport)
                VIconButton(VIcons.ChevronLeft, "上个月", onClick = prev)
                VIconButton(VIcons.ChevronRight, "下个月", enabled = canNext, onClick = next)
            }
        }

        item(key = "summary") {
            val s = summaryOf(rows, totals, base, converted)
            if (hyper) SummaryTiles(s, onReport) else SummaryCard(s, onReport)
        }

        if (pendingCount > 0) item(key = "pending") {
            PendingBanner(pendingCount, onOpenPending)
        }

        if (!status.allGood) item(key = "setup") {
            Notice(
                text = "还有 ${status.missing} 项设置没完成，自动记账可能收不到通知",
                bg = Color(0xFFC2412D).copy(alpha = if (c.dark) 0.25f else 0.10f),
                actions = listOf("去设置" to onSetup),
            )
        }

        // reminderTick 变了就重新判断（点了「过几天再说」）
        if (reminderTick >= 0 && exportReminderDue(repo.settings, anyTx.size)) item(key = "export-reminder") {
            Notice(
                text = "该备份了：${lastExportText(repo.settings.lastExportAt)}。数据只存在这台手机上。",
                bg = c.primarySoft,
                actions = listOf(
                    "过几天再说" to {
                        repo.settings.exportReminderSnoozedUntil = System.currentTimeMillis() + EXPORT_SNOOZE_MILLIS
                        reminderTick++
                    },
                    "去导出" to onSetup,
                ),
            )
        }

        val list = rows ?: return@LazyColumn
        if (list.isEmpty()) item(key = "empty") {
            Text(
                if (month == thisMonth) "这个月还没有记录。\n点右下角「记一笔」，或者下拉控制中心点「记一笔」磁贴。"
                else "这个月没有记录。",
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                color = c.muted, fontSize = 14.sp, lineHeight = 22.sp,
            )
        }

        val days = list.groupBy { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }
        val today = LocalDate.now(zone)
        for ((day, dayRows) in days) {
            item(key = "h$day") { SectionHeader(dayLabel(day, today, hyper), daySubtotal(dayRows, base, converted)?.let { money(it) }) }
            item(key = "d$day") {
                VCard {
                    dayRows.forEachIndexed { i, r ->
                        if (i > 0) VRowDivider()
                        TransactionItem(r, base, converted) { onOpen(r.id) }
                    }
                }
            }
        }
    }
}

private val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/** MD：「今天 · 12月29日 周二」；HyperOS：「今天」/「12月27日 周日」 */
private fun dayLabel(day: LocalDate, today: LocalDate, hyper: Boolean): String {
    val wd = weekdays[day.dayOfWeek.value - 1]
    val date = if (day.year == today.year) "${day.monthValue}月${day.dayOfMonth}日 $wd"
    else "${day.year}年${day.monthValue}月${day.dayOfMonth}日 $wd"
    val rel = when (day) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> null
    }
    return when {
        rel == null -> date
        hyper -> rel
        else -> "$rel · $date"
    }
}

/**
 * 当日小计（不算转账）。按币种分开："-122.00 DKK · -39.00 CNY"；
 * 折算模式下有汇率的都折成主币种，只有还没汇率的才单列原币种。
 */
internal fun daySubtotal(items: List<TransactionRow>, base: String, converted: Boolean): String? {
    val sums = LinkedHashMap<String, Long>()
    for (r in items) {
        val sign = when (r.kind) {
            TxKind.EXPENSE -> -1
            TxKind.INCOME -> 1
            TxKind.TRANSFER -> continue
        }
        val inBase = if (converted) Fx.toBase(r.amountMinor, r.currency, r.rateToBase, r.baseCurrency, base) else null
        val key = if (inBase != null) base else r.currency
        sums[key] = (sums[key] ?: 0L) + sign * (inBase ?: r.amountMinor)
    }
    if (sums.isEmpty()) return null
    return sums.entries
        .sortedBy { if (it.key == base) 0 else 1 }
        .joinToString(" · ") { (cur, v) -> (if (v > 0) "+" else if (v < 0) "-" else "") + Money.format(kotlin.math.abs(v), cur) + " " + cur }
}

// ---------------------------------------------------------------- 汇总

private class CurrencyTotals(val currency: String, val expense: Long, val income: Long) {
    val balance: Long get() = income - expense
}

/** 按币种汇总，主币种排第一；没有任何记录时也给主币种一份 0 */
private fun byCurrency(totals: List<KindTotal>, base: String): List<CurrencyTotals> {
    val currencies = (listOf(base) + totals.map { it.currency }).distinct()
    return currencies.map { cur ->
        CurrencyTotals(
            cur,
            expense = totals.filter { it.currency == cur && it.kind == TxKind.EXPENSE }.sumOf { it.totalMinor },
            income = totals.filter { it.currency == cur && it.kind == TxKind.INCOME }.sumOf { it.totalMinor },
        )
    }.filterIndexed { i, t -> i == 0 || t.expense != 0L || t.income != 0L }
}

/** 首页汇总：主币种（或折算后）的一份，加上其他币种的原币金额 */
private class SummaryData(
    val main: CurrencyTotals,
    val others: List<CurrencyTotals>,
    val converted: Boolean,
    /** 折算模式下还没有汇率、没算进去的笔数 */
    val unconverted: Int,
)

private fun summaryOf(rows: List<TransactionRow>?, totals: List<KindTotal>, base: String, converted: Boolean): SummaryData {
    val list = byCurrency(totals, base)
    if (!converted || rows == null) return SummaryData(list.first(), list.drop(1), false, 0)
    var expense = 0L
    var income = 0L
    var missing = 0
    for (r in rows) {
        if (r.kind == TxKind.TRANSFER) continue
        val v = Fx.toBase(r.amountMinor, r.currency, r.rateToBase, r.baseCurrency, base)
        when {
            v == null -> missing++
            r.kind == TxKind.EXPENSE -> expense += v
            else -> income += v
        }
    }
    return SummaryData(CurrencyTotals(base, expense, income), list.drop(1), true, missing)
}

internal fun signedBalance(minor: Long, currency: String): String =
    (if (minor > 0) "+" else if (minor < 0) "-" else "") + Money.format(kotlin.math.abs(minor), currency)

/**
 * MD：一张主色汇总卡。主币种（折算模式下是全部折合成主币种）大字，
 * 其他币种的原币金额在下面各占一行。点一下进统计。
 */
@Composable
private fun SummaryCard(s: SummaryData, onClick: () -> Unit) {
    val c = V.colors
    val main = s.main
    val onCard = c.onPrimary
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp)).background(c.primary).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (s.converted) "本月支出 · 折合 ${main.currency}" else "本月支出 · ${main.currency}",
                Modifier.weight(1f), color = onCard.copy(alpha = 0.75f), fontSize = 11.sp)
            HideAmountsToggle(onCard.copy(alpha = 0.75f))
        }
        AmountText(Money.format(main.expense, main.currency), main.currency, onCard, 26.sp,
            Modifier.padding(top = 2.dp, bottom = 10.dp), weight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            SummarySplit("收入", signedBalance(main.income, main.currency), onCard)
            SummarySplit("结余", signedBalance(main.balance, main.currency), onCard)
        }
        s.others.forEach { t ->
            HorizontalDivider(Modifier.padding(top = 10.dp, bottom = 8.dp), color = onCard.copy(alpha = 0.18f))
            Row(Modifier.fillMaxWidth()) {
                Text(money((if (s.converted) "其中 " else "") + "${t.currency} 支出 ${Money.format(t.expense, t.currency)}"), Modifier.weight(1f),
                    color = onCard.copy(alpha = 0.85f), fontSize = 11.sp, style = Tnum)
                Text(money("收入 ${Money.format(t.income, t.currency)}"), color = onCard.copy(alpha = 0.85f), fontSize = 11.sp, style = Tnum)
            }
        }
        if (s.unconverted > 0) {
            Text("${s.unconverted} 笔外币还没有汇率，没算进去", color = onCard.copy(alpha = 0.85f), fontSize = 11.sp,
                modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun SummarySplit(label: String, value: String, color: Color) {
    Column {
        Text(label, color = color.copy(alpha = 0.75f), fontSize = 11.sp)
        Text(money(value), color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold, style = Tnum, modifier = Modifier.padding(top = 2.dp))
    }
}

/**
 * HyperOS：最上面一整块是本月支出（主币种大字，其他币种的支出小字列在下面），
 * 下面一排两小块是收入和结余。
 */
@Composable
private fun SummaryTiles(s: SummaryData, onClick: () -> Unit) {
    val c = V.colors
    val main = s.main
    Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            Modifier.fillMaxWidth().vSurface().clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (s.converted) "本月支出 · 折合" else "本月支出", Modifier.weight(1f), color = c.muted, fontSize = 12.sp)
                HideAmountsToggle()
            }
            AmountText(Money.format(main.expense, main.currency), main.currency, c.text, 32.sp,
                Modifier.padding(top = 2.dp), weight = FontWeight.Bold)
            val others = s.others.filter { it.expense != 0L }
            if (others.isNotEmpty()) {
                Text(
                    money((if (s.converted) "其中 " else "") +
                        others.joinToString("   ") { "${it.currency} ${Money.format(it.expense, it.currency)}" }),
                    color = c.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, style = Tnum,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (s.unconverted > 0) {
                Text("${s.unconverted} 笔外币还没有汇率，没算进去", color = c.warnText, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SmallTile("收入 ${main.currency}", Money.format(main.income, main.currency), c.income, Modifier.weight(1f))
            SmallTile("结余 ${main.currency}", signedBalance(main.balance, main.currency), c.text, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SmallTile(label: String, value: String, color: Color, modifier: Modifier) {
    val c = V.colors
    Column(modifier.vSurface().padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(label, color = c.muted, fontSize = 11.sp)
        Text(money(value), color = color, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, style = Tnum,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}

// ---------------------------------------------------------------- 横幅

/** 「N 笔待确认」：MD 是琥珀色横幅，HyperOS 是白色长条 + 橙点 */
@Composable
private fun PendingBanner(count: Int, onClick: () -> Unit) {
    val c = V.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
            .vSurface(RoundedCornerShape(if (V.hyper) 18.dp else 14.dp), c.warnBg).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (V.hyper) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(c.warnDot))
            Text("$count 笔待确认", Modifier.weight(1f).padding(start = 8.dp), color = c.warnText, fontSize = 14.sp)
            Text("›", color = c.muted, fontSize = 16.sp)
        } else {
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).background(c.warnDot).padding(horizontal = 7.dp, vertical = 1.dp),
            ) { Text("$count", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            Text("笔待确认", Modifier.weight(1f).padding(start = 6.dp), color = c.warnText, fontSize = 13.sp)
            Text("去核对 ›", color = c.warnText, fontSize = 13.sp)
        }
    }
}

/** 一般提示条：一行字 + 右下角几个文字按钮 */
@Composable
private fun Notice(text: String, bg: Color, actions: List<Pair<String, () -> Unit>>) {
    val c = V.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp)).background(bg).padding(start = 14.dp, end = 4.dp, top = 12.dp),
    ) {
        Text(text, color = c.text, fontSize = 13.sp, modifier = Modifier.padding(end = 10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            actions.forEach { (label, onClick) -> TextButton(onClick = onClick) { Text(label, color = c.primary) } }
        }
    }
}

// ---------------------------------------------------------------- 一行流水

@Composable
internal fun TransactionItem(r: TransactionRow, base: String, converted: Boolean, onClick: () -> Unit) {
    val c = V.colors
    val hyper = V.hyper
    val transferRoute = if (r.kind == TxKind.TRANSFER) "${r.accountName} → ${r.toAccountName ?: "?"}" else null
    val title = when (r.kind) {
        TxKind.TRANSFER -> r.merchant ?: transferRoute!!
        TxKind.EXPENSE -> r.merchant ?: r.categoryName ?: "支出"
        TxKind.INCOME -> r.merchant ?: r.categoryName ?: "收入"
    }
    val originTag = when (r.origin) {
        TxOrigin.SCREENSHOT_OCR -> "截图"
        TxOrigin.IMPORT -> "导入"
        TxOrigin.RECURRING -> "周期"
        else -> null
    }
    val where = if (r.kind == TxKind.TRANSFER) transferRoute.takeIf { r.merchant != null } else r.accountName
    val category = r.categoryName.takeIf { r.kind != TxKind.TRANSFER && r.merchant != null }
    // MD：分类 · 账户 · 备注（时间在金额下面）；HyperOS：时间 · 账户 · 备注
    val sub = if (hyper) listOfNotNull(Fmt.time(r.occurredAt), where, r.note, originTag)
    else listOfNotNull(category, where, r.note, originTag)

    // 主币种只显示数字，其他币种后面带币种
    val number = signedNumber(r.kind, r.amountMinor, r.currency)
    val currency = r.currency.takeIf { it != base }
    val transferTo = if (r.kind == TxKind.TRANSFER && r.toAmountMinor != null && r.toAccountCurrency != null &&
        !r.toAccountCurrency.equals(r.currency, ignoreCase = true)
    ) "→ " + Fmt.amount(r.toAmountMinor, r.toAccountCurrency) else null

    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = if (hyper) 11.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (hyper) 12.dp else 11.dp),
    ) {
        CategoryIcon(r.kind, r.categoryName, if (hyper) 34.dp else 36.dp, r.categoryIcon)
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = if (hyper) 15.sp else 14.sp,
                fontWeight = if (hyper) FontWeight.Medium else FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) {
                Text(sub.joinToString(" · "), color = c.faint, fontSize = 11.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            AmountText(number, currency, amountColor(r.kind), if (hyper) 15.sp else 14.sp)
            // 外币：折算模式下小字显示折合主币种多少
            val approx = if (converted && r.kind != TxKind.TRANSFER && !r.currency.equals(base, ignoreCase = true)) {
                Fx.toBase(r.amountMinor, r.currency, r.rateToBase, r.baseCurrency, base)?.let { "≈ " + Money.format(it, base) }
            } else null
            val small = transferTo ?: if (hyper) approx else listOfNotNull(approx, Fmt.time(r.occurredAt)).joinToString(" · ")
            if (small != null) {
                Text(small, color = c.faint, fontSize = 10.sp, style = Tnum, maxLines = 1)
            }
        }
    }
}

