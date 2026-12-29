package app.veksel.ui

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
private val ICON_CHOICES = listOf(
    "🍜", "🍔", "☕", "🍺", "🛒", "🥡", "🍰", "🍎",
    "🚇", "🚕", "🚲", "⛽", "✈️", "🚆", "🅿️", "🚗",
    "🛍️", "👕", "📱", "💻", "💄", "🧴", "🎁", "💿",
    "🏠", "💡", "🔑", "🛋️", "📶", "🧾", "🏦", "📈",
    "🎮", "🎬", "🎨", "🏋️", "⚽", "📚", "🎓", "🤖",
    "💊", "🏥", "🐱", "👶", "💇", "🧧", "💼", "💰",
)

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
        item(key = "top") { VBackBar("分类管理", onBack) }
        item(key = "kind") {
            VSegmented(
                listOf(TxKind.EXPENSE to "支出", TxKind.INCOME to "收入"), kind, { kind = it },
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
                            "＋ 添加「${p.name}」的子分类",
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
                "＋ 添加一级分类",
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)
                    .clip(RoundedCornerShape(18.dp)).background(c.card)
                    .clickable { editing = Category(name = "", kind = kind) }
                    .padding(16.dp),
                color = c.primary, fontSize = 15.sp, fontWeight = FontWeight.Medium,
            )
        }

        if (archived.isNotEmpty()) {
            item(key = "archived-h") { SectionHeader("已归档（记账时不显示，旧账单里还在）") }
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
                            val parentName = a.parentId?.let { byId[it]?.name }
                            Text(if (parentName != null) "$parentName / ${a.name}" else a.name, Modifier.weight(1f),
                                color = c.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { scope.launch { repo.restoreCategory(a) } }) { Text("恢复") }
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
                    Repository.CategoryRemoval.DELETED -> "已删除「${e.name}」"
                    Repository.CategoryRemoval.ARCHIVED -> "「${e.name}」用过或有子分类，已归档（可以在下面恢复）"
                }
            }
        }
        CategoryDialog(
            initial = e,
            parentName = e.parentId?.let { byId[it]?.name },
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
        Text(cat.name, Modifier.weight(1f), color = c.text, fontSize = if (depth == 0) 15.sp else 14.sp,
            fontWeight = if (depth == 0) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        VIconButton(VIcons.ChevronUp, "上移", enabled = canUp) { onMove(true) }
        VIconButton(VIcons.ChevronDown, "下移", enabled = canDown) { onMove(false) }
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
    var name by remember { mutableStateOf(initial.name) }
    var icon by remember { mutableStateOf(initial.icon.orEmpty()) }
    val title = when {
        initial.id != 0L -> "编辑分类"
        parentName != null -> "「$parentName」的子分类"
        else -> "新的一级分类"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CategoryIcon(initial.kind, name.trim(), 44.dp, icon.ifBlank { null })
                    OutlinedTextField(name, { name = it.take(12) }, label = { Text("名称") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(
                    icon, { v -> icon = lastSymbol(v) },
                    label = { Text("图标（一个 emoji，空着用默认）") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ICON_CHOICES.forEach { e ->
                        Box(
                            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                                .then(if (e == icon) Modifier.border(2.dp, c.primary, RoundedCornerShape(10.dp)) else Modifier)
                                .clickable { icon = if (icon == e) "" else e },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = 20.sp) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onSave(initial.copy(name = name.trim(), icon = icon.ifBlank { null }))
            }) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (onRemove != null) TextButton(onClick = onRemove) { Text("删除", color = c.expense) }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}

/**
 * 只留输入的最后一个字符簇：已经有图标时再输入一个，就换成新的。
 * （emoji 可能由好几个码点组成，例如 🏋️ 带变体选择符，所以按字符簇切）
 */
private fun lastSymbol(s: String): String {
    val t = s.trim()
    if (t.isEmpty()) return ""
    val bi = java.text.BreakIterator.getCharacterInstance()
    bi.setText(t)
    val end = bi.last()
    val prev = bi.previous()
    val start = if (prev == java.text.BreakIterator.DONE) 0 else prev
    return t.substring(start, end)
}
