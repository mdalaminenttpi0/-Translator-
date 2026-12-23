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
    fun `enhanceForBlurryText upscales and boosts contrast of faint blurry text`() {
        val src = Bitmap.createBitmap(240, 120, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(src)
        canvas.drawColor(Color.rgb(210, 210, 210))
        val faintTextPaint = Paint().apply {
            color = Color.rgb(155, 155, 155)
            textSize = 26f
            isAntiAlias = true
        }
        canvas.drawText("Blurry Sample", 18f, 68f, faintTextPaint)

        val enhanced = OcrImageEnhancer.enhanceForBlurryText(
            src = src,
            minWidthForSharpness = 720,
            maxDimension = 1200,
            sharpenStrength = 1.6f,
            contrastStretch = true,
            invertIfDark = true
        )

        assertTrue("Expected blurry bitmap to be upscaled", enhanced.width >= 480)
        // Contrast stretch should deepen the darkest strokes below 90 luma
        var minLuma = 255
        for (y in 0 until enhanced.height step 4) {
            for (x in 0 until enhanced.width step 4) {
                val px = enhanced.getPixel(x, y)
                val yVal = px and 0xFF
                if (yVal < minLuma) minLuma = yVal
            }
        }
        assertTrue("Expected faint grey strokes to sharpen below luma 90, was $minLuma", minLuma < 90)
        src.recycle()
        enhanced.recycle()
    }

    @Test
    fun `enhanceAdaptiveBinarized inverts dark screen and outputs crisp light background`() {
        val darkBmp = Bitmap.createBitmap(300, 180, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(darkBmp)
        canvas.drawColor(Color.rgb(18, 22, 34))
        val whitePaint = Paint().apply {
            color = Color.rgb(220, 225, 235)
            textSize = 30f
            isAntiAlias = true
        }
        canvas.drawText("Dark Mode Text", 24f, 95f, whitePaint)

        assertTrue(OcrImageEnhancer.analyzeBrightness(darkBmp).isDarkBackground)

        val binarized = OcrImageEnhancer.enhanceAdaptiveBinarized(
            src = darkBmp,
            minWidthForSharpness = 600,
            maxDimension = 1000
        )

        assertFalse(
            "Expected inverted adaptive output to have bright background",
            OcrImageEnhancer.analyzeBrightness(binarized).isDarkBackground
        )
        darkBmp.recycle()
        binarized.recycle()
    }
}
