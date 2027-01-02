package app.veksel.system

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/**
 * 检查会影响“读通知记账”的系统设置。小米/HyperOS 会杀后台，需要用户手动开自启动、关电池优化。
 */
object DeviceStatus {
    enum class Tri { YES, NO, UNKNOWN }

    fun isXiaomi(): Boolean =
        Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true) ||
            Build.BRAND.equals("Redmi", ignoreCase = true) || Build.BRAND.equals("POCO", ignoreCase = true)

    fun hasListenerAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun ignoresBatteryOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /**
     * 小米的“自启动”开关没有公开接口。这里读小米自己的 AppOps 项（编号 10008），
     * 读不到（不是小米、系统改了）就返回 UNKNOWN，界面上只给出去设置的按钮。
     */
    fun xiaomiAutostart(context: Context): Tri {
        if (!isXiaomi()) return Tri.UNKNOWN
        return try {
            val ops = context.getSystemService(AppOpsManager::class.java)
            val m = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java,
            )
            when (m.invoke(ops, 10008, Process.myUid(), context.packageName) as Int) {
                AppOpsManager.MODE_ALLOWED -> Tri.YES
                AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> Tri.NO
                else -> Tri.UNKNOWN
            }
        } catch (_: Throwable) {
            Tri.UNKNOWN
        }
    }

    /**
     * 确认通知能不能在屏幕顶部弹出横幅：频道重要性被调低或关掉就是 NO。
     * 小米/HyperOS 另有「悬浮通知」开关，第三方 app 默认关着，也没有公开接口读，频道正常时返回 UNKNOWN。
     */
    fun headsUp(context: Context, channelId: String): Tri {
        val ch = context.getSystemService(NotificationManager::class.java).getNotificationChannel(channelId) ?: return Tri.UNKNOWN
        if (ch.importance < NotificationManager.IMPORTANCE_HIGH) return Tri.NO
        return if (isXiaomi()) Tri.UNKNOWN else Tri.YES
    }

    // ---------- 打开对应的系统设置页 ----------

    fun openChannelSettings(context: Context, channelId: String) = start(context,
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channelId),
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        appDetails(context))

    fun openListenerSettings(context: Context) = start(context,
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), appDetails(context))

    fun openNotificationSettings(context: Context) = start(context,
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        appDetails(context))

    fun openBatterySettings(context: Context) = start(context,
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), appDetails(context))

    fun openAutostartSettings(context: Context) = start(context,
        Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
        appDetails(context))

    fun openAppDetails(context: Context) = start(context, appDetails(context))

    private fun appDetails(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    private fun start(context: Context, vararg intents: Intent) {
        for (i in intents) {
            try {
                context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
    }
}
