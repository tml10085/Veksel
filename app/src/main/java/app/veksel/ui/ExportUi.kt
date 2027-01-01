package app.veksel.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import app.veksel.data.Backup
import app.veksel.data.BackupCrypto
import app.veksel.data.BackupFormatException
import app.veksel.data.RestoreMode
import app.veksel.data.RestoreResult
import app.veksel.data.SafetyCopies
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import app.veksel.data.Exporter
import app.veksel.data.Settings
import app.veksel.vekselApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DAY_MILLIS = 24 * 60 * 60_000L

/** 多少天没导出就在流水页顶上提醒 */
const val EXPORT_REMINDER_DAYS = 14

/** 有交易、超过 [EXPORT_REMINDER_DAYS] 天没导出、也没被暂时关掉 */
fun exportReminderDue(settings: Settings, transactionCount: Int, now: Long = System.currentTimeMillis()): Boolean =
    transactionCount > 0 &&
        now - settings.lastExportAt > EXPORT_REMINDER_DAYS * DAY_MILLIS &&
        now >= settings.exportReminderSnoozedUntil

fun lastExportText(lastExportAt: Long, now: Long = System.currentTimeMillis()): String {
    if (lastExportAt <= 0L) return "还没导出过"
    val days = ((now - lastExportAt) / DAY_MILLIS).toInt()
    return "上次导出：" + if (days <= 0) "今天" else "$days 天前"
}

private enum class ExportFormat(val mime: String, val ext: String) {
    JSON("application/json", "json"),
    CSV("text/csv", "csv"),
}

