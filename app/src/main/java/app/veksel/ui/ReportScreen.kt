package app.veksel.ui

import app.veksel.tr

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.veksel.core.Fx
import app.veksel.core.Money
import app.veksel.data.Account
import app.veksel.data.Category
import app.veksel.data.FxCostSummary
import app.veksel.data.TransactionRow
import app.veksel.data.TxKind
import app.veksel.data.inStats
import app.veksel.data.statMinor
import app.veksel.vekselApp
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

private enum class ReportView { STATS, CALENDAR }
private enum class ReportPeriod { MONTH, YEAR }

/** 「未分类」在分组里的键 */
private const val NO_CATEGORY = -1L

/** 饼图各块的颜色（按金额从大到小依次取） */
private val SLICE_COLORS = listOf(
    Color(0xFF2F7DE1), Color(0xFFF29A2E), Color(0xFF22A35A), Color(0xFFE5484D), Color(0xFF8E5CF7),
    Color(0xFF14B8A6), Color(0xFFEC4899), Color(0xFFB59A12), Color(0xFF0EA5E9), Color(0xFF8A8F98),
)

internal data class Slice(
    val key: Long,
    val name: String,
    /** 给 CategoryIcon 找默认图标用的分类名 */
    val catName: String?,
    val icon: String?,
    val amount: Long,
    val count: Int,
)

/** 一笔交易折成主币种后的金额（没汇率是 null） */
internal class Conv(val row: TransactionRow, val base: Long?)

/**
 * 统计和日历。数据都折算成主币种（没汇率的单独提示），不算转账。
 * 统计：月/年概览、按一级分类的环形图，点一块看二级分类，再点看明细；年视图多一张按月柱状图。
 * 日历：每天的支出/收入，点某天看当天的账。两边共用账户、币种、关键词筛选。
 */
