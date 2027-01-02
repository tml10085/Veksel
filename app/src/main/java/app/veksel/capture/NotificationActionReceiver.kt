package app.veksel.capture

import app.veksel.tr

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.veksel.ui.MainActivity
import app.veksel.vekselApp
import kotlinx.coroutines.launch

/** 确认通知上「记一笔」「忽略」两个按钮 */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(MainActivity.EXTRA_PENDING_ID, -1)
        if (id < 0) return
        val app = context.vekselApp
        val result = goAsync()
        app.appScope.launch {
            try {
                when (intent.action) {
                    ConfirmNotifier.ACTION_CONFIRM -> {
                        val txId = app.repo.quickConfirm(id)
                        if (txId != null) app.notifier.cancel(id)
                        else app.notifier.showMessage(id, tr("没能自动记账：请打开 Veksel 选择账户", "Couldn't record automatically: open Veksel and pick an account"))
                    }
                    ConfirmNotifier.ACTION_DISMISS -> {
                        app.repo.dismiss(id)
                        app.notifier.cancel(id)
                    }
                }
            } catch (e: Exception) {
                Log.e("NotificationAction", "处理按钮失败", e)
            } finally {
                result.finish()
            }
        }
    }
}
