package com.example.ocr

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Fast on-device bitmap enhancement pipeline for OCR on blurry, small, low-contrast,
 * or dark-mode mobile screens.
 */
object OcrImageEnhancer {

    data class ScreenLumaStats(
        val meanLuma: Int,
        val isDarkBackground: Boolean
    )

    fun analyzeBrightness(bmp: Bitmap): ScreenLumaStats {
        val w = bmp.width.coerceAtLeast(1)
        val h = bmp.height.coerceAtLeast(1)
        val stepX = (w / 16).coerceAtLeast(1)
        val stepY = (h / 20).coerceAtLeast(1)
        var sum = 0L
        var count = 0
        var y = stepY / 2
        while (y < h) {
            var x = stepX / 2
            while (x < w) {
                val px = bmp.getPixel(x, y)
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                sum += (r * 77 + g * 150 + b * 29) ushr 8
                count++
                x += stepX
            }
            y += stepY
        }
        val mean = if (count > 0) (sum / count).toInt() else 255
        return ScreenLumaStats(
            meanLuma = mean,
            isDarkBackground = mean < 118
        )
    }

    /**
     * Upscales small/blurry text, normalizes dark-mode screens to dark-on-light,
     * stretches washed-out contrast, and applies a 3x3 unsharp-mask edge boost.
     */
    fun enhanceForBlurryText(
        src: Bitmap,
        minWidthForSharpness: Int = 1080,
        maxDimension: Int = 1600,
        sharpenStrength: Float = 1.45f,
        contrastStretch: Boolean = true,
        invertIfDark: Boolean = true
    ): Bitmap {
        val srcW = src.width.coerceAtLeast(1)
        val srcH = src.height.coerceAtLeast(1)
        val maxSide = max(srcW, srcH)

        val scale = when {
            srcW < minWidthForSharpness -> {
                val desired = minWidthForSharpness.toFloat() / srcW.toFloat()
                val cappedByMax = maxDimension.toFloat() / maxSide.toFloat()
                min(desired, cappedByMax).coerceIn(1.0f, 2.2f)
            }
            maxSide > maxDimension -> maxDimension.toFloat() / maxSide.toFloat()
            else -> 1.0f
        }

        val targetW = (srcW * scale).roundToInt().coerceAtLeast(1)
        val targetH = (srcH * scale).roundToInt().coerceAtLeast(1)

        val working = if (targetW != srcW || targetH != srcH || src.config != Bitmap.Config.ARGB_8888) {
            val scaled = Bitmap.createScaledBitmap(src, targetW, targetH, true)
            if (scaled.config == Bitmap.Config.ARGB_8888) {
                scaled
            } else {
                scaled.copy(Bitmap.Config.ARGB_8888, true).also {
                    if (scaled !== src && !scaled.isRecycled) scaled.recycle()
                }
            }
        } else {
            src.copy(Bitmap.Config.ARGB_8888, true)
        }

        val w = working.width
        val h = working.height
        val total = w * h
        val pixels = IntArray(total)
        working.getPixels(pixels, 0, w, 0, 0, w, h)

        val isDark = invertIfDark && analyzeBrightness(working).isDarkBackground
        val luma = IntArray(total)
        val hist = IntArray(256)

        for (i in 0 until total) {
            val px = pixels[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            var yVal = (r * 77 + g * 150 + b * 29) ushr 8
            if (isDark) yVal = 255 - yVal
            luma[i] = yVal
            hist[yVal]++
        }

        // Contrast auto-levels using [2nd..98th] percentile to restore faint/foggy text
        if (contrastStretch && total > 64) {
            val lowTarget = (total * 0.02f).toInt()
            val highTarget = (total * 0.98f).toInt()
            var acc = 0
            var low = 0
            for (v in 0..255) {
                acc += hist[v]
                if (acc >= lowTarget) {
                    low = v
                    break
                }
            }
            acc = 0
            var high = 255
            for (v in 0..255) {
                acc += hist[v]
                if (acc >= highTarget) {
                    high = v
                    break
                }
            }
            val span = (high - low).coerceAtLeast(24)
            if (low > 6 || high < 248) {
                for (i in 0 until total) {
                    luma[i] = (((luma[i] - low) * 255) / span).coerceIn(0, 255)
                }
            }
        }

        // Apply unsharp mask edge restoration on luma for blurry/soft strokes
        if (sharpenStrength > 0f && w >= 3 && h >= 3) {
            val outPixels = IntArray(total)
            // Keep edge rows as contrast-normalized grayscale
            for (x in 0 until w) {
                val topY = luma[x]
                outPixels[x] = (0xFF shl 24) or (topY shl 16) or (topY shl 8) or topY
                val botIdx = (h - 1) * w + x
                val botY = luma[botIdx]
                outPixels[botIdx] = (0xFF shl 24) or (botY shl 16) or (botY shl 8) or botY
            }
            for (y in 1 until h - 1) {
                val rowOff = y * w
                val leftY = luma[rowOff]
                outPixels[rowOff] = (0xFF shl 24) or (leftY shl 16) or (leftY shl 8) or leftY
                val rightIdx = rowOff + w - 1
                val rightY = luma[rightIdx]
                outPixels[rightIdx] = (0xFF shl 24) or (rightY shl 16) or (rightY shl 8) or rightY

                for (x in 1 until w - 1) {
                    val idx = rowOff + x
                    val center = luma[idx]
                    val avg4 = (luma[idx - 1] + luma[idx + 1] + luma[idx - w] + luma[idx + w]) shr 2
                    val sharp = (center + ((center - avg4) * sharpenStrength)).roundToInt().coerceIn(0, 255)
                    outPixels[idx] = (0xFF shl 24) or (sharp shl 16) or (sharp shl 8) or sharp
                }
            }
            working.setPixels(outPixels, 0, w, 0, 0, w, h)
        } else {
            for (i in 0 until total) {
                val yVal = luma[i]
                pixels[i] = (0xFF shl 24) or (yVal shl 16) or (yVal shl 8) or yVal
            }
            working.setPixels(pixels, 0, w, 0, 0, w, h)
        }

        return working
    }

    /**
     * Local adaptive thresholding using an integral image window for severely blurry,
     * uneven-lit, or gradient-background Bangla/English text.
     */
    fun enhanceAdaptiveBinarized(
        src: Bitmap,
        minWidthForSharpness: Int = 1120,
        maxDimension: Int = 1600
    ): Bitmap {
        val pre = enhanceForBlurryText(
            src = src,
            minWidthForSharpness = minWidthForSharpness,
            maxDimension = maxDimension,
            sharpenStrength = 1.65f,
            contrastStretch = true,
            invertIfDark = true
        )
        val w = pre.width
        val h = pre.height
        val total = w * h
        val pixels = IntArray(total)
        pre.getPixels(pixels, 0, w, 0, 0, w, h)

        val stride = w + 1
        val integral = LongArray(stride * (h + 1))
        for (y in 0 until h) {
            var rowSum = 0L
            val pRow = y * w
            val iRow = (y + 1) * stride
            val prevIRow = y * stride
            for (x in 0 until w) {
                val v = pixels[pRow + x] and 0xFF
                rowSum += v
                integral[iRow + x + 1] = integral[prevIRow + x + 1] + rowSum
            }
        }

        val radius = max(7, min(w, h) / 48)
        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h - 1, y + radius)
            val pRow = y * w
            val iTop = y0 * stride
            val iBot = (y1 + 1) * stride
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius) + 1
                val area = (x1 - x0) * (y1 - y0 + 1)
                val sum = integral[iBot + x1] - integral[iTop + x1] - integral[iBot + x0] + integral[iTop + x0]
                val localMean = (sum / area).toInt()
                val valPx = pixels[pRow + x] and 0xFF
                // Soft binarization keeps anti-aliased strokes crisp without jagged holes
                val out = when {
                    valPx < localMean - 14 -> 0
                    valPx > localMean - 3 -> 255
                    else -> ((valPx - (localMean - 14)) * 23).coerceIn(0, 255)
                }
                pixels[pRow + x] = (0xFF shl 24) or (out shl 16) or (out shl 8) or out
            }
        }
        pre.setPixels(pixels, 0, w, 0, 0, w, h)
        return pre
    }
}