/** 设置页的「导出备份」卡片 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ExportCard() {
    val context = LocalContext.current
    val repo = context.vekselApp.repo
    val scope = rememberCoroutineScope()
    var lastExport by remember { mutableLongStateOf(repo.settings.lastExportAt) }

    fun launcherResult(format: ExportFormat) = { uri: Uri? ->
        if (uri != null) scope.launch {
            if (writeExport(context, uri, format)) {
                val now = System.currentTimeMillis()
                repo.settings.lastExportAt = now
                lastExport = now
            }
        }
        Unit
    }
    val jsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.JSON.mime), launcherResult(ExportFormat.JSON))
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.CSV.mime), launcherResult(ExportFormat.CSV))

    // ---- 恢复 ----
    val safetyDir = remember { SafetyCopies.dir(context.filesDir) }
    var undoFile by remember { mutableStateOf(SafetyCopies.latest(safetyDir)) }
    var preview by remember { mutableStateOf<Backup?>(null) }
    var currentTxCount by remember { mutableLongStateOf(0L) }
    var message by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmUndo by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // 加密备份：先要密码
    var locked by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val text = readBackupText(context, uri)
                if (BackupCrypto.isEncrypted(text)) {
                    passwordError = null
                    locked = text
                } else {
                    val b = withContext(Dispatchers.Default) { Backup.parse(text) }
                    currentTxCount = repo.transactions.count().toLong()
                    preview = b
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupFormatException) {
                message = "没法恢复" to (e.message ?: "备份文件有问题")
            } catch (e: Exception) {
                message = "没法恢复" to "读不了这个文件：${e.message ?: e.javaClass.simpleName}"
            } finally {
                busy = false
            }
        }
    }

    fun runRestore(b: Backup, mode: RestoreMode, keepSafetyCopy: Boolean, after: () -> Unit = {}) {
        scope.launch {
            busy = true
            try {
                val r = repo.restore(b, mode, if (keepSafetyCopy) safetyDir else null)
                after()
                undoFile = SafetyCopies.latest(safetyDir)
                message = "已恢复" to restoreSummary(r, mode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 恢复在一个数据库事务里：失败了什么都没改
                message = "恢复失败" to "现有数据没有改动。原因：${e.message ?: e.javaClass.simpleName}"
            } finally {
                busy = false
            }
        }
    }

    var exportDialog by remember { mutableStateOf(false) }

    if (!V.hyper) {
        MdGroupTitle("数据")
        MdGroup {
            MdSettingRow("export", "导出", sub = lastExportText(lastExport), trailing = "JSON · CSV") { exportDialog = true }
            MdSettingDivider()
            MdSettingRow("restore", "恢复", sub = "从 JSON 备份文件恢复", trailing = if (busy) "正在读取…" else null, enabled = !busy) {
                openLauncher.launch(arrayOf("*/*"))
            }
            undoFile?.let { f ->
                MdSettingDivider()
                MdSettingRow("undo", "撤销上次恢复", sub = "回到 ${formatTime(SafetyCopies.savedAt(f))} 恢复前的数据", enabled = !busy) {
                    confirmUndo = true
                }
            }
            MdSettingDivider()
            AutoBackupRow()
        }
    } else Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("备份与恢复", style = MaterialTheme.typography.titleMedium)
            Text(
                "数据只在本机，卸载或换手机前请导出。JSON 是完整备份，可以在这里恢复；CSV 是交易流水，能用 Excel 打开。都不包含通知原文。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { jsonLauncher.launch(Exporter.defaultFileName(ExportFormat.JSON.ext)) }) { Text("导出 JSON") }
                OutlinedButton(onClick = { csvLauncher.launch(Exporter.defaultFileName(ExportFormat.CSV.ext)) }) { Text("导出 CSV") }
                OutlinedButton(enabled = !busy, onClick = { openLauncher.launch(arrayOf("*/*")) }) { Text("从备份恢复") }
            }
            Text(lastExportText(lastExport), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            undoFile?.let { f ->
                Text(
                    "撤销上次替换恢复（回到 ${formatTime(SafetyCopies.savedAt(f))} 恢复前的数据）",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(enabled = !busy) { confirmUndo = true }.padding(vertical = 4.dp),
                )
            }
            AutoBackupSection()
        }
    }

    if (exportDialog) {
        AlertDialog(
            onDismissRequest = { exportDialog = false },
            title = { Text("导出") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("数据只在本机，卸载或换手机前请导出。都不包含通知原文。", color = V.colors.muted, fontSize = 13.sp)
                    ExportOption("JSON 完整备份", "账户、分类、交易、汇率都在里面，能在这里恢复") {
                        exportDialog = false
                        jsonLauncher.launch(Exporter.defaultFileName(ExportFormat.JSON.ext))
                    }
                    ExportOption("CSV 交易流水", "一行一笔，能用 Excel 打开，不能用来恢复") {
                        exportDialog = false
                        csvLauncher.launch(Exporter.defaultFileName(ExportFormat.CSV.ext))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { exportDialog = false }) { Text("取消") } },
        )
    }

    locked?.let { text ->
        EnterPasswordDialog(
            error = passwordError,
            onDismiss = { locked = null },
            onSubmit = { pw ->
                scope.launch {
                    busy = true
                    try {
                        val b = withContext(Dispatchers.Default) {
                            try { Backup.parse(BackupCrypto.decrypt(text, pw)) } finally { pw.fill(' ') }
                        }
                        currentTxCount = repo.transactions.count().toLong()
                        locked = null
                        preview = b
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: BackupFormatException) {
                        passwordError = e.message
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }

    preview?.let { b ->
        RestoreDialog(
            backup = b,
            currentTxCount = currentTxCount,
            onDismiss = { preview = null },
            onConfirm = { mode -> preview = null; runRestore(b, mode, keepSafetyCopy = true) },
        )
    }

    if (confirmUndo) {
        val f = undoFile
        AlertDialog(
            onDismissRequest = { confirmUndo = false },
            title = { Text("撤销上次恢复？") },
            text = { Text("现在的数据会换回 ${f?.let { formatTime(SafetyCopies.savedAt(it)) } ?: ""} 替换恢复之前的样子。这之后新记的账会丢失。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmUndo = false
                    if (f != null) scope.launch {
                        val b = try {
                            withContext(Dispatchers.IO) { Backup.parse(f.readText(Charsets.UTF_8)) }
                        } catch (e: Exception) {
                            message = "没法撤销" to (e.message ?: "恢复前的数据读不出来")
                            return@launch
                        }
                        runRestore(b, RestoreMode.REPLACE, keepSafetyCopy = false) {
                            // 撤销过了，留着的旧数据都不再对应「上次恢复」
                            SafetyCopies.all(safetyDir).forEach(File::delete)
                        }
                    }
                }) { Text("撤销", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text("取消") } },
        )
    }

    message?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("好") } },
        )
    }
}

