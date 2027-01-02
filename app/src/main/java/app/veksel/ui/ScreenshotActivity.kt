package app.veksel.ui

import app.veksel.tr

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import app.veksel.BuildConfig
import app.veksel.capture.ScreenshotOcr
import app.veksel.core.Direction
import app.veksel.core.Money
import app.veksel.core.OcrPage
import app.veksel.core.SampleMasker
import app.veksel.core.ScreenshotParser
import app.veksel.core.ScreenshotTx
import app.veksel.data.Account
import app.veksel.data.Repository
import app.veksel.data.TransactionEntity
import app.veksel.data.TxKind
import app.veksel.data.TxOrigin
import app.veksel.vekselApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/**
 * 系统分享截图进来（单张或多张图片）：本机 OCR → 认出金额、商户、时间。
 * - 只认出一笔、而且没记过：直接打开速记面板预填，点「记一笔」才入账；
 * - 认出好几笔（账单长截图、多张图）：列出来，勾选后一起记；
 * - 一笔都没认出：显示认出的文字，可以复制成样本发回来改进识别。
 * 不需要相册权限：分享时系统临时授权读这几张图。
 */
class ScreenshotActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        app.veksel.Lang.refresh(this)
        val uris = sharedImages(intent)
        setContent {
            VekselTheme {
                ScreenshotScreen(uris, onClose = { finish() })
            }
        }
    }

    private fun sharedImages(i: Intent?): List<Uri> = when (i?.action) {
        Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> emptyList()
    }
}

/** 一笔候选：识别结果 + 记哪个账户、折成多少最小单位、是否可能记过 */
private class Candidate(
    val tx: ScreenshotTx,
    val occurredAt: Long?,
    val possibleDuplicate: Boolean,
) {
    var selected by mutableStateOf(!possibleDuplicate)
    var opened by mutableStateOf(false)
}

