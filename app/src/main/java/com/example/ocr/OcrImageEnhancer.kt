package com.example.ocr

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Digital multi-stage image enhancement pipeline for reading blurry, out-of-focus,
 * low-resolution, faint, or mixed light/dark-mode screen text.
 *
 * Stages:
 * 1. Adaptive high-resolution upscaling (up to 2048px)
 * 2. Auto dark-mode polarity detection & explicit opposite-polarity inversion
 * 3. Percentile contrast auto-levels + subtle S-curve tonal expansion
 * 4. Separable 5x5 Gaussian unsharp mask with noise-floor coring (restores blurry strokes)
 * 5. Integral-image Sauvola local-variance adaptive binarization (preserves thin Bengali matras)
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
            isDarkBackground = mean < 120
        )
    }

    /**
     * Digital upscale + polarity normalization + contrast auto-levels + 5x5 Gaussian unsharp mask.
     * Supports [forceInvertPolarity] to rescue white-on-dark cards inside predominantly light screens (or vice versa).
     */
    fun enhanceForBlurryText(
        src: Bitmap,
        minWidthForSharpness: Int = 1360,
        maxDimension: Int = 2048,
        sharpenStrength: Float = 1.6f,
        contrastStretch: Boolean = true,
        invertIfDark: Boolean = true,
        forceInvertPolarity: Boolean? = null
    ): Bitmap {
        val working = createUpscaledArgbCopy(src, minWidthForSharpness, maxDimension)
        val w = working.width
        val h = working.height
        val total = w * h
        val pixels = IntArray(total)
        working.getPixels(pixels, 0, w, 0, 0, w, h)

        val shouldInvert = forceInvertPolarity ?: (invertIfDark && analyzeBrightness(working).isDarkBackground)
        val luma = IntArray(total)
        val hist = IntArray(256)

        for (i in 0 until total) {
            val px = pixels[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            var yVal = (r * 77 + g * 150 + b * 29) ushr 8
            if (shouldInvert) yVal = 255 - yVal
            luma[i] = yVal
            hist[yVal]++
        }

        // Percentile auto-levels [2%..98%] + gentle mid-tone contrast expansion
        if (contrastStretch && total > 64) {
            applyPercentileContrastLevels(luma, hist, total)
        }

        // Separable 5x5 Gaussian unsharp mask with noise coring to crisp blurry edges without speckling
        if (sharpenStrength > 0f && w >= 5 && h >= 5) {
            val blurred = gaussianBlur5x5(luma, w, h)
            val coringThreshold = 3
            for (i in 0 until total) {
                val c = luma[i]
                val detail = c - blurred[i]
                val boosted = if (abs(detail) > coringThreshold) {
                    (c + (detail * sharpenStrength)).roundToInt().coerceIn(0, 255)
                } else {
                    c
                }
                pixels[i] = (0xFF shl 24) or (boosted shl 16) or (boosted shl 8) or boosted
            }
            working.setPixels(pixels, 0, w, 0, 0, w, h)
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
     * Digital Sauvola adaptive binarization using dual integral images (sum & squared sum)
     * after 5x5 Gaussian unsharp masking. Recovers severely blurry, gradient-lit, or faint text
     * while preserving delicate Bengali matra and vowel diacritics.
     */
    fun enhanceAdaptiveBinarized(
        src: Bitmap,
        minWidthForSharpness: Int = 1440,
        maxDimension: Int = 2048,
        forceInvertPolarity: Boolean? = null
    ): Bitmap {
        val pre = enhanceForBlurryText(
            src = src,
            minWidthForSharpness = minWidthForSharpness,
            maxDimension = maxDimension,
            sharpenStrength = 1.75f,
            contrastStretch = true,
            invertIfDark = true,
            forceInvertPolarity = forceInvertPolarity
        )
        val w = pre.width
        val h = pre.height
        val total = w * h
        val pixels = IntArray(total)
        pre.getPixels(pixels, 0, w, 0, 0, w, h)

        val stride = w + 1
        val integralSum = LongArray(stride * (h + 1))
        val integralSq = LongArray(stride * (h + 1))

        for (y in 0 until h) {
            var rowSum = 0L
            var rowSq = 0L
            val pRow = y * w
            val iRow = (y + 1) * stride
            val prevIRow = y * stride
            for (x in 0 until w) {
                val v = (pixels[pRow + x] and 0xFF).toLong()
                rowSum += v
                rowSq += v * v
                integralSum[iRow + x + 1] = integralSum[prevIRow + x + 1] + rowSum
                integralSq[iRow + x + 1] = integralSq[prevIRow + x + 1] + rowSq
            }
        }

        val radius = max(9, min(w, h) / 42)
        val kSauvola = 0.22
        val dynamicRange = 128.0

        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h - 1, y + radius)
            val pRow = y * w
            val iTop = y0 * stride
            val iBot = (y1 + 1) * stride
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius) + 1
                val area = ((x1 - x0) * (y1 - y0 + 1)).toDouble()

                val sum = (integralSum[iBot + x1] - integralSum[iTop + x1] - integralSum[iBot + x0] + integralSum[iTop + x0]).toDouble()
                val sqSum = (integralSq[iBot + x1] - integralSq[iTop + x1] - integralSq[iBot + x0] + integralSq[iTop + x0]).toDouble()

                val mean = sum / area
                val variance = max(0.0, (sqSum / area) - (mean * mean))
                val stdDev = sqrt(variance)
                val threshold = max(12.0, mean * (1.0 + kSauvola * ((stdDev / dynamicRange) - 1.0)))

                val pxVal = (pixels[pRow + x] and 0xFF).toDouble()
                // Smooth soft-ramp binarization preserves anti-aliased thin glyph edges cleanly
                val lowCut = threshold - 8.0
                val highCut = threshold + 4.0
                val out = when {
                    pxVal <= lowCut -> 0
                    pxVal >= highCut -> 255
                    else -> (((pxVal - lowCut) / (highCut - lowCut)) * 255.0).roundToInt().coerceIn(0, 255)
                }
                pixels[pRow + x] = (0xFF shl 24) or (out shl 16) or (out shl 8) or out
            }
        }
        pre.setPixels(pixels, 0, w, 0, 0, w, h)
        return pre
    }

    private fun createUpscaledArgbCopy(
        src: Bitmap,
        minWidthForSharpness: Int,
        maxDimension: Int
    ): Bitmap {
        val srcW = src.width.coerceAtLeast(1)
        val srcH = src.height.coerceAtLeast(1)
        val maxSide = max(srcW, srcH)

        val scale = when {
            srcW < minWidthForSharpness -> {
                val desired = minWidthForSharpness.toFloat() / srcW.toFloat()
                val cappedByMax = maxDimension.toFloat() / maxSide.toFloat()
                min(desired, cappedByMax).coerceIn(1.0f, 2.5f)
            }
            maxSide > maxDimension -> maxDimension.toFloat() / maxSide.toFloat()
            else -> 1.0f
        }

        val targetW = (srcW * scale).roundToInt().coerceAtLeast(1)
        val targetH = (srcH * scale).roundToInt().coerceAtLeast(1)

        return if (targetW != srcW || targetH != srcH || src.config != Bitmap.Config.ARGB_8888) {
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
    }

    private fun applyPercentileContrastLevels(luma: IntArray, hist: IntArray, total: Int) {
        val lowTarget = max(1, (total * 0.005f).toInt())
        val highTarget = max(lowTarget + 1, (total * 0.995f).toInt())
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
        if (high - low < 28) {
            val minV = (0..255).firstOrNull { hist[it] > 0 } ?: 0
            val maxV = (255 downTo 0).firstOrNull { hist[it] > 0 } ?: 255
            low = minV
            high = maxV
        }
        val span = high - low
        if (span >= 24 && (low > 4 || high < 250)) {
            for (i in 0 until total) {
                val norm = (((luma[i] - low) * 255) / span).coerceIn(0, 255)
                luma[i] = norm
            }
        }
    }

    /**
     * Fast separable 5x5 Gaussian blur ([1, 4, 6, 4, 1] / 16) for multi-scale unsharp masking.
     */
    private fun gaussianBlur5x5(src: IntArray, w: Int, h: Int): IntArray {
        val temp = IntArray(w * h)
        val dst = IntArray(w * h)

        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val xm2 = src[row + max(0, x - 2)]
                val xm1 = src[row + max(0, x - 1)]
                val x0 = src[row + x]
                val xp1 = src[row + min(w - 1, x + 1)]
                val xp2 = src[row + min(w - 1, x + 2)]
                temp[row + x] = (xm2 + (xm1 shl 2) + (x0 * 6) + (xp1 shl 2) + xp2) shr 4
            }
        }

        // Vertical pass
        for (y in 0 until h) {
            val ym2 = max(0, y - 2) * w
            val ym1 = max(0, y - 1) * w
            val y0 = y * w
            val yp1 = min(h - 1, y + 1) * w
            val yp2 = min(h - 1, y + 2) * w
            for (x in 0 until w) {
                val sum = temp[ym2 + x] + (temp[ym1 + x] shl 2) + (temp[y0 + x] * 6) + (temp[yp1 + x] shl 2) + temp[yp2 + x]
                dst[y0 + x] = sum shr 4
            }
        }
        return dst
    }
}
