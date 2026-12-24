package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.ocr.OcrImageEnhancer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OcrEnhancerRobolectricTest {

    @Test
    fun `enhanceForBlurryText upscales and boosts contrast of faint blurry strokes`() {
        val src = Bitmap.createBitmap(240, 120, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(src)
        canvas.drawColor(Color.rgb(210, 210, 210))
        val faintStrokePaint = Paint().apply {
            color = Color.rgb(155, 155, 155)
            strokeWidth = 6f
            style = Paint.Style.FILL_AND_STROKE
        }
        // Draw crisp & blurry stroke bars representing faint grey characters on light screen
        canvas.drawRect(24f, 40f, 96f, 52f, faintStrokePaint)
        canvas.drawRect(110f, 40f, 196f, 52f, faintStrokePaint)
        canvas.drawRect(36f, 68f, 180f, 80f, faintStrokePaint)

        val enhanced = OcrImageEnhancer.enhanceForBlurryText(
            src = src,
            minWidthForSharpness = 960,
            maxDimension = 1600,
            sharpenStrength = 1.65f,
            contrastStretch = true,
            invertIfDark = true
        )

        assertTrue("Expected blurry bitmap to be upscaled", enhanced.width >= 480)
        var minLuma = 255
        var maxLuma = 0
        for (y in 0 until enhanced.height step 2) {
            for (x in 0 until enhanced.width step 2) {
                val px = enhanced.getPixel(x, y)
                val yVal = px and 0xFF
                if (yVal < minLuma) minLuma = yVal
                if (yVal > maxLuma) maxLuma = yVal
            }
        }
        assertTrue("Expected faint grey strokes to sharpen below luma 40, was $minLuma", minLuma < 40)
        assertTrue("Expected light background to remain bright above luma 220, was $maxLuma", maxLuma > 220)
        src.recycle()
        enhanced.recycle()
    }

    @Test
    fun `enhanceAdaptiveBinarized inverts dark screen and supports explicit polarity`() {
        val darkBmp = Bitmap.createBitmap(300, 180, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(darkBmp)
        canvas.drawColor(Color.rgb(18, 22, 34))
        val whiteStrokePaint = Paint().apply {
            color = Color.rgb(220, 225, 235)
            style = Paint.Style.FILL
        }
        canvas.drawRect(30f, 60f, 240f, 78f, whiteStrokePaint)
        canvas.drawRect(30f, 100f, 210f, 118f, whiteStrokePaint)

        assertTrue(OcrImageEnhancer.analyzeBrightness(darkBmp).isDarkBackground)

        val binarized = OcrImageEnhancer.enhanceAdaptiveBinarized(
            src = darkBmp,
            minWidthForSharpness = 720,
            maxDimension = 1200,
            forceInvertPolarity = true
        )

        assertFalse(
            "Expected inverted Sauvola output to have bright background",
            OcrImageEnhancer.analyzeBrightness(binarized).isDarkBackground
        )

        val oppBinarized = OcrImageEnhancer.enhanceAdaptiveBinarized(
            src = darkBmp,
            minWidthForSharpness = 720,
            maxDimension = 1200,
            forceInvertPolarity = false
        )
        assertTrue(
            "Expected explicit non-inverted Sauvola pass to preserve dark background polarity",
            OcrImageEnhancer.analyzeBrightness(oppBinarized).isDarkBackground
        )

        darkBmp.recycle()
        binarized.recycle()
        oppBinarized.recycle()
    }
}
