package app.veksel.ui

import app.veksel.tr

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.veksel.BuildConfig
import app.veksel.capture.QuickRecordTileService
import app.veksel.core.UpdateCheck
import app.veksel.data.DarkMode
import app.veksel.data.UiStyle
import app.veksel.system.DeviceStatus
import app.veksel.vekselApp
import java.util.Calendar

// ---------------------------------------------------------------- MD「我的」页：状态一行 + 分组设置列表

/** 设置行左边的小图标（线条，24 网格） */
internal object SettingGlyphs {
    private val paths = mapOf(
        "style" to "M4 5h16v14H4Z M4 9h16 M9 9v10",
        "moon" to "M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5Z",
        "drop" to "M12 3s6 6.5 6 11a6 6 0 0 1-12 0c0-4.5 6-11 6-11Z",
        "red" to "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18Z M8 12h8",
        "hide" to "M3 3l18 18 M10.6 6.1A10 10 0 0 1 12 6c6.5 0 10 6 10 6a17 17 0 0 1-3 3.6 M6.6 7.6C3.9 9.3 2 12 2 12s3.5 6 10 6c1.6 0 3-.4 4.3-.9",
        "globe" to "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18Z M3 12h18 M12 3c2.5 2.7 3.5 5.7 3.5 9s-1 6.3-3.5 9c-2.5-2.7-3.5-5.7-3.5-9s1-6.3 3.5-9Z",
        "tag" to "M3 12V4h8l10 10-8 8Z M7.5 8.5h0",
        "bolt" to "M13 3L5 14h6l-1 7l8-11h-6Z",
        "rules" to "M8 6h12 M8 12h12 M8 18h12 M4 6h0 M4 12h0 M4 18h0",
        "bug" to "M8 9a4 4 0 0 1 8 0v5a4 4 0 0 1-8 0Z M12 9v9 M4 13h4 M16 13h4 M5 7l3 2 M19 7l-3 2 M5 19l3-2 M19 19l-3-2",
        "export" to "M12 4v11 M7 9l5-5 5 5 M5 15v5h14v-5",
        "restore" to "M4 12a8 8 0 1 0 2.4-5.7 M4 4v4h4",
        "undo" to "M9 14l-5-5 5-5 M4 9h10a6 6 0 0 1 0 12h-3",
        "cloud" to "M7 18a4.5 4.5 0 0 1-.6-9 6 6 0 0 1 11.4 1.6A3.8 3.8 0 0 1 17.5 18Z",
        "update" to "M12 4v12 M7 11l5 5 5-5 M5 20h14",
        "lang" to "M4 5h8 M8 3v2 M5.5 5c1 3.5 3.5 6 6.5 7.5 M10.5 5c-1 3.5-3.5 6-6.5 7.5 M13 21l4-10 4 10 M14.5 17.5h5",
        "palette" to "M12 21a9 9 0 1 1 9-9c0 2-1.5 3-3.5 3H16a2 2 0 0 0-1.5 3.3A1.6 1.6 0 0 1 12 21Z M7.5 11.5h0 M10 7.5h0 M14.5 7.5h0",
    )
    private val cache = HashMap<String, ImageVector>()

    fun get(key: String): ImageVector = cache.getOrPut(key) {
        ImageVector.Builder("set-$key", 24.dp, 24.dp, 24f, 24f)
            .addPath(
                pathData = addPathNodes(paths.getValue(key)),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
    }
}

/** 组头：卡片上方的灰色小字 */
@Composable
internal fun MdGroupTitle(title: String) {
    Text(title, color = V.colors.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 7.dp))
}

/** 一组设置行的白卡片 */
@Composable
internal fun MdGroup(content: @Composable ColumnScope.() -> Unit) = VCard(content = content)

/** 行与行之间的分隔线，从文字左边开始 */
@Composable
internal fun MdSettingDivider() {
    HorizontalDivider(Modifier.padding(start = 62.dp), thickness = 1.dp, color = V.colors.divider)
}

@Composable
private fun SettingIcon(key: String) {
    val c = V.colors
    val bg = if (c.dark) lerp(c.card, Color.White, 0.07f) else lerp(c.bg, Color.Black, 0.035f)
    Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(bg), contentAlignment = Alignment.Center) {
        Icon(SettingGlyphs.get(key), null, Modifier.size(18.dp), tint = c.text)
    }
}

/**
 * 设置行：图标、标题（可带一行说明）、右边状态小字 + 箭头。
 * ok = true 绿色、false 红色、null 灰色；expanded 不为空时箭头换成展开/收起。
 */
