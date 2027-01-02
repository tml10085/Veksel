package app.veksel.ui

import app.veksel.tr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.veksel.core.Fx
import app.veksel.core.Money
import app.veksel.data.Category
import app.veksel.data.TransactionRow
import app.veksel.data.TxKind
import app.veksel.data.statMinor
import app.veksel.vekselApp
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/*
 * MD 风格的账单页：没有汇总卡，本月支出用大字直接放在页面上，下面是每日支出柱和分类占比条。
 * 主色是墨黑，颜色只留给数据（分类、图表、收入）。HyperOS 风格不用这里的东西。
 */

/** 月份下拉最多往前列多少个月 */
private const val MONTH_MENU_SIZE = 24

/** 分类占比条最多单列几个分类，剩下的合成「其他」 */
private const val CATEGORY_BAR_TOP = 4

/** 占比不到这么多（2%）的分类不单列，并进「其他」：太细的段看不见，图例里也只会是「0%」 */
private const val CATEGORY_MIN_SHARE = 0.02

/** MD 流水行的分割线从文字处开始：行内边距 16 + 图标 38 + 间距 12 */
private val MD_TX_DIVIDER_INSET = 66.dp

/** 流水行之间的分割线（两种风格让出的宽度不同） */
@Composable
internal fun TxDivider() {
    if (V.hyper) VRowDivider(TX_DIVIDER_INSET)
    else HorizontalDivider(Modifier.padding(start = MD_TX_DIVIDER_INSET), thickness = 1.dp, color = V.colors.divider)
}

