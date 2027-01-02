package app.veksel.ui

import app.veksel.tr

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
import app.veksel.capture.ConfirmNotifier
import app.veksel.capture.QuickRecordTileService
import app.veksel.system.DeviceStatus
import app.veksel.vekselApp

/** 影响自动记账的几项系统设置的当前状态 */
data class SetupStatus(
    val listenerAccess: Boolean,
    val canNotify: Boolean,
    val batteryOk: Boolean,
    val autostart: DeviceStatus.Tri,
    /** 确认通知能不能弹横幅（只在能发通知时有意义） */
    val headsUp: DeviceStatus.Tri = DeviceStatus.Tri.UNKNOWN,
) {
    val headsUpOff: Boolean get() = canNotify && headsUp == DeviceStatus.Tri.NO
    val missing: Int get() = listOf(listenerAccess, canNotify, batteryOk, autostart != DeviceStatus.Tri.NO, !headsUpOff).count { !it }
    val allGood: Boolean get() = missing == 0
}

private fun readStatus(context: Context) = SetupStatus(
    listenerAccess = DeviceStatus.hasListenerAccess(context),
    canNotify = context.vekselApp.notifier.canPost(),
    batteryOk = DeviceStatus.ignoresBatteryOptimizations(context),
    autostart = DeviceStatus.xiaomiAutostart(context),
    headsUp = DeviceStatus.headsUp(context, ConfirmNotifier.CHANNEL_PENDING),
)

/** 每次回到前台重新读一遍（用户可能刚从系统设置回来） */
@Composable
fun rememberSetupStatus(): SetupStatus {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    return remember(tick) { readStatus(context) }
}

/** 「我的」：状态一行 + 外观 / 记账 / 数据 / 其他 分组列表（MD 和 HyperOS 共用，细节随风格变） */
@Composable
fun SettingsTab(onDebug: () -> Unit, onFx: () -> Unit, onCategories: () -> Unit) = SettingsList(onDebug, onFx, onCategories)

/** 自动记账需要的几项系统设置，逐项显示状态和「去开启」按钮 */
@Composable
private fun SetupChecks(status: SetupStatus, connected: Boolean) {
    val context = LocalContext.current
    val repo = context.vekselApp.repo
    var tick by remember { mutableIntStateOf(0) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StatusRow(
            tr("读取通知", "Notification access"), status.listenerAccess,
            if (status.listenerAccess) {
                if (connected) tr("已连接", "Connected") else tr("已授权，但监听服务还没连上（重启手机或把开关关了再开）", "Granted, but the listener isn't connected yet (restart the phone or toggle the switch off and on)")
            } else tr("没开。如果开关是灰的：先到「应用信息」右上角菜单里点「允许受限制的设置」，再回来开。", "Off. If the switch is greyed out: open App info, tap the top-right menu → Allow restricted settings, then come back and turn it on."),
            tr("去开启", "Turn on"),
        ) { DeviceStatus.openListenerSettings(context) }
        if (!status.listenerAccess) {
            OutlinedButton(onClick = { DeviceStatus.openAppDetails(context) }) { Text(tr("打开应用信息", "Open app info")) }
        }

        StatusRow(tr("发通知（确认卡）", "Notifications (confirmation cards)"), status.canNotify, if (status.canNotify) tr("已允许", "Allowed") else tr("没允许：识别到的交易只会进「待确认」列表", "Not allowed: recognized payments only go to the To confirm list"), tr("允许", "Allow")) {
            if (Build.VERSION.SDK_INT >= 33 && tick < 1) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
            else DeviceStatus.openNotificationSettings(context)
        }

        if (status.canNotify) {
            val (ok, text) = when (status.headsUp) {
                DeviceStatus.Tri.YES -> true to tr("识别到付款时会在屏幕顶部弹出", "Pops up at the top of the screen when a payment is recognized")
                DeviceStatus.Tri.NO -> false to tr("关着：确认通知只会进通知栏，要下拉才看得到。请把「待确认的交易」的重要程度调成紧急/弹出", "Off: confirmation notifications only land in the shade. Set the \"To confirm\" channel to urgent / pop on screen")
                DeviceStatus.Tri.UNKNOWN -> null to tr("小米/HyperOS 默认不让第三方 app 弹横幅，也读不到开没开。请在「待确认的交易」里打开「悬浮通知」，想在锁屏上看到也打开「锁屏通知」", "Xiaomi/HyperOS blocks banners for third-party apps by default and doesn't say whether they're on. Turn on Floating notifications for the \"To confirm\" channel, and Lock screen notifications if you want them there too")
            }
            StatusRow(tr("弹出横幅（悬浮通知）", "Pop-up banners (floating notifications)"), ok, text, tr("去设置", "Settings")) {
                DeviceStatus.openChannelSettings(context, ConfirmNotifier.CHANNEL_PENDING)
            }
        }

        StatusRow(tr("不限制后台（电池优化）", "Unrestricted background (battery)"), status.batteryOk,
            if (status.batteryOk) tr("已设置", "Set") else tr("系统可能会在后台杀掉监听。小米手机请在应用信息 → 省电策略里选「无限制」", "The system may kill the listener in the background. On Xiaomi, set App info → Battery saver to No restrictions"), tr("去设置", "Settings")) {
            if (DeviceStatus.isXiaomi()) DeviceStatus.openAppDetails(context) else DeviceStatus.openBatterySettings(context)
        }

        if (DeviceStatus.isXiaomi()) {
            val (ok, text) = when (status.autostart) {
                DeviceStatus.Tri.YES -> true to tr("已允许", "Allowed")
                DeviceStatus.Tri.NO -> false to tr("没允许：开机后不会自动恢复监听", "Not allowed: listening won't resume after a reboot")
                DeviceStatus.Tri.UNKNOWN -> null to tr("读不到状态，请手动确认已打开", "Can't read the state; please check it's on")
            }
            StatusRow(tr("自启动（小米）", "Autostart (Xiaomi)"), ok, text, tr("去设置", "Settings")) { DeviceStatus.openAutostartSettings(context) }
        }

        val connectedAt = repo.settings.listenerConnectedAt
        val lastCapture = repo.settings.lastCaptureAt
        Text(
            tr("监听最后一次连上：", "Listener last connected: ") + (if (connectedAt > 0) Fmt.full(connectedAt) else tr("从未", "never")) +
                tr("\n最后收到付款类通知：", "\nLast payment notification: ") + (if (lastCapture > 0) Fmt.full(lastCapture) else tr("从未", "never")),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsList(onDebug: () -> Unit, onFx: () -> Unit, onCategories: () -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    val status = rememberSetupStatus()
    val connected by PaymentListenerService.isConnected.collectAsState()
    val fxOnline by repo.settings.fxOnline.collectAsState()
    // 有设置没好时默认展开，都好时默认收起；点状态行翻转
    var toggled by rememberSaveable { mutableStateOf(false) }
    val expanded = (!status.allGood) != toggled
    val supported = repo.rules.sources.count { it.patterns.isNotEmpty() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        VTopBar(tr("我的", "Me"))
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
            tr("Veksel ${BuildConfig.VERSION_NAME} · 账单只存在本机", "Veksel ${BuildConfig.VERSION_NAME} · entries stay on this phone") + if (fxOnline) tr("，联网只取汇率和检查更新", "; online only for rates and update checks") else tr("，联网只检查更新", "; online only for update checks"),
            color = V.colors.faint, fontSize = 11.5.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 16.dp, bottom = navClearance()),
        )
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
