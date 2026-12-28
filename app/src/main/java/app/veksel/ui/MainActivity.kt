package app.veksel.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel

/** 页面。首页带底部四个标签，其余页面压在它上面，按返回键退回。 */
sealed interface Route {
    data object Home : Route
    data class EditTx(val txId: Long = 0, val pendingId: Long = 0) : Route
    data class EditAccount(val id: Long = 0) : Route
    data object Debug : Route
    data class RawDetail(val id: Long) : Route
}

class NavState : ViewModel() {
    val stack = mutableStateListOf<Route>(Route.Home)
    val tab = mutableIntStateOf(0)

    fun push(r: Route) { stack.add(r) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
}

class MainActivity : ComponentActivity() {
    private val nav: NavState by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent { VekselTheme { AppRoot(nav) } }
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

    companion object {
        const val EXTRA_PENDING_ID = "pending_id"
    }
}

@Composable
private fun AppRoot(nav: NavState) {
    val top = nav.stack.last()
    BackHandler(enabled = nav.stack.size > 1) { nav.pop() }
    when (top) {
        Route.Home -> HomeScreen(nav)
        is Route.EditTx -> TransactionEditScreen(top.txId, top.pendingId, onDone = nav::pop)
        is Route.EditAccount -> AccountEditScreen(top.id, onDone = nav::pop)
        Route.Debug -> DebugScreen(onBack = nav::pop, onOpen = { nav.push(Route.RawDetail(it)) })
        is Route.RawDetail -> RawDetailScreen(top.id, onBack = nav::pop)
    }
}
