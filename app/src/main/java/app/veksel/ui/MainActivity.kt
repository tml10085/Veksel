package app.veksel.ui

import android.content.Intent
import androidx.compose.ui.graphics.toArgb
import app.veksel.vekselApp
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch

/** 页面。首页带底部三个标签，其余页面压在它上面，按返回键退回。 */
sealed interface Route {
    data object Home : Route
    /** [offset]：打开后直接弹出「选被冲减的支出」（待确认卡上点「是还我的钱」） */
    data class EditTx(val txId: Long = 0, val pendingId: Long = 0, val offset: Boolean = false) : Route
    data class EditAccount(val id: Long = 0) : Route
    data class AccountDetail(val id: Long) : Route
    data object Debug : Route
    data class RawDetail(val id: Long) : Route
    data object Fx : Route
    data object Categories : Route
    data object Report : Route
}

class NavState(private val saved: SavedStateHandle) : ViewModel() {
    val stack = mutableStateListOf<Route>(Route.Home)
    /** 当前标签页。存进 SavedStateHandle：进程被系统杀掉或崩溃重启后，回到原来的标签而不是账单页 */
    val tab = mutableIntStateOf(saved.get<Int>(KEY_TAB) ?: 0)

    init {
        viewModelScope.launch { snapshotFlow { tab.intValue }.collect { saved[KEY_TAB] = it } }
    }

    private companion object { const val KEY_TAB = "tab" }

    fun push(r: Route) { stack.add(r) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
}

class MainActivity : ComponentActivity() {
    private val nav: NavState by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        app.veksel.Lang.refresh(this)
        // 窗口底色跟着当前主题，切页/重建时不闪一下别的颜色
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(windowBg()))
        if (savedInstanceState == null) handle(intent)
        setContent {
            VekselTheme {
                SystemBarsFollowTheme(this)
                AppRoot(nav)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val id = intent?.getLongExtra(EXTRA_PENDING_ID, 0) ?: 0
        if (id > 0) {
            val r = Route.EditTx(pendingId = id)
            if (nav.stack.lastOrNull() != r) nav.push(r)
        }
    }

    private fun windowBg(): Int {
        val s = vekselApp.repo.settings
        val dark = when (s.darkMode.value) {
            app.veksel.data.DarkMode.SYSTEM -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
            app.veksel.data.DarkMode.LIGHT -> false
            app.veksel.data.DarkMode.DARK -> true
        }
        return themeBackground(s.uiStyle.value, dark).toArgb()
    }

    companion object {
        const val EXTRA_PENDING_ID = "pending_id"
    }
}

/** 状态栏、导航条图标的深浅跟着 app 自己的深色设置走（不一定和系统一致） */
@Composable
private fun SystemBarsFollowTheme(activity: ComponentActivity) {
    val dark = V.colors.dark
    val bg = V.colors.bg.toArgb()
    DisposableEffect(dark, bg) {
        activity.window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(bg))
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(LIGHT_NAV_SCRIM, DARK_NAV_SCRIM) { dark },
        )
        onDispose {}
    }
}

/** 三键导航时导航条的半透明底色（和 enableEdgeToEdge 默认值一样） */
private val LIGHT_NAV_SCRIM = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DARK_NAV_SCRIM = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)

@Composable
private fun AppRoot(nav: NavState) {
    val top = nav.stack.last()
    BackHandler(enabled = nav.stack.size > 1) { nav.pop() }
    when (top) {
        Route.Home -> HomeScreen(nav)
        is Route.EditTx -> TransactionEditScreen(top.txId, top.pendingId, openOffset = top.offset, onDone = nav::pop)
        is Route.EditAccount -> AccountEditScreen(top.id, onDone = nav::pop)
        is Route.AccountDetail -> AccountDetailScreen(
            top.id, onBack = nav::pop,
            onEdit = { nav.push(Route.EditAccount(top.id)) },
            onOpen = { nav.push(Route.EditTx(txId = it)) },
        )
        Route.Debug -> DebugScreen(onBack = nav::pop, onOpen = { nav.push(Route.RawDetail(it)) })
        is Route.RawDetail -> RawDetailScreen(top.id, onBack = nav::pop)
        Route.Fx -> FxScreen(onBack = nav::pop)
        Route.Categories -> CategoryScreen(onBack = nav::pop)
        Route.Report -> ReportScreen(onBack = nav::pop, onOpen = { nav.push(Route.EditTx(txId = it)) })
    }
}
