package app.veksel.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.veksel.data.TransactionRow
import app.veksel.data.TxKind
import app.veksel.data.TxOrigin
import app.veksel.vekselApp

@Composable
fun TransactionsTab(modifier: Modifier, onOpen: (Long) -> Unit, onSetup: () -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    val rows by remember { repo.transactions.observeRows(1000) }.collectAsState(initial = null)
    val status = rememberSetupStatus()
    var reminderTick by remember { mutableIntStateOf(0) }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        if (!status.allGood) item {
            Card(
                Modifier.fillMaxWidth().padding(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("还有 ${status.missing} 项设置没完成，自动记账可能收不到通知", Modifier.weight(1f))
                    TextButton(onClick = onSetup) { Text("去设置") }
                }
            }
        }
        val list = rows ?: return@LazyColumn
        // reminderTick 变了就重新判断（点了「过几天再说」）
        if (reminderTick >= 0 && exportReminderDue(repo.settings, list.size)) item(key = "export-reminder") {
            Column(Modifier.padding(horizontal = 12.dp)) {
                ExportReminderBanner(
                    onExport = onSetup,
                    onSnooze = {
                        repo.settings.exportReminderSnoozedUntil = System.currentTimeMillis() + EXPORT_SNOOZE_MILLIS
                        reminderTick++
                    },
                )
            }
        }
        if (list.isEmpty()) item {
            Text("还没有记录。点右下角 + 手动记一笔，或者用控制中心「记一笔」磁贴。",
                Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        var lastDay = -1
        for (r in list) {
            val key = Fmt.dayKey(r.occurredAt)
            if (key != lastDay) {
                lastDay = key
                item(key = "d$key") {
                    Text(Fmt.day(r.occurredAt), Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
            item(key = r.id) { TransactionItem(r) { onOpen(r.id) } }
        }
    }
}

@Composable
private fun TransactionItem(r: TransactionRow, onClick: () -> Unit) {
    val transferRoute = if (r.kind == TxKind.TRANSFER) "${r.accountName} → ${r.toAccountName ?: "?"}" else null
    val title = when (r.kind) {
        TxKind.TRANSFER -> r.merchant ?: transferRoute!!
        TxKind.EXPENSE -> r.merchant ?: r.categoryName ?: "支出"
        TxKind.INCOME -> r.merchant ?: r.categoryName ?: "收入"
    }
    val originTag = when (r.origin) {
        TxOrigin.NOTIFICATION -> "通知"
        TxOrigin.QUICK_PANEL -> "速记"
        TxOrigin.SCREENSHOT_OCR -> "截图"
        TxOrigin.IMPORT -> "导入"
        TxOrigin.RECURRING -> "周期"
        TxOrigin.MANUAL -> null
    }
    val sub = listOfNotNull(
        Fmt.time(r.occurredAt),
        if (r.kind == TxKind.TRANSFER) transferRoute.takeIf { r.merchant != null } else r.accountName,
        r.categoryName.takeIf { r.kind != TxKind.TRANSFER && r.merchant != null },
        r.note,
        originTag,
    ).joinToString(" · ")

    val amountDisplay = if (r.kind == TxKind.TRANSFER) {
        Fmt.transferAmount(r.amountMinor, r.currency, r.toAmountMinor, r.toAccountCurrency)
    } else {
        Fmt.signed(r.kind, r.amountMinor, r.currency)
    }
    val amountColor = when (r.kind) {
        TxKind.EXPENSE -> AmountColors.expense
        TxKind.INCOME -> AmountColors.income
        TxKind.TRANSFER -> AmountColors.transfer
    }

    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(amountDisplay, color = amountColor, style = MaterialTheme.typography.titleSmall)
    }
}
