package com.example.ocr

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.net.Uri
import com.example.bijoy.BijoyConverter
import com.example.translation.OfflineTranslatorManager
import com.example.translation.TranslationOutcome
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class ScreenTextBlock(
    val id: Int,
    val rawText: String,
    val unicodeSourceText: String,
    val translatedText: String,
    val translatedBijoyText: String?,
    val isBijoyEncoded: Boolean,
    val normalizedBounds: RectF
)

data class ScreenScanResult(
    val imageWidth: Int,
    val imageHeight: Int,
    val blocks: List<ScreenTextBlock>,
    val combinedSourceText: String,
    val combinedTranslatedText: String,
    val combinedTranslatedBijoy: String?,
    val containsBijoyBlocks: Boolean
)

/**
 * On-device ML Kit Screen & Image OCR engine with automatic Bijoy ANSI detection
 * and normalized bounding boxes for 3D AR-style translation overlays.
 */
class ScreenOcrEngine(
    private val context: Context,
    private val translatorManager: OfflineTranslatorManager
) {
    private val latinRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val devanagariRecognizer by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    suspend fun scanAndTranslate(
        imageUri: Uri,
        sourceCode: String,
        targetCode: String,
        autoDecodeBijoy: Boolean,
        offlineOnly: Boolean
    ): Result<ScreenScanResult> = withContext(Dispatchers.IO) {
        try {
            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(imageUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }
            val imgW = boundsOptions.outWidth.coerceAtLeast(1)
            val imgH = boundsOptions.outHeight.coerceAtLeast(1)

            val inputImage = InputImage.fromFilePath(context, imageUri)
            val visionText = if (sourceCode == "hi") {
                devanagariRecognizer.process(inputImage).await()
            } else {
                latinRecognizer.process(inputImage).await()
            }

            if (visionText.textBlocks.isEmpty()) {
                return@withContext Result.success(
                    ScreenScanResult(
                        imageWidth = imgW,
                        imageHeight = imgH,
                        blocks = emptyList(),
                        combinedSourceText = "",
                        combinedTranslatedText = "",
                        combinedTranslatedBijoy = null,
                        containsBijoyBlocks = false
                    )
                )
            }

            val blocks = mutableListOf<ScreenTextBlock>()
            var anyBijoy = false

            visionText.textBlocks.forEachIndexed { index, block ->
                val raw = block.text.trim()
                if (raw.isNotEmpty()) {
                    val outcome = translatorManager.translate(
                        rawInput = raw,
                        sourceCode = sourceCode,
                        targetCode = targetCode,
                        autoDecodeBijoy = autoDecodeBijoy,
                        offlineOnly = offlineOnly
                    )
                    val box = block.boundingBox
                    val normalizedRect = if (box != null) {
                        RectF(
                            (box.left.toFloat() / imgW).coerceIn(0f, 1f),
                            (box.top.toFloat() / imgH).coerceIn(0f, 1f),
                            (box.right.toFloat() / imgW).coerceIn(0f, 1f),
                            (box.bottom.toFloat() / imgH).coerceIn(0f, 1f)
                        )
                    } else {
                        RectF(0.05f, 0.05f, 0.95f, 0.25f)
                    }

                    when (outcome) {
                        is TranslationOutcome.Success -> {
                            if (outcome.output.detectedBijoyInput) anyBijoy = true
                            blocks.add(
                                ScreenTextBlock(
                                    id = index,
                                    rawText = raw,
                                    unicodeSourceText = outcome.output.normalizedSourceText,
                                    translatedText = outcome.output.translatedUnicode,
                                    translatedBijoyText = outcome.output.translatedBijoy,
                                    isBijoyEncoded = outcome.output.detectedBijoyInput,
                                    normalizedBounds = normalizedRect
                                )
                            )
                        }
                        is TranslationOutcome.Error -> {
                            val isBijoy = autoDecodeBijoy && BijoyConverter.isLikelyBijoyAnsi(raw)
                            if (isBijoy) anyBijoy = true
                            val decoded = if (isBijoy) BijoyConverter.bijoyToUnicode(raw) else raw
                            blocks.add(
                                ScreenTextBlock(
                                    id = index,
                                    rawText = raw,
                                    unicodeSourceText = decoded,
                                    translatedText = outcome.message,
                                    translatedBijoyText = null,
                                    isBijoyEncoded = isBijoy,
                                    normalizedBounds = normalizedRect
                                )
                            )
                        }
                    }
                }
            }

            val combinedSource = blocks.joinToString("\n") { it.unicodeSourceText }
            val combinedTranslated = blocks.joinToString("\n") { it.translatedText }
            val combinedBijoy = if (targetCode == "bn" && combinedTranslated.isNotBlank()) {
                BijoyConverter.unicodeToBijoy(combinedTranslated)
            } else {
                null
            }

            Result.success(
                ScreenScanResult(
                    imageWidth = imgW,
                    imageHeight = imgH,
                    blocks = blocks,
                    combinedSourceText = combinedSource,
                    combinedTranslatedText = combinedTranslated,
                    combinedTranslatedBijoy = combinedBijoy,
                    containsBijoyBlocks = anyBijoy
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
