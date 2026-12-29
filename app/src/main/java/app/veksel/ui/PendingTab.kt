package app.veksel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.veksel.data.Account
import app.veksel.data.PendingTransaction
import app.veksel.data.TxKind
import app.veksel.vekselApp
import kotlinx.coroutines.launch

@Composable
fun PendingTab(modifier: Modifier, onEdit: (Long) -> Unit) {
    val app = LocalContext.current.vekselApp
    val list by remember { app.repo.pending.observeOpen() }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val items = list ?: return@LazyColumn
        if (items.isEmpty()) item {
            Text("没有待确认的交易。识别到付款通知后会出现在这里。",
                Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(items, key = { it.id }) { p ->
            PendingCard(
                p,
                onConfirm = { scope.launch { if (app.repo.quickConfirm(p.id) != null) app.notifier.cancel(p.id) } },
                onEdit = { onEdit(p.id) },
                onDismiss = { scope.launch { app.repo.dismiss(p.id); app.notifier.cancel(p.id) } },
            )
        }
    }
}

@Composable
private fun PendingCard(p: PendingTransaction, onConfirm: () -> Unit, onEdit: () -> Unit, onDismiss: () -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    var account by remember { mutableStateOf<Account?>(null) }
    var categoryName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(p.id) {
        account = repo.defaultAccountFor(p)
        categoryName = repo.defaultCategoryFor(p)?.name
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(repo.rules.sourceName(p.sourceId), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                Text("${Fmt.day(p.occurredAt)} ${Fmt.time(p.occurredAt)}", style = MaterialTheme.typography.bodySmall)
            }
            Text(Fmt.signed(p.kind, p.amountMinor, p.currency), style = MaterialTheme.typography.titleLarge,
                color = if (p.kind == TxKind.EXPENSE) AmountColors.expense else AmountColors.income)
            p.merchant?.let { Text(it) }
            val targetText = account?.let { acc ->
                "记到：${acc.name}" + (categoryName?.let { " · $it" } ?: "")
            } ?: "没有绑定这个来源的账户，请点「修改」"
            Text(targetText,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (p.possibleDuplicateTxId != null || p.possibleDuplicatePendingId != null) {
                Text("⚠ 可能和另一笔重复（同金额同币种，时间接近）", color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = onDismiss) { Text("忽略") }
                OutlinedButton(onClick = onEdit) { Text("修改") }
                Button(onClick = onConfirm, enabled = account != null) { Text("记一笔") }
            }
        }
    }
}