@Composable
internal fun MdSettingRow(
    icon: String,
    title: String,
    sub: String? = null,
    trailing: String? = null,
    ok: Boolean? = null,
    expanded: Boolean? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = V.colors
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = if (sub != null) 10.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingIcon(icon)
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (sub != null) Text(sub, color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 1.dp))
        }
        if (!trailing.isNullOrEmpty()) {
            Text(trailing, fontSize = 13.sp, style = Tnum,
                color = when (ok) { true -> c.income; false -> MaterialTheme.colorScheme.error; null -> c.muted })
        }
        Icon(
            when (expanded) { true -> VIcons.ChevronUp; false -> VIcons.ChevronDown; null -> VIcons.ChevronRight },
            null, Modifier.size(15.dp), tint = c.faint,
        )
    }
}

/** 开关行：整行可点 */
@Composable
internal fun MdSwitchRow(icon: String, title: String, sub: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val c = V.colors
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }
            .padding(start = 16.dp, end = 14.dp, top = if (sub != null) 8.dp else 9.dp, bottom = if (sub != null) 8.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingIcon(icon)
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) c.text else c.faint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (sub != null) Text(sub, color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 1.dp))
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** 单选弹窗：点一项就生效并关闭 */
@Composable
internal fun <T> MdChoiceDialog(title: String, options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (v, label) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable { onPick(v); onDismiss() }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = v == selected, onClick = { onPick(v); onDismiss() })
                        Text(label, color = V.colors.text, fontSize = 15.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
    )
}

/** 「今天 21:55」「昨天 08:10」「12月29日 14:02」 */
internal fun whenText(ms: Long, now: Long = System.currentTimeMillis()): String {
    val a = Calendar.getInstance().apply { timeInMillis = ms }
    val b = Calendar.getInstance().apply { timeInMillis = now }
    val sameYear = a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
    val dayDiff = b.get(Calendar.DAY_OF_YEAR) - a.get(Calendar.DAY_OF_YEAR)
    val day = when {
        sameYear && dayDiff == 0 -> tr("今天", "Today")
        sameYear && dayDiff == 1 -> tr("昨天", "Yesterday")
        sameYear -> tr("${a.get(Calendar.MONTH) + 1}月${a.get(Calendar.DAY_OF_MONTH)}日", "${Fmt.monthName(a.get(Calendar.MONTH) + 1)} ${a.get(Calendar.DAY_OF_MONTH)}")
        else -> "${a.get(Calendar.YEAR)}-${a.get(Calendar.MONTH) + 1}-${a.get(Calendar.DAY_OF_MONTH)}"
    }
    return day + " " + Fmt.time(ms)
}

/**
 * 页首的状态：一个圆点 + 一句话，下面两行小字（来源数、最后收到通知；哪些设置还没好）。
 * 点一下展开/收起详细的设置检查。
 */
@Composable
internal fun MdStatusHeader(status: SetupStatus, connected: Boolean, sources: Int, lastCapture: Long, expanded: Boolean, onToggle: () -> Unit) {
    val c = V.colors
    val good = status.allGood && connected
    val title = when {
        !status.listenerAccess -> tr("自动记账没开", "Auto-recording is off")
        !status.allGood -> tr("自动记账有 ${status.missing} 项没设置好", "Auto-recording: ${status.missing} settings need attention")
        !connected -> tr("通知监听还没连上", "Notification listener not connected yet")
        else -> tr("自动记账正常", "Auto-recording is working")
    }
    val xiaomi = DeviceStatus.isXiaomi()
    val missingNames = buildList {
        if (!status.listenerAccess) add(tr("读取通知", "notification access"))
        if (!status.canNotify) add(tr("确认卡", "confirmation cards"))
        if (status.headsUpOff) add(tr("横幅", "banners"))
        if (!status.batteryOk) add(tr("后台", "background"))
        if (xiaomi && status.autostart == DeviceStatus.Tri.NO) add(tr("自启动", "autostart"))
    }
    val detail = when {
        expanded -> tr("收起详情", "Hide details")
        missingNames.isNotEmpty() -> missingNames.joinToString(tr("、", ", ")) + tr(" 没设置，点这里看怎么开", " not set up; tap to see how")
        !connected -> tr("已授权，重启手机或把通知权限关了再开", "Access granted; restart the phone or toggle notification access off and on")
        else -> (if (xiaomi) tr("读取通知、确认卡、后台、自启动", "Notification access, confirmation cards, background, autostart") else tr("读取通知、确认卡、后台", "Notification access, confirmation cards, background")) + tr("都已设置", " all set")
    }
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (good) c.income else c.warnDot))
            Text(title, color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            tr("$sources 个来源 · 最后收到付款通知 ", "$sources sources · last payment notification ") + if (lastCapture > 0) whenText(lastCapture) else tr("还没有", "none yet"),
            color = c.muted, fontSize = 12.5.sp, style = Tnum, modifier = Modifier.padding(top = 4.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(detail, color = if (good || expanded) c.muted else c.warnText, fontSize = 12.5.sp)
            Icon(if (expanded) VIcons.ChevronUp else VIcons.ChevronRight, null, Modifier.padding(start = 2.dp).size(13.dp), tint = c.faint)
        }
    }
}

