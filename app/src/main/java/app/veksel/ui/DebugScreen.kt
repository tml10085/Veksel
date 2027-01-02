package app.veksel.ui

import app.veksel.tr

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.veksel.core.SampleMasker
import app.veksel.data.CaptureStatus
import app.veksel.data.RawCapture
import app.veksel.vekselApp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.Json

private fun statusLabel(s: CaptureStatus) = when (s) {
    CaptureStatus.PARSED -> tr("已识别", "Recognized")
    CaptureStatus.IGNORED -> tr("规则忽略", "Ignored by rule")
    CaptureStatus.NO_MATCH -> tr("没有规则匹配", "No rule matched")
    CaptureStatus.FAILED -> tr("解析失败", "Parse failed")
    CaptureStatus.UNWATCHED -> tr("调试记录", "Debug log")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
/** 最近的崩溃和进程退出记录，可以复制发给开发者 */
@Composable
private fun CrashSection() {
    val context = LocalContext.current
    var crashes by remember { mutableStateOf(app.veksel.system.CrashLog.read(context)) }
    val exits = remember { app.veksel.system.CrashLog.exitReasons(context) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("最近退出", "Recent exits"), style = MaterialTheme.typography.titleSmall)
        if (exits.isEmpty()) Text("—", style = MaterialTheme.typography.bodySmall)
        exits.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text(tr("崩溃记录", "Crash log"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
        if (crashes.isBlank()) Text("—", style = MaterialTheme.typography.bodySmall)
        else Text(crashes.take(3000), style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 40)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val text = tr("最近退出：\n", "Recent exits:\n") + exits.joinToString("\n") + "\n\n" + crashes
                val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("Veksel crash", text))
                Toast.makeText(context, tr("已复制", "Copied"), Toast.LENGTH_SHORT).show()
            }) { Text(tr("复制", "Copy")) }
            if (crashes.isNotBlank()) OutlinedButton(onClick = {
                app.veksel.system.CrashLog.clear(context)
                crashes = ""
            }) { Text(tr("清除", "Clear")) }
        }
    }
}