/** 顶栏：左边月份胶囊（点开可以直接跳到某个月），右边统计和上/下个月 */
@Composable
internal fun MdMonthBar(
    month: YearMonth,
    thisMonth: YearMonth,
    onPick: (YearMonth) -> Unit,
    onReport: () -> Unit,
) {
    val c = V.colors
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Row(
                Modifier.clip(RoundedCornerShape(18.dp)).background(c.text.copy(alpha = if (c.dark) 0.08f else 0.055f))
                    .clickable { open = true }.padding(start = 14.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("${month.year}年${month.monthValue}月", "${Fmt.monthName(month.monthValue)} ${month.year}"), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Icon(VIcons.ChevronDown, tr("选月份", "Pick month"), Modifier.padding(start = 4.dp).size(16.dp), tint = c.muted)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                (0 until MONTH_MENU_SIZE).map { thisMonth.minusMonths(it.toLong()) }.forEach { m ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (m.year == thisMonth.year) tr("${m.monthValue}月", "${Fmt.monthName(m.monthValue)}") else tr("${m.year}年${m.monthValue}月", "${Fmt.monthName(m.monthValue)} ${m.year}"),
                                fontWeight = if (m == month) FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                        onClick = { open = false; onPick(m) },
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        VIconButton(VIcons.Chart, tr("统计", "Stats"), onClick = onReport)
        VIconButton(VIcons.ChevronLeft, tr("上个月", "Previous month")) { onPick(month.minusMonths(1)) }
        VIconButton(VIcons.ChevronRight, tr("下个月", "Next month"), enabled = month < thisMonth) { if (month < thisMonth) onPick(month.plusMonths(1)) }
    }
}

/** 本月支出大字 + 收入 / 结余 / 外币（或日均）+ 每日支出柱 + 分类占比条；点一下进统计 */
@Composable
internal fun MdSummary(s: SummaryData, rows: List<TransactionRow>?, month: YearMonth, base: String, onClick: () -> Unit) {
    val c = V.colors
    val repo = LocalContext.current.vekselApp.repo
    val categories by remember { repo.observeAllCategories() }.collectAsState(initial = emptyList())
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now(zone)
    val isThisMonth = YearMonth.from(today) == month
    val daysCounted = (if (isThisMonth) today.dayOfMonth else month.lengthOfMonth()).coerceAtLeast(1)
    val main = s.main
    val avg = main.expense / daysCounted
    val daily = remember(rows, base, month) { dailyExpense(rows.orEmpty(), base, month, zone) }
    val split = remember(rows, categories, base) { categorySplit(rows.orEmpty(), categories, base) }
    val number = Money.format(main.expense, main.currency)
    val foreign = s.others.filter { it.expense != 0L }.sortedByDescending { it.expense }

    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (s.converted) tr("本月支出 · 折合 ${main.currency}", "Spent this month · in ${main.currency}") else tr("本月支出 · ${main.currency}", "Spent this month · ${main.currency}"), color = c.muted, fontSize = 13.sp)
            HideAmountsToggle(c.faint)
        }
        AmountText(number, null, c.text, if (number.length > 9) 38.sp else 46.sp, weight = FontWeight.Bold)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            MdStat(tr("收入", "Income"), signedBalance(main.income, main.currency), c.income)
            MdStat(tr("结余", "Net"), signedBalance(main.balance, main.currency), c.text)
            val f = foreign.firstOrNull()
            if (f != null) MdStat(if (s.converted) tr("其中外币", "Foreign part") else tr("外币支出", "Foreign spending"), "${f.currency} ${Money.format(f.expense, f.currency)}", c.text)
            else MdStat(tr("日均", "Daily avg"), Money.format(avg, main.currency), c.text)
        }
        if (foreign.size > 1) {
            Text(
                money(tr("另有 ", "Plus ") + foreign.drop(1).joinToString(" · ") { "${it.currency} ${Money.format(it.expense, it.currency)}" }),
                color = c.muted, fontSize = 12.sp, style = Tnum, modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (s.unconverted > 0) {
            Text(tr("${s.unconverted} 笔外币还没有汇率，没算进去", "${s.unconverted} foreign-currency items have no rate yet and are left out"), color = c.warnText, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
        MdDailyChart(daily, if (isThisMonth) today.dayOfMonth else null, avg, main.currency, Modifier.padding(top = 20.dp))
        if (split.isNotEmpty()) MdCategoryBar(split, Modifier.padding(top = 18.dp))
    }
}

@Composable
private fun MdStat(label: String, value: String, color: Color) {
    Column {
        Text(label, color = V.colors.muted, fontSize = 11.5.sp)
        Text(money(value), color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, style = Tnum, maxLines = 1,
            modifier = Modifier.padding(top = 2.dp))
    }
}

/**
 * 每日支出柱：今天用正文颜色（墨黑），别的日子浅灰；没花钱的日子和还没到的日子只画一条很淡的底线。
 * 花了钱的日子至少 4dp 高，免得几分钱的一天看不见。日均写在上面一行；虚线离底太近（日均远小于最多的一天）时不画。
 */
@Composable
private fun MdDailyChart(daily: LongArray, todayIndex: Int?, avg: Long, currency: String, modifier: Modifier) {
    val c = V.colors
    val idle = c.text.copy(alpha = if (c.dark) 0.20f else 0.14f)
    val baseline = c.text.copy(alpha = if (c.dark) 0.10f else 0.07f)
    val max = (daily.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("每日支出", "Daily spending"), Modifier.weight(1f), color = c.muted, fontSize = 11.5.sp)
            val right = listOfNotNull(
                tr("日均 ", "Avg ") + Money.format(avg, currency),
                todayIndex?.let { tr("今天 ", "Today ") + Money.format(daily[it - 1], currency) },
            ).joinToString(" · ")
            Text(money(right), color = c.muted, fontSize = 11.5.sp, style = Tnum)
        }
        Canvas(Modifier.fillMaxWidth().height(48.dp)) {
            val n = daily.size
            val gap = 3.dp.toPx()
            val w = ((size.width - gap * (n - 1)) / n).coerceAtLeast(1f)
            val lineH = 2.dp.toPx()
            val minH = 4.dp.toPx()
            val r = CornerRadius(2.dp.toPx())
            for (i in 0 until n) {
                val day = i + 1
                val isToday = todayIndex != null && day == todayIndex
                val isFuture = todayIndex != null && day > todayIndex
                val v = if (isFuture) 0L else daily[i]
                val h = if (v <= 0) lineH else (v / max.toFloat() * size.height).coerceAtLeast(minH)
                val color = when {
                    isToday -> if (v > 0) c.text else c.text.copy(alpha = 0.35f)
                    v <= 0 -> baseline
                    else -> idle
                }
                drawRoundRect(color, Offset(i * (w + gap), size.height - h), Size(w, h), r)
            }
            val y = size.height * (1 - avg.toFloat() / max)
            if (avg > 0 && size.height - y >= 8.dp.toPx()) {
                drawLine(c.faint, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(tr("1日", "1"), color = c.faint, fontSize = 10.sp)
            Text(tr("15日", "15"), color = c.faint, fontSize = 10.sp)
            Text(if (todayIndex != null) tr("今天", "Today") else tr("${daily.size}日", "${daily.size}"), color = c.faint, fontSize = 10.sp)
        }
    }
}

/** 一个分类在占比条里：名字（用来找色调）和折成主币种的支出 */
internal class CategoryShare(val name: String, val amount: Long)

private const val OTHER = "其他"

/**
 * 这个月的支出按一级分类分（折成主币种，没有汇率的不算）：最多 [CATEGORY_BAR_TOP] 个单列，
 * 占比不到 [CATEGORY_MIN_SHARE] 的和排在后面的合成「其他」（本来就叫「其他」的分类也并进去）。
 */
internal fun categorySplit(rows: List<TransactionRow>, categories: List<Category>, base: String): List<CategoryShare> {
    val byId = categories.associateBy { it.id }
    val sums = LinkedHashMap<String, Long>()
    for (r in rows) {
        if (r.kind != TxKind.EXPENSE) continue
        val v = Fx.toBase(r.statMinor ?: continue, r.currency, r.rateToBase, r.baseCurrency, base) ?: continue
        if (v <= 0) continue
        val cat = r.categoryId?.let { byId[it] }
        val top = cat?.parentId?.let { byId[it] } ?: cat
        val name = top?.name ?: "未分类"
        sums[name] = (sums[name] ?: 0L) + v
    }
    val total = sums.values.sum().takeIf { it > 0 } ?: return emptyList()
    val sorted = sums.entries.sortedByDescending { it.value }.map { CategoryShare(it.key, it.value) }
    val (big, small) = sorted.partition { it.name != OTHER && it.amount.toDouble() / total >= CATEGORY_MIN_SHARE }
    val shown = big.take(CATEGORY_BAR_TOP)
    val rest = big.drop(CATEGORY_BAR_TOP) + small
    if (rest.isEmpty()) return shown
    // 只剩一个分类没单列，而且不是「其他」，就直接写它的名字
    val tail = if (rest.size == 1 && rest[0].name != OTHER && shown.size < CATEGORY_BAR_TOP) rest[0]
    else CategoryShare(OTHER, rest.sumOf { it.amount })
    return shown + tail
}

/** 分类占比条：一条细条按比例分段，下面是图例 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MdCategoryBar(split: List<CategoryShare>, modifier: Modifier) {
    val c = V.colors
    val total = split.sumOf { it.amount }.coerceAtLeast(1L)
    val hues = split.map { categoryHue(TxKind.EXPENSE, it.name) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            split.forEachIndexed { i, sh ->
                Box(Modifier.weight((sh.amount.toFloat() / total).coerceAtLeast(0.01f)).height(8.dp).background(hues[i]))
            }
        }
        FlowRow(
            Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            split.forEachIndexed { i, sh ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(hues[i]))
                    Text(app.veksel.catName(sh.name), color = c.muted, fontSize = 11.5.sp, modifier = Modifier.padding(start = 5.dp))
                    Text(sharePercent(sh.amount, total), color = c.text, fontSize = 11.5.sp, style = Tnum,
                        modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

private val weekdayNames: List<String> get() = if (app.veksel.Lang.english) listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    else listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/** 日期组头：大号日期数字 +「今天 · 周三」，右边当天合计 */
@Composable
internal fun MdDayHeader(day: LocalDate, today: LocalDate, subtotal: String?) {
    val c = V.colors
    val wd = weekdayNames[day.dayOfWeek.value - 1]
    val rel = when (day) {
        today -> tr("今天", "Today")
        today.minusDays(1) -> tr("昨天", "Yesterday")
        else -> null
    }
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)) {
        Text("${day.dayOfMonth}", Modifier.alignByBaseline(), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp, style = Tnum)
        Text(listOfNotNull(rel, wd).joinToString(" · "), Modifier.alignByBaseline().padding(start = 8.dp), color = c.muted, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        if (subtotal != null) {
            Text(subtotal, Modifier.alignByBaseline().padding(start = 8.dp), color = c.muted, fontSize = 12.sp, style = Tnum, maxLines = 1)
        }
    }
}

/** 占比写法：四舍五入到整数，不到 1% 写「<1%」 */
private fun sharePercent(part: Long, total: Long): String {
    val p = part * 100.0 / total
    return if (p > 0 && p < 0.5) "<1%" else "${Math.round(p)}%"
}
