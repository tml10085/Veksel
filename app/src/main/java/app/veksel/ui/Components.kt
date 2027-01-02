package app.veksel.ui

import app.veksel.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.platform.LocalContext
import app.veksel.vekselApp
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.veksel.core.Money
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurDefaults
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import app.veksel.data.TxKind

// ---------------------------------------------------------------- 尺寸

/** 悬浮底栏高度、离底边距离 */
private val NavHeight = 60.dp
private val NavBottomGap = 14.dp

/** 列表底部要留出的空白（底栏 + 系统导航条），最后一条不会被挡住 */
@Composable
fun navClearance(extra: Dp = 0.dp): Dp =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight + NavBottomGap + 16.dp + extra

/** 「记一笔」按钮离底边的距离（在底栏上方） */
val FabBottomGap: Dp = NavHeight + NavBottomGap + 14.dp

/** 等宽数字：金额上下对齐 */
val Tnum = TextStyle(fontFeatureSettings = "tnum")

// ---------------------------------------------------------------- 细线条图标（底栏用）

private fun lineIcon(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }.build()

object VIcons {
    /** 账单：一张小票 */
    val Bills: ImageVector = lineIcon("bills") {
        moveTo(6f, 3f); horizontalLineToRelative(12f); verticalLineToRelative(18f)
        lineToRelative(-3f, -2f); lineToRelative(-3f, 2f); lineToRelative(-3f, -2f); lineToRelative(-3f, 2f); close()
        moveTo(9f, 8f); horizontalLineToRelative(6f)
        moveTo(9f, 12f); horizontalLineToRelative(6f)
    }

    /** 账户：一张卡 */
    val Accounts: ImageVector = lineIcon("accounts") {
        moveTo(6f, 6f); horizontalLineToRelative(12f)
        arcToRelative(3f, 3f, 0f, false, true, 3f, 3f); verticalLineToRelative(7f)
        arcToRelative(3f, 3f, 0f, false, true, -3f, 3f); horizontalLineToRelative(-12f)
        arcToRelative(3f, 3f, 0f, false, true, -3f, -3f); verticalLineToRelative(-7f)
        arcToRelative(3f, 3f, 0f, false, true, 3f, -3f); close()
        moveTo(3f, 10f); horizontalLineToRelative(18f)
        moveTo(16f, 15f); horizontalLineToRelative(2f)
    }

    /** 我的：一个人 */
    val Me: ImageVector = lineIcon("me") {
        moveTo(15.5f, 8.5f)
        arcToRelative(3.5f, 3.5f, 0f, true, true, -7f, 0f)
        arcToRelative(3.5f, 3.5f, 0f, true, true, 7f, 0f); close()
        moveTo(5f, 20f)
        curveToRelative(1.2f, -3.6f, 4f, -5f, 7f, -5f)
        reflectiveCurveToRelative(5.8f, 1.4f, 7f, 5f)
    }

    val Plus: ImageVector = lineIcon("plus") {
        moveTo(12f, 5f); verticalLineToRelative(14f)
        moveTo(5f, 12f); horizontalLineToRelative(14f)
    }

    val ChevronLeft: ImageVector = lineIcon("chevron-left") {
        moveTo(15f, 5f); lineToRelative(-7f, 7f); lineToRelative(7f, 7f)
    }

    val ChevronRight: ImageVector = lineIcon("chevron-right") {
        moveTo(9f, 5f); lineToRelative(7f, 7f); lineToRelative(-7f, 7f)
    }

    val ChevronUp: ImageVector = lineIcon("chevron-up") {
        moveTo(5f, 15f); lineToRelative(7f, -7f); lineToRelative(7f, 7f)
    }

    val ChevronDown: ImageVector = lineIcon("chevron-down") {
        moveTo(5f, 9f); lineToRelative(7f, 7f); lineToRelative(7f, -7f)
    }

