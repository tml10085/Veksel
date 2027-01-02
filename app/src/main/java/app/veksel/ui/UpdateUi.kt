package app.veksel.ui

import app.veksel.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.veksel.BuildConfig
import app.veksel.core.UpdateCheck
import app.veksel.system.Updater
import app.veksel.vekselApp
import java.util.Locale

@Composable
internal fun UpdateDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val updater = context.vekselApp.updater
    val settings = context.vekselApp.repo.settings
    val s by updater.state.collectAsState()
    val auto by settings.autoUpdateCheck.collectAsState()
    val found = s.found
    val c = V.colors
    // 去系统设置里允许安装后回来，自动接着装
    var waitingPermission by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val d = s.download
        if (waitingPermission && d is Updater.Download.Ready && updater.canInstall()) {
            waitingPermission = false
            updater.install(context, d.file)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (found != null) tr("新版本 ", "New version ") + releaseLabel(found) else tr("检查更新", "Check for updates")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr("当前 ${BuildConfig.VERSION_NAME}", "Current ${BuildConfig.VERSION_NAME}") + if (updater.isDevBuild) tr(" · 测试版：所有版本都会提醒", " · test build: notified about every build") else tr(" · 只提醒正式版", " · notified about stable releases only"),
                    color = c.muted, fontSize = 12.sp,
                )
                if (found != null) {
                    val notes = plainNotes(found.body)
                    if (notes.isNotBlank()) {
                        Text(
                            notes, fontSize = 13.sp, color = c.text,
                            modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                        )
                    }
                    if (found.apkSize > 0) Text(tr("安装包 ${mb(found.apkSize)}", "Download ${mb(found.apkSize)}"), color = c.muted, fontSize = 12.sp)
                    when (val d = s.download) {
                        is Updater.Download.Running -> {
                            val p = d.progress
                            if (p != null) LinearProgressIndicator(progress = { p }, Modifier.fillMaxWidth())
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        is Updater.Download.Failed -> Text(d.message, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                        is Updater.Download.Ready -> Text(tr("已下载好。系统会弹出安装确认，装完 Veksel 会重新打开。", "Downloaded. The system will ask to confirm the install; Veksel reopens afterwards."), color = c.muted, fontSize = 12.sp)
                        Updater.Download.Idle -> {}
                    }
                    if (waitingPermission && !updater.canInstall()) {
                        Text(tr("请在打开的设置页里允许 Veksel「安装未知应用」，再回来。", "In the settings page that opened, allow Veksel to install unknown apps, then come back."), color = c.warnText, fontSize = 12.sp)
                    }
                } else {
                    Text(
                        when {
                            s.checking -> tr("正在检查…", "Checking…")
                            s.error != null -> tr("检查失败：${s.error}", "Check failed: ${s.error}")
                            s.checkedAt > 0 -> tr("已是最新。上次检查：${Fmt.full(s.checkedAt)}", "Up to date. Last checked: ${Fmt.full(s.checkedAt)}")
                            else -> tr("还没检查过。", "Not checked yet.")
                        },
                        color = if (s.error != null) MaterialTheme.colorScheme.error else c.text, fontSize = 13.sp,
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("每天自动检查", "Check daily"), color = c.text, fontSize = 14.sp)
                        Text(tr("只访问 GitHub，不带个人信息", "Only contacts GitHub, no personal data"), color = c.muted, fontSize = 11.sp)
                    }
                    Switch(auto, { settings.setAutoUpdateCheck(it) })
                }
            }
        },
        confirmButton = {
            when {
                found == null -> TextButton(enabled = !s.checking, onClick = { updater.check() }) { Text(tr("检查", "Check")) }
                else -> when (val d = s.download) {
                    is Updater.Download.Running -> TextButton(enabled = false, onClick = {}) {
                        Text(d.progress?.let { tr("下载中 ${(it * 100).toInt()}%", "Downloading ${(it * 100).toInt()}%") } ?: tr("下载中…", "Downloading…"))
                    }
                    is Updater.Download.Ready -> TextButton(onClick = {
                        if (updater.canInstall()) updater.install(context, d.file)
                        else { waitingPermission = true; updater.openInstallPermission(context) }
                    }) { Text(tr("安装", "Install")) }
                    else -> TextButton(onClick = { updater.download(found) }) { Text(tr("下载并安装", "Download and install")) }
                }
            }
        },
        dismissButton = {
            Row {
                if (found != null && s.download !is Updater.Download.Running) {
                    TextButton(enabled = !s.checking, onClick = { updater.check() }) { Text(tr("重新检查", "Check again")) }
                }
                TextButton(onClick = onDismiss) { Text(tr("关闭", "Close")) }
            }
        },
    )
}

/** 更新说明是 Markdown：去掉标题井号、加粗星号，列表符号换成圆点 */
private fun plainNotes(md: String): String = md.lines().joinToString("\n") { line ->
    line.replace(Regex("^#{1,6}\\s*"), "")
        .replace(Regex("^\\s*[-*]\\s+"), "• ")
        .replace("**", "")
        .replace("`", "")
}.trim()

private fun mb(bytes: Long): String = String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024.0)

/** 版本名：正式版「1.2.0」，测试版「build 64（测试版）」/「build 64 (test)」 */
internal fun releaseLabel(r: app.veksel.core.ReleaseInfo): String {
    // ReleaseInfo 在 core 模块里，跨模块的属性不能智能转换，先取到局部变量
    val version = r.version
    val build = r.build
    return when {
        version != null -> version.joinToString(".")
        build != null -> tr("build ${build}（测试版）", "build ${build} (test)")
        else -> r.tag
    }
}
