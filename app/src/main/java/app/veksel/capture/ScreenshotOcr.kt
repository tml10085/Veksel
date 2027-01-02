package app.veksel.capture

import app.veksel.tr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.provider.OpenableColumns
import app.veksel.core.ScreenshotParser
import android.net.Uri
import app.veksel.core.OcrLine
import app.veksel.core.OcrPage
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 本机离线中文 OCR（ML Kit 中文模型打包在 APK 里，不用 Google Play 服务，不联网）。
 * 图片只在内存里识别，不存盘；识别出的文字也不存，除非用户点「复制为样本」。
 *
 * 账单长截图很高（上万像素），整张丢给 ML Kit 会被缩小、字太小认不出：
 * 按 [TILE] 高度切块、上下各重叠一点分别识别，再按块拼回原坐标。
 */
object ScreenshotOcr {
    private const val MAX_WIDTH = 1440
    private const val TILE = 2400
    private const val OVERLAP = 240

    private val recognizer by lazy { TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) }

    suspend fun read(context: Context, uri: Uri): OcrPage {
        val bitmap = withContext(Dispatchers.IO) { decode(context, uri) }
        val hint = withContext(Dispatchers.IO) { ScreenshotParser.sourceFromFileName(displayName(context, uri)) }
        try {
            if (bitmap.height <= TILE + OVERLAP) {
                return OcrPage(bitmap.width, bitmap.height, recognize(bitmap, 0), hint)
            }
            val lines = mutableListOf<OcrLine>()
            var start = 0
            while (start < bitmap.height) {
                val end = minOf(bitmap.height, start + TILE)
                val tileTop = maxOf(0, start - OVERLAP)
                val tileBottom = minOf(bitmap.height, end + OVERLAP)
                val tile = Bitmap.createBitmap(bitmap, 0, tileTop, bitmap.width, tileBottom - tileTop)
                try {
                    // 每块只收中心落在 [start, end) 里的行，重叠部分不会收两遍
                    lines += recognize(tile, tileTop).filter { it.centerY in start until end }
                } finally {
                    if (tile !== bitmap) tile.recycle()
                }
                start = end
            }
            return OcrPage(bitmap.width, bitmap.height, lines, hint)
        } finally {
            bitmap.recycle()
        }
    }

    /** 分享进来的图片的文件名（只用来看包名，不存） */
    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment

    private suspend fun recognize(bitmap: Bitmap, offsetY: Int): List<OcrLine> {
        val text = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
        return text.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                val r = line.boundingBox ?: return@mapNotNull null
                OcrLine(line.text, r.left, r.top + offsetY, r.right, r.bottom + offsetY)
            }
        }
    }

    /** 宽度缩到 [MAX_WIDTH] 以内（手机截图一般 1080～1440，不用缩）；BitmapFactory 打不开的（HEIF 等）再用 ImageDecoder 试一次 */
    private fun decode(context: Context, uri: Uri): Bitmap {
        val first = runCatching { decodeWithFactory(context, uri) }
        first.getOrNull()?.let { return it }
        if (Build.VERSION.SDK_INT >= 28) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    var sample = 1
                    while (info.size.width / sample > MAX_WIDTH) sample *= 2
                    if (sample > 1) decoder.setTargetSampleSize(sample)
                }
            }.getOrNull()?.let { return it }
        }
        throw first.exceptionOrNull() ?: IllegalStateException(tr("打不开这张图片", "Can't open this image"))
    }

    private fun decodeWithFactory(context: Context, uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error(tr("打不开这张图片（读不出尺寸）", "Can't open this image (no size)"))
        var sample = 1
        while (bounds.outWidth / sample > MAX_WIDTH) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error(tr("打不开这张图片", "Can't open this image"))
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }
}
