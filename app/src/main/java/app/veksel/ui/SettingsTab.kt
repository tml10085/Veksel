package app.veksel.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import app.veksel.data.DarkMode
import app.veksel.data.UiStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.veksel.BuildConfig
import app.veksel.capture.PaymentListenerService
import app.veksel.capture.QuickRecordTileService
import app.veksel.system.DeviceStatus
import app.veksel.vekselApp

/** 影响自动记账的几项系统设置的当前状态 */
data class SetupStatus(
    val listenerAccess: Boolean,
    val canNotify: Boolean,
    val batteryOk: Boolean,
    val autostart: DeviceStatus.Tri,
) {
    val missing: Int get() = listOf(listenerAccess, canNotify, batteryOk, autostart != DeviceStatus.Tri.NO).count { !it }
    val allGood: Boolean get() = missing == 0
}

private fun readStatus(context: Context) = SetupStatus(
    listenerAccess = DeviceStatus.hasListenerAccess(context),
    canNotify = context.vekselApp.notifier.canPost(),
    batteryOk = DeviceStatus.ignoresBatteryOptimizations(context),
    autostart = DeviceStatus.xiaomiAutostart(context),
)

/** 每次回到前台重新读一遍（用户可能刚从系统设置回来） */
@Composable
fun rememberSetupStatus(): SetupStatus {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    return remember(tick) { readStatus(context) }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsTab(onDebug: () -> Unit, onFx: () -> Unit, onCategories: () -> Unit) {
    if (!V.hyper) {
        MdSettingsTab(onDebug, onFx, onCategories)
        return
    }
    val context = LocalContext.current
    val repo = context.vekselApp.repo
    val status = rememberSetupStatus()
    val connected by PaymentListenerService.isConnected.collectAsState()
    var showSetup by rememberSaveable { mutableStateOf(false) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    val base by repo.settings.base.collectAsState()
    val fxOnline by repo.settings.fxOnline.collectAsState()
    val unlocked by remember(base) { repo.observeUnlockedCount() }.collectAsState(initial = 0)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
    VTopBar("我的")
    Column(
        Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = navClearance()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StyleCard()

        // 四项都正常时折叠成一行，点开看详情
        if (status.allGood && !showSetup) {
            EntryGroup {
                EntryRow("通知读取", if (connected) "正常 ✓" else "已授权，还没连上", ok = connected) { showSetup = true }
            }
        } else Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("自动记账需要的设置", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (status.allGood) TextButton(onClick = { showSetup = false }) { Text("收起") }
                }

                SetupChecks(status, connected)
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("快捷速记（扫码不弹通知时用）", style = MaterialTheme.typography.titleMedium)
                Text(
                    "把「记一笔」磁贴加到下拉控制中心：支付宝/微信前台扫码没弹通知时，下拉点一下即可在当前页面上方弹出半屏运算键盘，记完直接回到原应用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        OutlinedButton(onClick = { QuickRecordTileService.requestAddTile(context) }) {
                            Text("添加到控制中心")
                        }
                    }
                    OutlinedButton(onClick = {
                        context.startActivity(Intent(context, QuickRecordActivity::class.java))
                    }) {
                        Text("打开半屏速记")
                    }
                }
                Text(
                    "外部 URL 调用：veksel://dialog?amount=25.5&currency=CNY&merchant=店名（只预填，点「记一笔」才入账）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        EntryGroup {
            EntryRow(
                "汇率与主币种",
                if (unlocked > 0) "$base · $unlocked 笔缺汇率" else "$base · " + if (fxOnline) "联网汇率" else "只用手填汇率",
                ok = if (unlocked > 0) false else null,
                onClick = onFx,
            )
            VRowDivider(iconInset = 16.dp)
            EntryRow("分类管理", "增删、排序、图标", onClick = onCategories)
        }

        val supported = repo.rules.sources.count { it.patterns.isNotEmpty() }
        EntryGroup {
            EntryRow(
                "识别规则",
                if (repo.rules.errors.isNotEmpty()) "规则文件有错" else "$supported 个来源已支持",
                ok = if (repo.rules.errors.isNotEmpty()) false else null,
                expanded = showRules,
            ) { showRules = !showRules }
            if (showRules) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    repo.rules.sources.forEach { s ->
                        Text("${s.name}：" + if (s.patterns.isEmpty()) "还没有规则（等真实通知样本）" else "${s.patterns.size} 条规则，版本 ${s.version}",
                            color = V.colors.muted, fontSize = 13.sp)
                    }
                    repo.rules.errors.forEach { e ->
                        Text("规则文件 ${e.file} 有错：${e.message}", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            }
            VRowDivider(iconInset = 16.dp)
            EntryRow("调试", "收到的原始通知、复制样本", onClick = onDebug)
        }

        ExportCard()

        UpdateEntry()

        Text("Veksel ${BuildConfig.VERSION_NAME} · 账单只存在本机" + if (fxOnline) "，联网只取汇率和检查更新" else "，联网只检查更新",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp))
    }
    }
}