private sealed interface OcrState {
    data class Working(val done: Int, val total: Int) : OcrState
    /** [errors]：打不开或识别失败的图片，每张一条错误说明（显示出来，可以复制给开发者） */
    data class Done(val pages: List<OcrPage>, val errors: List<String>) : OcrState
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenshotScreen(uris: List<Uri>, onClose: () -> Unit) {
    val context = LocalContext.current
    val repo = context.vekselApp.repo
    val scope = rememberCoroutineScope()
    val c = V.colors
    val zone = remember { ZoneId.systemDefault() }

    var state by remember { mutableStateOf<OcrState>(OcrState.Working(0, uris.size)) }
    val candidates = remember { mutableStateListOf<Candidate>() }
    val accounts by remember { repo.accounts.observeActive() }.collectAsState(initial = emptyList())
    var accountId by remember { mutableLongStateOf(0L) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(uris) {
        if (uris.isEmpty()) {
            state = OcrState.Done(emptyList(), emptyList())
            return@LaunchedEffect
        }
        val pages = mutableListOf<OcrPage>()
        val errors = mutableListOf<String>()
        uris.forEachIndexed { i, uri ->
            try {
                pages += ScreenshotOcr.read(context, uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Screenshot", "识别失败", e)
                errors += describeError(context, uri, e)
            }
            state = OcrState.Working(i + 1, uris.size)
        }
        val today = LocalDate.now(zone)
        val found = withContext(Dispatchers.Default) { pages.flatMap { ScreenshotParser.parse(it, today) } }
        val active = repo.accounts.active()
        found.forEach { tx ->
            val at = tx.occurredAt?.atZone(zone)?.toInstant()?.toEpochMilli()
            val cur = tx.currency ?: guessAccount(active, tx, repo)?.currency
            candidates += Candidate(tx, at, possibleDuplicate = cur != null && at != null && isRecorded(repo, tx, cur, at))
        }
        accountId = guessAccount(active, found.firstOrNull(), repo)?.id ?: 0L
        state = OcrState.Done(pages, errors)
        LastScreenshot.set(pages, found)

        // 只有一笔、没记过：直接去速记面板
        val only = candidates.singleOrNull()
        if (only != null && !only.possibleDuplicate && errors.isEmpty()) {
            context.startActivity(prefillIntent(context, only, null))
            onClose()
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg).safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("截图记账", "Record from screenshot"), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text(tr("关闭", "Close")) }
        }
        when (val s = state) {
            is OcrState.Working -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator()
                    Text(if (s.total > 1) tr("正在本机识别第 ${s.done + 1} / ${s.total} 张…", "Recognizing on this phone, ${s.done + 1} of ${s.total}…") else tr("正在本机识别…", "Recognizing on this phone…"), color = c.muted)
                }
            }
            is OcrState.Done -> {
                if (s.errors.isNotEmpty()) OcrErrors(s.errors)
                if (candidates.isEmpty()) {
                    NothingFound(s.pages, onManual = {
                        context.startActivity(Intent(context, QuickRecordActivity::class.java))
                        onClose()
                    })
                } else {
                    Text(tr("认出 ${candidates.size} 笔。点一笔可以单独修改后记；勾选的可以一起记。截图识别可能认错，记之前看一眼。", "Found ${candidates.size} entries. Tap one to edit and record it alone; checked ones can be recorded together. Recognition can be wrong, so have a look first."),
                        color = c.muted, fontSize = 13.sp)
                    Text(tr("记到账户", "Record to account"), color = c.text, fontSize = 14.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        accounts.forEach { a ->
                            FilterChip(selected = a.id == accountId, onClick = { accountId = a.id }, label = { Text(app.veksel.accName(a.name)) })
                        }
                    }
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(candidates) { _, cand ->
                            CandidateRow(cand, accounts.firstOrNull { it.id == accountId }) {
                                cand.opened = true
                                cand.selected = false
                                context.startActivity(prefillIntent(context, cand, accounts.firstOrNull { it.id == accountId }))
                            }
                        }
                    }
                    val chosen = candidates.filter { it.selected }
                    Button(
                        enabled = !saving && chosen.isNotEmpty() && accounts.any { it.id == accountId },
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val account = accounts.first { it.id == accountId }
                            saving = true
                            scope.launch {
                                val n = try {
                                    saveAll(repo, chosen, account)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Toast.makeText(context, tr("没记成：${e.message ?: e.javaClass.simpleName}", "Not recorded: ${e.message ?: e.javaClass.simpleName}"), Toast.LENGTH_LONG).show()
                                    saving = false
                                    return@launch
                                }
                                Toast.makeText(context, tr("已记 $n 笔", "Recorded $n"), Toast.LENGTH_SHORT).show()
                                onClose()
                            }
                        },
                    ) { Text(if (chosen.isEmpty()) tr("勾选要记的", "Check the ones to record") else tr("记入选中的 ${chosen.size} 笔", "Record ${chosen.size} selected")) }
                    TextButton(onClick = { copySample(context, s.pages, candidates.map { it.tx }) }) { Text(tr("复制识别结果为样本", "Copy result as sample")) }
                }
            }
        }
    }
}

@Composable
private fun CandidateRow(cand: Candidate, account: Account?, onOpen: () -> Unit) {
    val c = V.colors
    val tx = cand.tx
    val kind = if (tx.direction == Direction.INCOME) TxKind.INCOME else TxKind.EXPENSE
    val cur = tx.currency ?: account?.currency.orEmpty()
    val minor = Money.toMinor(tx.amount, cur.ifEmpty { "DKK" }) ?: 0L
    Row(
        Modifier.fillMaxWidth().vSurface().clickable(onClick = onOpen).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(cand.selected, onCheckedChange = { cand.selected = it })
        Column(Modifier.weight(1f)) {
            Text(tx.merchant ?: tr("（没认出商户）", "(no merchant found)"), color = c.text, fontSize = 15.sp, maxLines = 1)
            val sub = listOfNotNull(
                cand.occurredAt?.let { Fmt.full(it) } ?: tr("没认出时间，记成现在", "No time found; recorded as now"),
                when {
                    cand.opened -> tr("已打开单独记", "Opened separately")
                    cand.possibleDuplicate -> tr("可能已经记过", "Possibly recorded already")
                    else -> null
                },
            ).joinToString(" · ")
            Text(sub, color = if (cand.possibleDuplicate && !cand.opened) c.warnDot else c.muted, fontSize = 12.sp, maxLines = 1)
        }
        AmountText(signedNumber(kind, minor, cur.ifEmpty { "DKK" }), cur, amountColor(kind), 15.sp)
    }
}

