package app.veksel

import android.app.Application
import app.veksel.capture.ConfirmNotifier
import app.veksel.data.AppDatabase
import app.veksel.data.AutoBackup
import app.veksel.data.PasswordVault
import app.veksel.data.Repository
import app.veksel.data.RuleStore
import app.veksel.data.Settings
import app.veksel.system.BackupScheduler
import app.veksel.system.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VekselApp : Application() {
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        Lang.refresh(this) // 系统语言变了
    }

    /** 跟着进程走的协程作用域：通知监听、通知按钮这些后台工作用它 */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val repo: Repository by lazy {
        Repository(AppDatabase.open(this), Settings(this), RuleStore.fromAssets(this), scope = appScope)
    }

    val notifier: ConfirmNotifier by lazy { ConfirmNotifier(this) }

    val vault: PasswordVault by lazy { PasswordVault(this) }

    val autoBackup: AutoBackup by lazy { AutoBackup(this, repo, vault) }

    /** 检测更新（GitHub Releases） */
    val updater: Updater by lazy { Updater(this, repo.settings, appScope) }

    override fun onCreate() {
        super.onCreate()
        app.veksel.system.CrashLog.install(this)
        Lang.refresh(this)
        notifier.createChannel()
        appScope.launch {
            repo.seedIfEmpty()
            // 补上没锁汇率的交易；联网开着的话顺便取最近的汇率
            repo.syncRates()
            // 自动备份：打开 app 时到期就备份一份，并确认系统定时任务还在
            runCatching { BackupScheduler.sync(this@VekselApp) }
            autoBackup.runIfDue()
            // 每天最多自动查一次新版本（设置里可关）
            updater.checkIfDue()
        }
    }
}

val android.content.Context.vekselApp: VekselApp get() = applicationContext as VekselApp
