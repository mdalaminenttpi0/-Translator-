package com.example.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import com.example.bijoy.BijoyConverter
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.FileOutputStream

data class BengaliOcrBlock(
    val text: String,
    val normalizedBounds: RectF,
    val confidence: Float
)

/**
 * Offline on-device Bengali script OCR engine powered by Tesseract LSTM (ben.traineddata).
 * Automatically adapts dark-mode screens (white-on-dark) for high-accuracy Bangla recognition.
 */
class BengaliOcrEngine(private val context: Context) {

    private val lock = Any()
    private var tessApi: TessBaseAPI? = null
    private var initialized = false

    private fun ensureInitialized(): TessBaseAPI? {
        if (initialized && tessApi != null) return tessApi
        val tessDir = File(context.filesDir, "tesseract")
        val tessDataDir = File(tessDir, "tessdata")
        if (!tessDataDir.exists()) {
            tessDataDir.mkdirs()
        }
        val trainedFile = File(tessDataDir, "ben.traineddata")
        if (!trainedFile.exists() || trainedFile.length() < 100_000L) {
            runCatching {
                context.assets.open("tessdata/ben.traineddata").use { input ->
                    FileOutputStream(trainedFile).use { output ->
                        input.copyTo(output)
                    }
                }
            }.onFailure {
                return null
            }
        }
        return runCatching {
            TessBaseAPI().apply {
                val ok = init(tessDir.absolutePath, "ben", TessBaseAPI.OEM_LSTM_ONLY)
                if (!ok) {
                    recycle()
                    return null
                }
                setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
                tessApi = this
                initialized = true
            }
        }.getOrNull()
    }

    fun recognizeBengaliBlocks(sourceBitmap: Bitmap): List<BengaliOcrBlock> {
        synchronized(lock) {
            val api = ensureInitialized() ?: return emptyList()
            val prepared = prepareBitmapForTesseract(sourceBitmap)
            val prepW = prepared.width.coerceAtLeast(1)
            val prepH = prepared.height.coerceAtLeast(1)
            val results = mutableListOf<BengaliOcrBlock>()

            try {
                api.setImage(prepared)
                // Trigger recognition & layout analysis
                val fullText = api.getUTF8Text().orEmpty()
                if (fullText.isBlank() || !BijoyConverter.containsBengaliUnicode(fullText)) {
                    return emptyList()
                }

                val iterator = api.getResultIterator() ?: return emptyList()
                try {
                    iterator.begin()
                    val level = TessBaseAPI.PageIteratorLevel.RIL_PARA
                    do {
                        val raw = iterator.getUTF8Text(level)?.trim().orEmpty()
                        val conf = iterator.confidence(level)
                        if (raw.isNotEmpty() && conf >= 35f && BijoyConverter.containsBengaliUnicode(raw)) {
                            val clean = cleanBengaliOcrText(raw)
                            if (clean.length >= 2 && BijoyConverter.containsBengaliUnicode(clean)) {
                                val box = iterator.getBoundingRect(level)
                                if (box != null && box.width() > 4 && box.height() > 4) {
                                    results.add(
                                        BengaliOcrBlock(
                                            text = clean,
                                            normalizedBounds = RectF(
                                                (box.left.toFloat() / prepW).coerceIn(0f, 1f),
                                                (box.top.toFloat() / prepH).coerceIn(0f, 1f),
                                                (box.right.toFloat() / prepW).coerceIn(0f, 1f),
                                                (box.bottom.toFloat() / prepH).coerceIn(0f, 1f)
                                            ),
                                            confidence = conf
                                        )
                                    )
                                }
                            }
                        }
                    } while (iterator.next(level))
                } finally {
                    runCatching { iterator.delete() }
                }
            } catch (_: Throwable) {
                // Keep OCR resilient on malformed/empty bitmaps
            } finally {
                runCatching { api.clear() }
                if (prepared !== sourceBitmap && !prepared.isRecycled) {
                    prepared.recycle()
                }
            }
            return results
        }
    }

    private fun cleanBengaliOcrText(raw: String): String {
        return raw
            .replace(Regex("[\\u0000-\\u0009\\u000B-\\u001F]"), " ")
            .replace(Regex("\\s*\n\\s*"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    private fun prepareBitmapForTesseract(src: Bitmap): Bitmap {
        val w = src.width.coerceAtLeast(1)
        val h = src.height.coerceAtLeast(1)
        val targetW: Int
        val targetH: Int
        when {
            w > 960 -> {
                val scale = 960f / w.toFloat()
                targetW = 960
                targetH = (h * scale).toInt().coerceAtLeast(1)
            }
            w < 460 -> {
                val scale = (720f / w.toFloat()).coerceAtMost(2.2f)
                targetW = (w * scale).toInt().coerceAtLeast(1)
                targetH = (h * scale).toInt().coerceAtLeast(1)
            }
            else -> {
                targetW = w
                targetH = h
            }
        }

        val scaled = if (targetW != w || targetH != h || src.config != Bitmap.Config.ARGB_8888) {
            Bitmap.createScaledBitmap(src, targetW, targetH, true).let {
                if (it.config == Bitmap.Config.ARGB_8888) it
                else it.copy(Bitmap.Config.ARGB_8888, false).also { copied ->
                    if (it !== src && !it.isRecycled) it.recycle()
                }
            }
        } else {
            src
        }

        // Sample brightness to detect dark-mode UI (white text on dark background) and invert to dark-on-light
        val isDarkScreen = isMostlyDark(scaled)
        if (!isDarkScreen) return scaled

        val inverted = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(inverted)
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(
                ColorMatrix(
                    floatArrayOf(
                        -1f, 0f, 0f, 0f, 255f,
                        0f, -1f, 0f, 0f, 255f,
                        0f, 0f, -1f, 0f, 255f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        canvas.drawBitmap(scaled, 0f, 0f, paint)
        if (scaled !== src && !scaled.isRecycled) {
            scaled.recycle()
        }
        return inverted
    }

    private fun isMostlyDark(bmp: Bitmap): Boolean {
        val stepX = (bmp.width / 12).coerceAtLeast(1)
        val stepY = (bmp.height / 16).coerceAtLeast(1)
        var sum = 0L
        var count = 0
        var y = stepY / 2
        while (y < bmp.height) {
            var x = stepX / 2
            while (x < bmp.width) {
                val px = bmp.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                sum += (r * 30 + g * 59 + b * 11) / 100
                count++
                x += stepX
            }
            y += stepY
        }
        return count > 0 && (sum / count) < 115
    }

    fun release() {
        synchronized(lock) {
            runCatching { tessApi?.recycle() }
            tessApi = null
            initialized = false
        }
    }
}
