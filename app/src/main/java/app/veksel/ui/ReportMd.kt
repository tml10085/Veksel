package app.veksel.ui

import app.veksel.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.veksel.core.Money
import app.veksel.data.Account
import app.veksel.data.TxKind
import app.veksel.data.statMinor

// MD 风格的统计页零件（HyperOS 还用 ReportScreen.kt 里原来的）

/** 小号分段按钮：宽度跟着字走，放在一行里左右各一组 */
@Composable
internal fun <T> MdPills(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = V.colors
    val track = if (c.dark) lerp(c.card, Color.White, 0.07f) else lerp(c.bg, Color.Black, 0.05f)
    val thumb = if (c.dark) lerp(c.card, Color.White, 0.18f) else Color.White
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(track).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier.clip(RoundedCornerShape(9.dp)).background(if (on) thumb else Color.Transparent)
                    .clickable { onSelect(value) }.padding(horizontal = 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (on) c.text else c.muted)
            }
        }
    }
}

/** 顶栏右边：‹ 2026年12月 › */
@Composable
internal fun MdPeriodSwitch(label: String, prevLabel: String, nextLabel: String, canNext: Boolean, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        VIconButton(VIcons.ChevronLeft, prevLabel, onClick = onPrev)
        Text(label, color = V.colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, style = Tnum)
        VIconButton(VIcons.ChevronRight, nextLabel, enabled = canNext, onClick = onNext)
    }
}

/** 一颗胶囊筛选按钮（选了条件就变深） */
@Composable
private fun MdChip(text: String, active: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val c = V.colors
    val bg = if (active) c.text else if (c.dark) lerp(c.card, Color.White, 0.07f) else lerp(c.bg, Color.Black, 0.05f)
    val fg = if (active) c.bg else c.text
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(bg).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(14.dp).padding(end = 0.dp), tint = fg)
        Text(text, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            modifier = Modifier.padding(start = if (icon != null) 5.dp else 0.dp))
    }
}

@Composable
private fun <T> MdDropChip(label: String, active: Boolean, options: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        MdChip("$label ▾", active) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, text) -> DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onPick(value) }) }
        }
    }
}

