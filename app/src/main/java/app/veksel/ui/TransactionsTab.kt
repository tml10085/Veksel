package app.veksel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import app.veksel.data.isFlow
import app.veksel.data.statMinor
import app.veksel.data.TxOrigin
import app.veksel.vekselApp
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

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

    // 左右滑动留给底栏三个页面切换；月份用顶部箭头切
    LazyColumn(
        Modifier.fillMaxSize(),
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
            if (hyper) SummaryTiles(s, rows, month, base, onReport) else SummaryCard(s, onReport)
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
                        if (i > 0) VRowDivider(TX_DIVIDER_INSET)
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
 * 当日小计（不算转账；支出扣掉冲减，冲减用的收入不算）。按币种分开："-122.00 DKK · -39.00 CNY"；
 * 折算模式下有汇率的都折成主币种，只有还没汇率的才单列原币种。
 */
internal fun daySubtotal(items: List<TransactionRow>, base: String, converted: Boolean): String? {
    val sums = LinkedHashMap<String, Long>()
    for (r in items) {
        val minor = r.statMinor ?: continue
        val sign = if (r.kind == TxKind.EXPENSE) -1 else 1
        val inBase = if (converted) Fx.toBase(minor, r.currency, r.rateToBase, r.baseCurrency, base) else null
        val key = if (inBase != null) base else r.currency
        sums[key] = (sums[key] ?: 0L) + sign * (inBase ?: minor)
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
        val minor = r.statMinor ?: continue
        val v = Fx.toBase(minor, r.currency, r.rateToBase, r.baseCurrency, base)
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

/** HyperOS 流水行的分割线从文字处开始：左边让出 色条 4 + 间距 10 + 图标 34 + 间距 10 + 行内边距 14 */
internal val TX_DIVIDER_INSET = 72.dp

/** 汇总卡上币种代码后面的中文名，没有的就只显示代码 */
private val currencyNames = mapOf(
    "DKK" to "克朗", "CNY" to "人民币", "EUR" to "欧元", "SEK" to "瑞典克朗", "NOK" to "挪威克朗",
    "USD" to "美元", "GBP" to "英镑", "JPY" to "日元", "HKD" to "港币", "CHF" to "瑞士法郎",
)

/** 折算模式下各币种的支出（都折成主币种），主币种排第一，其余按金额从大到小；没有汇率的笔不算 */
private fun expenseSplit(rows: List<TransactionRow>, base: String): List<Pair<String, Long>> {
    val sums = LinkedHashMap<String, Long>()
    for (r in rows) {
        if (r.kind != TxKind.EXPENSE) continue
        val v = Fx.toBase(r.statMinor ?: continue, r.currency, r.rateToBase, r.baseCurrency, base) ?: continue
        val cur = r.currency.uppercase()
        sums[cur] = (sums[cur] ?: 0L) + v
    }
    return sums.entries.filter { it.value > 0 }
        .sortedWith(compareBy<Map.Entry<String, Long>> { if (it.key.equals(base, true)) 0 else 1 }.thenByDescending { it.value })
        .map { it.key to it.value }
}

/** 这个月每天的支出（折成主币种；没有汇率的笔不算），下标 0 = 1 号 */
private fun dailyExpense(rows: List<TransactionRow>, base: String, month: YearMonth, zone: ZoneId): LongArray {
    val out = LongArray(month.lengthOfMonth())
    for (r in rows) {
        if (r.kind != TxKind.EXPENSE) continue
        val day = Instant.ofEpochMilli(r.occurredAt).atZone(zone).toLocalDate()
        if (YearMonth.from(day) != month) continue
        val v = Fx.toBase(r.statMinor ?: continue, r.currency, r.rateToBase, r.baseCurrency, base) ?: continue
        out[day.dayOfMonth - 1] += v
    }
    return out
}

/**
 * HyperOS 首页汇总（便当格）：
 * 左边一张纯色主卡（颜色可在设置里选）：本月支出大字 + 各币种占比条；
 * 右边两张白色小卡：外币支出（最多两种，没有外币时换成日均支出）和本月收入。
 * 两边按内容对齐高度。下面一行是这个月每天的支出短柱。
 */
@Composable
private fun SummaryTiles(s: SummaryData, rows: List<TransactionRow>?, month: YearMonth, base: String, onClick: () -> Unit) {
    val c = V.colors
    val main = s.main
    val heroKey by LocalContext.current.vekselApp.repo.settings.heroColor.collectAsState()
    val hero = HeroColors.of(heroKey)
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now(zone)
    val isThisMonth = YearMonth.from(today) == month
    val daysCounted = if (isThisMonth) today.dayOfMonth else month.lengthOfMonth()
    val split = remember(rows, base, s.converted) { if (s.converted) expenseSplit(rows.orEmpty(), base) else emptyList() }
    val daily = remember(rows, base, month) { dailyExpense(rows.orEmpty(), base, month, zone) }
    val foreign = s.others.filter { it.expense != 0L }
        .sortedByDescending { t -> split.firstOrNull { it.first.equals(t.currency, true) }?.second ?: 0L }

    Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HeroCard(s, split, hero, onClick, Modifier.weight(1.35f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (foreign.isNotEmpty()) {
                    SideTile("外币支出", Modifier.weight(1f)) {
                        foreign.take(2).forEach { t ->
                            Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.Bottom) {
                                Text(money(Money.format(t.expense, t.currency)), Modifier.weight(1f), color = c.text,
                                    fontSize = 15.sp, fontWeight = FontWeight.Bold, style = Tnum, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t.currency, color = c.faint, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
                            }
                        }
                    }
                } else {
                    SideTile("日均支出", Modifier.weight(1f)) {
                        Text(money(Money.format(main.expense / daysCounted.coerceAtLeast(1), main.currency)), color = c.text,
                            fontSize = 17.sp, fontWeight = FontWeight.Bold, style = Tnum, maxLines = 1,
                            modifier = Modifier.padding(top = 6.dp))
                        Text("共 $daysCounted 天", color = c.faint, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                SideTile("本月收入", Modifier.weight(1f)) {
                    Text(money(signedBalance(main.income, main.currency)), color = c.income, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold, style = Tnum, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        DailyBars(daily, if (isThisMonth) today.dayOfMonth else null, main.expense / daysCounted.coerceAtLeast(1), main.currency, hero)
    }
}

/** 主卡：纯色底，字全是白色 */
@Composable
private fun HeroCard(s: SummaryData, split: List<Pair<String, Long>>, hero: Color, onClick: () -> Unit, modifier: Modifier) {
    val on = Color.White
    val main = s.main
    val number = Money.format(main.expense, main.currency)
    Column(
        modifier.clip(RoundedCornerShape(22.dp)).background(hero).clickable(onClick = onClick)
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (s.converted) "本月支出 · 折算" else "本月支出", Modifier.weight(1f), color = on.copy(alpha = 0.8f), fontSize = 12.sp)
            HideAmountsToggle(on.copy(alpha = 0.8f))
        }
        AmountText(number, null, on, if (number.length > 9) 26.sp else 32.sp, Modifier.padding(top = 2.dp), weight = FontWeight.Bold)
        val name = currencyNames[main.currency.uppercase()]
        Text(if (name != null) "${main.currency} · $name" else main.currency, color = on.copy(alpha = 0.8f), fontSize = 12.sp,
            modifier = Modifier.padding(top = 2.dp))
        if (s.unconverted > 0) {
            Text("${s.unconverted} 笔外币还没有汇率，没算进去", color = on.copy(alpha = 0.85f), fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp, end = 8.dp))
        }
        Spacer(Modifier.weight(1f))
        if (split.size > 1) {
            // 前三种单列，剩下的合成「其他」；颜色是白色的四个深浅
            val parts = if (split.size > 4) split.take(3) + ("其他" to split.drop(3).sumOf { it.second }) else split
            val total = parts.sumOf { it.second }.coerceAtLeast(1L)
            val shades = listOf(1f, 0.6f, 0.38f, 0.22f)
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                parts.forEachIndexed { i, (_, v) ->
                    Box(Modifier.weight((v.toFloat() / total).coerceAtLeast(0.02f)).height(6.dp)
                        .clip(RoundedCornerShape(3.dp)).background(on.copy(alpha = shades[i])))
                }
            }
            parts.withIndex().chunked(2).forEach { pair ->
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { (i, p) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).clip(RoundedCornerShape(2.dp)).background(on.copy(alpha = shades[i])))
                            Text("${p.first} ${percentOf(p.second, total)}", color = on.copy(alpha = 0.9f), fontSize = 11.sp,
                                style = Tnum, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun percentOf(part: Long, total: Long): String = "${Math.round(part * 100.0 / total)}%"

@Composable
private fun SideTile(label: String, modifier: Modifier, content: @Composable () -> Unit) {
    val c = V.colors
    Column(modifier.fillMaxWidth().vSurface(RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 11.dp)) {
        Text(label, color = c.muted, fontSize = 11.sp)
        content()
    }
}

/** 每日支出短柱：一个月每天一根，今天这根用主卡颜色；还没到的日子只画一条底线 */
@Composable
private fun DailyBars(daily: LongArray, todayIndex: Int?, avg: Long, currency: String, hero: Color) {
    val c = V.colors
    val idle = c.text.copy(alpha = if (c.dark) 0.18f else 0.12f)
    val future = c.text.copy(alpha = 0.06f)
    val right = if (todayIndex != null) "今天 " + Money.format(daily[todayIndex - 1], currency) else "日均 " + Money.format(avg, currency)
    Column(Modifier.fillMaxWidth().vSurface(RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row {
            Text("每日支出", Modifier.weight(1f), color = c.muted, fontSize = 11.sp)
            Text(money(right), color = c.muted, fontSize = 11.sp, style = Tnum)
        }
        Canvas(Modifier.fillMaxWidth().padding(top = 8.dp).height(34.dp)) {
            val n = daily.size
            val gap = 3.dp.toPx()
            val w = ((size.width - gap * (n - 1)) / n).coerceAtLeast(1f)
            val max = (daily.maxOrNull() ?: 0L).coerceAtLeast(1L).toFloat()
            val minH = 2.dp.toPx()
            val r = CornerRadius(2.dp.toPx())
            for (i in 0 until n) {
                val isFuture = todayIndex != null && i + 1 > todayIndex
                val h = if (isFuture) minH else (daily[i] / max * size.height).coerceAtLeast(minH)
                val color = when {
                    isFuture -> future
                    todayIndex != null && i + 1 == todayIndex -> hero
                    else -> idle
                }
                drawRoundRect(color, Offset(i * (w + gap), size.height - h), Size(w, h), r)
            }
        }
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
        TxKind.ADJUST -> "余额调整"
    }
    val originTag = when (r.origin) {
        TxOrigin.SCREENSHOT_OCR -> "截图"
        TxOrigin.IMPORT -> "导入"
        TxOrigin.RECURRING -> "周期"
        else -> null
    }
    val where = if (r.kind == TxKind.TRANSFER) transferRoute.takeIf { r.merchant != null } else r.accountName
    val category = r.categoryName.takeIf { r.kind.isFlow && r.merchant != null }
    // 冲减用的收入：标出冲减的是哪笔，不算收入
    val offsetTag = if (r.offsetOfId != null) "冲减 " + (r.offsetTargetName ?: "一笔支出") else null
    // MD：分类 · 账户 · 备注（时间在金额下面）；HyperOS：时间 · 账户 · 备注
    val sub = if (hyper) listOfNotNull(Fmt.time(r.occurredAt), offsetTag, where, r.note, originTag)
    else listOfNotNull(offsetTag, category, where, r.note, originTag)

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
        horizontalArrangement = Arrangement.spacedBy(if (hyper) 10.dp else 11.dp),
    ) {
        if (hyper) {
            // 左边分类色条（和图标一样高），图标用中性浅灰底：颜色只在色条上出现一次
            Box(Modifier.width(4.dp).height(34.dp).clip(RoundedCornerShape(2.dp)).background(categoryHue(r.kind, r.categoryName)))
            CategoryIcon(r.kind, r.categoryName, 34.dp, r.categoryIcon, neutral = true)
        } else {
            CategoryIcon(r.kind, r.categoryName, 36.dp, r.categoryIcon)
        }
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
            val approx = if (converted && r.kind.isFlow && !r.currency.equals(base, ignoreCase = true)) {
                Fx.toBase(r.amountMinor, r.currency, r.rateToBase, r.baseCurrency, base)?.let { "≈ " + Money.format(it, base) }
            } else null
            // 被冲减过的支出：小字显示冲减后实际花了多少
            val net = if (r.kind == TxKind.EXPENSE && r.offsetTotalMinor > 0) {
                "冲减后 " + Money.format((r.amountMinor - r.offsetTotalMinor).coerceAtLeast(0), r.currency)
            } else null
            val small = transferTo ?: if (hyper) listOfNotNull(net, approx).joinToString(" · ").ifEmpty { null }
            else listOfNotNull(net, approx, Fmt.time(r.occurredAt)).joinToString(" · ")
            if (small != null) {
                Text(small, color = c.faint, fontSize = 10.sp, style = Tnum, maxLines = 1)
            }
        }
    }
}

