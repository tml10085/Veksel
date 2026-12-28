package app.veksel.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import app.veksel.vekselApp

private data class Tab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("账单", Icons.AutoMirrored.Filled.List),
    Tab("待确认", Icons.Default.Notifications),
    Tab("账户", Icons.Default.AccountBox),
    Tab("设置", Icons.Default.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(nav: NavState) {
    val repo = LocalContext.current.vekselApp.repo
    val pendingCount by remember { repo.observeOpenPendingCount() }.collectAsState(initial = 0)
    val tab = nav.tab.intValue

    Scaffold(
        topBar = { TopAppBar(title = { Text(if (tab == 0) "Veksel" else tabs[tab].label) }) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { nav.tab.intValue = i },
                        icon = {
                            if (i == 1 && pendingCount > 0) {
                                BadgedBox(badge = { Badge { Text("$pendingCount") } }) { Icon(t.icon, null) }
                            } else Icon(t.icon, null)
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            when (tab) {
                0 -> FloatingActionButton(onClick = { nav.push(Route.EditTx()) }) { Icon(Icons.Default.Add, "记一笔") }
                2 -> FloatingActionButton(onClick = { nav.push(Route.EditAccount()) }) { Icon(Icons.Default.Add, "新账户") }
                else -> {}
            }
        },
    ) { padding ->
        val m = Modifier.padding(padding)
        when (tab) {
            0 -> TransactionsTab(m, onOpen = { nav.push(Route.EditTx(txId = it)) }, onSetup = { nav.tab.intValue = 3 })
            1 -> PendingTab(m, onEdit = { nav.push(Route.EditTx(pendingId = it)) })
            2 -> AccountsTab(m, onOpen = { nav.push(Route.EditAccount(it)) })
            else -> SettingsTab(m, onDebug = { nav.push(Route.Debug) })
        }
    }
}