/** 识别失败的原因：显示出来，可以一键复制发给开发者（只有错误信息和机型，没有图片和图里的文字） */
@Composable
private fun OcrErrors(errors: List<String>) {
    val c = V.colors
    val context = LocalContext.current
    Text(tr("有 ${errors.size} 张图片打不开或识别失败：", "${errors.size} images couldn't be opened or recognized:"), color = c.warnDot, fontSize = 13.sp)
    Text(errors.joinToString("\n\n"), color = c.muted, fontSize = 11.sp, maxLines = 12)
    TextButton(onClick = {
        val report = "Veksel ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.SUPPORTED_ABIS.joinToString()}\n\n" +
            errors.joinToString("\n\n")
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText(tr("Veksel 截图识别错误", "Veksel screenshot error"), report))
        Toast.makeText(context, tr("已复制错误信息", "Error details copied"), Toast.LENGTH_SHORT).show()
    }) { Text(tr("复制错误信息", "Copy error details")) }
}

/** 一张图的错误说明：图片类型 + 异常链（类名、信息）+ 最里层异常的前几行调用栈 */
private fun describeError(context: Context, uri: Uri, e: Throwable): String = buildString {
    append(tr("图片类型：", "Image type: ")).append(runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: tr("未知", "unknown"))
    var t: Throwable? = e
    var root = e
    var depth = 0
    while (t != null && depth < 5) {
        append("\n").append(if (depth == 0) "" else tr("原因：", "Cause: ")).append(t.javaClass.name).append(": ").append(t.message ?: "")
        root = t
        t = t.cause
        depth++
    }
    root.stackTrace.take(4).forEach { append("\n  at ").append(it) }
}

@Composable
private fun NothingFound(pages: List<OcrPage>, onManual: () -> Unit) {
    val c = V.colors
    val context = LocalContext.current
    Text(tr("没认出金额。可以手动记，或者把识别结果复制成样本发给开发者，用来改进识别。", "No amount found. Record it by hand, or copy the result as a sample for the developer to improve recognition."), color = c.muted, fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onManual) { Text(tr("手动记一笔", "Record manually")) }
        if (pages.isNotEmpty()) TextButton(onClick = { copySample(context, pages, emptyList()) }) { Text(tr("复制为样本", "Copy as sample")) }
    }
    Spacer(Modifier.height(4.dp))
    val text = pages.flatMap { it.lines }.joinToString("\n") { it.text }
    if (text.isNotBlank()) {
        Text(tr("认出的文字：", "Recognized text:"), color = c.text, fontSize = 13.sp)
        LazyColumn { itemsIndexed(text.lines()) { _, l -> Text(l, color = c.muted, fontSize = 12.sp) } }
    }
}

/** 记到哪个账户：来源对得上的 → 币种对得上的（优先上次用的）→ 上次用的 → 第一个 */
private fun guessAccount(accounts: List<Account>, tx: ScreenshotTx?, repo: Repository): Account? {
    if (accounts.isEmpty()) return null
    val last = accounts.firstOrNull { it.id == repo.settings.lastQuickAccountId }
    if (tx == null) return last ?: accounts.first()
    tx.sourceId?.let { src -> accounts.firstOrNull { src in it.sources() }?.let { return it } }
    tx.currency?.let { cur ->
        if (last?.currency == cur) return last
        accounts.firstOrNull { it.currency == cur }?.let { return it }
    }
    return last ?: accounts.first()
}

/** 同金额、同币种、前后 10 分钟内已经有一笔：多半是通知已经记过了 */
private suspend fun isRecorded(repo: Repository, tx: ScreenshotTx, currency: String, at: Long): Boolean {
    val minor = Money.toMinor(tx.amount, currency) ?: return false
    val window = 10 * 60_000L
    return repo.transactions.findSimilar(minor, currency, at - window, at + window).isNotEmpty()
}

