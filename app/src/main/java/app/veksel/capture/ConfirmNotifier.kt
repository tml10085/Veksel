package app.veksel.capture

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.veksel.R
import app.veksel.core.Money
import app.veksel.data.PendingTransaction
import app.veksel.data.TxKind
import app.veksel.data.needsReview
import app.veksel.ui.MainActivity
import app.veksel.vekselApp

/** 识别到交易后发「记一笔 / 修改 / 忽略」确认通知（不用悬浮窗） */
class ConfirmNotifier(private val context: Context) {

    fun createChannel() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PENDING, "待确认的交易", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "识别到付款通知后，请你确认是否记账"
                setShowBadge(true)
            }
        )
    }

    fun canPost(): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    suspend fun showPending(p: PendingTransaction) {
        if (!canPost()) return // 没有通知权限时只进 app 里的待确认列表
        val repo = context.vekselApp.repo
        val account = repo.defaultAccountFor(p)
        val category = repo.defaultCategoryFor(p)
        val sign = if (p.kind == TxKind.EXPENSE) "支出" else "收入"
        val guessed = if (p.needsReview) "（没认出来，请核对）" else ""
        val title = "${repo.rules.sourceName(p.sourceId)} $sign ${Money.format(p.amountMinor, p.currency)} ${p.currency}$guessed"
        val lines = buildList {
            if (p.needsReview) add("规则没认出这条通知，金额是从原文里找的，请点「修改」核对")
            p.merchant?.let { add(it) }
            val target = when {
                account != null -> "记到：${account.name}" + (category?.let { " · ${it.name}" } ?: "")
                p.card != null -> "新卡 ${p.card}：请点「修改」选一次账户，以后自动记住"
                else -> "没有绑定这个来源的账户，请点「修改」选择"
            }
            add(target)
            if (p.possibleDuplicateTxId != null || p.possibleDuplicatePendingId != null) add("⚠ 可能和另一笔重复")
        }

        val edit = activityIntent(p.id, REQ_EDIT)
        val builder = NotificationCompat.Builder(context, CHANNEL_PENDING)
            .setSmallIcon(R.drawable.ic_stat_veksel)
            .setContentTitle(title)
            .setContentText(lines.joinToString(" · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setContentIntent(edit)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(p.occurredAt)
            .setShowWhen(true)

        if (account != null && !p.needsReview) builder.addAction(0, "记一笔", broadcast(p.id, ACTION_CONFIRM, REQ_CONFIRM))
        builder.addAction(0, "修改", edit)
        builder.addAction(0, "忽略", broadcast(p.id, ACTION_DISMISS, REQ_DISMISS))

        try {
            NotificationManagerCompat.from(context).notify(notificationId(p.id), builder.build())
        } catch (_: SecurityException) {
            // 权限刚被收回：交易仍在待确认列表里
        }
    }

    fun showMessage(pendingId: Long, text: String) {
        if (!canPost()) return
        val n = NotificationCompat.Builder(context, CHANNEL_PENDING)
            .setSmallIcon(R.drawable.ic_stat_veksel)
            .setContentTitle(text)
            .setContentIntent(activityIntent(pendingId, REQ_EDIT))
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(context).notify(notificationId(pendingId), n) } catch (_: SecurityException) {}
    }

    fun cancel(pendingId: Long) = NotificationManagerCompat.from(context).cancel(notificationId(pendingId))

    private fun activityIntent(pendingId: Long, req: Int): PendingIntent {
        val i = Intent(context, MainActivity::class.java)
            .setAction("app.veksel.OPEN_PENDING.$pendingId")
            .putExtra(MainActivity.EXTRA_PENDING_ID, pendingId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, requestCode(pendingId, req), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun broadcast(pendingId: Long, action: String, req: Int): PendingIntent {
        val i = Intent(context, NotificationActionReceiver::class.java)
            .setAction(action)
            .putExtra(MainActivity.EXTRA_PENDING_ID, pendingId)
        return PendingIntent.getBroadcast(context, requestCode(pendingId, req), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun notificationId(pendingId: Long): Int = (NOTIFICATION_BASE + pendingId).toInt()
    private fun requestCode(pendingId: Long, req: Int): Int = (pendingId * 4 + req).toInt()

    companion object {
        const val CHANNEL_PENDING = "pending"
        const val ACTION_CONFIRM = "app.veksel.action.CONFIRM"
        const val ACTION_DISMISS = "app.veksel.action.DISMISS"
        private const val REQ_CONFIRM = 0
        private const val REQ_EDIT = 1
        private const val REQ_DISMISS = 2
        private const val NOTIFICATION_BASE = 10_000L
    }
}
