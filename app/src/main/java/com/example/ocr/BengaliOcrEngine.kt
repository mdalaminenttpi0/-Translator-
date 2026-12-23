package com.example.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import com.example.bijoy.BijoyConverter
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class BengaliOcrBlock(
    val text: String,
    val normalizedBounds: RectF,
    val confidence: Float
)

/**
 * Offline on-device Bengali script OCR engine powered by Tesseract LSTM (ben.traineddata).
 * Features multi-pass contrast stretching, unsharp-mask deblurring, dark-mode inversion,
 * adaptive local binarization rescue for blurry/faint text, and tight line-to-paragraph grouping.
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

    fun recognizeBengaliBlocks(
        sourceBitmap: Bitmap,
        aggressiveBlurRescue: Boolean = false
    ): List<BengaliOcrBlock> {
        synchronized(lock) {
            val api = ensureInitialized() ?: return emptyList()

            // Pass 1: Crisp contrast-normalized + unsharp-masked + auto dark-mode inverted image
            val pass1Bitmap = OcrImageEnhancer.enhanceForBlurryText(
                src = sourceBitmap,
                minWidthForSharpness = 1120,
                maxDimension = 1480,
                sharpenStrength = 1.2f,
                contrastStretch = true,
                invertIfDark = true
            )
            val pass1Blocks = try {
                runTesseractLines(api, pass1Bitmap, minConfidence = 33f)
            } finally {
                if (pass1Bitmap !== sourceBitmap && !pass1Bitmap.isRecycled) {
                    pass1Bitmap.recycle()
                }
            }

            val avgConf = if (pass1Blocks.isNotEmpty()) {
                pass1Blocks.map { it.confidence }.average().toFloat()
            } else {
                0f
            }

            val needsBlurRescue = aggressiveBlurRescue || pass1Blocks.isEmpty() ||
                (pass1Blocks.size <= 2 && avgConf < 64f) ||
                avgConf < 54f

            val mergedLines = if (needsBlurRescue) {
                // Pass 2: Adaptive local binarization + strong sharpening for blurry/low-contrast screens
                val pass2Bitmap = OcrImageEnhancer.enhanceAdaptiveBinarized(
                    src = sourceBitmap,
                    minWidthForSharpness = 1200,
                    maxDimension = 1520
                )
                val pass2Blocks = try {
                    runTesseractLines(api, pass2Bitmap, minConfidence = 28f)
                } finally {
                    if (pass2Bitmap !== sourceBitmap && !pass2Bitmap.isRecycled) {
                        pass2Bitmap.recycle()
                    }
                }
                mergeLinePasses(pass1Blocks, pass2Blocks)
            } else {
                pass1Blocks
            }

            return groupLinesIntoCohesiveBlocks(mergedLines)
        }
    }

    private fun runTesseractLines(
        api: TessBaseAPI,
        bitmap: Bitmap,
        minConfidence: Float
    ): List<BengaliOcrBlock> {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val lines = mutableListOf<BengaliOcrBlock>()

        try {
            api.setImage(bitmap)
            val fullText = api.getUTF8Text().orEmpty()
            if (fullText.isBlank() || !BijoyConverter.containsBengaliUnicode(fullText)) {
                return emptyList()
            }

            val iterator = api.getResultIterator() ?: return emptyList()
            try {
                iterator.begin()
                val level = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
                do {
                    val raw = iterator.getUTF8Text(level)?.trim().orEmpty()
                    val conf = iterator.confidence(level)
                    if (raw.isNotEmpty() && conf >= minConfidence && BijoyConverter.containsBengaliUnicode(raw)) {
                        val clean = cleanBengaliOcrText(raw)
                        if (clean.length >= 2 && BijoyConverter.containsBengaliUnicode(clean)) {
                            val box = iterator.getBoundingRect(level)
                            if (box != null && box.width() > 4 && box.height() > 4) {
                                lines.add(
                                    BengaliOcrBlock(
                                        text = clean,
                                        normalizedBounds = RectF(
                                            (box.left.toFloat() / w).coerceIn(0f, 1f),
                                            (box.top.toFloat() / h).coerceIn(0f, 1f),
                                            (box.right.toFloat() / w).coerceIn(0f, 1f),
                                            (box.bottom.toFloat() / h).coerceIn(0f, 1f)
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
            // Resilient against malformed bitmaps
        } finally {
            runCatching { api.clear() }
        }
        return lines
    }

    private fun mergeLinePasses(
        primary: List<BengaliOcrBlock>,
        rescue: List<BengaliOcrBlock>
    ): List<BengaliOcrBlock> {
        if (primary.isEmpty()) return rescue
        if (rescue.isEmpty()) return primary

        val combined = primary.toMutableList()
        rescue.forEach { cand ->
            val matchIndex = combined.indexOfFirst { existing ->
                rectOverlapRatio(existing.normalizedBounds, cand.normalizedBounds) > 0.45f
            }
            if (matchIndex < 0) {
                combined.add(cand)
            } else {
                val existing = combined[matchIndex]
                val candBetter = cand.confidence > existing.confidence + 6f ||
                    (cand.text.length > existing.text.length + 3 && cand.confidence >= existing.confidence - 4f)
                if (candBetter) {
                    combined[matchIndex] = cand
                }
            }
        }
        return combined
    }

    /**
     * Groups tightly stacked Bengali lines belonging to the same paragraph so translations
     * stay grammatically fluent while bounding boxes align accurately to on-screen text.
     */
    private fun groupLinesIntoCohesiveBlocks(lines: List<BengaliOcrBlock>): List<BengaliOcrBlock> {
        if (lines.size <= 1) return lines
        val sorted = lines.sortedWith(compareBy({ it.normalizedBounds.top }, { it.normalizedBounds.left }))
        val grouped = mutableListOf<BengaliOcrBlock>()

        for (line in sorted) {
            val prev = grouped.lastOrNull()
            if (prev != null && shouldMergeLines(prev.normalizedBounds, line.normalizedBounds)) {
                val mergedRect = RectF(
                    min(prev.normalizedBounds.left, line.normalizedBounds.left),
                    min(prev.normalizedBounds.top, line.normalizedBounds.top),
                    max(prev.normalizedBounds.right, line.normalizedBounds.right),
                    max(prev.normalizedBounds.bottom, line.normalizedBounds.bottom)
                )
                grouped[grouped.lastIndex] = BengaliOcrBlock(
                    text = "${prev.text} ${line.text}".trim(),
                    normalizedBounds = mergedRect,
                    confidence = (prev.confidence + line.confidence) / 2f
                )
            } else {
                grouped.add(line)
            }
        }
        return grouped
    }

    private fun shouldMergeLines(a: RectF, b: RectF): Boolean {
        val gapY = b.top - a.bottom
        val maxH = max(a.height(), b.height()).coerceAtLeast(0.01f)
        val minH = min(a.height(), b.height()).coerceAtLeast(0.005f)
        if (gapY < -minH * 0.4f || gapY > maxH * 0.8f) return false
        if (maxH / minH > 1.55f) return false

        val horizOverlap = min(a.right, b.right) > max(a.left, b.left)
        val leftAligned = abs(a.left - b.left) < 0.12f
        val centerAligned = abs(a.centerX() - b.centerX()) < 0.14f
        return horizOverlap && (leftAligned || centerAligned)
    }

    private fun rectOverlapRatio(a: RectF, b: RectF): Float {
        val left = max(a.left, b.left)
        val top = max(a.top, b.top)
        val right = min(a.right, b.right)
        val bottom = min(a.bottom, b.bottom)
        if (right <= left || bottom <= top) return 0f
        val intersection = (right - left) * (bottom - top)
        val areaA = max(a.width() * a.height(), 0.0001f)
        val areaB = max(b.width() * b.height(), 0.0001f)
        return intersection / min(areaA, areaB)
    }

    private fun cleanBengaliOcrText(raw: String): String {
        return raw
            .replace(Regex("[\\u0000-\\u0009\\u000B-\\u001F]"), " ")
            .replace(Regex("\\s*\n\\s*"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    fun release() {
        synchronized(lock) {
            runCatching { tessApi?.recycle() }
            tessApi = null
            initialized = false
        }
    }
}
