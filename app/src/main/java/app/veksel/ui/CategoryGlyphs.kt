package app.veksel.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * 分类线条图标：24×24、1.8 线宽、圆头圆角，和底栏图标同一种画法；颜色由使用的地方按分类色调着色。
 * 路径是 SVG 写法，设计稿在仓库外用同一份路径渲染预览。
 * 分类自选图标存成「@名字」（例如 "@bowl"）；以前存的 emoji 照样显示。
 */
object CategoryGlyphs {
    private val paths: Map<String, String> = linkedMapOf(
        "bowl" to "M4 11h16a8 8 0 0 1-16 0Z M9 7.5c0-1.5 1-1.5 1-3 M14 7.5c0-1.5 1-1.5 1-3",
        "cart" to "M3 4h2.5l2.2 10.5h10.3l2-7.5H6.4 M7.7 19.3a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0 -2.6 0Z M15.7 19.3a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0 -2.6 0Z",
        "takeout" to "M4.5 8.5h15l-1.6 11.5H6.1Z M9 8.5l3-4.5 3 4.5",
        "dining" to "M6.5 3v5.5a2.5 2.5 0 0 0 5 0V3 M9 3v18 M17.5 21V3c-2.2 1.6-3.2 4.2-3.2 8.5h3.2",
        "cup" to "M5 9h11v5a5 5 0 0 1-5 5h-1a5 5 0 0 1-5-5Z M16 10.5h1.5a2.5 2.5 0 0 1 0 5H16 M9 3.5v2.5 M12.5 3.5v2.5",
        "wine" to "M7 3h10l-.4 5a4.6 4.6 0 0 1-9.2 0Z M12 12.6V20 M8.5 20.5h7",
        "train" to "M7 3h10a2 2 0 0 1 2 2v10a3 3 0 0 1-3 3H8a3 3 0 0 1-3-3V5a2 2 0 0 1 2-2Z M5 11h14 M8.5 14.5h.01 M15.5 14.5h.01 M8 18l-2 3 M16 18l2 3",
        "bus" to "M6 3.5h12a2 2 0 0 1 2 2V17H4V5.5a2 2 0 0 1 2-2Z M4 11h16 M7.5 14h.01 M16.5 14h.01 M7 17v2.5 M17 17v2.5",
        "car" to "M4 16.5v-3.5l2-5.2a2 2 0 0 1 1.9-1.3h8.2a2 2 0 0 1 1.9 1.3L20 13v3.5Z M4 13h16 M7 16.5V19 M17 16.5V19 M10 4h4",
        "fuel" to "M5 20V5a2 2 0 0 1 2-2h5a2 2 0 0 1 2 2v15 M3.5 20h12 M5 10h9 M14 8.5l3 3v5.5a1.5 1.5 0 0 0 3 0V9.5l-2.5-2.5",
        "plane" to "M12 2.5c.9 0 1.5.9 1.5 2V9l7 4.5v2l-7-2V18l2 1.8v1.7l-3.5-1-3.5 1v-1.7l2-1.8v-4.5l-7 2v-2l7-4.5V4.5c0-1.1.6-2 1.5-2Z",
        "bike" to "M2.5 16a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0Z M14.5 16a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0Z M6 16l3.5-7h6L18 16 M9.5 9l3 7H6 M14 6h2.5",
        "bag" to "M5 8h14v11a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2Z M9 10.5V6.5a3 3 0 0 1 6 0v4",
        "bottle" to "M9 3h4.5 M10.5 3v3 M8.5 6h5a1.5 1.5 0 0 1 1.5 1.5V20a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V7.5A1.5 1.5 0 0 1 8.5 6Z M7 12.5h8",
        "shirt" to "M8 3L3 6l2 4 2-1v12h10V9l2 1 2-4-5-3a4 4 0 0 1-8 0Z",
        "phone" to "M8 2.5h8a2 2 0 0 1 2 2v15a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2v-15a2 2 0 0 1 2-2Z M11 18.5h2",
        "sparkle" to "M11 3l1.8 5.2L18 10l-5.2 1.8L11 17l-1.8-5.2L4 10l5.2-1.8Z M18.5 15v5 M16 17.5h5",
        "house" to "M3.5 11L12 3.5l8.5 7.5 M5.5 9.5V20h13V9.5 M10 20v-5.5h4V20",
        "key" to "M4.2 16a3.8 3.8 0 1 0 7.6 0a3.8 3.8 0 1 0 -7.6 0Z M10.7 13.3L19.5 4.5 M16 8l2.5 2.5 M13.8 10.2l2 2",
        "bulb" to "M9 18h6 M10 21h4 M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3Z",
        "sofa" to "M5.5 11V8a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v3 M3 13a2 2 0 0 1 4 0v2h10v-2a2 2 0 0 1 4 0v5H3Z M5 18v2 M19 18v2",
        "signal" to "M5 20v-3 M10 20v-7 M15 20V9 M20 20V4",
        "gamepad" to "M7 8h10a4 4 0 0 1 4 4.4l-.6 3.8a2.5 2.5 0 0 1-4.4 1.1L14.5 15h-5L8 17.3a2.5 2.5 0 0 1-4.4-1.1L3 12.4A4 4 0 0 1 7 8Z M8 10.5v3 M6.5 12h3 M15.5 11h.01 M17 13h.01",
        "film" to "M4 10h16v9a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1Z M4 10l-.5-3.2a1 1 0 0 1 .8-1.1l13.8-2.4a1 1 0 0 1 1.2.8L19.7 7 M8.3 5.2l2.4 3.6 M13.4 4.3l2.4 3.6",
        "suitcase" to "M5 7h14a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1Z M9 7V5a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2 M9 7v13 M15 7v13",
        "disc" to "M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0Z M9.5 12a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0Z",
        "dumbbell" to "M6.5 7v10 M17.5 7v10 M3.5 9.5v5 M20.5 9.5v5 M6.5 12h11",
        "palette" to "M12 3a9 9 0 0 0 0 18c1.4 0 2-1 1.5-2.2-.5-1.3.3-2.3 1.7-2.3H18a3 3 0 0 0 3-3C21 7 17 3 12 3Z M7.5 11.5h.01 M9.5 7.5h.01 M14.5 7.5h.01",
        "pill" to "M4.6 12.4l7.8-7.8a4.24 4.24 0 0 1 6 6l-7.8 7.8a4.24 4.24 0 0 1-6-6Z M8.5 8.5l6 6",
        "medical" to "M9 4h6v5h5v6h-5v5H9v-5H4V9h5Z",
        "repeat" to "M4 11V9a3 3 0 0 1 3-3h12 M16 3l3 3-3 3 M20 13v2a3 3 0 0 1-3 3H5 M8 21l-3-3 3-3",
        "robot" to "M6 8h12a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2Z M12 8V5 M12 3.5h.01 M9 12.5v1 M15 12.5v1 M10 16h4",
        "tv" to "M4 7h16a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1Z M8 3l4 4 4-4 M10.5 10.5v5l4-2.5Z",
        "cloud" to "M7 18.5a4.5 4.5 0 0 1-.6-9A6 6 0 0 1 18 10a4.3 4.3 0 0 1-.5 8.5Z",
        "news" to "M5 4h11v15a2 2 0 0 0 2 2H6a2 2 0 0 1-2-2V5a1 1 0 0 1 1-1Z M16 8h3v11a2 2 0 0 1-2 2 M8 8h5 M8 12h5 M8 16h3",
        "cap" to "M2.5 9.5L12 5l9.5 4.5L12 14Z M6.5 11.5V16c1.5 1.5 3.5 2.5 5.5 2.5s4-1 5.5-2.5v-4.5 M21.5 9.5V15",
        "book" to "M3.5 5a1 1 0 0 1 1-1H10a2 2 0 0 1 2 2v14a2 2 0 0 0-2-2H3.5Z M20.5 5a1 1 0 0 0-1-1H14a2 2 0 0 0-2 2v14a2 2 0 0 1 2-2h6.5Z",
        "gift" to "M4 9h16v3H4Z M5 12v8h14v-8 M12 9v11 M12 9c-1-3-5-4-5-1.5S10 9 12 9Zm0 0c1-3 5-4 5-1.5S14 9 12 9Z",
        "envelope" to "M5.5 3h13v18h-13Z M5.5 7.5c2.3 2 4.3 3 6.5 3s4.2-1 6.5-3 M10.4 11a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0 -3.2 0Z",
        "cheers" to "M4.5 4h5.5l-.4 4.6a2.35 2.35 0 0 1-4.7 0Z M7.25 11V19 M5.2 19.5h4.1 M14 4h5.5l-.4 4.6a2.35 2.35 0 0 1-4.7 0Z M16.75 11V19 M14.7 19.5h4.1",
        "bank" to "M3 9.5L12 4l9 5.5Z M5.5 10.5v7 M9.8 10.5v7 M14.2 10.5v7 M18.5 10.5v7 M3 20h18",
        "receipt" to "M6 3h12v18l-3-2-3 2-3-2-3 2Z M9 8h6 M9 12h6",
        "trend" to "M3 17l6-6 4 4 8-8 M15 7h6v6",
        "percent" to "M6 3h8.5L19 7.5V21H6Z M14.5 3v4.5H19 M9.5 17.5l5-6 M9.8 11.8h.01 M14.2 17.2h.01",
        "box" to "M3.5 7.5L12 3l8.5 4.5v9L12 21l-8.5-4.5Z M3.5 7.5L12 12l8.5-4.5 M12 12v9",
        "briefcase" to "M4 8h16a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1Z M9 8V6a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2 M3 13h18",
        "star" to "M12 3.5l2.6 5.3 5.9.9-4.3 4.1 1 5.8L12 16.8l-5.2 2.8 1-5.8-4.3-4.1 5.9-.9Z",
        "undo" to "M9 5L4 10l5 5 M4 10h10a5 5 0 0 1 0 10h-3",
        "transfer" to "M4 8h15 M15 4l4 4-4 4 M20 16H5 M9 12l-4 4 4 4",
        "coins" to "M5 7c0-1.7 3.1-3 7-3s7 1.3 7 3-3.1 3-7 3-7-1.3-7-3Z M5 7v5c0 1.7 3.1 3 7 3s7-1.3 7-3V7 M5 12v5c0 1.7 3.1 3 7 3s7-1.3 7-3v-5",
        "recycle" to "M6.5 8A7 7 0 0 1 19 10.5 M19 4.5v6h-6 M17.5 16A7 7 0 0 1 5 13.5 M5 19.5v-6h6",
        "scale" to "M12 4v16 M7 20h10 M5 7h14 M5 7l-2.5 6a2.5 2.5 0 0 0 5 0Z M19 7l-2.5 6a2.5 2.5 0 0 0 5 0Z",
        "card" to "M6 6h12a3 3 0 0 1 3 3v7a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V9a3 3 0 0 1 3-3Z M3 10h18 M16 15h2",
    )

    /** 分类编辑里可选的图标（按上面的顺序） */
    val keys: List<String> get() = paths.keys.toList()

    private val cache = HashMap<String, ImageVector>()

    fun get(key: String): ImageVector? {
        cache[key]?.let { return it }
        val d = paths[key] ?: return null
        return ImageVector.Builder("cat-$key", 24.dp, 24.dp, 24f, 24f)
            .addPath(
                pathData = addPathNodes(d),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
            .also { cache[key] = it }
    }

    /** Category.icon 里存的是不是线条图标，是的话返回名字 */
    fun keyOf(icon: String?): String? = icon?.takeIf { it.startsWith("@") }?.drop(1)?.takeIf { it in paths }
}