/** 自动记账需要的几项系统设置，逐项显示状态和「去开启」按钮 */
@Composable
private fun SetupChecks(status: SetupStatus, connected: Boolean) {
    val context = LocalContext.current
    val repo = context.vekselApp.repo
    var tick by remember { mutableIntStateOf(0) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StatusRow(
            "读取通知", status.listenerAccess,
            if (status.listenerAccess) {
                if (connected) "已连接" else "已授权，但监听服务还没连上（重启手机或把开关关了再开）"
            } else "没开。如果开关是灰的：先到「应用信息」右上角菜单里点「允许受限制的设置」，再回来开。",
            "去开启",
        ) { DeviceStatus.openListenerSettings(context) }
        if (!status.listenerAccess) {
            OutlinedButton(onClick = { DeviceStatus.openAppDetails(context) }) { Text("打开应用信息") }
        }

        StatusRow("发通知（确认卡）", status.canNotify, if (status.canNotify) "已允许" else "没允许：识别到的交易只会进「待确认」列表", "允许") {
            if (Build.VERSION.SDK_INT >= 33 && tick < 1) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
            else DeviceStatus.openNotificationSettings(context)
        }

        StatusRow("不限制后台（电池优化）", status.batteryOk,
            if (status.batteryOk) "已设置" else "系统可能会在后台杀掉监听。小米手机请在应用信息 → 省电策略里选「无限制」", "去设置") {
            if (DeviceStatus.isXiaomi()) DeviceStatus.openAppDetails(context) else DeviceStatus.openBatterySettings(context)
        }

        if (DeviceStatus.isXiaomi()) {
            val (ok, text) = when (status.autostart) {
                DeviceStatus.Tri.YES -> true to "已允许"
                DeviceStatus.Tri.NO -> false to "没允许：开机后不会自动恢复监听"
                DeviceStatus.Tri.UNKNOWN -> null to "读不到状态，请手动确认已打开"
            }
            StatusRow("自启动（小米）", ok, text, "去设置") { DeviceStatus.openAutostartSettings(context) }
        }

        val connectedAt = repo.settings.listenerConnectedAt
        val lastCapture = repo.settings.lastCaptureAt
        Text(
            "监听最后一次连上：" + (if (connectedAt > 0) Fmt.full(connectedAt) else "从未") +
                "\n最后收到付款类通知：" + (if (lastCapture > 0) Fmt.full(lastCapture) else "从未"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** MD：状态一行 + 外观 / 记账 / 数据 / 其他 分组列表 */
@Composable
private fun MdSettingsTab(onDebug: () -> Unit, onFx: () -> Unit, onCategories: () -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    val status = rememberSetupStatus()
    val connected by PaymentListenerService.isConnected.collectAsState()
    val fxOnline by repo.settings.fxOnline.collectAsState()
    // 有设置没好时默认展开，都好时默认收起；点状态行翻转
    var toggled by rememberSaveable { mutableStateOf(false) }
    val expanded = (!status.allGood) != toggled
    val supported = repo.rules.sources.count { it.patterns.isNotEmpty() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        VTopBar("我的")
        MdStatusHeader(status, connected, supported, repo.settings.lastCaptureAt, expanded) { toggled = !toggled }
        if (expanded) {
            VCard(Modifier.padding(top = 10.dp)) {
                Column(Modifier.padding(16.dp)) { SetupChecks(status, connected) }
            }
        }
        MdAppearanceGroup()
        MdBookkeepingGroup(onFx, onCategories)
        ExportCard()
        MdMiscGroup(onDebug)
        Text(
            "Veksel ${BuildConfig.VERSION_NAME} · 账单只存在本机" + if (fxOnline) "，联网只取汇率和检查更新" else "，联网只检查更新",
            color = V.colors.faint, fontSize = 11.5.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 16.dp, bottom = navClearance()),
        )
    }
}

/** 一组入口行（白卡片） */
@Composable
internal fun EntryGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().vSurface(), content = content)
}

/** 入口行：左边标题，右边状态小字 + 箭头。ok=true 绿色，false 红色，null 灰色 */
@Composable
internal fun EntryRow(title: String, trailing: String, ok: Boolean? = null, expanded: Boolean? = null, onClick: () -> Unit) {
    val c = V.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), color = c.text, fontSize = 15.sp)
        Text(
            trailing, fontSize = 13.sp,
            color = when (ok) { true -> c.income; false -> MaterialTheme.colorScheme.error; null -> c.muted },
        )
        Text(if (expanded == true) " ⌃" else " ›", color = c.muted, fontSize = 15.sp)
    }
}

