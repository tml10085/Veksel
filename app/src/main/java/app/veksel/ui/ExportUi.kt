package app.veksel.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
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

    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("导出备份", style = MaterialTheme.typography.titleMedium)
            Text(
                "数据只在本机，卸载或换手机前请导出。JSON 是完整备份（以后可导入）；CSV 是交易流水，能用 Excel 打开。都不包含通知原文。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { jsonLauncher.launch(Exporter.defaultFileName(ExportFormat.JSON.ext)) }) { Text("导出 JSON") }
                OutlinedButton(onClick = { csvLauncher.launch(Exporter.defaultFileName(ExportFormat.CSV.ext)) }) { Text("导出 CSV") }
            }
            Text(lastExportText(lastExport), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 流水页顶上的提醒：去设置页导出，或 7 天内不再提醒 */
@Composable
fun ExportReminderBanner(onExport: () -> Unit, onSnooze: () -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("该备份了：${lastExportText(repo.settings.lastExportAt)}。数据只存在这台手机上。",
                style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onSnooze) { Text("过几天再说") }
                TextButton(onClick = onExport) { Text("去导出") }
            }
        }
    }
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
