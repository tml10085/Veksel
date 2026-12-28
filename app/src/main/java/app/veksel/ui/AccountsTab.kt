package app.veksel.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.veksel.vekselApp

@Composable
fun AccountsTab(modifier: Modifier, onOpen: (Long) -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    val accounts by remember { repo.accounts.observeActive() }.collectAsState(initial = emptyList())
    val balances by remember { repo.accounts.observeBalances() }.collectAsState(initial = emptyList())
    val byId = balances.associateBy { it.accountId }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        items(accounts, key = { it.id }) { a ->
            val b = byId[a.id]
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(a.id) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(a.name, style = MaterialTheme.typography.titleMedium)
                    val sources = a.sources().map { repo.rules.sourceName(it) }
                    if (sources.isNotEmpty()) {
                        Text("通知来源：" + sources.joinToString("、"), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if ((b?.otherCurrencyCount ?: 0) > 0) {
                        Text("另有 ${b!!.otherCurrencyCount} 笔外币交易没计入余额（汇率折算在下个版本）",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(Fmt.amount(b?.balanceMinor ?: a.initialBalanceMinor, a.currency), style = MaterialTheme.typography.titleMedium)
            }
            HorizontalDivider()
        }
    }
}