    val Eye: ImageVector = lineIcon("eye") {
        moveTo(2.5f, 12f)
        curveToRelative(2.2f, -4.2f, 5.6f, -6.5f, 9.5f, -6.5f)
        reflectiveCurveToRelative(7.3f, 2.3f, 9.5f, 6.5f)
        curveToRelative(-2.2f, 4.2f, -5.6f, 6.5f, -9.5f, 6.5f)
        reflectiveCurveToRelative(-7.3f, -2.3f, -9.5f, -6.5f); close()
        moveTo(15f, 12f)
        arcToRelative(3f, 3f, 0f, true, true, -6f, 0f)
        arcToRelative(3f, 3f, 0f, true, true, 6f, 0f); close()
    }

    val EyeOff: ImageVector = lineIcon("eye-off") {
        moveTo(2.5f, 12f)
        curveToRelative(2.2f, -4.2f, 5.6f, -6.5f, 9.5f, -6.5f)
        reflectiveCurveToRelative(7.3f, 2.3f, 9.5f, 6.5f)
        curveToRelative(-2.2f, 4.2f, -5.6f, 6.5f, -9.5f, 6.5f)
        reflectiveCurveToRelative(-7.3f, -2.3f, -9.5f, -6.5f); close()
        moveTo(4f, 4f); lineTo(20f, 20f)
    }

    /** 编辑：一支笔 */
    val Edit: ImageVector = lineIcon("edit") {
        moveTo(4f, 20f); horizontalLineToRelative(4f); lineTo(19f, 9f); lineToRelative(-4f, -4f); lineTo(4f, 16f); close()
        moveTo(13f, 7f); lineToRelative(4f, 4f)
    }

    /** 搜索：放大镜 */
    val Search: ImageVector = lineIcon("search") {
        moveTo(17f, 10.5f)
        arcToRelative(6.5f, 6.5f, 0f, true, true, -13f, 0f)
        arcToRelative(6.5f, 6.5f, 0f, true, true, 13f, 0f); close()
        moveTo(15.2f, 15.2f); lineTo(20f, 20f)
    }

    /** 删除：垃圾桶 */
    val Trash: ImageVector = lineIcon("trash") {
        moveTo(4f, 7f); horizontalLineToRelative(16f)
        moveTo(9f, 7f); verticalLineTo(4f); horizontalLineToRelative(6f); verticalLineToRelative(3f)
        moveTo(6f, 7f); lineToRelative(1f, 13f); horizontalLineToRelative(10f); lineToRelative(1f, -13f)
        moveTo(10f, 11f); verticalLineToRelative(6f)
        moveTo(14f, 11f); verticalLineToRelative(6f)
    }

    /** 统计：三根柱子 */
    val Chart: ImageVector = lineIcon("chart") {
        moveTo(5f, 20f); verticalLineToRelative(-7f)
        moveTo(12f, 20f); verticalLineToRelative(-15f)
        moveTo(19f, 20f); verticalLineToRelative(-10f)
    }
}

/**
 * 二级页面顶栏（带返回）。MD：返回 + 20sp 标题一行；HyperOS：返回在上，大标题在下一行。
 */
@Composable
fun VBackBar(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = V.colors
    if (V.hyper) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 4.dp, bottom = 4.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                VIconButton(VIcons.ChevronLeft, tr("返回", "Back"), onClick = onBack)
                Spacer(Modifier.weight(1f))
                actions()
            }
            Text(title, Modifier.padding(start = 20.dp, end = 20.dp), fontSize = 28.sp, fontWeight = FontWeight.Bold,
                color = c.text, letterSpacing = (-0.5).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, Modifier.padding(start = 20.dp, end = 20.dp), fontSize = 12.sp, color = c.muted)
        }
    } else {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 6.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VIconButton(VIcons.ChevronLeft, tr("返回", "Back"), onClick = onBack)
            Row(Modifier.weight(1f).padding(start = 4.dp), verticalAlignment = Alignment.Bottom) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(subtitle, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c.muted, maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp, bottom = 2.dp))
                }
            }
            actions()
        }
    }
}

/** 二级页面（没有悬浮底栏）列表底部留白 */
@Composable
fun subPageBottom(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp

// ---------------------------------------------------------------- 顶栏

/**
 * 页面顶栏。MD：标题 20sp，副标题小字跟在后面；HyperOS：大标题 28sp，副标题在下面一行。
 */
@Composable
fun VTopBar(
    title: String,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = V.colors
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (V.hyper) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = c.text, letterSpacing = (-0.5).sp)
                if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = c.muted)
            }
        } else {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.text)
                if (subtitle != null) {
                    Text(subtitle, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c.muted,
                        modifier = Modifier.padding(start = 6.dp, bottom = 2.dp))
                }
            }
        }
        actions()
    }
}

