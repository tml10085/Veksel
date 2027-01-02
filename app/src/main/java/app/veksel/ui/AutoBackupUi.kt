package app.veksel.ui

import app.veksel.tr

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.veksel.data.AutoBackup
import app.veksel.data.BackupCrypto
import app.veksel.data.BackupInterval
import app.veksel.system.BackupScheduler
import app.veksel.vekselApp
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 「备份与恢复」卡片里的自动备份部分：文件夹、频率、加密密码、状态 */
@OptIn(ExperimentalLayoutApi::class)
/** MD「数据」组里的一行：右边写频率和上次备份日期，点开是完整设置 */
@Composable
internal fun AutoBackupRow() {
    val settings = LocalContext.current.vekselApp.repo.settings
    val folder by settings.backupFolder.collectAsState()
    val interval by settings.backupInterval.collectAsState()
    val status by settings.backupStatus.collectAsState()
    var open by remember { mutableStateOf(false) }
    val trailing = when {
        folder == null || interval == BackupInterval.OFF -> tr("没开", "Off")
        else -> (if (interval == BackupInterval.DAILY) tr("每天", "Daily") else tr("每周", "Weekly")) +
            if (status.lastAt > 0) " · " + DateTimeFormatter.ofPattern("MM-dd").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(status.lastAt)) else ""
    }
    MdSettingRow(
        "cloud", tr("自动备份", "Auto backup"),
        sub = if (status.error != null) tr("上次备份失败，点开看原因", "Last backup failed; tap for details") else null,
        trailing = trailing, ok = if (status.error != null) false else null,
    ) { open = true }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(tr("自动备份", "Auto backup")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AutoBackupSection(header = false)
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text(tr("完成", "Done")) } },
        )
    }
}

@Composable
fun AutoBackupSection(header: Boolean = true) {
    val context = LocalContext.current
    val app = context.vekselApp
    val settings = app.repo.settings
    val scope = rememberCoroutineScope()
    val folder by settings.backupFolder.collectAsState()
    val interval by settings.backupInterval.collectAsState()
    val status by settings.backupStatus.collectAsState()
    var hasPassword by remember { mutableStateOf(app.vault.hasPassword) }
    var editPassword by remember { mutableStateOf(false) }
    var confirmClearPassword by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val folderName = remember(folder) { folder?.let { AutoBackup.folderName(context, it) } }

    fun backupNow() {
        scope.launch {
            running = true
            try { app.autoBackup.run() } finally { running = false }
        }
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val ok = runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }.isSuccess
            if (ok) {
                // 换了文件夹：放掉旧的授权
                folder?.let { old ->
                    if (old != uri.toString()) runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
                }
                settings.setBackupFolder(uri.toString())
                if (settings.backupInterval.value == BackupInterval.OFF) settings.setBackupInterval(BackupInterval.DAILY)
                runCatching { BackupScheduler.sync(context) }
                backupNow() // 选完马上写一份，顺便验证能不能写
            }
        }
    }

    if (header) {
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text(tr("自动备份", "Auto backup"), style = MaterialTheme.typography.titleSmall)
    }
    Text(
        tr("定期把完整备份写到你选的文件夹，保留最近 ${AutoBackup.KEEP} 份。选云盘 app（Google Drive、OneDrive、坚果云等）提供的文件夹，就由它们上传到云端；Veksel 自己不联网。", "Regularly writes a full backup to a folder you choose, keeping the latest ${AutoBackup.KEEP}. Pick a folder provided by a cloud app (Google Drive, OneDrive, …) and it uploads them; Veksel itself doesn't go online for this."),
        style = MaterialTheme.typography.bodySmall, color = muted,
    )

    if (folder == null) {
        TextButton(onClick = { pickFolder.launch(null) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Text(tr("选择备份文件夹", "Choose backup folder"))
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("文件夹：$folderName", "Folder: $folderName"), style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(BackupInterval.OFF to tr("关", "Off"), BackupInterval.DAILY to tr("每天", "Daily"), BackupInterval.WEEKLY to tr("每周", "Weekly")).forEach { (v, label) ->
                FilterChip(
                    selected = interval == v,
                    onClick = {
                        settings.setBackupInterval(v)
                        runCatching { BackupScheduler.sync(context) }
                    },
                    label = { Text(label) },
                )
            }
        }
        Text(
            if (hasPassword) tr("加密：已设密码。恢复时要输入这个密码，忘了就打不开。", "Encryption: password set. You'll need it to restore; without it the backup can't be opened.") else tr("加密：没设密码，备份是明文 JSON。放在云盘里建议设一个。", "Encryption: no password, backups are plain JSON. Setting one is recommended for cloud folders."),
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        Text(
            when {
                running -> tr("正在备份…", "Backing up…")
                status.lastAt > 0 -> tr("上次自动备份：", "Last auto backup: ") + DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                    .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(status.lastAt))
                else -> tr("还没自动备份过", "No auto backup yet")
            },
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        status.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = !running, onClick = { backupNow() }) { Text(tr("立即备份", "Back up now")) }
            TextButton(onClick = { pickFolder.launch(null) }) { Text(tr("换文件夹", "Change folder")) }
            TextButton(onClick = { editPassword = true }) { Text(if (hasPassword) tr("改密码", "Change password") else tr("设密码", "Set password")) }
            if (hasPassword) TextButton(onClick = { confirmClearPassword = true }) { Text(tr("不加密", "No encryption")) }
        }
    }

    if (editPassword) {
        SetPasswordDialog(
            onDismiss = { editPassword = false },
            onSave = { pw ->
                editPassword = false
                app.vault.save(pw)
                pw.fill(' ')
                hasPassword = true
                backupNow() // 用新密码马上备份一份
            },
        )
    }

    if (confirmClearPassword) {
        AlertDialog(
            onDismissRequest = { confirmClearPassword = false },
            title = { Text(tr("以后不加密？", "Stop encrypting?")) },
            text = { Text(tr("之后的自动备份是明文 JSON。已经写好的加密备份不变，恢复时仍要原来的密码。", "Future auto backups will be plain JSON. Existing encrypted backups stay as they are and still need the old password.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearPassword = false
                    app.vault.clear()
                    hasPassword = false
                }) { Text(tr("不加密", "No encryption")) }
            },
            dismissButton = { TextButton(onClick = { confirmClearPassword = false }) { Text(tr("取消", "Cancel")) } },
        )
    }
}

