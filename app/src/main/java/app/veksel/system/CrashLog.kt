package app.veksel.system

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import app.veksel.BuildConfig
import app.veksel.tr
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃记录：只存在本机（app 私有目录），在调试页查看、复制。
 * 通知监听和界面在同一个进程里，后台哪里崩了界面也会跟着重启，所以要留下现场。
 */
object CrashLog {
    private const val FILE = "crashes.txt"
    private const val MAX_CHARS = 40_000

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { write(app, thread, e) }
            previous?.uncaughtException(thread, e)
        }
    }

    private fun write(context: Context, thread: Thread, e: Throwable) {
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        val entry = buildString {
            append("=== ").append(stamp(System.currentTimeMillis()))
            append(" · ").append(BuildConfig.VERSION_NAME)
            append(" · Android ").append(Build.VERSION.RELEASE)
            append(" · ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            append(" · thread ").append(thread.name).append('\n')
            append(sw.toString().trimEnd()).append("\n\n")
        }
        val f = File(context.filesDir, FILE)
        // 新的放前面，只留最近的一些
        val old = if (f.exists()) f.readText() else ""
        f.writeText((entry + old).take(MAX_CHARS))
    }

    fun read(context: Context): String = File(context.filesDir, FILE).takeIf { it.exists() }?.readText().orEmpty()

    fun clear(context: Context) {
        File(context.filesDir, FILE).delete()
    }

    /** 系统记下的最近几次进程退出（Android 11+）：能看到崩溃、ANR、被系统杀掉，包括装这个版本之前的 */
    fun exitReasons(context: Context): List<String> {
        if (Build.VERSION.SDK_INT < 30) return emptyList()
        val am = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
        return runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 10) }.getOrNull().orEmpty().map { info ->
            buildString {
                append(stamp(info.timestamp)).append(" · ").append(reasonLabel(info.reason))
                if (info.description != null) append(" · ").append(info.description)
                append(" · ").append(tr("前台", "foreground").takeIf { info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND } ?: tr("后台", "background"))
            }
        }
    }

    private fun reasonLabel(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_CRASH -> tr("崩溃", "Crash")
        ApplicationExitInfo.REASON_CRASH_NATIVE -> tr("原生崩溃", "Native crash")
        ApplicationExitInfo.REASON_ANR -> tr("无响应 ANR", "ANR")
        ApplicationExitInfo.REASON_LOW_MEMORY -> tr("内存不足被杀", "Low memory")
        ApplicationExitInfo.REASON_SIGNALED -> tr("被系统结束", "Killed by signal")
        ApplicationExitInfo.REASON_EXIT_SELF -> tr("自己退出", "Exited")
        ApplicationExitInfo.REASON_USER_REQUESTED -> tr("用户/系统强行停止", "Force stopped")
        ApplicationExitInfo.REASON_USER_STOPPED -> tr("用户停止", "Stopped by user")
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> tr("权限变了", "Permission changed")
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> tr("依赖进程退出", "Dependency died")
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> tr("资源占用过多", "Excessive resource use")
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> tr("启动失败", "Initialization failure")
        ApplicationExitInfo.REASON_OTHER -> tr("其他（系统）", "Other (system)")
        // 下面几个是 Android 13/14 新加的，直接写数字
        14 -> tr("被冻结时结束", "Freezer")
        15 -> tr("应用状态变了", "Package state changed")
        16 -> tr("安装更新", "Package updated")
        else -> tr("未知", "Unknown") + " ($r)"
    }

    private fun stamp(ms: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ms))
}