@Composable
fun ReportScreen(onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    val c = V.colors
    val zone = remember { ZoneId.systemDefault() }
    val thisMonth = YearMonth.now(zone)
    val today = LocalDate.now(zone)

    var view by rememberSaveable { mutableStateOf(ReportView.STATS) }
    var period by rememberSaveable { mutableStateOf(ReportPeriod.MONTH) }
    var month by rememberSaveable { mutableStateOf(thisMonth) }
    var kind by rememberSaveable { mutableStateOf(TxKind.EXPENSE) }
    var accountId by rememberSaveable { mutableStateOf(0L) }
    var currency by rememberSaveable { mutableStateOf("") }
    var keyword by rememberSaveable { mutableStateOf("") }
    var drillParent by rememberSaveable { mutableStateOf<Long?>(null) }
    var drillChild by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }

    val yearMode = view == ReportView.STATS && period == ReportPeriod.YEAR
    val start = if (yearMode) LocalDate.of(month.year, 1, 1) else month.atDay(1)
    val end = if (yearMode) start.plusYears(1) else start.plusMonths(1)
    val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
    val to = end.atStartOfDay(zone).toInstant().toEpochMilli()

    val rows by remember(from, to) { repo.transactions.observeRowsBetween(from, to) }.collectAsState(initial = null)
    val categories by remember { repo.observeAllCategories() }.collectAsState(initial = emptyList())
    val accounts by remember { repo.accounts.observeAll() }.collectAsState(initial = emptyList())
    val base by repo.settings.base.collectAsState()

    // 换了时间段、类型或筛选条件，退回到第一层
    LaunchedEffect(from, kind, accountId, currency, keyword) { drillParent = null; drillChild = null }

    val kw = keyword.trim()
    val filtered = remember(rows, accountId, currency, kw) {
        rows.orEmpty().filter { r ->
            r.inStats &&
                (accountId == 0L || r.accountId == accountId) &&
                (currency.isEmpty() || r.currency.equals(currency, ignoreCase = true)) &&
                (kw.isEmpty() || listOfNotNull(r.merchant, r.note, r.categoryName, app.veksel.catName(r.categoryName), r.accountName, app.veksel.accName(r.accountName)).any { it.contains(kw, ignoreCase = true) })
        }
    }
    val conv = remember(filtered, base) {
        filtered.map { Conv(it, Fx.toBase(it.statMinor ?: 0L, it.currency, it.rateToBase, it.baseCurrency, base)) }
    }
    val catById = remember(categories) { categories.associateBy { it.id } }
    // 换汇成本：转账也要算，所以用没按统计口径筛过的流水；只跟账户筛选（转出或转入是这个账户都算）
    val fxRows = remember(rows, accountId) {
        rows.orEmpty().filter { accountId == 0L || it.accountId == accountId || it.toAccountId == accountId }
    }
    var fxSummary by remember { mutableStateOf<FxCostSummary?>(null) }
    LaunchedEffect(fxRows, base) { fxSummary = repo.fxCosts(fxRows) }
    val currencies = remember(rows, accounts) {
        (rows.orEmpty().map { it.currency.uppercase() } + accounts.map { it.currency.uppercase() }).distinct().sorted()
    }

    val canNext = if (yearMode) month.year < thisMonth.year else month < thisMonth
    val prev = { month = if (yearMode) month.minusYears(1) else month.minusMonths(1) }
    val next = {
        if (canNext) {
            val n = if (yearMode) month.plusYears(1) else month.plusMonths(1)
            month = if (n > thisMonth) thisMonth else n
        }
    }

    LazyColumn(Modifier.fillMaxSize().background(c.bg), contentPadding = PaddingValues(bottom = subPageBottom())) {
        item(key = "top") {
            val periodLabel = if (yearMode) tr("${month.year}年", "${month.year}") else tr("${month.year}年${month.monthValue}月", "${Fmt.monthName(month.monthValue)} ${month.year}")
            if (!V.hyper) {
                VBackBar(if (view == ReportView.STATS) tr("统计", "Stats") else tr("日历", "Calendar"), onBack) {
                    MdPeriodSwitch(periodLabel, if (yearMode) tr("上一年", "Previous year") else tr("上个月", "Previous month"), if (yearMode) tr("下一年", "Next year") else tr("下个月", "Next month"),
                        canNext, onPrev = prev, onNext = next)
                }
                return@item
            }
            VBackBar(
                if (view == ReportView.STATS) tr("统计", "Stats") else tr("日历", "Calendar"), onBack,
                subtitle = if (yearMode) tr("${month.year} 年", "${month.year}") else tr("${month.year} 年 ${month.monthValue} 月", "${Fmt.monthName(month.monthValue)} ${month.year}"),
            ) {
                VIconButton(VIcons.ChevronLeft, if (yearMode) tr("上一年", "Previous year") else tr("上个月", "Previous month"), onClick = prev)
                VIconButton(VIcons.ChevronRight, if (yearMode) tr("下一年", "Next year") else tr("下个月", "Next month"), enabled = canNext, onClick = next)
            }
        }
        item(key = "view") {
            if (!V.hyper) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    MdPills(listOf(ReportView.STATS to tr("统计", "Stats"), ReportView.CALENDAR to tr("日历", "Calendar")), view, { view = it })
                    Spacer(Modifier.weight(1f))
                    if (view == ReportView.STATS) {
                        MdPills(listOf(ReportPeriod.MONTH to tr("按月", "Month"), ReportPeriod.YEAR to tr("按年", "Year")), period, { period = it })
                    }
                }
                return@item
            }
            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VSegmented(listOf(ReportView.STATS to tr("统计", "Stats"), ReportView.CALENDAR to tr("日历", "Calendar")), view, { view = it })
                if (view == ReportView.STATS) {
                    VSegmented(listOf(ReportPeriod.MONTH to tr("按月", "Month"), ReportPeriod.YEAR to tr("按年", "Year")), period, { period = it })
                }
            }
        }
        item(key = "filters") {
            if (!V.hyper) {
                MdFilterBar(
                    accounts = accounts, accountId = accountId, onAccount = { accountId = it },
                    currencies = currencies, currency = currency, onCurrency = { currency = it },
                    keyword = keyword, onKeyword = { keyword = it },
                )
                return@item
            }
            FilterBar(
                accounts = accounts, accountId = accountId, onAccount = { accountId = it },
                currencies = currencies, currency = currency, onCurrency = { currency = it },
                keyword = keyword, onKeyword = { keyword = it },
            )
        }

        if (rows == null) return@LazyColumn

        if (view == ReportView.STATS) {
            item(key = "overview") {
                if (!V.hyper) {
                    MdOverview(conv, base, if (yearMode) tr("${month.year} 年", "${month.year}") else tr("${month.monthValue} 月", "${Fmt.monthName(month.monthValue)}"))
                    return@item
                }
                Overview(conv, base, if (yearMode) tr("${month.year} 年", "${month.year}") else tr("${month.monthValue} 月", "${Fmt.monthName(month.monthValue)}"),
                    days = if (yearMode) null else if (month == thisMonth) today.dayOfMonth else month.lengthOfMonth())
            }
            if (yearMode) item(key = "bars") {
                MonthBars(conv, month.year, zone, onPick = { m -> period = ReportPeriod.MONTH; month = YearMonth.of(month.year, m) })
            }

            val ofKind = conv.filter { it.row.kind == kind }
            fun topOf(r: TransactionRow): Long {
                val cat = r.categoryId?.let { catById[it] } ?: return NO_CATEGORY
                return cat.parentId ?: cat.id
            }
            val dp = drillParent
            val slices: List<Slice> = (if (dp == null) {
                ofKind.filter { it.base != null }.groupBy { topOf(it.row) }.map { (k, list) ->
                    val cat = catById[k]
                    Slice(k, app.veksel.catName(cat?.name) ?: tr("未分类", "Uncategorized"), cat?.name, cat?.icon, list.sumOf { it.base ?: 0L }, list.size)
                }
            } else {
                ofKind.filter { it.base != null && topOf(it.row) == dp }.groupBy { it.row.categoryId ?: NO_CATEGORY }.map { (k, list) ->
                    val cat = catById[k]
                    val own = k == dp || k == NO_CATEGORY
                    val name = when {
                        k == NO_CATEGORY -> tr("未分类", "Uncategorized")
                        own -> (app.veksel.catName(cat?.name) ?: "") + tr("（未细分）", " (general)")
                        else -> app.veksel.catName(cat?.name) ?: "?"
                    }
                    Slice(k, name, cat?.name, cat?.icon, list.sumOf { it.base ?: 0L }, list.size)
                }
            }).sortedByDescending { it.amount }

            item(key = "donut") {
                if (!V.hyper) {
                    MdCategoryRanking(
                        kind = kind, onKind = { kind = it },
                        slices = slices,
                        drilledName = dp?.let { app.veksel.catName(catById[it]?.name) ?: tr("未分类", "Uncategorized") },
                        drilledCatName = dp?.let { catById[it]?.name },
                        selectedChild = drillChild,
                        base = base,
                        onBackUp = { drillParent = null; drillChild = null },
                        onPick = { key ->
                            if (dp == null) {
                                drillParent = key
                                drillChild = null
                            } else {
                                drillChild = if (drillChild == key) null else key
                            }
                        },
                    )
                    return@item
                }
                CategoryPanel(
                    kind = kind, onKind = { kind = it },
                    slices = slices,
                    drilledName = dp?.let { app.veksel.catName(catById[it]?.name) ?: tr("未分类", "Uncategorized") },
                    selectedChild = drillChild,
                    base = base,
                    onBackUp = { drillParent = null; drillChild = null },
                    onPick = { key ->
                        if (dp == null) {
                            drillParent = key
                            drillChild = null
                        } else {
                            drillChild = if (drillChild == key) null else key
                        }
                    },
                )
            }

            if (dp != null) {
                val detail = ofKind.map { it.row }
                    .filter { topOf(it) == dp && (drillChild == null || (it.categoryId ?: NO_CATEGORY) == drillChild) }
                    .sortedByDescending { it.occurredAt }
                item(key = "detail-h") {
                    val name = (drillChild ?: dp).let { k -> slices.firstOrNull { it.key == k }?.name ?: app.veksel.catName(catById[k]?.name) ?: tr("未分类", "Uncategorized") }
                    SectionHeader(tr("$name · ${detail.size} 笔", "$name · ${detail.size}"))
                }
                item(key = "detail") {
                    if (detail.isEmpty()) {
                        Text(tr("没有记录", "No entries"), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = c.muted, fontSize = 13.sp)
                    } else VCard {
                        detail.forEachIndexed { i, r ->
                            if (i > 0) TxDivider()
                            TransactionItem(r, base, converted = true) { onOpen(r.id) }
                        }
                    }
                }
            }
            fxSummary?.takeIf { it.items.isNotEmpty() || it.missingRate > 0 }?.let { fx ->
                item(key = "fx") {
                    FxCostPanel(fx, base, if (yearMode) tr("${month.year} 年", "${month.year}") else tr("${month.monthValue} 月", "${Fmt.monthName(month.monthValue)}"), onOpen)
                }
            }
        } else {
            item(key = "calendar") {
                CalendarPanel(month, conv, base, zone, today, selectedDay) { d -> selectedDay = if (selectedDay == d) null else d }
            }
            val sd = selectedDay
            if (sd != null && YearMonth.from(sd) == month) {
                val dayRows = filtered.filter { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() == sd }
                item(key = "day-h") {
                    SectionHeader(tr("${sd.monthValue}月${sd.dayOfMonth}日 · ${dayRows.size} 笔", "${Fmt.monthName(sd.monthValue)} ${sd.dayOfMonth} · ${dayRows.size}"), daySubtotal(dayRows, base, true)?.let { money(it) })
                }
                item(key = "day") {
                    if (dayRows.isEmpty()) {
                        Text(tr("这天没有记录", "Nothing on this day"), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = c.muted, fontSize = 13.sp)
                    } else VCard {
                        dayRows.forEachIndexed { i, r ->
                            if (i > 0) TxDivider()
                            TransactionItem(r, base, converted = true) { onOpen(r.id) }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 筛选

@Composable
private fun FilterBar(
    accounts: List<Account>,
    accountId: Long,
    onAccount: (Long) -> Unit,
    currencies: List<String>,
    currency: String,
    onCurrency: (String) -> Unit,
    keyword: String,
    onKeyword: (String) -> Unit,
) {
    Column(Modifier.padding(horizontal = 14.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DropChip(
                label = app.veksel.accName(accounts.firstOrNull { it.id == accountId }?.name) ?: tr("全部账户", "All accounts"),
                active = accountId != 0L,
                options = listOf(0L to tr("全部账户", "All accounts")) + accounts.map { it.id to (if (it.archived) tr("${app.veksel.accName(it.name)}（已归档）", "${app.veksel.accName(it.name)} (archived)") else app.veksel.accName(it.name)) },
                onPick = onAccount,
            )
            DropChip(
                label = currency.ifEmpty { tr("全部币种", "All currencies") },
                active = currency.isNotEmpty(),
                options = listOf("" to tr("全部币种", "All currencies")) + currencies.map { it to it },
                onPick = onCurrency,
            )
        }
        OutlinedTextField(
            keyword, onKeyword,
            placeholder = { Text(tr("搜索商户、备注、分类、账户", "Search merchant, note, category, account")) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            trailingIcon = if (keyword.isNotEmpty()) {
                { TextButton(onClick = { onKeyword("") }) { Text(tr("清除", "Clear")) } }
            } else null,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun <T> DropChip(label: String, active: Boolean, options: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected = active, onClick = { open = true }, label = { Text("$label ▾", maxLines = 1) })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onPick(value) })
            }
        }
    }
}

// ---------------------------------------------------------------- 概览

/** 时间段的支出、收入、结余（折合主币种），原币明细，没汇率的笔数 */
@Composable
private fun Overview(conv: List<Conv>, base: String, label: String, days: Int?) {
    val c = V.colors
    val expense = conv.filter { it.row.kind == TxKind.EXPENSE }.sumOf { it.base ?: 0L }
    val income = conv.filter { it.row.kind == TxKind.INCOME }.sumOf { it.base ?: 0L }
    val missing = conv.count { it.base == null }
    val foreign = conv.filter { !it.row.currency.equals(base, ignoreCase = true) }
        .groupBy { it.row.currency.uppercase() }
        .map { (cur, list) ->
            val e = list.filter { it.row.kind == TxKind.EXPENSE }.sumOf { it.row.statMinor ?: 0L }
            val i = list.filter { it.row.kind == TxKind.INCOME }.sumOf { it.row.statMinor ?: 0L }
            cur to (e to i)
        }
    VPanel(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("$label 支出 · 折合 $base", "$label spending · in $base"), Modifier.weight(1f), color = c.muted, fontSize = 12.sp)
            HideAmountsToggle()
        }
        AmountText(Money.format(expense, base), base, c.text, 30.sp, weight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            OverviewNumber(tr("收入", "Income"), Money.format(income, base), c.income)
            OverviewNumber(tr("结余", "Net"), signedBalance(income - expense, base), c.text)
            if (days != null && days > 0) OverviewNumber(tr("日均支出", "Daily average"), Money.format(expense / days, base), c.text)
        }
        Text(tr("共 ${conv.size} 笔（不含转账）", "${conv.size} entries (transfers excluded)"), color = c.faint, fontSize = 11.sp)
        if (foreign.isNotEmpty()) {
            Text(
                money(tr("其中外币原额：", "Foreign amounts: ") + foreign.joinToString(tr("；", "; ")) { (cur, ei) ->
                    listOfNotNull(
                        ei.first.takeIf { it != 0L }?.let { tr("支出 ${Money.format(it, cur)}", "spent ${Money.format(it, cur)}") },
                        ei.second.takeIf { it != 0L }?.let { tr("收入 ${Money.format(it, cur)}", "received ${Money.format(it, cur)}") },
                    ).joinToString(" ").let { "$cur $it" }
                }),
                color = c.muted, fontSize = 12.sp, lineHeight = 17.sp, style = Tnum,
            )
        }
        if (missing > 0) {
            Text(tr("$missing 笔外币还没有汇率，没算进去（我的 → 汇率与主币种）", "$missing foreign-currency items have no rate yet and are left out (Me → Rates & main currency)"), color = c.warnText, fontSize = 12.sp)
        }
    }
}

@Composable
private fun OverviewNumber(label: String, value: String, color: Color) {
    Column {
        Text(label, color = V.colors.muted, fontSize = 11.sp)
        Text(money(value), color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, style = Tnum, maxLines = 1)
    }
}

/** 年视图：12 个月的支出柱状图（折合主币种），点一根柱子跳到那个月 */
@Composable
private fun MonthBars(conv: List<Conv>, year: Int, zone: ZoneId, onPick: (Int) -> Unit) {
    val c = V.colors
    val values = LongArray(12)
    conv.filter { it.row.kind == TxKind.EXPENSE && it.base != null }.forEach {
        val m = Instant.ofEpochMilli(it.row.occurredAt).atZone(zone).monthValue
        values[m - 1] += it.base!!
    }
    val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1L
    VPanel(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
        Text(tr("$year 年每月支出", "Monthly spending in $year"), color = c.muted, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth().height(130.dp), verticalAlignment = Alignment.Bottom) {
            for (i in 0 until 12) {
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(6.dp)).clickable { onPick(i + 1) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    val frac = values[i].toFloat() / max.toFloat()
                    if (values[i] > 0) {
                        Box(
                            Modifier.fillMaxWidth(0.55f).height((100f * frac).coerceAtLeast(3f).dp)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(c.primary),
                        )
                    }
                    Text("${i + 1}", color = c.faint, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 分类环形图

@Composable
private fun CategoryPanel(
    kind: TxKind,
    onKind: (TxKind) -> Unit,
    slices: List<Slice>,
    drilledName: String?,
    selectedChild: Long?,
    base: String,
    onBackUp: () -> Unit,
    onPick: (Long) -> Unit,
) {
    val c = V.colors
    val total = slices.sumOf { it.amount }
    // 第一层：点一下先高亮这一块（中间显示它的金额），再点一下才进二级分类
    var highlight by remember(slices.map { it.key }, drilledName) { mutableStateOf<Long?>(null) }
    val selected = if (drilledName == null) highlight else selectedChild
    val tap: (Long) -> Unit = { key ->
        if (drilledName == null) {
            if (highlight == key) onPick(key) else highlight = key
        } else onPick(key)
    }
    val focus = slices.firstOrNull { it.key == selected }

    VPanel(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
        VSegmented(listOf(TxKind.EXPENSE to tr("支出分类", "Expense categories"), TxKind.INCOME to tr("收入分类", "Income categories")), kind, onKind)
        if (drilledName != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBackUp) { Text(tr("‹ 全部分类", "‹ All categories")) }
                Text(drilledName, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            Donut(slices, total, selected, onTap = tap)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val label = focus?.name ?: drilledName ?: if (kind == TxKind.EXPENSE) tr("总支出", "Total spent") else tr("总收入", "Total income")
                Text(label, color = c.muted, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 50.dp))
                Text(money(Money.format(focus?.amount ?: total, base)), color = c.text, fontSize = 18.sp,
                    fontWeight = FontWeight.Bold, style = Tnum, maxLines = 1, letterSpacing = (-0.3).sp)
                Text(
                    if (focus != null && total > 0) base + " · " + percent(focus.amount, total) else base,
                    color = c.faint, fontSize = 11.sp,
                )
            }
        }
        if (slices.isEmpty()) {
            Text(tr("这段时间没有${if (kind == TxKind.EXPENSE) "支出" else "收入"}", "No ${if (kind == TxKind.EXPENSE) "spending" else "income"} in this period"), color = c.muted, fontSize = 13.sp)
        } else if (drilledName == null) {
            Text(if (highlight == null) tr("点一个分类高亮，再点一次看二级分类", "Tap a category to highlight it, tap again for subcategories") else tr("再点一次「${focus?.name ?: ""}」看二级分类和明细", "Tap \"${focus?.name ?: ""}\" again for subcategories and entries"),
                color = c.faint, fontSize = 11.sp)
        }
        slices.forEachIndexed { i, s ->
            val on = selected == s.key
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (on) c.primarySoft else Color.Transparent)
                    .clickable { tap(s.key) }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(SLICE_COLORS[i % SLICE_COLORS.size]))
                CategoryIcon(kind, s.catName, 30.dp, s.icon)
                Column(Modifier.weight(1f)) {
                    Text(s.name, color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tr("${s.count} 笔 · ", "${s.count} · ") + percent(s.amount, total), color = c.faint, fontSize = 11.sp)
                }
                Text(money(Money.format(s.amount, base)), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, style = Tnum)
                if (drilledName == null) Text("›", color = if (on) c.primary else c.muted, fontSize = 15.sp)
            }
        }
    }
}

internal fun percent(part: Long, total: Long): String =
    if (total <= 0) "0%" else String.format(java.util.Locale.ROOT, "%.1f%%", part * 100.0 / total)

/** 环形图：进来时从 0 画到实际比例（0.7 秒）；选中的一块正常，其他变淡；点圆环也能选 */
@Composable
private fun Donut(slices: List<Slice>, total: Long, selected: Long?, onTap: (Long) -> Unit) {
    val track = V.colors.divider
    val progress = remember(slices.map { it.key to it.amount }) { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    val ringWidth = 26.dp
    Canvas(
        Modifier.size(196.dp).pointerInput(slices, total) {
            detectTapGestures { pos ->
                if (total <= 0L) return@detectTapGestures
                val cx = size.width / 2f
                val cy = size.height / 2f
                val dx = pos.x - cx
                val dy = pos.y - cy
                val r = kotlin.math.sqrt(dx * dx + dy * dy)
                val outer = size.width / 2f
                if (r < outer - ringWidth.toPx() - 8.dp.toPx() || r > outer + 4.dp.toPx()) return@detectTapGestures
                // 从 12 点方向顺时针量角度
                val deg = (Math.toDegrees(kotlin.math.atan2(dy, dx).toDouble()) + 90.0 + 360.0) % 360.0
                var acc = 0.0
                for (s in slices) {
                    acc += s.amount.toDouble() / total.toDouble() * 360.0
                    if (deg <= acc) { onTap(s.key); break }
                }
            }
        },
    ) {
        val stroke = ringWidth.toPx()
        val topLeft = Offset(stroke / 2, stroke / 2)
        val arc = Size(size.width - stroke, size.height - stroke)
        drawArc(track, 0f, 360f, useCenter = false, topLeft = topLeft, size = arc, style = Stroke(stroke))
        if (total <= 0L || slices.isEmpty()) return@Canvas
        val gap = if (slices.size > 1) 1.2f else 0f
        val p = progress.value
        var start = -90f
        slices.forEachIndexed { i, s ->
            val sweep = s.amount.toFloat() / total.toFloat() * 360f * p
            val dim = selected != null && selected != s.key
            drawArc(
                SLICE_COLORS[i % SLICE_COLORS.size].copy(alpha = if (dim) 0.3f else 1f),
                startAngle = start + gap / 2,
                sweepAngle = (sweep - gap).coerceAtLeast(0.01f),
                useCenter = false,
                topLeft = topLeft,
                size = arc,
                style = Stroke(stroke),
            )
            start += sweep
        }
    }
}

// ---------------------------------------------------------------- 日历

private val WEEK_HEAD: List<String> get() =
    if (app.veksel.Lang.english) listOf("M", "T", "W", "T", "F", "S", "S") else listOf("一", "二", "三", "四", "五", "六", "日")

/** 日历格子里的金额：整数；一万以上写成「1.2万」 */
private fun compact(minor: Long, currency: String): String {
    val v = Money.fromMinor(minor, currency)
    if (app.veksel.Lang.english && v >= java.math.BigDecimal(10_000)) {
        return v.divide(java.math.BigDecimal(1_000)).setScale(0, RoundingMode.HALF_UP).toPlainString() + "k"
    }
    return if (v >= java.math.BigDecimal(10_000)) {
        v.divide(java.math.BigDecimal(10_000)).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "万"
    } else v.setScale(0, RoundingMode.HALF_UP).toPlainString()
}

@Composable
private fun CalendarPanel(
    month: YearMonth,
    conv: List<Conv>,
    base: String,
    zone: ZoneId,
    today: LocalDate,
    selected: LocalDate?,
    onSelect: (LocalDate) -> Unit,
) {
    val c = V.colors
    val expense = HashMap<LocalDate, Long>()
    val income = HashMap<LocalDate, Long>()
    conv.forEach { x ->
        val v = x.base ?: return@forEach
        val d = Instant.ofEpochMilli(x.row.occurredAt).atZone(zone).toLocalDate()
        val map = if (x.row.kind == TxKind.EXPENSE) expense else income
        map[d] = (map[d] ?: 0L) + v
    }
    val missing = conv.count { it.base == null }
    val first = month.atDay(1)
    val lead = first.dayOfWeek.value - 1
    val days = month.lengthOfMonth()
    val weeks = (lead + days + 6) / 7

    VPanel(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
        Row {
            Text(money(tr("支出 ${Money.format(expense.values.sum(), base)}", "Spent ${Money.format(expense.values.sum(), base)}")), Modifier.weight(1f), color = c.expense, fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold, style = Tnum)
            Text(money(tr("收入 ${Money.format(income.values.sum(), base)} $base", "Income ${Money.format(income.values.sum(), base)} $base")), color = c.income, fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold, style = Tnum)
        }
        Row(Modifier.fillMaxWidth()) {
            WEEK_HEAD.forEach { Text(it, Modifier.weight(1f), color = c.faint, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        for (w in 0 until weeks) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (d in 0 until 7) {
                    val n = w * 7 + d - lead + 1
                    if (n < 1 || n > days) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        val date = month.atDay(n)
                        DayCell(
                            date = date,
                            expense = expense[date],
                            income = income[date],
                            base = base,
                            isToday = date == today,
                            isSelected = date == selected,
                            future = date.isAfter(today),
                            modifier = Modifier.weight(1f),
                        ) { onSelect(date) }
                    }
                }
            }
        }
        if (missing > 0) Text(tr("$missing 笔外币还没有汇率，没算进去", "$missing foreign-currency items have no rate yet and are left out"), color = c.warnText, fontSize = 12.sp)
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    expense: Long?,
    income: Long?,
    base: String,
    isToday: Boolean,
    isSelected: Boolean,
    future: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val c = V.colors
    Column(
        modifier.height(56.dp).clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) c.primarySoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "${date.dayOfMonth}", fontSize = 13.sp,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
            color = when {
                isToday -> c.primary
                future -> c.faint
                else -> c.text
            },
        )
        if (expense != null && expense > 0) {
            Text(money("-" + compact(expense, base)), color = c.expense, fontSize = 9.sp, maxLines = 1, style = Tnum)
        }
        if (income != null && income > 0) {
            Text(money("+" + compact(income, base)), color = c.income, fontSize = 9.sp, maxLines = 1, style = Tnum)
        }
    }
}