/** 顶栏右边的小图标按钮 */
@Composable
fun VIconButton(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = V.colors
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, Modifier.size(20.dp), tint = if (enabled) c.muted else c.muted.copy(alpha = 0.3f))
    }
}

// ---------------------------------------------------------------- 卡片、列表

/**
 * 卡片表面：圆角 + 底色，深色模式再加 0.5dp 细描边（[VColors.stroke]）。
 * 所有卡片、面板都用它，深色模式下卡片才不会和底色糊成一片。
 */
@Composable
fun Modifier.vSurface(shape: Shape = RoundedCornerShape(18.dp), color: Color = V.colors.card): Modifier {
    val stroke = V.colors.stroke
    return this.clip(shape).background(color)
        .then(if (stroke.alpha > 0f) Modifier.border(0.5.dp, stroke, shape) else Modifier)
}

/** 白卡片（左右留 14dp），里面放列表行 */
@Composable
fun VCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 14.dp).vSurface(),
        content = content,
    )
}

private val AMOUNT_RUN = Regex("[0-9][0-9,.]*")

/** 「隐藏金额」开着时把文字里的数字换成 ••••（日期等不含金额的文字不要用它） */
@Composable
fun money(s: String): String = if (LocalHideAmounts.current) AMOUNT_RUN.replace(s, "••••") else s

/** 眼睛：显示/隐藏金额的开关 */
@Composable
fun HideAmountsToggle(tint: Color = V.colors.muted) {
    val settings = LocalContext.current.vekselApp.repo.settings
    val hidden = LocalHideAmounts.current
    Box(
        Modifier.size(32.dp).clip(CircleShape).clickable { settings.setHideAmounts(!hidden) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (hidden) VIcons.EyeOff else VIcons.Eye, if (hidden) tr("显示金额", "Show amounts") else tr("隐藏金额", "Hide amounts"), Modifier.size(18.dp), tint = tint)
    }
}

/**
 * 卡片里行与行之间的分割线。
 * MD：整行细线；HyperOS：从文字处开始（左边让出图标宽度）。
 */
@Composable
fun VRowDivider(iconInset: Dp = 60.dp) {
    val start = if (V.hyper) iconInset else 14.dp
    HorizontalDivider(Modifier.padding(start = start, end = if (V.hyper) 0.dp else 14.dp), thickness = 1.dp, color = V.colors.divider)
}

