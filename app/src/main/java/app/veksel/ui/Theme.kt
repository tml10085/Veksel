package app.veksel.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.veksel.data.DarkMode
import app.veksel.data.UiStyle
import app.veksel.vekselApp

/**
 * 页面用的颜色。两套风格（MD / HyperOS）× 浅色/深色各一份。
 * 页面只读这里的颜色和 [LocalUiStyle]，不直接写死颜色。
 */
@Immutable
data class VColors(
    val dark: Boolean,
    /** 页面底色 */
    val bg: Color,
    /** 卡片 */
    val card: Color,
    val primary: Color,
    val onPrimary: Color,
    val text: Color,
    /** 次要文字（副标题、组头） */
    val muted: Color,
    /** 更淡的文字（时间、币种小字） */
    val faint: Color,
    val divider: Color,
    val expense: Color,
    val income: Color,
    val transfer: Color,
    /** 待确认横幅 */
    val warnBg: Color,
    val warnText: Color,
    val warnDot: Color,
    /** 悬浮底栏：半透明底色、内描边、阴影颜色 */
    val navBg: Color,
    val navStroke: Color,
    val navShadow: Color,
    /**
     * 比卡片再高一级的表面：速记面板、弹窗、卡片里的高亮块。
     * 深色模式靠亮度分层（底色 → 卡片 → 这一级），不用阴影；浅色模式和卡片一样是白色。
     */
    val raised: Color = card,
    /** 卡片的 0.5dp 细描边：深色模式里让卡片和底色分开；浅色模式不要（透明） */
    val stroke: Color = Color.Transparent,
) {
    /** 选中项、标签用的主色淡色块（约 10%） */
    val primarySoft: Color get() = primary.copy(alpha = if (dark) 0.18f else 0.10f)
}

// MD：暖灰白底 + 墨黑主色。颜色只留给数据（分类图标、图表、收入绿），界面本身是黑白灰
private val MdLight = VColors(
    dark = false,
    bg = Color(0xFFF8F8F6), card = Color.White,
    primary = Color(0xFF141614), onPrimary = Color.White,
    text = Color(0xFF141614), muted = Color(0xFF6B706C), faint = Color(0xFFA0A4A1),
    divider = Color(0xFFECEDEA),
    expense = Color(0xFFC2412D), income = Color(0xFF2E7D4F), transfer = Color(0xFF1D64B8),
    warnBg = Color.White, warnText = Color(0xFF141614), warnDot = Color(0xFFE7A21B),
    navBg = Color(0xFFFBFBFA).copy(alpha = 0.90f), navStroke = Color.White.copy(alpha = 0.9f),
    navShadow = Color(0xFF141614).copy(alpha = 0.10f),
)

// 深色反过来：近黑底，主色是浅灰白，上面的字是墨黑
private val MdDark = VColors(
    dark = true,
    bg = Color(0xFF0E0F0E), card = Color(0xFF181A19),
    primary = Color(0xFFECEDEB), onPrimary = Color(0xFF141614),
    text = Color(0xFFECEDEB), muted = Color(0xFF9A9F9B), faint = Color(0xFF6E736F),
    divider = Color(0xFF242725),
    expense = Color(0xFFFF8A75), income = Color(0xFF7CCB8F), transfer = Color(0xFF8AB8FF),
    warnBg = Color(0xFF181A19), warnText = Color(0xFFECEDEB), warnDot = Color(0xFFE7A21B),
    navBg = Color(0xFF181A19).copy(alpha = 0.90f), navStroke = Color.White.copy(alpha = 0.08f),
    navShadow = Color.Transparent,
    raised = Color(0xFF222524), stroke = Color.White.copy(alpha = 0.07f),
)

// 冷白瓷底 + 钴蓝：底色比卡片暗一档、略偏蓝，白卡片靠亮度差浮起来；文字是深海军蓝而不是纯黑
private val HyperLight = VColors(
    dark = false,
    bg = Color(0xFFEEF2F8), card = Color.White,
    primary = Color(0xFF1F4FC4), onPrimary = Color.White,
    text = Color(0xFF0E1F45), muted = Color(0xFF6A7795), faint = Color(0xFF9AA5BE),
    divider = Color(0xFFE3E9F4),
    expense = Color(0xFF0E1F45), income = Color(0xFF1F8A57), transfer = Color(0xFF1F4FC4),
    warnBg = Color.White, warnText = Color(0xFF0E1F45), warnDot = Color(0xFFFF6B00),
    navBg = Color(0xFFF7F9FC).copy(alpha = 0.90f), navStroke = Color.White.copy(alpha = 0.9f),
    navShadow = Color(0xFF0E1F45).copy(alpha = 0.10f),
)

// 和浅色同一个色系：深海军蓝底，卡片靠亮度分层；主色是提亮的钴蓝（深底上原色太暗），上面的字用深蓝
private val HyperDark = VColors(
    dark = true,
    bg = Color(0xFF0B0F19), card = Color(0xFF161B27),
    primary = Color(0xFF7C9DF2), onPrimary = Color(0xFF0B1430),
    text = Color(0xFFE6EBF5), muted = Color(0xFF8D97AE), faint = Color(0xFF687189),
    divider = Color(0xFF242B3A),
    expense = Color(0xFFE6EBF5), income = Color(0xFF4CC38A), transfer = Color(0xFF7C9DF2),
    warnBg = Color(0xFF161B27), warnText = Color(0xFFE6EBF5), warnDot = Color(0xFFFF8A33),
    navBg = Color(0xFF161B27).copy(alpha = 0.90f), navStroke = Color.White.copy(alpha = 0.08f),
    navShadow = Color.Transparent,
    raised = Color(0xFF1F2635), stroke = Color.White.copy(alpha = 0.06f),
)

