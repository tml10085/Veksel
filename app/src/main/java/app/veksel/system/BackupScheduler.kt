package app.veksel.system

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import app.veksel.data.BackupInterval
import app.veksel.vekselApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 自动备份的系统定时任务：每 6 小时左右醒一次，到期才真的备份（见 AutoBackup.isDue）。
 * 用系统自带的 JobScheduler，不引入 WorkManager（它会通过清单合并带进 WAKE_LOCK、网络状态等权限）。
 * 开机后保留任务（setPersisted）靠的是已有的 RECEIVE_BOOT_COMPLETED。
 */
object BackupScheduler {
    private const val JOB_ID = 4201
    private const val PERIOD_MILLIS = 6 * 60 * 60_000L

    /** 按当前设置排上或取消。重复调用没关系。 */
    fun sync(context: Context) {
        val settings = context.vekselApp.repo.settings
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (settings.backupInterval.value == BackupInterval.OFF || settings.backupFolder.value == null) {
            js.cancel(JOB_ID)
            return
        }
        if (js.getPendingJob(JOB_ID) != null) return
        js.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(context, AutoBackupJobService::class.java))
                .setPeriodic(PERIOD_MILLIS)
                .setPersisted(true)
                .setRequiresBatteryNotLow(true)
                .build(),
        )
    }
}

class AutoBackupJobService : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = vekselApp
        running = app.appScope.launch {
            try {
                app.autoBackup.runIfDue()
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }
}