/** 组头：左边标题（如日期），右边补充（如当日小计） */
@Composable
fun SectionHeader(title: String, trailing: String? = null) {
    val c = V.colors
    val hyper = V.hyper
    Row(
        Modifier.fillMaxWidth().padding(start = if (hyper) 22.dp else 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), fontSize = if (hyper) 12.sp else 11.sp,
            fontWeight = if (hyper) FontWeight.Normal else FontWeight.SemiBold, color = c.muted,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (trailing != null) {
            Text(trailing, fontSize = if (hyper) 12.sp else 11.sp, fontWeight = if (hyper) FontWeight.Normal else FontWeight.SemiBold,
                color = c.muted, style = Tnum, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

// ---------------------------------------------------------------- 金额

/** 带正负号的金额数字（不带币种）："-48.00" / "+3,000.00" / "500.00" */
fun signedNumber(kind: TxKind, minor: Long, currency: String): String = when (kind) {
    TxKind.EXPENSE -> "-" + Money.format(minor, currency)
    TxKind.INCOME -> "+" + Money.format(minor, currency)
    TxKind.TRANSFER -> Money.format(minor, currency)
    // 余额调整的金额自带正负号
    TxKind.ADJUST -> (if (minor < 0) "-" else "+") + Money.format(kotlin.math.abs(minor), currency)
}

@Composable
fun amountColor(kind: TxKind): Color = when (kind) {
    TxKind.EXPENSE -> V.colors.expense
    TxKind.INCOME -> V.colors.income
    TxKind.TRANSFER -> V.colors.transfer
    TxKind.ADJUST -> V.colors.muted
}

/**
 * 金额：数字用等宽字体；[currency] 不为空时后面跟一个小字币种。
 */
@Composable
fun AmountText(
    number: String,
    currency: String?,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.SemiBold,
    /** false：不受「隐藏金额」影响（例如正在输入的金额） */
    maskable: Boolean = true,
) {
    val hidden = LocalHideAmounts.current && maskable
    val big = fontSize.value >= 20f
    // 大金额：小数部分小一号（先看到量级），字距收紧一点
    val dot = number.lastIndexOf('.')
    val text = when {
        hidden -> AnnotatedString("••••")
        big && dot > 0 -> buildAnnotatedString {
            append(number.substring(0, dot))
            withStyle(SpanStyle(fontSize = fontSize * 0.72f)) { append(number.substring(dot)) }
        }
        else -> AnnotatedString(number)
    }
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(text, color = color, fontSize = fontSize, fontWeight = weight, style = Tnum, maxLines = 1,
            letterSpacing = if (big) (-0.5).sp else TextUnit.Unspecified)
        if (currency != null) {
            Text(currency, color = color.copy(alpha = 0.7f), fontSize = fontSize * 0.55f, fontWeight = FontWeight.SemiBold,
                maxLines = 1, modifier = Modifier.padding(start = 3.dp, bottom = 1.dp))
        }
    }
}

// ---------------------------------------------------------------- 分类图标

/** 分类色调：浅色、深色模式各一个（深色背景上单独挑过，不是自动换算） */
private class CatHue(val light: Color, val dark: Color)

private data class CatLook(val glyph: String, val hue: CatHue)

// 九组色调。任意两组在普通视力下都分得开（OKLab ΔE ≥ 15：浅色最小 16.2，深色最小 15.2）；
// 色弱时靠图标和分类名区分。改颜色要重新算一遍，别凭眼睛挑相近的蓝、绿。
private val Food = CatHue(Color(0xFFF2A600), Color(0xFFCE8D00))
private val Transport = CatHue(Color(0xFF257DE0), Color(0xFF5C9EE8))
private val Shopping = CatHue(Color(0xFFEE7FAC), Color(0xFFD6729B))
private val Housing = CatHue(Color(0xFFA8682A), Color(0xFF975E26))
private val Fun = CatHue(Color(0xFF9B3F8F), Color(0xFF9B3F8F))
private val Health = CatHue(Color(0xFF00B894), Color(0xFF00B894))
private val Subs = CatHue(Color(0xFF2B4A9E), Color(0xFF4B65AD))
private val MoneyHue = CatHue(Color(0xFF008A17), Color(0xFF008A17))
private val Other = CatHue(Color(0xFF8A8F98), Color(0xFF8A8F98))

/** 按分类名对应默认线条图标（[CategoryGlyphs]）和色调；用户在分类管理里自选的图标（Category.icon）优先 */
private val catLooks: Map<String, CatLook> = mapOf(
    "餐饮" to CatLook("bowl", Food), "超市" to CatLook("cart", Food), "外卖" to CatLook("takeout", Food),
    "餐厅" to CatLook("dining", Food), "咖啡饮料" to CatLook("cup", Food), "零食酒水" to CatLook("wine", Food),
    "交通" to CatLook("train", Transport), "公共交通" to CatLook("bus", Transport), "打车" to CatLook("car", Transport),
    "加油停车" to CatLook("fuel", Transport), "机票火车" to CatLook("plane", Transport), "共享单车" to CatLook("bike", Transport),
    "购物" to CatLook("bag", Shopping), "日用品" to CatLook("bottle", Shopping), "服饰" to CatLook("shirt", Shopping),
    "电子产品" to CatLook("phone", Shopping), "美妆个护" to CatLook("sparkle", Shopping), "住房" to CatLook("house", Housing),
    "房租" to CatLook("key", Housing), "水电网" to CatLook("bulb", Housing), "家居" to CatLook("sofa", Housing),
    "手机话费" to CatLook("signal", Housing), "娱乐" to CatLook("gamepad", Fun), "电影演出" to CatLook("film", Fun),
    "游戏" to CatLook("gamepad", Fun), "旅行" to CatLook("suitcase", Fun), "影音制品" to CatLook("disc", Fun),
    "运动健身" to CatLook("dumbbell", Fun), "兴趣爱好" to CatLook("palette", Fun), "医疗" to CatLook("pill", Health),
    "药品" to CatLook("pill", Health), "看病" to CatLook("medical", Health), "订阅" to CatLook("repeat", Subs),
    "AI 服务" to CatLook("robot", Subs), "影音会员" to CatLook("tv", Subs), "软件云服务" to CatLook("cloud", Subs),
    "新闻阅读" to CatLook("news", Subs), "教育" to CatLook("cap", Subs), "课程" to CatLook("cap", Subs),
    "书籍" to CatLook("book", Subs), "人情" to CatLook("gift", Fun), "礼物" to CatLook("gift", Fun),
    "红包" to CatLook("envelope", Fun), "请客" to CatLook("cheers", Fun), "金融" to CatLook("bank", MoneyHue),
    "手续费" to CatLook("receipt", MoneyHue), "利息" to CatLook("trend", MoneyHue), "税费" to CatLook("percent", MoneyHue),
    "其他" to CatLook("box", Other), "工资" to CatLook("briefcase", MoneyHue), "奖金" to CatLook("star", MoneyHue),
    "退款" to CatLook("undo", MoneyHue), "报销" to CatLook("receipt", MoneyHue), "转账收入" to CatLook("transfer", MoneyHue),
    "利息理财" to CatLook("trend", MoneyHue), "二手转卖" to CatLook("recycle", MoneyHue), "其他收入" to CatLook("coins", MoneyHue),
)

private fun lookFor(kind: TxKind, categoryName: String?): CatLook = when {
    kind == TxKind.TRANSFER -> CatLook("transfer", Transport)
    kind == TxKind.ADJUST -> CatLook("scale", Other)
    categoryName != null && catLooks.containsKey(categoryName) -> catLooks.getValue(categoryName)
    kind == TxKind.INCOME -> CatLook("coins", MoneyHue)
    else -> CatLook("card", Other)
}

/** 分类的色调（流水左边的色条、图标线条用） */
@Composable
fun categoryHue(kind: TxKind, categoryName: String?): Color =
    lookFor(kind, categoryName).hue.let { if (V.colors.dark) it.dark else it.light }

/**
 * 分类图标：线条图标，颜色和左边色条同一个色调，彩色淡底圆形。
 * [neutral]：中性浅灰底的圆角方块（HyperOS 流水用）。
 * [icon]：用户自选的图标，「@名字」是线条图标；以前选的 emoji 照样显示。
 */
@Composable
fun CategoryIcon(kind: TxKind, categoryName: String?, size: Dp = 36.dp, icon: String? = null, neutral: Boolean = false) {
    val look = lookFor(kind, categoryName)
    val custom = icon?.takeIf { it.isNotBlank() && kind != TxKind.TRANSFER }
    val glyph = CategoryGlyphs.get(CategoryGlyphs.keyOf(custom) ?: look.glyph)
    val c = V.colors
    val tint = if (c.dark) look.hue.dark else look.hue.light
    val shape = if (neutral) RoundedCornerShape(size / 3) else CircleShape
    val bg = if (neutral) c.text.copy(alpha = if (c.dark) 0.10f else 0.05f) else tint.copy(alpha = if (c.dark) 0.22f else 0.14f)
    Box(
        Modifier.size(size).clip(shape).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        if (custom != null && CategoryGlyphs.keyOf(custom) == null) {
            Text(custom, fontSize = (size.value * 0.5f).sp)
        } else if (glyph != null) {
            Icon(glyph, null, Modifier.size(size * 0.56f), tint = tint)
        }
    }
}

// ---------------------------------------------------------------- 分段按钮

/** 分段按钮（MD / HyperOS 两种风格都用这一种：浅灰底 + 选中项白色浮起） */
@Composable
fun <T> VSegmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = V.colors
    // 都用不透明颜色：半透明的选中块加阴影时，阴影会从底下透出来，深色模式里看着像多了一块色块
    val track = if (c.dark) lerp(c.card, Color.White, 0.07f) else lerp(c.card, Color.Black, 0.05f)
    val thumb = if (c.dark) lerp(c.card, Color.White, 0.18f) else Color.White
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(track).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier.weight(1f)
                    .then(if (on && !c.dark) Modifier.shadow(1.dp, RoundedCornerShape(9.dp)) else Modifier)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (on) thumb else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) c.text else c.muted)
            }
        }
    }
}

