package app.veksel.capture

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.notification.NotificationListenerService

/** 开机或 app 更新后，请系统重新连接通知监听（小米系统有时不会自动连） */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> runCatching {
                NotificationListenerService.requestRebind(ComponentName(context, PaymentListenerService::class.java))
            }
        }
    }
}
