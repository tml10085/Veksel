package app.veksel

import android.app.Application
import app.veksel.capture.ConfirmNotifier
import app.veksel.data.AppDatabase
import app.veksel.data.Repository
import app.veksel.data.RuleStore
import app.veksel.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VekselApp : Application() {
    /** 跟着进程走的协程作用域：通知监听、通知按钮这些后台工作用它 */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val repo: Repository by lazy {
        Repository(AppDatabase.open(this), Settings(this), RuleStore.fromAssets(this))
    }

    val notifier: ConfirmNotifier by lazy { ConfirmNotifier(this) }

    override fun onCreate() {
        super.onCreate()
        notifier.createChannel()
        appScope.launch { repo.seedIfEmpty() }
    }
}

val android.content.Context.vekselApp: VekselApp get() = applicationContext as VekselApp