/** 界面风格、深色模式、跟随壁纸取色（立即生效，存在 Settings 里） */
@Composable
private fun StyleCard() {
    val settings = LocalContext.current.vekselApp.repo.settings
    val c = V.colors
    val style by settings.uiStyle.collectAsState()
    val dark by settings.darkMode.collectAsState()
    val dynamic by settings.dynamicColor.collectAsState()
    val expenseRed by settings.expenseRed.collectAsState()
    val hidden by settings.hideAmounts.collectAsState()
    val heroKey by settings.heroColor.collectAsState()
    Column(
        Modifier.fillMaxWidth().vSurface().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("界面风格", color = c.muted, fontSize = 12.sp)
        VSegmented(listOf(UiStyle.MD to "MD", UiStyle.HYPER to "HyperOS"), style, settings::setUiStyle)
        Text("深色模式", color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        VSegmented(
            listOf(DarkMode.SYSTEM to "跟随系统", DarkMode.LIGHT to "浅色", DarkMode.DARK to "深色"),
            dark, settings::setDarkMode,
        )
        if (style == UiStyle.HYPER) {
            Text("首页主卡颜色", color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HeroColors.all.forEach { h ->
                    val on = h.key == heroKey || (HeroColors.all.none { it.key == heroKey } && h == HeroColors.all.first())
                    Box(
                        Modifier.size(32.dp)
                            .then(if (on) Modifier.border(2.dp, c.text, CircleShape) else Modifier)
                            .padding(if (on) 4.dp else 0.dp)
                            .clip(CircleShape).background(h.color)
                            .clickable { settings.setHeroColor(h.key) }
                            .semantics { contentDescription = h.label + if (on) "，已选" else "" },
                    )
                }
            }
        }
        val canDynamic = Build.VERSION.SDK_INT >= 31
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("跟随壁纸取色", color = c.text, fontSize = 15.sp)
                Text(if (canDynamic) "只对 MD 风格有效" else "需要 Android 12 以上", color = c.muted, fontSize = 12.sp)
            }
            Switch(
                checked = dynamic && canDynamic,
                onCheckedChange = settings::setDynamicColor,
                enabled = canDynamic && style == UiStyle.MD,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("支出金额用红色", color = c.text, fontSize = 15.sp)
                Text("关着时支出用正文颜色，红色只留给警告", color = c.muted, fontSize = 12.sp)
            }
            Switch(checked = expenseRed, onCheckedChange = settings::setExpenseRed)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("隐藏金额", color = c.text, fontSize = 15.sp)
                Text("给别人看手机、截图时用；首页汇总卡上的眼睛也能切换", color = c.muted, fontSize = 12.sp)
            }
            Switch(checked = hidden, onCheckedChange = settings::setHideAmounts)
        }
    }
}

/** ok = null 表示状态未知 */
@Composable
private fun StatusRow(title: String, ok: Boolean?, detail: String, action: String, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text((when (ok) { true -> "✓ "; false -> "✗ "; null -> "? " }) + title,
                color = when (ok) { true -> AmountColors.income; false -> MaterialTheme.colorScheme.error; null -> MaterialTheme.colorScheme.onSurface },
                style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (ok != true) OutlinedButton(onClick = onAction, modifier = Modifier.padding(start = 8.dp)) { Text(action) }
    }
}