@Composable
fun DebugScreen(onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val repo = context.vekselApp.repo
    val list by remember { repo.rawCaptures.observeRecent(500) }.collectAsState(initial = emptyList())
    val captureAll by repo.settings.captureAll.collectAsState()
    val scope = rememberCoroutineScope()

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(tr("原始通知", "Raw notifications")) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(VIcons.ChevronLeft, tr("返回", "Back"), Modifier.size(22.dp)) } },
        )
    }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("记录所有 app 的通知", "Log notifications from all apps"), style = MaterialTheme.typography.titleSmall)
                            Text(tr("用来找包名、看通知格式。会记下聊天等其他通知的内容（只存在本机），用完请关掉并清除。", "For finding package names and notification formats. Records the content of other notifications such as chats (kept on this phone only); turn it off and clear when done."),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = captureAll, onCheckedChange = { repo.settings.setCaptureAll(it) })
                    }
                    OutlinedButton(onClick = {
                        scope.launch {
                            val n = repo.rawCaptures.deleteUnwatched()
                            Toast.makeText(context, tr("清除了 $n 条调试记录", "Cleared $n debug entries"), Toast.LENGTH_SHORT).show()
                        }
                    }) { Text(tr("清除调试记录", "Clear debug log")) }
                    Text(tr("白名单：", "Watched: ") + repo.rules.engine.watchedPackages.sorted().joinToString(tr("、", ", ")),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
                CrashSection()
                HorizontalDivider()
            }
            if (list.isEmpty()) item {
                Text(tr("还没收到通知。", "No notifications yet."), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(list, key = { it.id }) { r ->
                Column(Modifier.fillMaxWidth().clickable { onOpen(r.id) }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("${Fmt.full(r.receivedAt)} · ${statusLabel(r.status)}", style = MaterialTheme.typography.labelMedium,
                        color = if (r.status == CaptureStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    Text(r.packageName, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    Text(listOfNotNull(r.title, r.bigText ?: r.text).joinToString(" | "), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RawDetailScreen(id: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.vekselApp
    val raw by remember(id) { app.repo.rawCaptures.observe(id) }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var showSample by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(tr("通知原文", "Notification text")) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(VIcons.ChevronLeft, tr("返回", "Back"), Modifier.size(22.dp)) } },
        )
    }) { padding ->
        val r = raw ?: return@Scaffold
        if (showSample) SampleCopyDialog(r) { showSample = false }
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Field(tr("包名", "Package"), r.packageName)
                    Field(tr("状态", "Status"), statusLabel(r.status) + (r.detail?.let { tr("（$it）", " ($it)") } ?: ""))
                    Field(tr("通知时间", "Posted"), Fmt.full(r.postedAt))
                    Field(tr("标题", "Title"), r.title)
                    Field(tr("正文", "Text"), r.text)
                    Field(tr("长文本", "Big text"), r.bigText)
                    Field(tr("副文本", "Sub text"), r.subText)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { showSample = true }) { Text(tr("复制为样本 JSON", "Copy as sample JSON")) }
                if (r.status != CaptureStatus.UNWATCHED) OutlinedButton(onClick = {
                    scope.launch {
                        val out = app.repo.reparse(r.id)
                        out?.created?.let { app.notifier.showPending(it) }
                        Toast.makeText(context, if (out?.created != null) tr("已生成待确认", "Created a pending item") else tr("已重新解析", "Parsed again"), Toast.LENGTH_SHORT).show()
                    }
                }) { Text(tr("重新解析", "Parse again")) }
            }
            Text(tr("复制样本时数字会自动打码（时间日期和商户名保留），复制前可以在预览里再改。", "Numbers are masked automatically when copying a sample (times, dates and merchant names are kept); you can edit the preview before copying."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Field(label: String, value: String?) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(value ?: tr("（无）", "(none)"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
    }
}

private val prettyJson = Json { prettyPrint = true }

/**
 * 生成 samples/notifications/ 用的样本格式（expect 留空，写规则时再填）。
 * 样本会放进公开仓库，所以标题和正文里的数字自动打码（时间日期、商户名保留），见 [SampleMasker]。
 */
internal fun sampleJson(r: RawCapture, masker: SampleMasker = SampleMasker()): String = prettyJson.encodeToString(
    kotlinx.serialization.json.JsonObject.serializer(),
    buildJsonObject {
        put("packageName", r.packageName)
        put("title", masker.mask(r.title))
        put("text", masker.mask(r.text))
        put("bigText", masker.mask(r.bigText))
        put("expect", JsonNull)
        put("note", "收到于 ${Fmt.full(r.postedAt)}；数字已自动打码（时间日期保留），商户名未改")
    },
)

/** 这条通知可能是转账：「商户」那里可能是真人的名字 */
internal fun mightNamePerson(r: RawCapture): Boolean =
    r.sourceId == "mobilepay" || SampleMasker.looksLikeTransfer(r.title, r.text, r.bigText)

/**
 * 复制样本前的预览：显示打码后的 JSON，可以手动再改；「换一组数字」重新随机打码。
 */
@Composable
internal fun SampleCopyDialog(r: RawCapture, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var text by remember(r.id) { mutableStateOf(sampleJson(r)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("复制为样本", "Copy as sample")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("数字已自动换掉（时间日期保留）。样本会放进公开仓库，复制前请再看一眼。", "Numbers were replaced automatically (times and dates kept). Samples go into a public repository, so please check before copying."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (mightNamePerson(r)) {
                    Text(tr("这条可能是转账或收款：标题或正文里可能有对方的真实名字，请把名字改掉再复制。", "This may be a transfer or incoming payment: the title or text may contain the other person's real name. Please change it before copying."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { copy(context, text); onDismiss() }) { Text(tr("复制", "Copy")) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { text = sampleJson(r) }) { Text(tr("换一组数字", "Other numbers")) }
                TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) }
            }
        },
    )
}

internal fun copy(context: Context, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText(tr("Veksel 样本", "Veksel sample"), text))
    Toast.makeText(context, tr("已复制", "Copied"), Toast.LENGTH_SHORT).show()
}