/** 筛选：全部账户 / 币种（不止一种时才有）/ 搜索（点开才出输入框） */
@Composable
internal fun MdFilterBar(
    accounts: List<Account>,
    accountId: Long,
    onAccount: (Long) -> Unit,
    currencies: List<String>,
    currency: String,
    onCurrency: (String) -> Unit,
    keyword: String,
    onKeyword: (String) -> Unit,
) {
    var searching by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MdDropChip(
                label = app.veksel.accName(accounts.firstOrNull { it.id == accountId }?.name) ?: tr("全部账户", "All accounts"),
                active = accountId != 0L,
                options = listOf(0L to tr("全部账户", "All accounts")) + accounts.map { it.id to (if (it.archived) tr("${app.veksel.accName(it.name)}（已归档）", "${app.veksel.accName(it.name)} (archived)") else app.veksel.accName(it.name)) },
                onPick = onAccount,
            )
            if (currencies.size > 1 || currency.isNotEmpty()) {
                MdDropChip(
                    label = currency.ifEmpty { tr("全部币种", "All currencies") },
                    active = currency.isNotEmpty(),
                    options = listOf("" to tr("全部币种", "All currencies")) + currencies.map { it to it },
                    onPick = onCurrency,
                )
            }
            MdChip(keyword.ifBlank { tr("搜索", "Search") }, keyword.isNotBlank(), VIcons.Search) { searching = !searching }
        }
        if (searching || keyword.isNotEmpty()) {
            OutlinedTextField(
                keyword, onKeyword,
                placeholder = { Text(tr("搜索商户、备注、分类、账户", "Search merchant, note, category, account")) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                trailingIcon = if (keyword.isNotEmpty()) {
                    { TextButton(onClick = { onKeyword(""); searching = false }) { Text(tr("清除", "Clear")) } }
                } else null,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 概览：支出大数字，下面收入 / 结余 / 笔数，再下面外币原额和没汇率的提示 */
@Composable
internal fun MdOverview(conv: List<Conv>, base: String, label: String) {
    val c = V.colors
    val expense = conv.filter { it.row.kind == TxKind.EXPENSE }.sumOf { it.base ?: 0L }
    val income = conv.filter { it.row.kind == TxKind.INCOME }.sumOf { it.base ?: 0L }
    val missing = conv.count { it.base == null }
    val foreign = conv.filter { !it.row.currency.equals(base, ignoreCase = true) }
        .groupBy { it.row.currency.uppercase() }
        .map { (cur, list) ->
            cur to (list.filter { it.row.kind == TxKind.EXPENSE }.sumOf { it.row.statMinor ?: 0L } to
                list.filter { it.row.kind == TxKind.INCOME }.sumOf { it.row.statMinor ?: 0L })
        }
    val number = Money.format(expense, base)
    Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("$label 支出 · 折合 $base", "$label spending · in $base"), color = c.muted, fontSize = 13.sp)
            HideAmountsToggle(c.faint)
        }
        AmountText(number, null, c.text, if (number.length > 9) 38.sp else 46.sp, weight = FontWeight.Bold)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            MdOverviewStat(tr("收入", "Income"), signedBalance(income, base), c.income)
            MdOverviewStat(tr("结余", "Net"), signedBalance(income - expense, base), c.text)
            MdOverviewStat(tr("笔数", "Entries"), tr("${conv.size} 笔", "${conv.size}"), c.text, maskable = false)
        }
        if (foreign.isNotEmpty()) {
            Text(
                money(tr("其中外币原额：", "Foreign amounts: ") + foreign.joinToString(" · ") { (cur, ei) ->
                    listOfNotNull(
                        ei.first.takeIf { it != 0L }?.let { tr("支出 ${Money.format(it, cur)}", "spent ${Money.format(it, cur)}") },
                        ei.second.takeIf { it != 0L }?.let { tr("收入 ${Money.format(it, cur)}", "received ${Money.format(it, cur)}") },
                    ).joinToString(" ").let { "$cur $it" }
                }),
                color = c.faint, fontSize = 12.sp, lineHeight = 17.sp, style = Tnum, modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (missing > 0) {
            Text(tr("$missing 笔外币还没有汇率，没算进去（我的 → 汇率与主币种）", "$missing foreign-currency items have no rate yet and are left out (Me → Rates & main currency)"), color = c.warnText, fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun MdOverviewStat(label: String, value: String, color: Color, maskable: Boolean = true) {
    Column {
        Text(label, color = V.colors.muted, fontSize = 11.5.sp)
        Text(if (maskable) money(value) else value, color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            style = Tnum, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
    }
}

/** 区块标题：左边粗体标题，右边放按钮或小字 */
@Composable
internal fun MdSectionTitle(title: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = V.colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

/**
 * 分类排行：每个分类一行，图标、名字、笔数、金额，下面一条按最大分类缩放的色条和占比。
 * 第一层点一下直接看二级分类；二级里点一下只看这一类的明细，再点取消。
 */
@Composable
internal fun MdCategoryRanking(
    kind: TxKind,
    onKind: (TxKind) -> Unit,
    slices: List<Slice>,
    drilledName: String?,
    drilledCatName: String?,
    selectedChild: Long?,
    base: String,
    onBackUp: () -> Unit,
    onPick: (Long) -> Unit,
) {
    val c = V.colors
    val total = slices.sumOf { it.amount }
    val max = slices.maxOfOrNull { it.amount }?.takeIf { it > 0 } ?: 1L
    MdSectionTitle(drilledName ?: tr("分类", "Categories")) {
        MdPills(listOf(TxKind.EXPENSE to tr("支出", "Expense"), TxKind.INCOME to tr("收入", "Income")), kind, onKind)
    }
    if (drilledName != null) {
        Text(
            tr("‹ 全部分类", "‹ All categories"), color = c.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 14.dp, bottom = 6.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onBackUp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
    if (slices.isEmpty()) {
        Text(tr("这段时间没有${if (kind == TxKind.EXPENSE) "支出" else "收入"}", "No ${if (kind == TxKind.EXPENSE) "spending" else "income"} in this period"), color = c.muted, fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
        return
    }
    VCard {
        slices.forEachIndexed { i, s ->
            if (i > 0) TxDivider()
            val on = selectedChild == s.key
            // 二级分类的「（未细分）」用一级分类的颜色
            val hue = categoryHue(kind, s.catName ?: drilledCatName)
            Row(
                Modifier.fillMaxWidth()
                    .background(if (on) c.primarySoft else Color.Transparent)
                    .clickable { onPick(s.key) }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CategoryIcon(kind, s.catName ?: drilledCatName, 38.dp, s.icon)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(s.name, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Text(tr("${s.count} 笔", "${s.count}"), color = c.faint, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp, bottom = 1.dp))
                        Spacer(Modifier.weight(1f))
                        Text(money(Money.format(s.amount, base)), color = c.text, fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold, style = Tnum, maxLines = 1)
                    }
                    Row(Modifier.padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(c.divider)) {
                            Box(Modifier.fillMaxWidth((s.amount.toFloat() / max).coerceIn(0.02f, 1f)).fillMaxHeight()
                                .clip(RoundedCornerShape(3.dp)).background(hue))
                        }
                        Text(percent(s.amount, total), color = c.faint, fontSize = 11.5.sp, style = Tnum, textAlign = TextAlign.End,
                            modifier = Modifier.width(52.dp))
                    }
                }
            }
        }
    }
    if (drilledName == null) {
        Text(tr("点分类看二级分类和明细", "Tap a category for subcategories and entries"), color = c.faint, fontSize = 11.5.sp, modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp))
    }
}