/** 「外观」组 */
@Composable
internal fun MdAppearanceGroup() {
    val settings = LocalContext.current.vekselApp.repo.settings
    val style by settings.uiStyle.collectAsState()
    val dark by settings.darkMode.collectAsState()
    val dynamic by settings.dynamicColor.collectAsState()
    val expenseRed by settings.expenseRed.collectAsState()
    val hidden by settings.hideAmounts.collectAsState()
    val heroKey by settings.heroColor.collectAsState()
    var pickStyle by rememberSaveable { mutableStateOf(false) }
    var pickDark by rememberSaveable { mutableStateOf(false) }
    var pickLang by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    var langChoice by androidx.compose.runtime.remember { mutableStateOf(app.veksel.Lang.choice(context)) }
    val langs = listOf(
        app.veksel.AppLanguage.SYSTEM to tr("跟随系统", "System"),
        app.veksel.AppLanguage.ZH to "中文",
        app.veksel.AppLanguage.EN to "English",
    )
    val styles = listOf(UiStyle.MD to "MD", UiStyle.HYPER to "HyperOS")
    val darks = listOf(DarkMode.SYSTEM to tr("跟随系统", "System"), DarkMode.LIGHT to tr("浅色", "Light"), DarkMode.DARK to tr("深色", "Dark"))
    val canDynamic = Build.VERSION.SDK_INT >= 31

    MdGroupTitle(tr("外观", "Appearance"))
    MdGroup {
        MdSettingRow("style", tr("界面风格", "Style"), trailing = styles.first { it.first == style }.second) { pickStyle = true }
        MdSettingDivider()
        MdSettingRow("moon", tr("深色模式", "Dark mode"), trailing = darks.first { it.first == dark }.second) { pickDark = true }
        MdSettingDivider()
        MdSettingRow("lang", tr("语言", "Language"), trailing = langs.first { it.first == langChoice }.second) { pickLang = true }
        MdSettingDivider()
        if (style == UiStyle.HYPER) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingIcon("palette")
                // 标题一行，色块在下面一行排开（放同一行时标题会被挤成好几行）
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("首页主卡颜色", "Home card colour"), color = V.colors.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        HeroColors.all.forEach { h ->
                            val on = h.key == heroKey || (HeroColors.all.none { it.key == heroKey } && h == HeroColors.all.first())
                            Box(
                                Modifier.size(30.dp)
                                    .then(if (on) Modifier.border(2.dp, V.colors.text, CircleShape) else Modifier)
                                    .padding(if (on) 4.dp else 1.dp)
                                    .clip(CircleShape).background(h.color)
                                    .clickable { settings.setHeroColor(h.key) }
                                    .semantics { contentDescription = tr(h.label, h.key.replaceFirstChar { it.uppercase() }) + if (on) tr("，已选", ", selected") else "" },
                            )
                        }
                    }
                }
            }
        } else {
            MdSwitchRow("drop", tr("跟随壁纸取色", "Colours from wallpaper"), if (canDynamic) null else tr("需要 Android 12 以上", "Needs Android 12 or later"),
                checked = dynamic && canDynamic, enabled = canDynamic, onChange = settings::setDynamicColor)
        }
        MdSettingDivider()
        MdSwitchRow("red", tr("支出金额用红色", "Show spending in red"), tr("关着时支出用正文颜色", "When off, spending uses the normal text colour"), expenseRed, onChange = settings::setExpenseRed)
        MdSettingDivider()
        MdSwitchRow("hide", tr("隐藏金额", "Hide amounts"), tr("截图、给别人看手机时用", "For screenshots or showing your phone to others"), hidden, onChange = settings::setHideAmounts)
    }
    if (pickStyle) MdChoiceDialog(tr("界面风格", "Style"), styles, style, settings::setUiStyle) { pickStyle = false }
    if (pickLang) MdChoiceDialog(tr("语言", "Language"), langs, langChoice, { v ->
        langChoice = v
        app.veksel.Lang.set(context, v)
    }) { pickLang = false }
    if (pickDark) MdChoiceDialog(tr("深色模式", "Dark mode"), darks, dark, settings::setDarkMode) { pickDark = false }
}