private fun prefillIntent(context: Context, cand: Candidate, account: Account?): Intent {
    val tx = cand.tx
    val uri = Uri.Builder().scheme("veksel").authority("dialog")
        .appendQueryParameter("kind", if (tx.direction == Direction.INCOME) "income" else "expense")
        .appendQueryParameter("amount", tx.amount.toPlainString())
        .apply {
            (tx.currency ?: account?.currency)?.let { appendQueryParameter("currency", it) }
            tx.merchant?.let { appendQueryParameter("merchant", it) }
            account?.let { appendQueryParameter("account", it.name) }
            tx.sourceId?.let { appendQueryParameter("source", it) }
        }
        .build()
    return QuickRecordActivity.prefill(context, uri, cand.occurredAt, fromScreenshot = true)
}

private suspend fun saveAll(repo: Repository, chosen: List<Candidate>, account: Account): Int {
    var n = 0
    for (cand in chosen) {
        val tx = cand.tx
        val cur = tx.currency ?: account.currency
        val minor = Money.toMinor(tx.amount, cur) ?: continue
        val kind = if (tx.direction == Direction.INCOME) TxKind.INCOME else TxKind.EXPENSE
        val category = repo.suggestForMerchant(tx.merchant, kind, tx.sourceId, cur).category
        repo.saveTransaction(TransactionEntity(
            kind = kind, amountMinor = minor, currency = cur, accountId = account.id,
            categoryId = category?.id, merchant = tx.merchant,
            occurredAt = cand.occurredAt ?: System.currentTimeMillis(),
            origin = TxOrigin.SCREENSHOT_OCR, sourceId = tx.sourceId,
        ))
        n++
    }
    return n
}

/**
 * 最近一次截图识别的结果，只在内存里（进程结束就没了，不存盘）：
 * 只认出一笔时会直接跳到速记面板，面板上「复制识别结果」从这里取。
 */
internal object LastScreenshot {
    var pages: List<OcrPage> = emptyList()
        private set
    var found: List<ScreenshotTx> = emptyList()
        private set

    fun set(pages: List<OcrPage>, found: List<ScreenshotTx>) {
        this.pages = pages
        this.found = found
    }
}

/**
 * 复制识别结果为样本（放 samples/screenshots/<来源>/）：数字按通知样本同样的规则打码（时间日期保留），
 * 文字不改，里面的人名要自己检查。图片本身不复制。
 */
internal fun copySample(context: Context, pages: List<OcrPage>, found: List<ScreenshotTx>) {
    val masker = SampleMasker()
    val root = JSONObject()
        .put("type", "screenshot")
        .put("source", found.firstNotNullOfOrNull { it.sourceId } ?: "unknown")
        .putOpt("appHint", pages.firstNotNullOfOrNull { it.appHint })
        .put("pages", JSONArray().also { arr ->
            pages.forEach { p ->
                arr.put(JSONObject().put("width", p.width).put("height", p.height).put("lines", JSONArray().also { ls ->
                    p.lines.forEach { l ->
                        ls.put(JSONObject().put("text", masker.mask(l.text)).put("box", JSONArray(listOf(l.left, l.top, l.right, l.bottom))))
                    }
                }))
            }
        })
        .put("expect", JSONArray().also { arr ->
            found.forEach { t ->
                arr.put(JSONObject()
                    .put("direction", t.direction.name.lowercase())
                    .put("amount", masker.mask(t.amount.toPlainString()))
                    .putOpt("currency", t.currency)
                    .putOpt("merchant", t.merchant)
                    .putOpt("occurredAt", t.occurredAt?.toString()))
            }
        })
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText(tr("Veksel 截图样本", "Veksel screenshot sample"), root.toString(2)))
    Toast.makeText(context, tr("已复制（数字已打码；里面的人名请自己检查删掉）", "Copied (numbers masked; please check and remove any names yourself)"), Toast.LENGTH_LONG).show()
}
