package app.veksel.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 用 samples/screenshots/<来源>/ 下真实截图的 OCR 结果（app 里「复制识别结果为样本」得到，数字已打码）
 * 测试 [ScreenshotParser]。格式见 samples/README.md。
 */
class ScreenshotSamplesTest {
    @Serializable
    data class Page(val width: Int, val height: Int, val lines: List<Line>)

    @Serializable
    data class Line(val text: String, val box: List<Int>)

    @Serializable
    data class Expect(
        val direction: Direction = Direction.EXPENSE,
        val amount: String,
        val currency: String? = null,
        val merchant: String? = null,
        val occurredAt: String? = null,
    )

    @Serializable
    data class Sample(
        val type: String,
        val source: String,
        /** 截图文件名里看出的来源（app 复制样本时写上） */
        val appHint: String? = null,
        val pages: List<Page>,
        val expect: List<Expect>,
        val note: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val root = File(System.getProperty("veksel.repoRoot") ?: "..")
    private val today = LocalDate.of(2027, 1, 1)

    private fun samples(): List<Pair<File, Sample>> =
        File(root, "samples/screenshots").walkTopDown()
            .filter { it.isFile && it.extension == "json" }
            .sortedBy { it.path }
            .map { it to json.decodeFromString(Sample.serializer(), it.readText()) }
            .toList()

    @Test fun allSamples() {
        val all = samples()
        assertTrue("samples/screenshots 下没有样本", all.isNotEmpty())
        for ((file, sample) in all) {
            val name = file.relativeTo(root).path
            val found = sample.pages.flatMap { p ->
                ScreenshotParser.parse(
                    OcrPage(p.width, p.height, p.lines.map { OcrLine(it.text, it.box[0], it.box[1], it.box[2], it.box[3]) }, sample.appHint),
                    today,
                )
            }
            assertEquals("$name：笔数", sample.expect.size, found.size)
            sample.expect.zip(found).forEach { (e, tx) ->
                assertEquals("$name：方向", e.direction, tx.direction)
                assertEquals("$name：金额", BigDecimal(e.amount), tx.amount)
                e.currency?.let { assertEquals("$name：币种", it, tx.currency) }
                assertEquals("$name：商户", e.merchant, tx.merchant)
                assertEquals("$name：时间", e.occurredAt?.let(LocalDateTime::parse), tx.occurredAt)
                if (sample.source != "unknown") assertEquals("$name：来源", sample.source, tx.sourceId)
            }
        }
    }
}
