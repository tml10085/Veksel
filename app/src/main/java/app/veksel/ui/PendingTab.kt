package app.veksel.ui

import app.veksel.tr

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
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import app.veksel.data.Account
import app.veksel.data.PendingTransaction
import app.veksel.data.RawCapture
import app.veksel.data.TxKind
import app.veksel.data.needsReview
import app.veksel.vekselApp
import kotlinx.coroutines.launch

@Composable
/** [onEdit]：打开核对页；第二个参数 true 表示直接选被冲减的支出（「是还我的钱」） */
fun PendingTab(modifier: Modifier, onEdit: (Long, Boolean) -> Unit) {
    val app = LocalContext.current.vekselApp
    val list by remember { app.repo.pending.observeOpen() }.collectAsState(initial = null)
    val unrecognized by remember { app.repo.observeUnrecognized(UNRECOGNIZED_DAYS) }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var sampleFor by remember { mutableStateOf<RawCapture?>(null) }
    sampleFor?.let { SampleCopyDialog(it) { sampleFor = null } }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val items = list ?: return@LazyColumn
        if (items.isEmpty()) item {
            Text(tr("没有待确认的交易。识别到付款通知后会出现在这里。", "Nothing to confirm. Recognized payment notifications show up here."),
                Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(items, key = { it.id }) { p ->
            PendingCard(
                p,
                onConfirm = { scope.launch { if (app.repo.quickConfirm(p.id) != null) app.notifier.cancel(p.id) } },
                onEdit = { onEdit(p.id, false) },
                onOffset = { onEdit(p.id, true) },
                onDismiss = { scope.launch { app.repo.dismiss(p.id); app.notifier.cancel(p.id) } },
            )
        }
        if (unrecognized.isNotEmpty()) {
            item(key = "unrecognized-header") {
                Column(Modifier.padding(top = 16.dp, start = 4.dp, end = 4.dp)) {
                    Text(tr("没认出来的通知（最近 $UNRECOGNIZED_DAYS 天）", "Unrecognized notifications (last $UNRECOGNIZED_DAYS days)"), style = MaterialTheme.typography.titleSmall)
                    Text(tr("来自记账来源、但规则没认出来、原文里也找不到唯一金额的通知。复制成样本发给规则维护，或者手动记一笔。", "Notifications from a tracked app that no rule matched and that have no single clear amount. Copy one as a sample for the rule maintainer, or record it by hand."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(unrecognized, key = { "raw-${it.id}" }) { r ->
                UnrecognizedCard(
                    r,
                    onCopy = { sampleFor = r },
                    onRecord = {
                        val uri = Uri.Builder().scheme("veksel").authority("dialog")
                            .apply { r.sourceId?.let { appendQueryParameter("source", it) } }
                            .build()
                        context.startActivity(Intent(Intent.ACTION_VIEW, uri, context, QuickRecordActivity::class.java))
                        scope.launch { app.repo.dismissUnrecognized(r.id) }
                    },
                    onDismiss = { scope.launch { app.repo.dismissUnrecognized(r.id) } },
                )
            }
        }
    }
}

private const val UNRECOGNIZED_DAYS = 7

@Composable
private fun UnrecognizedCard(r: RawCapture, onCopy: () -> Unit, onRecord: () -> Unit, onDismiss: () -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(repo.rules.sourceName(r.sourceId), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                Text("${Fmt.day(r.postedAt)} ${Fmt.time(r.postedAt)}", style = MaterialTheme.typography.bodySmall)
            }
            Text(rawText(r), style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = onDismiss) { Text(tr("不用管", "Ignore")) }
                OutlinedButton(onClick = onCopy) { Text(tr("复制为样本", "Copy as sample")) }
                Button(onClick = onRecord) { Text(tr("手动记这笔", "Record manually")) }
            }
        }
    }
}

private fun rawText(r: RawCapture): String =
    listOfNotNull(r.title, r.bigText ?: r.text).filter { it.isNotBlank() }.joinToString("\n")

@Composable
private fun PendingCard(p: PendingTransaction, onConfirm: () -> Unit, onEdit: () -> Unit, onOffset: () -> Unit, onDismiss: () -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    var account by remember { mutableStateOf<Account?>(null) }
    var categoryName by remember { mutableStateOf<String?>(null) }
    var categoryIcon by remember { mutableStateOf<String?>(null) }
    var raw by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(p.id) {
        account = repo.defaultAccountFor(p)
        val cat = repo.defaultCategoryFor(p)
        categoryName = cat?.name
        categoryIcon = cat?.icon
        if (p.needsReview) raw = repo.rawCaptures.get(p.rawCaptureId)?.let(::rawText)
    }

    val c = V.colors
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CategoryIcon(p.kind, categoryName, icon = categoryIcon)
                Column(Modifier.weight(1f)) {
                    Text(p.merchant ?: repo.rules.sourceName(p.sourceId), color = c.text, fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${repo.rules.sourceName(p.sourceId)} · ${Fmt.day(p.occurredAt)} ${Fmt.time(p.occurredAt)}",
                        color = c.faint, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                AmountText(signedNumber(p.kind, p.amountMinor, p.currency), p.currency, amountColor(p.kind), 18.sp,
                    weight = FontWeight.Bold, maskable = false) // 核对时要看得到金额
            }
            if (p.needsReview) {
                Text(tr("没认出来，请核对：规则没匹配上，金额是从原文里找的。请点「修改」确认金额和方向。", "Not recognized, please check: no rule matched and the amount was picked from the text. Tap Edit to confirm the amount and direction."),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                raw?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
            val targetText = account?.let { acc ->
                tr("记到：${app.veksel.accName(acc.name)}", "To: ${app.veksel.accName(acc.name)}") + (app.veksel.catName(categoryName)?.let { " · $it" } ?: "")
            } ?: p.card?.let { tr("新卡 $it：请点「修改」选一次账户，以后自动记住", "New card $it: tap Edit and pick an account once; it's remembered after that") }
                ?: tr("没有绑定这个来源的账户，请点「修改」", "No account is linked to this source; tap Edit")
            Text(targetText, color = c.muted, fontSize = 12.sp)
            if (p.possibleDuplicateTxId != null || p.possibleDuplicatePendingId != null) {
                Text(tr("⚠ 可能和另一笔重复（同金额同币种，时间接近）", "⚠ Possible duplicate (same amount and currency, close in time)"), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = onDismiss) { Text(tr("忽略", "Ignore")) }
                // 收款：可能是退款、报销、朋友 AA 还钱，记成冲减，不算收入
                if (p.kind == TxKind.INCOME) TextButton(onClick = onOffset) { Text(tr("是还我的钱", "It's a repayment")) }
                OutlinedButton(onClick = onEdit) { Text(tr("修改", "Edit")) }
                Button(onClick = onConfirm, enabled = account != null && !p.needsReview) { Text(tr("记一笔", "Record")) }
            }
        }
    }
}