/** 快捷速记的说明和入口（从「记账」组点开） */
@Composable
internal fun QuickRecordDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val c = V.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("快捷速记", "Quick record")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    tr("支付宝/微信前台扫码不弹通知时用：把「记一笔」磁贴加到下拉控制中心，下拉点一下就在当前页面上方弹出半屏键盘，记完回到原应用。", "For when a payment shows no notification (e.g. scanning a QR code in Alipay/WeChat): add the Record tile to Quick Settings, and one tap opens a half-screen keypad over the current app; you're back where you were afterwards."),
                    color = c.text, fontSize = 14.sp,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    OutlinedButton(onClick = { QuickRecordTileService.requestAddTile(context) }, Modifier.fillMaxWidth()) {
                        Text(tr("添加到控制中心", "Add to Quick Settings"))
                    }
                }
                OutlinedButton(onClick = {
                    onDismiss()
                    context.startActivity(Intent(context, QuickRecordActivity::class.java))
                }, Modifier.fillMaxWidth()) { Text(tr("打开半屏速记", "Open quick record")) }
                Text(
                    tr("外部 URL 调用：veksel://dialog?amount=25.5&currency=CNY&merchant=店名（只预填，点「记一笔」才入账）", "External URL: veksel://dialog?amount=25.5&currency=CNY&merchant=Shop (only prefills; nothing is saved until you tap Record)"),
                    color = c.muted, fontSize = 12.sp,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("好", "OK")) } },
    )
}

/** 「记账」组 */
@Composable
internal fun MdBookkeepingGroup(onFx: () -> Unit, onCategories: () -> Unit) {
    val repo = LocalContext.current.vekselApp.repo
    val base by repo.settings.base.collectAsState()
    val fxOnline by repo.settings.fxOnline.collectAsState()
    val unlocked by androidx.compose.runtime.remember(base) { repo.observeUnlockedCount() }.collectAsState(initial = 0)
    var quick by rememberSaveable { mutableStateOf(false) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    val supported = repo.rules.sources.count { it.patterns.isNotEmpty() }
    val ruleErrors = repo.rules.errors

    MdGroupTitle(tr("记账", "Bookkeeping"))
    MdGroup {
        MdSettingRow(
            "globe", tr("汇率与主币种", "Rates & main currency"),
            trailing = if (unlocked > 0) tr("$base · $unlocked 笔缺汇率", "$base · $unlocked missing rates") else "$base · " + if (fxOnline) tr("联网", "online") else tr("手填", "manual"),
            ok = if (unlocked > 0) false else null, onClick = onFx,
        )
        MdSettingDivider()
        MdSettingRow("tag", tr("分类管理", "Categories"), onClick = onCategories)
        MdSettingDivider()
        MdSettingRow("bolt", tr("快捷速记", "Quick record"), trailing = tr("磁贴 · 半屏", "Tile · half screen")) { quick = true }
        MdSettingDivider()
        MdSettingRow(
            "rules", tr("识别规则", "Recognition rules"),
            trailing = if (ruleErrors.isNotEmpty()) tr("规则文件有错", "Rule file error") else tr("$supported 个来源", "$supported sources"),
            ok = if (ruleErrors.isNotEmpty()) false else null, expanded = showRules,
        ) { showRules = !showRules }
        if (showRules) {
            Column(Modifier.padding(start = 62.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                repo.rules.sources.forEach { s ->
                    Text(tr("${s.name}：", "${app.veksel.sourceLabel(s.name)}: ") + if (s.patterns.isEmpty()) tr("还没有规则（等真实通知样本）", "no rules yet (waiting for real notification samples)") else tr("${s.patterns.size} 条规则，版本 ${s.version}", "${s.patterns.size} rules, version ${s.version}"),
                        color = V.colors.muted, fontSize = 13.sp)
                }
                ruleErrors.forEach { e ->
                    Text(tr("规则文件 ${e.file} 有错：${e.message}", "Rule file ${e.file} has an error: ${e.message}"), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        }
    }
    if (quick) QuickRecordDialog { quick = false }
}

/** 最后一组：检查更新、调试 */
@Composable
internal fun MdMiscGroup(onDebug: () -> Unit) {
    val updater = LocalContext.current.vekselApp.updater
    val s by updater.state.collectAsState()
    var open by rememberSaveable { mutableStateOf(false) }
    androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 12.dp))
    MdGroup {
        MdSettingRow(
            "update", tr("检查更新", "Check for updates"),
            trailing = when {
                s.found != null -> tr("有新版本 ", "New version ") + releaseLabel(s.found!!)
                s.checking -> tr("正在检查…", "Checking…")
                else -> tr("当前 ${BuildConfig.VERSION_NAME}", "Current ${BuildConfig.VERSION_NAME}")
            },
            ok = if (s.found != null) true else null,
        ) { open = true }
        MdSettingDivider()
        MdSettingRow("bug", tr("调试", "Debug"), trailing = tr("原始通知", "Raw notifications"), onClick = onDebug)
    }
    if (open) UpdateDialog { open = false }
}