@Composable
private fun RestoreDialog(backup: Backup, currentTxCount: Long, onDismiss: () -> Unit, onConfirm: (RestoreMode) -> Unit) {
    // 手机上还没记过账（新装、换机）：直接替换最干净；已经有账了默认合并，不会丢东西
    var mode by remember { mutableStateOf(if (currentTxCount == 0L) RestoreMode.REPLACE else RestoreMode.MERGE) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("从备份恢复") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(backupSummary(backup), style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ModeRow(mode == RestoreMode.MERGE, "合并", "账户、分类按名字对上；已经有的交易跳过，只补上没有的。现有数据不会少。") {
                        mode = RestoreMode.MERGE
                    }
                    ModeRow(mode == RestoreMode.REPLACE, "替换",
                        "删掉现在的账户、分类、交易和待确认，换成备份里的。" +
                            if (currentTxCount > 0) "现在有 $currentTxCount 笔交易，替换前会自动留一份，可以撤销。" else "现在还没有交易。") {
                        mode = RestoreMode.REPLACE
                    }
                }
                Text("通知原文不在备份里；恢复出来的待确认看不到原文。", style = MaterialTheme.typography.bodySmall, color = muted)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(mode) }) {
                Text(if (mode == RestoreMode.REPLACE) "替换并恢复" else "合并恢复",
                    color = if (mode == RestoreMode.REPLACE && currentTxCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun ModeRow(selected: Boolean, title: String, body: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(top = 2.dp, end = 8.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 导出弹窗里的一个选项：点了就去选保存位置 */
@Composable
private fun ExportOption(title: String, body: String, onClick: () -> Unit) {
    val c = V.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).vSurface(color = c.bg).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
    ) {
        Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(body, color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

private val timeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val dayFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")

private fun formatTime(millis: Long): String = timeFmt.withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis))
private fun formatDay(millis: Long): String = dayFmt.withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis))

internal fun backupSummary(b: Backup): String = buildString {
    if (b.exportedAt > 0) append("备份于 ").append(formatTime(b.exportedAt)).append('\n')
    append("${b.accounts.size} 个账户 · ${b.categories.size} 个分类 · ${b.transactions.size} 笔交易")
    if (b.pending.isNotEmpty()) append(" · ${b.pending.size} 条待确认")
    val first = b.firstOccurredAt
    val last = b.lastOccurredAt
    if (first != null && last != null) append('\n').append("交易从 ").append(formatDay(first)).append(" 到 ").append(formatDay(last))
    b.baseCurrency?.let { append('\n').append("主币种 ").append(it) }
}

internal fun restoreSummary(r: RestoreResult, mode: RestoreMode): String = buildString {
    when (mode) {
        RestoreMode.REPLACE -> append("恢复了 ${r.addedAccounts} 个账户、${r.addedCategories} 个分类、${r.addedTransactions} 笔交易")
        RestoreMode.MERGE -> {
            append("新增 ${r.addedTransactions} 笔交易")
            if (r.skippedTransactions > 0) append("，跳过已有的 ${r.skippedTransactions} 笔")
            if (r.addedAccounts > 0 || r.addedCategories > 0) append("；新增 ${r.addedAccounts} 个账户、${r.addedCategories} 个分类")
        }
    }
    if (r.addedPending > 0) append("；${r.addedPending} 条待确认")
    append("。")
}

/** 读用户选的备份文件：太大的直接拒绝，免得把内存撑爆 */
private suspend fun readBackupText(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val input = context.contentResolver.openInputStream(uri) ?: throw BackupFormatException("打不开这个文件")
    val bytes = input.use { s ->
        val buf = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = s.read(chunk)
            if (n < 0) break
            total += n
            if (total > Backup.MAX_BYTES) throw BackupFormatException("文件太大，不像是 Veksel 的备份")
            buf.write(chunk, 0, n)
        }
        buf.toByteArray()
    }
    // 去掉可能的 UTF-8 BOM
    String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
}

const val EXPORT_SNOOZE_DAYS = 7
val EXPORT_SNOOZE_MILLIS = EXPORT_SNOOZE_DAYS * DAY_MILLIS

private suspend fun writeExport(context: Context, uri: Uri, format: ExportFormat): Boolean {
    val exporter = context.vekselApp.repo.exporter
    return try {
        val text = when (format) {
            ExportFormat.JSON -> exporter.json()
            ExportFormat.CSV -> exporter.csv()
        }
        withContext(Dispatchers.IO) {
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("打不开文件")
            out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        }
        Toast.makeText(context, "已导出", Toast.LENGTH_SHORT).show()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Toast.makeText(context, "导出失败：${e.message ?: e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        false
    }
}
