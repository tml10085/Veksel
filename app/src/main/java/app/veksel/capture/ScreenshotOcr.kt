package app.veksel.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
        try {
            if (bitmap.height <= TILE + OVERLAP) {
                return OcrPage(bitmap.width, bitmap.height, recognize(bitmap, 0))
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
            return OcrPage(bitmap.width, bitmap.height, lines)
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun recognize(bitmap: Bitmap, offsetY: Int): List<OcrLine> {
        val text = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
        return text.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                val r = line.boundingBox ?: return@mapNotNull null
                OcrLine(line.text, r.left, r.top + offsetY, r.right, r.bottom + offsetY)
            }
        }
    }

    /** 宽度缩到 [MAX_WIDTH] 以内（手机截图一般 1080～1440，不用缩） */
    private fun decode(context: Context, uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("打不开这张图片")
        var sample = 1
        while (bounds.outWidth / sample > MAX_WIDTH) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("打不开这张图片")
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }
}