@Composable
private fun SetPasswordDialog(onDismiss: () -> Unit, onSave: (CharArray) -> Unit) {
    var pw by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val longEnough = pw.length >= BackupCrypto.MIN_PASSWORD
    val same = pw == again
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("备份密码", "Backup password")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("自动备份会用这个密码加密。忘了密码备份就打不开，Veksel 也找不回，请记在密码管理器里。", "Auto backups are encrypted with this password. If you forget it the backups can't be opened and Veksel can't recover it, so keep it in a password manager."),
                    style = MaterialTheme.typography.bodySmall)
                PasswordField(pw, { pw = it }, tr("密码（至少 ${BackupCrypto.MIN_PASSWORD} 位）", "Password (at least ${BackupCrypto.MIN_PASSWORD} characters)"))
                PasswordField(again, { again = it }, tr("再输一次", "Repeat"),
                    error = if (again.isNotEmpty() && !same) tr("两次不一样", "Doesn't match") else null)
            }
        },
        confirmButton = {
            TextButton(enabled = longEnough && same, onClick = { onSave(pw.toCharArray()) }) { Text(tr("保存", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
    )
}

/** 恢复加密备份时输密码 */
@Composable
internal fun EnterPasswordDialog(error: String?, onDismiss: () -> Unit, onSubmit: (CharArray) -> Unit) {
    var pw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("加密备份", "Encrypted backup")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("这个备份设了密码，输入备份时用的密码。", "This backup is password-protected; enter the password used when it was made."), style = MaterialTheme.typography.bodySmall)
                PasswordField(pw, { pw = it }, tr("密码", "Password"), error = error)
            }
        },
        confirmButton = { TextButton(enabled = pw.isNotEmpty(), onClick = { onSubmit(pw.toCharArray()) }) { Text(tr("解开", "Unlock")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, error: String? = null) {
    OutlinedTextField(
        value, onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
    )
}