// ---------------------------------------------------------------- 悬浮胶囊底栏

data class NavItem(val label: String, val icon: ImageVector, val dot: Boolean = false)

/**
 * 页面底部的渐变：列表滑到底栏下面时渐渐淡出，而不是被一条硬边切断。
 * 放在底栏下面一层。
 */
@Composable
fun BottomScrim(modifier: Modifier = Modifier) {
    val bg = V.colors.bg
    Box(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(0f to bg.copy(alpha = 0f), 0.7f to bg.copy(alpha = 0.92f), 1f to bg.copy(alpha = 0.92f)))
            .navigationBarsPadding()
            .height(NavHeight + NavBottomGap + 36.dp),
    )
}

/**
 * 悬浮胶囊底栏：左右底部留空，页面底色的半透明背景，很淡的白色内描边，又大又淡的阴影（深色模式不加阴影）。
 * 选中项是主色约 10% 的色块。
 *
 * [haze] 不为空时背景是毛玻璃（把下面用 hazeSource 标记的页面模糊后透出来），底色约 65% 透明；
 * Android 11 及以下或系统不支持模糊时，退回约 90% 的半透明底色。
 */
@Composable
fun VFloatingNavBar(
    items: List<NavItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    haze: HazeState? = null,
    /** 页面滑动时的实时位置（0..items-1，可带小数）：色块跟着手指走，不等页面停稳 */
    position: (() -> Float)? = null,
) {
    val c = V.colors
    val shape = RoundedCornerShape(50)
    val pos = androidx.compose.runtime.rememberUpdatedState(position ?: { selected.toFloat() })
    val last = items.lastIndex.toFloat()
    // 图标和文字的选中色：滑过一半就换
    val current by androidx.compose.runtime.remember {
        androidx.compose.runtime.derivedStateOf { kotlin.math.round(pos.value().coerceIn(0f, last)).toInt() }
    }
    val blur = haze != null && HazeBlurDefaults.isBlurEnabledByDefault()
    val navBg = if (blur) c.navBg.copy(alpha = 0.66f) else c.navBg
    Box(
        modifier
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = NavBottomGap)
            .fillMaxWidth()
            .height(NavHeight)
            .then(
                if (c.navShadow.alpha > 0f) Modifier.shadow(20.dp, shape, ambientColor = c.navShadow, spotColor = c.navShadow)
                else Modifier,
            )
            .clip(shape)
            .then(
                if (blur) Modifier.hazeBlur(
                    input = HazeInput.Sources(haze!!),
                    style = HazeBlurStyle {
                        blurRadius(20.dp)
                        noiseFactor(0f)
                    },
                ) else Modifier,
            )
            .background(navBg)
            .border(0.6.dp, c.navStroke, shape)
            .padding(horizontal = 5.dp, vertical = 5.dp),
    ) {
        // 选中色块：位置只在绘制阶段读，滑动时不触发重组
        Box(
            Modifier.fillMaxWidth(1f / items.size).fillMaxHeight()
                .graphicsLayer { translationX = pos.value().coerceIn(0f, last) * size.width }
                .padding(horizontal = 2.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(c.primarySoft),
        )
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        items.forEachIndexed { i, item ->
            val on = i == current
            val tint = if (on) c.primary else c.muted
            Column(
                Modifier.weight(1f).fillMaxHeight().padding(horizontal = 2.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable { onSelect(i) }
                    .padding(top = 5.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box {
                    Icon(item.icon, null, Modifier.size(22.dp), tint = tint)
                    if (item.dot) {
                        Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-1).dp).size(8.dp)
                            .clip(CircleShape).background(Color(0xFFFF3B30)))
                    }
                }
                Text(item.label, fontSize = 10.sp, lineHeight = 13.sp, color = tint,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
        }
    }
}
