package app.veksel.capture

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import app.veksel.core.NotificationText
import app.veksel.vekselApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 读取付款通知。只看规则白名单里的包名（调试模式下记录所有 app）。
 * 不用无障碍服务：Danske Bank 会拒绝装了“非官方来源 + 无障碍”app 的手机登录。
 */
class PaymentListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        connected.value = true
        val app = vekselApp
        app.repo.settings.listenerConnectedAt = System.currentTimeMillis()
        // 断开期间推送、现在还留在通知栏里的通知也处理一遍（重复的会被跳过）
        val active = runCatching { activeNotifications }.getOrNull().orEmpty()
        active.forEach { handle(it) }
    }

    override fun onListenerDisconnected() {
        connected.value = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        handle(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        // 兜底：部分国产系统偶发漏投递 onNotificationPosted，且支付通知几十秒后会被原 app 自动撤回；
        // 撤回瞬间 extras 仍完整，已处理过的通知会被 repo.capture 的同 key 防重自动跳过。
        // 很久以前推送、一直留在通知栏的旧通知被划掉时不处理，免得突然冒出一笔旧的待确认。
        if (!shouldRescueRemoved(sbn.postTime, System.currentTimeMillis())) return
        handle(sbn)
    }

    private fun handle(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val n = sbn.notification ?: return

        val app = vekselApp
        val repo = app.repo
        val watched = sbn.packageName in repo.rules.engine.watchedPackages
        // 白名单 app 的分组摘要也保存：有的 app 可能只推一条摘要，跳过就会悄悄漏单。
        // 摘要和子通知内容一样时，查重会把它标成可能重复；内容是“2 条新通知”之类时，规则不匹配，只留在调试页。
        if (!watched) {
            if (!repo.settings.captureAll.value) return
            // 调试模式不记分组摘要和音乐播放、下载进度这类常驻通知，免得太乱
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
            if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        }

        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")
        val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        if (title.isNullOrBlank() && text.isNullOrBlank() && big.isNullOrBlank()) return

        val nt = NotificationText(sbn.packageName, title, text, big)
        app.appScope.launch {
            try {
                val outcome = repo.capture(nt, sbn.key, sub, postedAt = sbn.postTime) ?: return@launch
                outcome.created?.let { app.notifier.showPending(it) }
            } catch (e: Exception) {
                Log.e(TAG, "处理通知失败：${sbn.packageName}", e)
            }
        }
    }

    companion object {
        private const val TAG = "PaymentListener"

        /** 被撤回或划掉的通知，只补救这么久以内推送的 */
        const val REMOVED_RESCUE_MAX_AGE_MILLIS = 24 * 60 * 60_000L

        fun shouldRescueRemoved(postTime: Long, now: Long): Boolean =
            postTime > 0 && now - postTime <= REMOVED_RESCUE_MAX_AGE_MILLIS

        /** 监听服务当前是否连着（进程被杀后重置为 false） */
        val connected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> get() = connected
    }
}
