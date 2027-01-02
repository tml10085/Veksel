package app.veksel.ui

import app.veksel.tr

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.veksel.data.Category
import app.veksel.data.Repository
import app.veksel.data.TxKind
import app.veksel.vekselApp
import kotlinx.coroutines.launch

/** 图标选择里列出来的常用 emoji；也可以自己输入任意一个 */

/** 分类管理：两级分类的新增、改名、换图标、排序、归档/删除 */
@Composable
fun CategoryScreen(onBack: () -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    val c = V.colors
    val scope = rememberCoroutineScope()
    val all by remember { repo.observeAllCategories() }.collectAsState(initial = emptyList())
    var kind by rememberSaveable { mutableStateOf(TxKind.EXPENSE) }
    /** 正在编辑的分类（id = 0 是新建） */
    var editing by remember { mutableStateOf<Category?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    val ofKind = all.filter { it.kind == kind }
    val order = compareBy<Category>({ it.sortOrder }, { it.id })
    val parents = ofKind.filter { it.parentId == null && !it.archived }.sortedWith(order)
    val archived = ofKind.filter { it.archived }.sortedWith(order)
    val byId = all.associateBy { it.id }

    LazyColumn(
        Modifier.fillMaxSize().background(c.bg),
        contentPadding = PaddingValues(bottom = subPageBottom()),
    ) {
        item(key = "top") { VBackBar(tr("分类管理", "Categories"), onBack) }
        item(key = "kind") {
            VSegmented(
                listOf(TxKind.EXPENSE to tr("支出", "Expense"), TxKind.INCOME to tr("收入", "Income")), kind, { kind = it },
                Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        notice?.let { n ->
            item(key = "notice") {
                Text(n, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), color = c.muted, fontSize = 12.sp)
            }
        }

        parents.forEachIndexed { pi, p ->
            val children = ofKind.filter { it.parentId == p.id && !it.archived }.sortedWith(order)
            item(key = "p${p.id}") {
                VCard(Modifier.padding(top = 10.dp)) {
                    CategoryLine(
                        p, depth = 0, canUp = pi > 0, canDown = pi < parents.lastIndex,
                        onMove = { up -> scope.launch { repo.moveCategory(p, up) } },
                        onEdit = { editing = p },
                    )
                    children.forEachIndexed { ci, ch ->
                        VRowDivider()
                        CategoryLine(
                            ch, depth = 1, canUp = ci > 0, canDown = ci < children.lastIndex,
                            onMove = { up -> scope.launch { repo.moveCategory(ch, up) } },
                            onEdit = { editing = ch },
                        )
                    }
                    if (kind == TxKind.EXPENSE || children.isNotEmpty()) {
                        VRowDivider()
                        Text(
                            tr("＋ 添加「${app.veksel.catName(p.name)}」的子分类", "+ Add subcategory to \"${app.veksel.catName(p.name)}\""),
                            Modifier.fillMaxWidth().clickable { editing = Category(name = "", kind = kind, parentId = p.id) }
                                .padding(start = 60.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
                            color = c.primary, fontSize = 14.sp,
                        )
                    }
                }
            }
        }

        item(key = "add") {
            Text(
                tr("＋ 添加一级分类", "+ Add top-level category"),
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)
                    .vSurface()
                    .clickable { editing = Category(name = "", kind = kind) }
                    .padding(16.dp),
                color = c.primary, fontSize = 15.sp, fontWeight = FontWeight.Medium,
            )
        }

        if (archived.isNotEmpty()) {
            item(key = "archived-h") { SectionHeader(tr("已归档（记账时不显示，旧账单里还在）", "Archived (hidden when recording, still on old entries)")) }
            item(key = "archived") {
                VCard {
                    archived.forEachIndexed { i, a ->
                        if (i > 0) VRowDivider()
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CategoryIcon(a.kind, a.name, 32.dp, a.icon)
                            val parentName = a.parentId?.let { byId[it]?.name }?.let { app.veksel.catName(it) }
                            Text(if (parentName != null) "$parentName / ${app.veksel.catName(a.name)}" else app.veksel.catName(a.name), Modifier.weight(1f),
                                color = c.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { scope.launch { repo.restoreCategory(a) } }) { Text(tr("恢复", "Restore")) }
                        }
                    }
                }
            }
        }
    }

    editing?.let { e ->
        val remove: () -> Unit = {
            editing = null
            scope.launch {
                notice = when (repo.removeCategory(e)) {
                    Repository.CategoryRemoval.DELETED -> tr("已删除「${app.veksel.catName(e.name)}」", "Deleted \"${app.veksel.catName(e.name)}\"")
                    Repository.CategoryRemoval.ARCHIVED -> tr("「${app.veksel.catName(e.name)}」用过或有子分类，已归档（可以在下面恢复）", "\"${app.veksel.catName(e.name)}\" is in use or has subcategories, so it was archived (restore it below)")
                }
            }
        }
        CategoryDialog(
            initial = e,
            parentName = e.parentId?.let { byId[it]?.name }?.let { app.veksel.catName(it) },
            onDismiss = { editing = null },
            onSave = { updated ->
                editing = null
                scope.launch { repo.saveCategory(updated) }
            },
            onRemove = if (e.id == 0L) null else remove,
        )
    }
}

@Composable
private fun CategoryLine(
    cat: Category,
    depth: Int,
    canUp: Boolean,
    canDown: Boolean,
    onMove: (up: Boolean) -> Unit,
    onEdit: () -> Unit,
) {
    val c = V.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onEdit)
            .padding(start = if (depth == 0) 14.dp else 30.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CategoryIcon(cat.kind, cat.name, if (depth == 0) 34.dp else 28.dp, cat.icon)
        Text(app.veksel.catName(cat.name), Modifier.weight(1f), color = c.text, fontSize = if (depth == 0) 15.sp else 14.sp,
            fontWeight = if (depth == 0) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        VIconButton(VIcons.ChevronUp, tr("上移", "Move up"), enabled = canUp) { onMove(true) }
        VIconButton(VIcons.ChevronDown, tr("下移", "Move down"), enabled = canDown) { onMove(false) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryDialog(
    initial: Category,
    parentName: String?,
    onDismiss: () -> Unit,
    onSave: (Category) -> Unit,
    onRemove: (() -> Unit)?,
) {
    val c = V.colors
    // 英文界面下内置分类显示英文名；没改名就存回原来的名字（图标和颜色按原名找）
    var name by remember { mutableStateOf(app.veksel.catName(initial.name)) }
    var icon by remember { mutableStateOf(initial.icon.orEmpty()) }
    val realName = if (name.trim() == app.veksel.catName(initial.name)) initial.name else name.trim()
    val title = when {
        initial.id != 0L -> tr("编辑分类", "Edit category")
        parentName != null -> tr("「$parentName」的子分类", "Subcategory of \"$parentName\"")
        else -> tr("新的一级分类", "New top-level category")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CategoryIcon(initial.kind, realName, 44.dp, icon.ifBlank { null })
                    OutlinedTextField(name, { name = it.take(12) }, label = { Text(tr("名称", "Name")) }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (icon.isNotBlank() && CategoryGlyphs.keyOf(icon) == null) tr("图标：现在是以前选的 emoji，点下面换成线条图标", "Icon: currently an older emoji; tap below to switch to a line icon")
                        else tr("图标（再点一次取消，用默认）", "Icon (tap again to clear and use the default)"),
                        Modifier.weight(1f), color = c.muted, fontSize = 12.sp,
                    )
                    if (icon.isNotBlank()) TextButton(onClick = { icon = "" }) { Text(tr("用默认", "Use default")) }
                }
                FlowRow(
                    Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CategoryGlyphs.keys.forEach { k ->
                        val v = "@$k"
                        Box(
                            Modifier.clip(RoundedCornerShape(12.dp))
                                .then(if (v == icon) Modifier.border(2.dp, c.primary, RoundedCornerShape(12.dp)) else Modifier)
                                .clickable { icon = if (icon == v) "" else v }
                                .padding(2.dp),
                        ) { CategoryIcon(initial.kind, realName, 34.dp, v, neutral = true) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onSave(initial.copy(name = realName, icon = icon.ifBlank { null }))
            }) { Text(tr("保存", "Save")) }
        },
        dismissButton = {
            Row {
                if (onRemove != null) TextButton(onClick = onRemove) { Text(tr("删除", "Delete"), color = c.expense) }
                TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) }
            }
        },
    )
}