/** HyperOS 首页主卡可选的颜色（纯色，上面的字一律白色，所以都选够深的颜色） */
data class HeroColor(val key: String, val label: String, val color: Color)

object HeroColors {
    val all = listOf(
        HeroColor("cobalt", "钴蓝", Color(0xFF1F4FC4)),
        HeroColor("navy", "藏青", Color(0xFF1E3A6E)),
        HeroColor("pine", "松绿", Color(0xFF1F6650)),
        HeroColor("violet", "堇紫", Color(0xFF4A3FA0)),
        HeroColor("rust", "赭红", Color(0xFFA8442E)),
        HeroColor("graphite", "石墨", Color(0xFF2C3038)),
    )

    fun of(key: String): Color = (all.firstOrNull { it.key == key } ?: all.first()).color
}

val LocalVColors = staticCompositionLocalOf { MdLight }
val LocalUiStyle = staticCompositionLocalOf { UiStyle.MD }

/** 「隐藏金额」开着时为 true：金额显示成 •••• */
val LocalHideAmounts = staticCompositionLocalOf { false }

/** 当前风格的颜色（在 [VekselTheme] 里面用） */
object V {
    val colors: VColors @Composable get() = LocalVColors.current
    val style: UiStyle @Composable get() = LocalUiStyle.current
    val hyper: Boolean @Composable get() = LocalUiStyle.current == UiStyle.HYPER
}

/** 主题背景色（不含跟随壁纸取色），给窗口底色用 */
internal fun themeBackground(style: UiStyle, dark: Boolean): Color = when (style) {
    UiStyle.MD -> if (dark) MdDark.bg else MdLight.bg
    UiStyle.HYPER -> if (dark) HyperDark.bg else HyperLight.bg
}

@Composable
fun VekselTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings = context.vekselApp.repo.settings
    val style by settings.uiStyle.collectAsState()
    val darkMode by settings.darkMode.collectAsState()
    val dynamic by settings.dynamicColor.collectAsState()
    val expenseRed by settings.expenseRed.collectAsState()
    val hideAmounts by settings.hideAmounts.collectAsState()
    val dark = when (darkMode) {
        DarkMode.SYSTEM -> isSystemInDarkTheme()
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }

    var colors = when (style) {
        UiStyle.MD -> if (dark) MdDark else MdLight
        UiStyle.HYPER -> if (dark) HyperDark else HyperLight
    }
    // 跟随壁纸取色：只对 MD 风格、Android 12+ 有效
    if (style == UiStyle.MD && dynamic && Build.VERSION.SDK_INT >= 31) {
        val d = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        colors = colors.copy(
            primary = d.primary, onPrimary = d.onPrimary,
            bg = d.surfaceContainerLow, card = d.surfaceContainerLowest.takeIf { !dark } ?: d.surfaceContainer,
            navBg = (if (dark) d.surfaceContainer else d.surfaceContainerLowest).copy(alpha = 0.90f),
            raised = if (dark) d.surfaceContainerHigh else d.surfaceContainerLowest,
        )
    }
    // 支出颜色：默认用正文颜色（一屏大多是支出，满屏红字太吵），红色留给警告；用户可以打开「支出用红色」
    colors = when {
        !expenseRed -> colors.copy(expense = colors.text)
        style == UiStyle.HYPER -> colors.copy(expense = if (dark) Color(0xFFFF6B6B) else Color(0xFFE5484D))
        else -> colors
    }

    CompositionLocalProvider(LocalVColors provides colors, LocalUiStyle provides style, LocalHideAmounts provides hideAmounts) {
        MaterialTheme(colorScheme = materialScheme(colors), shapes = VShapes, content = content)
    }
}

/** 圆角：卡片 18dp，面板 24dp（Material 3 组件也跟着用） */
private val VShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** 还没改版的页面用的是 Material 3 组件，让它们的颜色也跟着当前风格走 */
private fun materialScheme(c: VColors): ColorScheme {
    val base = if (c.dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c.primary,
        onPrimary = c.onPrimary,
        primaryContainer = c.primary.copy(alpha = 0.16f).compositeOn(c.card),
        onPrimaryContainer = c.text,
        secondaryContainer = c.primary.copy(alpha = 0.16f).compositeOn(c.card),
        onSecondaryContainer = c.text,
        background = c.bg,
        onBackground = c.text,
        surface = c.bg,
        onSurface = c.text,
        onSurfaceVariant = c.muted,
        surfaceContainerLowest = c.card,
        surfaceContainerLow = c.card,
        // 弹窗（surfaceContainerHigh）、下拉菜单（surfaceContainer）用高一级的表面；
        // Material 3 的 Card 用 surfaceContainerHighest，保持和卡片一样
        surfaceContainer = c.raised,
        surfaceContainerHigh = c.raised,
        surfaceContainerHighest = c.card,
        outlineVariant = c.divider,
    )
}

/** 半透明颜色叠在不透明底色上的结果 */
private fun Color.compositeOn(under: Color): Color {
    val a = alpha
    return Color(
        red = red * a + under.red * (1 - a),
        green = green * a + under.green * (1 - a),
        blue = blue * a + under.blue * (1 - a),
        alpha = 1f,
    )
}

/** 支出/收入/转账金额的颜色（跟着当前风格） */
object AmountColors {
    val expense: Color @Composable get() = LocalVColors.current.expense
    val income: Color @Composable get() = LocalVColors.current.income
    val transfer: Color @Composable get() = LocalVColors.current.transfer
}
