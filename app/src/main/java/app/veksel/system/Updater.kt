package app.veksel.system

import app.veksel.tr

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import app.veksel.BuildConfig
import app.veksel.core.ReleaseInfo
import app.veksel.core.UpdateCheck
import app.veksel.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 检测更新、下载、调起系统安装。
 *
 * 联网只访问 GitHub：api.github.com 取版本列表，下载 APK 时是 github.com（会跳转到 GitHub 的附件服务器）。
 * 请求里没有任何个人信息，User-Agent 只写「Veksel」。
 * 测试版所有版本都提醒，正式版只提醒正式版（见 [UpdateCheck.pick]）。
 * 安装用系统安装界面，要用户点确认；签名不一样的 APK 系统会拒绝安装。
 */
class Updater(
    private val context: Context,
    private val settings: Settings,
    private val scope: CoroutineScope,
) {
    sealed interface Download {
        data object Idle : Download
        /** [progress] 0..1；不知道总大小时是 null */
        data class Running(val progress: Float?) : Download
        data class Ready(val file: File) : Download
        data class Failed(val message: String) : Download
    }

    data class State(
        /** 发现的新版本；没有是 null */
        val found: ReleaseInfo? = null,
        val checking: Boolean = false,
        /** 最近一次检查失败的原因（成功后清空） */
        val error: String? = null,
        val checkedAt: Long = 0L,
        val download: Download = Download.Idle,
    )

    private val versionName = BuildConfig.VERSION_NAME
    private val versionCode = BuildConfig.VERSION_CODE

    private val _state = MutableStateFlow(
        State(
            found = settings.updateFound?.let(UpdateCheck::decode)?.takeIf { UpdateCheck.isNewer(it, versionName, versionCode) },
            checkedAt = settings.updateCheckedAt,
        )
    )
    val state: StateFlow<State> = _state

    /** 当前是测试版：所有版本都提醒 */
    val isDevBuild: Boolean get() = UpdateCheck.isDevBuild(versionName)

    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    /** 打开 app 时调用：开着自动检查、并且距上次检查超过一天，就悄悄查一次 */
    fun checkIfDue(now: Long = System.currentTimeMillis()) {
        if (!settings.autoUpdateCheck.value) return
        if (now - settings.updateCheckedAt < CHECK_INTERVAL_MILLIS) return
        check()
    }

    fun check() {
        if (checkJob?.isActive == true) return
        _state.update { it.copy(checking = true) }
        checkJob = scope.launch {
            val result = runCatching { UpdateCheck.pick(UpdateCheck.parseReleases(fetchReleases()), versionName, versionCode) }
            val now = System.currentTimeMillis()
            result.onSuccess { found ->
                settings.updateCheckedAt = now
                settings.updateFound = found?.let(UpdateCheck::encode)
                _state.update {
                    // 新版本换了，之前下好的 APK 作废
                    val download = if (found?.tag == it.found?.tag) it.download else Download.Idle
                    it.copy(found = found, checking = false, error = null, checkedAt = now, download = download)
                }
            }.onFailure { e ->
                _state.update { it.copy(checking = false, error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    private fun fetchReleases(): String {
        val conn = URL(UpdateCheck.RELEASES_URL).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", "Veksel")
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            val code = conn.responseCode
            if (code == 403 || code == 429) throw IOException(tr("GitHub 暂时限制了查询次数，过一会儿再试", "GitHub is rate-limiting requests; try again in a while"))
            if (code !in 200..299) throw IOException(tr("GitHub 返回 HTTP $code", "GitHub returned HTTP $code"))
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** 下载 APK 到 app 自己的缓存目录，边下边算 SHA-256，和 GitHub 给的对一下 */
    fun download(r: ReleaseInfo) {
        if (downloadJob?.isActive == true) return
        _state.update { it.copy(download = Download.Running(0f)) }
        downloadJob = scope.launch {
            val result = runCatching { fetchApk(r) }
            _state.update {
                it.copy(download = result.fold({ f -> Download.Ready(f) }, { e -> Download.Failed(e.message ?: e.javaClass.simpleName) }))
            }
        }
    }

    private fun fetchApk(r: ReleaseInfo): File {
        val dir = File(context.cacheDir, UPDATE_DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val part = File(dir, "download.part")
        val target = File(dir, "Veksel-update.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        val conn = URL(r.apkUrl).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Veksel")
            val code = conn.responseCode
            if (code !in 200..299) throw IOException(tr("下载失败：HTTP $code", "Download failed: HTTP $code"))
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: r.apkSize.takeIf { it > 0 }
            var done = 0L
            var lastShown = -1
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        val pct = total?.let { (done * 100 / it).toInt() } ?: -1
                        if (pct != lastShown) {
                            lastShown = pct
                            _state.update { it.copy(download = Download.Running(total?.let { t -> (done.toFloat() / t).coerceIn(0f, 1f) })) }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (r.apkSize > 0 && part.length() != r.apkSize) {
            part.delete(); throw IOException(tr("下载不完整，请重试", "Download incomplete, please retry"))
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        if (r.sha256 != null && sha != r.sha256) {
            part.delete(); throw IOException(tr("校验没通过（SHA-256 不一致），文件已删除", "Checksum mismatch (SHA-256); the file was deleted"))
        }
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageArchiveInfo(part.path, 0)
        if (info == null || info.packageName != context.packageName) {
            part.delete(); throw IOException(tr("下载的不是 Veksel 的安装包，文件已删除", "The download isn't a Veksel package; it was deleted"))
        }
        if (!part.renameTo(target)) throw IOException(tr("保存安装包失败", "Couldn't save the package"))
        return target
    }

    /** 系统还没允许 Veksel 安装应用：要先去设置里打开 */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** 打开系统的「安装未知应用」设置页（只列 Veksel 自己） */
    fun openInstallPermission(from: Context) {
        from.startActivity(
            Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        )
    }

    /** 调起系统安装界面 */
    fun install(from: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        from.startActivity(intent)
    }

    private companion object {
        const val CHECK_INTERVAL_MILLIS = 24 * 60 * 60_000L
        const val UPDATE_DIR = "updates"
    }
}
