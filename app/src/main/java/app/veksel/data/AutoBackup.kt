package app.veksel.data

import app.veksel.tr

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 定期自动备份：把完整 JSON 备份（可选加密）写进用户用系统文件夹选择器选的目录。
 * 目录可以是本机的，也可以是云盘 app（Google Drive、OneDrive、坚果云……）提供的，由它们负责上传；
 * Veksel 自己不联网、不要存储权限。目录里只保留最近 [KEEP] 份 `veksel-auto-*` 文件。
 *
 * 什么时候跑：系统定时任务（[app.veksel.system.BackupScheduler]）和每次打开 app 时检查一次，到期才写。
 */
class AutoBackup(
    private val context: Context,
    private val repo: Repository,
    private val vault: PasswordVault,
) {
    private val settings get() = repo.settings
    private val mutex = Mutex()

    /** 开着、选了文件夹、到期了才备份。返回是否写了一份。 */
    suspend fun runIfDue(now: Long = System.currentTimeMillis()): Boolean {
        val interval = settings.backupInterval.value
        if (interval == BackupInterval.OFF || settings.backupFolder.value == null) return false
        if (!isDue(settings.backupStatus.value.lastAt, interval, now)) return false
        return run(now) == null
    }

    /** 马上备份一份。成功返回 null，失败返回给用户看的原因（也记进状态里）。 */
    suspend fun run(now: Long = System.currentTimeMillis()): String? = mutex.withLock {
        val error = try {
            val folder = settings.backupFolder.value?.let(Uri::parse) ?: throw BackupError(tr("还没选备份文件夹", "No backup folder chosen yet"))
            val json = repo.exporter.json(now)
            val password = if (vault.hasPassword) {
                vault.load() ?: throw BackupError(tr("加密密码读不出来了（系统清了密钥），请在备份设置里重新设一次密码", "The encryption password can't be read (the system cleared the key); please set the password again in backup settings"))
            } else null
            val content = if (password != null) {
                withContext(Dispatchers.Default) {
                    try { BackupCrypto.encrypt(json, password) } finally { password.fill(' ') }
                }
            } else json
            withContext(Dispatchers.IO) {
                write(folder, fileName(now, encrypted = password != null), content)
                runCatching { prune(folder) } // 删旧文件失败不算备份失败
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: BackupError) {
            e.message
        } catch (_: SecurityException) {
            tr("没有这个文件夹的权限了，请重新选择备份文件夹", "No permission for this folder any more; please choose the backup folder again")
        } catch (e: Exception) {
            tr("备份失败：${e.message ?: e.javaClass.simpleName}", "Backup failed: ${e.message ?: e.javaClass.simpleName}")
        }
        if (error == null) {
            settings.setBackupStatus(AutoBackupStatus(lastAt = now, error = null))
            settings.lastExportAt = now
        } else {
            settings.setBackupStatus(settings.backupStatus.value.copy(error = error))
        }
        error
    }

    private fun write(tree: Uri, name: String, content: String) {
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val doc = DocumentsContract.createDocument(resolver, parent, MIME, name)
            ?: throw BackupError(tr("没法在备份文件夹里新建文件", "Can't create a file in the backup folder"))
        try {
            val out = resolver.openOutputStream(doc, "wt") ?: throw BackupError(tr("没法写入备份文件", "Can't write the backup file"))
            out.use { it.write(content.toByteArray(Charsets.UTF_8)) }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, doc) }
            throw e
        }
    }

    private fun prune(tree: Uri) {
        val resolver = context.contentResolver
        val treeId = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
        val files = mutableMapOf<String, String>() // 文件名 → 文档 id
        resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null)?.use { c ->
            while (c.moveToNext()) files[c.getString(1) ?: continue] = c.getString(0)
        }
        toDelete(files.keys, KEEP).forEach { name ->
            DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, files.getValue(name)))
        }
    }

    private class BackupError(message: String) : Exception(message)

    companion object {
        const val KEEP = 10
        const val PREFIX = "veksel-auto-"
        private const val MIME = "application/json"
        private const val DAY = 24 * 60 * 60_000L

        /** 从没备份过（lastAt = 0）总是到期；提前 2 小时也算到期：定时任务每 6 小时左右跑一次，免得每天的备份越拖越晚 */
        private const val SLACK = 2 * 60 * 60_000L

        fun isDue(lastAt: Long, interval: BackupInterval, now: Long): Boolean =
            interval != BackupInterval.OFF && (lastAt <= 0L || now - lastAt >= interval.days * DAY - SLACK)

        fun fileName(now: Long, encrypted: Boolean, zone: ZoneId = ZoneId.systemDefault()): String =
            PREFIX + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(zone).format(Instant.ofEpochMilli(now)) +
                if (encrypted) ".enc.json" else ".json"

        /** 只管自己写的 `veksel-auto-*`：按文件名（里面是时间）新的在前，多出 [keep] 份的删掉 */
        fun toDelete(names: Collection<String>, keep: Int): List<String> =
            names.filter { it.startsWith(PREFIX) && it.endsWith(".json") }.sortedDescending().drop(keep)

        /** 文件夹显示名（设置页用）；查不到就用 URI 最后一段 */
        fun folderName(context: Context, tree: String): String {
            val uri = Uri.parse(tree)
            val fromProvider = runCatching {
                val doc = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
                context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()
            return fromProvider ?: uri.lastPathSegment?.substringAfterLast(':')?.ifBlank { null } ?: tr("已选文件夹", "Chosen folder")
        }
    }
}
