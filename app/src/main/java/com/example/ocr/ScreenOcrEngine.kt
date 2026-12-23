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
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

enum class ScreenScanMode(val label: String) {
    AUTO("Auto"),
    BN_TO_EN("BN→EN"),
    EN_TO_BN("EN→BN")
}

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

private data class CandidateOcrBlock(
    val text: String,
    val normalizedBounds: RectF,
    val isBengaliScript: Boolean
)

/**
 * Hybrid On-Device Screen & Photo OCR engine:
 * - ML Kit Latin/Devanagari OCR for English, Latin & Bijoy ANSI
 * - Offline Tesseract Bengali LSTM OCR for Unicode Bangla (অ আ ক খ)
 * - Smart overlap fusion, noise filtering, area cropping, & pooled Bangla <-> English translation.
 */
class ScreenOcrEngine(
    private val context: Context,
    private val translatorManager: OfflineTranslatorManager
) {
    private val bengaliOcrEngine = BengaliOcrEngine(context)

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
        var decodedBitmap: Bitmap? = null
        try {
            decodedBitmap = decodeSampledBitmap(imageUri, maxDimension = 1440)
            val bitmap = decodedBitmap
            if (bitmap != null) {
                val inputImage = InputImage.fromBitmap(bitmap, 0)
                processInputImage(
                    inputImage = inputImage,
                    bitmap = bitmap,
                    imgW = bitmap.width.coerceAtLeast(1),
                    imgH = bitmap.height.coerceAtLeast(1),
                    fallbackSourceCode = sourceCode,
                    targetCode = targetCode,
                    autoDecodeBijoy = autoDecodeBijoy,
                    offlineOnly = offlineOnly,
                    autoDetectSourceLanguage = autoDetectSourceLanguage,
                    scanMode = ScreenScanMode.AUTO
                )
            } else {
                val inputImage = InputImage.fromFilePath(context, imageUri)
                processInputImage(
                    inputImage = inputImage,
                    bitmap = null,
                    imgW = inputImage.width.coerceAtLeast(1),
                    imgH = inputImage.height.coerceAtLeast(1),
                    fallbackSourceCode = sourceCode,
                    targetCode = targetCode,
                    autoDecodeBijoy = autoDecodeBijoy,
                    offlineOnly = offlineOnly,
                    autoDetectSourceLanguage = autoDetectSourceLanguage,
                    scanMode = ScreenScanMode.AUTO
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            if (decodedBitmap != null && !decodedBitmap.isRecycled) {
                decodedBitmap.recycle()
            }
        }
    }

    suspend fun scanBitmapAndTranslate(
        bitmap: Bitmap,
        sourceCode: String,
        targetCode: String,
        autoDecodeBijoy: Boolean,
        offlineOnly: Boolean,
        autoDetectSourceLanguage: Boolean = true,
        scanMode: ScreenScanMode = ScreenScanMode.AUTO,
        cropNormalizedRect: RectF? = null
    ): Result<ScreenScanResult> = withContext(Dispatchers.IO) {
        var croppedBitmap: Bitmap? = null
        try {
            val fullW = bitmap.width.coerceAtLeast(1)
            val fullH = bitmap.height.coerceAtLeast(1)

            val targetBitmap = if (cropNormalizedRect != null &&
                cropNormalizedRect.width() > 0.03f &&
                cropNormalizedRect.height() > 0.03f
            ) {
                val left = (cropNormalizedRect.left.coerceIn(0f, 0.95f) * fullW).toInt()
                val top = (cropNormalizedRect.top.coerceIn(0f, 0.95f) * fullH).toInt()
                val cropW = (cropNormalizedRect.width() * fullW).toInt().coerceIn(8, fullW - left)
                val cropH = (cropNormalizedRect.height() * fullH).toInt().coerceIn(8, fullH - top)
                Bitmap.createBitmap(bitmap, left, top, cropW, cropH).also { croppedBitmap = it }
            } else {
                bitmap
            }

            val inputImage = InputImage.fromBitmap(targetBitmap, 0)
            val rawResult = processInputImage(
                inputImage = inputImage,
                bitmap = targetBitmap,
                imgW = targetBitmap.width.coerceAtLeast(1),
                imgH = targetBitmap.height.coerceAtLeast(1),
                fallbackSourceCode = sourceCode,
                targetCode = targetCode,
                autoDecodeBijoy = autoDecodeBijoy,
                offlineOnly = offlineOnly,
                autoDetectSourceLanguage = autoDetectSourceLanguage,
                scanMode = scanMode
            )

            // Remap cropped normalized coordinates back onto full-screen coordinates
            if (cropNormalizedRect != null && croppedBitmap != null) {
                rawResult.map { res ->
                    val mappedBlocks = res.blocks.map { blk ->
                        val remapped = RectF(
                            (cropNormalizedRect.left + blk.normalizedBounds.left * cropNormalizedRect.width()).coerceIn(0f, 1f),
                            (cropNormalizedRect.top + blk.normalizedBounds.top * cropNormalizedRect.height()).coerceIn(0f, 1f),
                            (cropNormalizedRect.left + blk.normalizedBounds.right * cropNormalizedRect.width()).coerceIn(0f, 1f),
                            (cropNormalizedRect.top + blk.normalizedBounds.bottom * cropNormalizedRect.height()).coerceIn(0f, 1f)
                        )
                        blk.copy(normalizedBounds = remapped)
                    }
                    res.copy(imageWidth = fullW, imageHeight = fullH, blocks = mappedBlocks)
                }
            } else {
                rawResult
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            val toRecycle = croppedBitmap
            if (toRecycle != null && !toRecycle.isRecycled) {
                toRecycle.recycle()
            }
        }
    }

    private suspend fun processInputImage(
        inputImage: InputImage,
        bitmap: Bitmap?,
        imgW: Int,
        imgH: Int,
        fallbackSourceCode: String,
        targetCode: String,
        autoDecodeBijoy: Boolean,
        offlineOnly: Boolean,
        autoDetectSourceLanguage: Boolean,
        scanMode: ScreenScanMode
    ): Result<ScreenScanResult> = coroutineScope {
        val mlKitDeferred = async {
            if (fallbackSourceCode == TranslateLanguage.HINDI) {
                devanagariRecognizer.process(inputImage).await()
            } else {
                latinRecognizer.process(inputImage).await()
            }
        }
        val bengaliDeferred = async {
            if (bitmap != null && scanMode != ScreenScanMode.EN_TO_BN) {
                bengaliOcrEngine.recognizeBengaliBlocks(bitmap)
            } else {
                emptyList()
            }
        }

        val visionText = mlKitDeferred.await()
        val bengaliBlocks = bengaliDeferred.await()

        val candidates = mutableListOf<CandidateOcrBlock>()

        // 1. Add recognized Unicode Bengali blocks first
        bengaliBlocks.forEach { bBlock ->
            if (!isOverlayNoise(bBlock.text)) {
                candidates.add(
                    CandidateOcrBlock(
                        text = bBlock.text,
                        normalizedBounds = bBlock.normalizedBounds,
                        isBengaliScript = true
                    )
                )
            }
        }

        // 2. Add ML Kit Latin/Bijoy blocks that do not overlap Bengali-script boxes
        visionText.textBlocks.forEach { mlBlock ->
            val raw = mlBlock.text.trim()
            if (raw.isNotEmpty() && !isOverlayNoise(raw)) {
                val box = mlBlock.boundingBox
                val normRect = if (box != null) {
                    RectF(
                        (box.left.toFloat() / imgW).coerceIn(0f, 1f),
                        (box.top.toFloat() / imgH).coerceIn(0f, 1f),
                        (box.right.toFloat() / imgW).coerceIn(0f, 1f),
                        (box.bottom.toFloat() / imgH).coerceIn(0f, 1f)
                    )
                } else {
                    RectF(0.05f, 0.05f, 0.95f, 0.25f)
                }

                val overlapsBengali = bengaliBlocks.any { bBlock ->
                    overlapRatio(normRect, bBlock.normalizedBounds) > 0.35f
                }

                if (!overlapsBengali || BijoyConverter.isLikelyBijoyAnsi(raw)) {
                    candidates.add(
                        CandidateOcrBlock(
                            text = raw,
                            normalizedBounds = normRect,
                            isBengaliScript = false
                        )
                    )
                }
            }
        }

        if (candidates.isEmpty()) {
            return@coroutineScope Result.success(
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

        val sortedCandidates = candidates
            .sortedWith(compareBy({ it.normalizedBounds.top }, { it.normalizedBounds.left }))
            .take(24)

        val blocks = mutableListOf<ScreenTextBlock>()
        var anyBijoy = false
        val translatorPool = mutableMapOf<Pair<String, String>, Translator?>()

        sortedCandidates.forEachIndexed { index, candidate ->
            val raw = candidate.text
            val isBijoy = autoDecodeBijoy && BijoyConverter.isLikelyBijoyAnsi(raw)
            if (isBijoy) anyBijoy = true
            val normalized = if (isBijoy) BijoyConverter.bijoyToUnicode(raw) else raw

            val effectiveSource: String
            val effectiveTarget: String

            when (scanMode) {
                ScreenScanMode.BN_TO_EN -> {
                    effectiveSource = TranslateLanguage.BENGALI
                    effectiveTarget = TranslateLanguage.ENGLISH
                }
                ScreenScanMode.EN_TO_BN -> {
                    effectiveSource = TranslateLanguage.ENGLISH
                    effectiveTarget = TranslateLanguage.BENGALI
                }
                ScreenScanMode.AUTO -> {
                    effectiveSource = if (candidate.isBengaliScript || isBijoy || BijoyConverter.containsBengaliUnicode(normalized)) {
                        TranslateLanguage.BENGALI
                    } else if (autoDetectSourceLanguage) {
                        detectBlockLanguage(
                            normalizedText = normalized,
                            isBijoy = isBijoy,
                            fallback = fallbackSourceCode
                        )
                    } else {
                        fallbackSourceCode
                    }

                    // Smart directional flip: Bangla -> English automatically, English -> target
                    effectiveTarget = if (effectiveSource == targetCode) {
                        if (targetCode == TranslateLanguage.BENGALI) {
                            TranslateLanguage.ENGLISH
                        } else {
                            TranslateLanguage.BENGALI
                        }
                    } else {
                        targetCode
                    }
                }
            }

            val pairKey = effectiveSource to effectiveTarget
            val outcome = if (effectiveSource == effectiveTarget) {
                TranslationOutcome.Error("Same language")
            } else {
                val cachedTranslator = if (pairKey in translatorPool) {
                    translatorPool[pairKey]
                } else {
                    val acquired = translatorManager.acquireTranslator(
                        sourceCode = effectiveSource,
                        targetCode = effectiveTarget,
                        offlineOnly = offlineOnly
                    )
                    acquired.getOrNull().also { translatorPool[pairKey] = it }
                }

                if (cachedTranslator != null) {
                    translatorManager.translateWithClient(
                        translator = cachedTranslator,
                        rawInput = raw,
                        targetCode = effectiveTarget,
                        autoDecodeBijoy = autoDecodeBijoy
                    )
                } else {
                    TranslationOutcome.Error(
                        if (offlineOnly) {
                            "Offline pack needed (${effectiveSource.uppercase()} -> ${effectiveTarget.uppercase()})"
                        } else {
                            "Download ${effectiveTarget.uppercase()} pack (check network)"
                        }
                    )
                }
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
                            normalizedBounds = candidate.normalizedBounds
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
                            normalizedBounds = candidate.normalizedBounds
                        )
                    )
                }
            }
        }

        val combinedSource = blocks.joinToString("\n") { it.unicodeSourceText }
        val combinedTranslated = blocks.joinToString("\n") { it.translatedText }
        val hasBengaliOutput = blocks.any { it.translatedBijoyText != null }
        val combinedBijoy = if (hasBengaliOutput && combinedTranslated.isNotBlank()) {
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
    }

    private fun overlapRatio(a: RectF, b: RectF): Float {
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

    private fun isOverlayNoise(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length <= 1) return true
        if (trimmed.equals("AA Lens", ignoreCase = true)) return true
        if (trimmed.startsWith("AA Lens •", ignoreCase = true)) return true
        // Skip pure status-bar clock or battery percentage
        if (trimmed.matches(Regex("^\\d{1,2}:\\d{2}(\\s?[APap][Mm])?$"))) return true
        if (trimmed.matches(Regex("^\\d{1,3}%$"))) return true
        val hasReadableChar = trimmed.any { it.isLetter() || it in '\u0980'..'\u09FF' }
        return !hasReadableChar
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

    private fun decodeSampledBitmap(uri: Uri, maxDimension: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while (rawW / sampleSize > maxDimension || rawH / sampleSize > maxDimension) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }

    fun release() {
        bengaliOcrEngine.release()
    }
}
