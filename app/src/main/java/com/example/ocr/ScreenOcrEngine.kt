package com.example.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.net.Uri
import com.example.bijoy.BijoyConverter
import com.example.translation.OfflineTranslatorManager
import com.example.translation.TranslationOutcome
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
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
    val detectedSourceLang: String,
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
 * On-device ML Kit Screen & Image OCR engine with automatic word/sentence block detection,
 * automatic language identification, and Bijoy ANSI decoding.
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

    private val languageIdentifier by lazy {
        LanguageIdentification.getClient()
    }

    suspend fun scanAndTranslate(
        imageUri: Uri,
        sourceCode: String,
        targetCode: String,
        autoDecodeBijoy: Boolean,
        offlineOnly: Boolean,
        autoDetectSourceLanguage: Boolean = true
    ): Result<ScreenScanResult> = withContext(Dispatchers.IO) {
        try {
            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(imageUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }
            val imgW = boundsOptions.outWidth.coerceAtLeast(1)
            val imgH = boundsOptions.outHeight.coerceAtLeast(1)
            val inputImage = InputImage.fromFilePath(context, imageUri)
            processInputImage(
                inputImage = inputImage,
                imgW = imgW,
                imgH = imgH,
                fallbackSourceCode = sourceCode,
                targetCode = targetCode,
                autoDecodeBijoy = autoDecodeBijoy,
                offlineOnly = offlineOnly,
                autoDetectSourceLanguage = autoDetectSourceLanguage
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun scanBitmapAndTranslate(
        bitmap: Bitmap,
        sourceCode: String,
        targetCode: String,
        autoDecodeBijoy: Boolean,
        offlineOnly: Boolean,
        autoDetectSourceLanguage: Boolean = true
    ): Result<ScreenScanResult> = withContext(Dispatchers.IO) {
        try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            processInputImage(
                inputImage = inputImage,
                imgW = bitmap.width.coerceAtLeast(1),
                imgH = bitmap.height.coerceAtLeast(1),
                fallbackSourceCode = sourceCode,
                targetCode = targetCode,
                autoDecodeBijoy = autoDecodeBijoy,
                offlineOnly = offlineOnly,
                autoDetectSourceLanguage = autoDetectSourceLanguage
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun processInputImage(
        inputImage: InputImage,
        imgW: Int,
        imgH: Int,
        fallbackSourceCode: String,
        targetCode: String,
        autoDecodeBijoy: Boolean,
        offlineOnly: Boolean,
        autoDetectSourceLanguage: Boolean
    ): Result<ScreenScanResult> {
        val visionText = if (fallbackSourceCode == TranslateLanguage.HINDI) {
            devanagariRecognizer.process(inputImage).await()
        } else {
            latinRecognizer.process(inputImage).await()
        }

        if (visionText.textBlocks.isEmpty()) {
            return Result.success(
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
                val isBijoy = autoDecodeBijoy && BijoyConverter.isLikelyBijoyAnsi(raw)
                if (isBijoy) anyBijoy = true
                val normalized = if (isBijoy) BijoyConverter.bijoyToUnicode(raw) else raw

                val effectiveSource = if (autoDetectSourceLanguage) {
                    detectBlockLanguage(
                        normalizedText = normalized,
                        isBijoy = isBijoy,
                        fallback = fallbackSourceCode
                    )
                } else {
                    fallbackSourceCode
                }

                // If auto-detected language already matches target, keep readable or translate to English if Bengali->Bengali
                val effectiveTarget = if (effectiveSource == targetCode && targetCode == TranslateLanguage.BENGALI) {
                    TranslateLanguage.ENGLISH
                } else {
                    targetCode
                }

                val outcome = translatorManager.translate(
                    rawInput = raw,
                    sourceCode = effectiveSource,
                    targetCode = effectiveTarget,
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
                        blocks.add(
                            ScreenTextBlock(
                                id = index,
                                rawText = raw,
                                unicodeSourceText = outcome.output.normalizedSourceText,
                                translatedText = outcome.output.translatedUnicode,
                                translatedBijoyText = outcome.output.translatedBijoy,
                                isBijoyEncoded = outcome.output.detectedBijoyInput,
                                detectedSourceLang = effectiveSource,
                                normalizedBounds = normalizedRect
                            )
                        )
                    }
                    is TranslationOutcome.Error -> {
                        blocks.add(
                            ScreenTextBlock(
                                id = index,
                                rawText = raw,
                                unicodeSourceText = normalized,
                                translatedText = outcome.message,
                                translatedBijoyText = null,
                                isBijoyEncoded = isBijoy,
                                detectedSourceLang = effectiveSource,
                                normalizedBounds = normalizedRect
                            )
                        )
                    }
                }
            }
        }

        val combinedSource = blocks.joinToString("\n") { it.unicodeSourceText }
        val combinedTranslated = blocks.joinToString("\n") { it.translatedText }
        val combinedBijoy = if (targetCode == TranslateLanguage.BENGALI && combinedTranslated.isNotBlank()) {
            BijoyConverter.unicodeToBijoy(combinedTranslated)
        } else {
            null
        }

        return Result.success(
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
    }

    private suspend fun detectBlockLanguage(
        normalizedText: String,
        isBijoy: Boolean,
        fallback: String
    ): String {
        if (isBijoy || BijoyConverter.containsBengaliUnicode(normalizedText)) {
            return TranslateLanguage.BENGALI
        }
        return try {
            val tag = languageIdentifier.identifyLanguage(normalizedText).await()
            val mapped = TranslateLanguage.fromLanguageTag(tag)
            if (tag != "und" && mapped != null) mapped else fallback
        } catch (_: Exception) {
            fallback
        }
    }
}
