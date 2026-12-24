package com.example.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import com.example.bijoy.BijoyConverter
import com.example.translation.LanguageDetectionHelper
import com.example.translation.OfflineTranslatorManager
import com.example.translation.TranslationOutcome
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.math.abs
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
    val normalizedBounds: RectF,
    val suggestedBgColor: Int = Color.argb(238, 13, 20, 42),
    val isLightBackdrop: Boolean = false
)

data class ScreenScanResult(
    val imageWidth: Int,
    val imageHeight: Int,
    val blocks: List<ScreenTextBlock>,
    val combinedSourceText: String,
    val combinedTranslatedText: String,
    val combinedTranslatedBijoy: String?,
    val containsBijoyBlocks: Boolean,
    val usedBlurRescue: Boolean = false
)

private data class CandidateOcrBlock(
    val text: String,
    val normalizedBounds: RectF,
    val isBengaliScript: Boolean
)

/**
 * Hybrid On-Device Screen & Photo OCR engine:
 * - ML Kit Latin/Devanagari OCR with tight line-group splitting & blurry-text rescue pass
 * - Offline Tesseract Bengali LSTM OCR for Unicode Bangla (অ আ ক খ) with adaptive deblurring
 * - Smart overlap fusion, noise filtering, area cropping, & pooled Bangla <-> English translation.
 */
class ScreenOcrEngine(
    private val context: Context,
    private val translatorManager: OfflineTranslatorManager
) {
    private val bengaliOcrEngine = BengaliOcrEngine(context)

    suspend fun scanAndTranslate(
        imageUri: Uri,
        sourceCode: String,
        targetCode: String,
        autoDecodeBijoy: Boolean,
        offlineOnly: Boolean,
        autoDetectSourceLanguage: Boolean = true,
        digitalBlurBoost: Boolean = true,
        deepLensMode: Boolean = false
    ): Result<ScreenScanResult> = withContext(Dispatchers.IO) {
        var decodedBitmap: Bitmap? = null
        try {
            decodedBitmap = decodeSampledBitmap(imageUri, maxDimension = if (deepLensMode) 2200 else 1800)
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
                    scanMode = ScreenScanMode.AUTO,
                    isAreaCrop = false,
                    digitalBlurBoost = digitalBlurBoost || deepLensMode,
                    deepLensMode = deepLensMode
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
                    scanMode = ScreenScanMode.AUTO,
                    isAreaCrop = false,
                    digitalBlurBoost = digitalBlurBoost || deepLensMode,
                    deepLensMode = deepLensMode
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            val toRecycle = decodedBitmap
            if (toRecycle != null && !toRecycle.isRecycled) {
                toRecycle.recycle()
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
        cropNormalizedRect: RectF? = null,
        digitalBlurBoost: Boolean = true,
        deepLensMode: Boolean = false
    ): Result<ScreenScanResult> = withContext(Dispatchers.IO) {
        var croppedBitmap: Bitmap? = null
        try {
            val fullW = bitmap.width.coerceAtLeast(1)
            val fullH = bitmap.height.coerceAtLeast(1)
            val isCrop = cropNormalizedRect != null &&
                cropNormalizedRect.width() > 0.03f &&
                cropNormalizedRect.height() > 0.03f

            val targetBitmap = if (isCrop && cropNormalizedRect != null) {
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
                scanMode = scanMode,
                isAreaCrop = isCrop,
                digitalBlurBoost = digitalBlurBoost || deepLensMode,
                deepLensMode = deepLensMode
            )

            // Remap cropped normalized coordinates back onto full-screen coordinates
            if (isCrop && cropNormalizedRect != null && croppedBitmap != null) {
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
        scanMode: ScreenScanMode,
        isAreaCrop: Boolean,
        digitalBlurBoost: Boolean,
        deepLensMode: Boolean = false
    ): Result<ScreenScanResult> = coroutineScope {
        val recognizer = if (fallbackSourceCode == TranslateLanguage.HINDI) {
            devanagariRecognizer
        } else {
            latinRecognizer
        }

        val mlKitDeferred = async {
            recognizer.process(inputImage).await()
        }
        val bengaliDeferred = async {
            if (bitmap != null && scanMode != ScreenScanMode.EN_TO_BN) {
                bengaliOcrEngine.recognizeBengaliDetailed(
                    sourceBitmap = bitmap,
                    aggressiveBlurRescue = isAreaCrop || deepLensMode,
                    enableDigitalEnhancement = digitalBlurBoost
                )
            } else {
                BengaliOcrOutcome(emptyList(), false)
            }
        }

        val visionText = mlKitDeferred.await()
        val bengaliOutcome = bengaliDeferred.await()
        val bengaliBlocks = bengaliOutcome.blocks

        val initialMlCandidates = extractTightMlKitCandidates(visionText, imgW, imgH)

        // Digital Blurry / Low-Contrast Rescue for ML Kit Latin (5x5 Gaussian Unsharp + Sauvola Fallback)
        var mlUsedRescue = false
        val needsMlBlurRescue = bitmap != null &&
            digitalBlurBoost &&
            scanMode != ScreenScanMode.BN_TO_EN &&
            (deepLensMode || isAreaCrop || initialMlCandidates.size <= 3 || hasFragmentedBlurryBlocks(initialMlCandidates))

        val rescuedMlCandidates = if (needsMlBlurRescue && bitmap != null) {
            mlUsedRescue = true
            val enhancedBmp = OcrImageEnhancer.enhanceForBlurryText(
                src = bitmap,
                minWidthForSharpness = 1360,
                maxDimension = 2048,
                sharpenStrength = 1.25f,
                contrastStretch = true,
                invertIfDark = true
            )
            val pass1Rescued = try {
                val enhW = enhancedBmp.width.coerceAtLeast(1)
                val enhH = enhancedBmp.height.coerceAtLeast(1)
                val enhancedVision = recognizer.process(InputImage.fromBitmap(enhancedBmp, 0)).await()
                extractTightMlKitCandidates(enhancedVision, enhW, enhH)
            } catch (_: Exception) {
                emptyList()
            } finally {
                if (enhancedBmp !== bitmap && !enhancedBmp.isRecycled) {
                    enhancedBmp.recycle()
                }
            }

            if (deepLensMode || (pass1Rescued.isEmpty() && initialMlCandidates.isEmpty())) {
                // Sauvola adaptive binarization rescue when severely blurry/faint or in deep lens scan
                val sauvolaBmp = OcrImageEnhancer.enhanceAdaptiveBinarized(
                    src = bitmap,
                    minWidthForSharpness = 1440,
                    maxDimension = 2048
                )
                val sauvolaRescued = try {
                    val sW = sauvolaBmp.width.coerceAtLeast(1)
                    val sH = sauvolaBmp.height.coerceAtLeast(1)
                    val sVision = recognizer.process(InputImage.fromBitmap(sauvolaBmp, 0)).await()
                    extractTightMlKitCandidates(sVision, sW, sH)
                } catch (_: Exception) {
                    emptyList()
                } finally {
                    if (sauvolaBmp !== bitmap && !sauvolaBmp.isRecycled) {
                        sauvolaBmp.recycle()
                    }
                }
                mergeMlKitCandidates(pass1Rescued, sauvolaRescued)
            } else {
                pass1Rescued
            }
        } else {
            emptyList()
        }

        var mergedMlCandidates = mergeMlKitCandidates(initialMlCandidates, rescuedMlCandidates)

        // Try Devanagari script recognizer in Deep Lens mode or when Latin + Bengali found nothing
        if ((deepLensMode || (mergedMlCandidates.isEmpty() && bengaliBlocks.isEmpty())) &&
            fallbackSourceCode != TranslateLanguage.HINDI &&
            scanMode == ScreenScanMode.AUTO
        ) {
            val devanagariVision = runCatching { devanagariRecognizer.process(inputImage).await() }.getOrNull()
            if (devanagariVision != null) {
                val devCandidates = extractTightMlKitCandidates(devanagariVision, imgW, imgH)
                if (devCandidates.isNotEmpty()) {
                    mergedMlCandidates = mergeMlKitCandidates(mergedMlCandidates, devCandidates)
                }
            }
        }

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
        mergedMlCandidates.forEach { mlCand ->
            val raw = mlCand.text
            val overlapsBengali = bengaliBlocks.any { bBlock ->
                overlapRatio(mlCand.normalizedBounds, bBlock.normalizedBounds) > 0.35f
            }
            if (!overlapsBengali || BijoyConverter.isLikelyBijoyAnsi(raw)) {
                candidates.add(mlCand)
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
            .take(36)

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

            val (bgColor, isLightBg) = sampleRegionBackdrop(bitmap, candidate.normalizedBounds)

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
                            normalizedBounds = candidate.normalizedBounds,
                            suggestedBgColor = bgColor,
                            isLightBackdrop = isLightBg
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
                            normalizedBounds = candidate.normalizedBounds,
                            suggestedBgColor = bgColor,
                            isLightBackdrop = isLightBg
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
                containsBijoyBlocks = anyBijoy,
                usedBlurRescue = bengaliOutcome.usedRescuePass || mlUsedRescue
            )
        )
    }

    /**
     * Splits overly loose ML Kit TextBlocks into tightly bounded cohesive line groups
     * so AR cards align directly on each exact UI label, heading, or paragraph.
     */
    private fun extractTightMlKitCandidates(
        visionText: Text,
        imgW: Int,
        imgH: Int
    ): List<CandidateOcrBlock> {
        val result = mutableListOf<CandidateOcrBlock>()
        visionText.textBlocks.forEach { mlBlock ->
            val lines = mlBlock.lines
            if (lines.isEmpty()) {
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
                    result.add(CandidateOcrBlock(raw, normRect, isBengaliScript = false))
                }
                return@forEach
            }

            // Group cohesive lines inside the block that share alignment and tight vertical spacing
            val groups = mutableListOf<Pair<StringBuilder, RectF>>()
            lines.forEach { line ->
                val lineText = line.text.trim()
                val box = line.boundingBox
                if (lineText.isEmpty() || box == null) return@forEach

                val norm = RectF(
                    (box.left.toFloat() / imgW).coerceIn(0f, 1f),
                    (box.top.toFloat() / imgH).coerceIn(0f, 1f),
                    (box.right.toFloat() / imgW).coerceIn(0f, 1f),
                    (box.bottom.toFloat() / imgH).coerceIn(0f, 1f)
                )

                val prev = groups.lastOrNull()
                if (prev != null && canMergeTightLine(prev.second, norm)) {
                    prev.first.append(' ').append(lineText)
                    prev.second.set(
                        min(prev.second.left, norm.left),
                        min(prev.second.top, norm.top),
                        max(prev.second.right, norm.right),
                        max(prev.second.bottom, norm.bottom)
                    )
                } else {
                    groups.add(StringBuilder(lineText) to norm)
                }
            }

            groups.forEach { (sb, rect) ->
                val clean = sb.toString().trim()
                if (clean.isNotEmpty() && !isOverlayNoise(clean)) {
                    result.add(CandidateOcrBlock(clean, rect, isBengaliScript = false))
                }
            }
        }
        return result
    }

    private fun canMergeTightLine(a: RectF, b: RectF): Boolean {
        val gapY = b.top - a.bottom
        val maxH = max(a.height(), b.height()).coerceAtLeast(0.008f)
        val minH = min(a.height(), b.height()).coerceAtLeast(0.004f)
        if (gapY < -minH * 0.35f || gapY > maxH * 0.72f) return false
        if (maxH / minH > 1.45f) return false
        val horizOverlap = min(a.right, b.right) > max(a.left, b.left)
        val aligned = abs(a.left - b.left) < 0.10f || abs(a.centerX() - b.centerX()) < 0.12f
        return horizOverlap && aligned
    }

    private fun hasFragmentedBlurryBlocks(candidates: List<CandidateOcrBlock>): Boolean {
        if (candidates.isEmpty()) return true
        val avgLen = candidates.map { it.text.length }.average()
        val noisyCount = candidates.count { cand ->
            val letters = cand.text.count { it.isLetter() }
            letters.toFloat() / cand.text.length.coerceAtLeast(1) < 0.55f
        }
        return avgLen < 7.5 || noisyCount > candidates.size / 2
    }

    private fun mergeMlKitCandidates(
        primary: List<CandidateOcrBlock>,
        rescue: List<CandidateOcrBlock>
    ): List<CandidateOcrBlock> {
        if (primary.isEmpty()) return rescue
        if (rescue.isEmpty()) return primary
        val merged = primary.toMutableList()
        rescue.forEach { cand ->
            val matchIdx = merged.indexOfFirst { existing ->
                overlapRatio(existing.normalizedBounds, cand.normalizedBounds) > 0.38f
            }
            if (matchIdx < 0) {
                merged.add(cand)
            } else {
                val existing = merged[matchIdx]
                val candLetters = cand.text.count { it.isLetter() }
                val existLetters = existing.text.count { it.isLetter() }
                if (candLetters > existLetters + 3) {
                    merged[matchIdx] = cand
                }
            }
        }
        return merged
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

    internal fun isOverlayNoise(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length <= 1) return true
        if (trimmed.equals("AA Lens", ignoreCase = true)) return true
        if (trimmed.startsWith("AA Lens •", ignoreCase = true)) return true
        if (trimmed.equals("Hold any box for original", ignoreCase = true)) return true
        // Skip pure status-bar clock, battery percentage, or pure numbers like 1234.....
        if (trimmed.matches(Regex("^\\d{1,2}:\\d{2}(\\s?[APap][Mm])?$"))) return true
        if (trimmed.matches(Regex("^\\d{1,3}%$"))) return true

        val letters = trimmed.count {
            it.isLetter() ||
                it in '\u0980'..'\u09FF' ||
                it in '\u0900'..'\u097F' ||
                it in '\u0600'..'\u06FF'
        }
        if (letters < 2) return true

        val digits = trimmed.count { it.isDigit() || it in '\u09E6'..'\u09EF' }
        val nonSpace = trimmed.count { !it.isWhitespace() }.coerceAtLeast(1)
        if (digits > letters && letters < 4) return true
        if (letters.toFloat() / nonSpace.toFloat() < 0.38f) return true

        return false
    }

    private suspend fun detectBlockLanguage(
        normalizedText: String,
        isBijoy: Boolean,
        fallback: String
    ): String {
        return LanguageDetectionHelper.detectLanguage(
            text = normalizedText,
            autoDecodeBijoy = isBijoy,
            fallback = fallback
        )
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

    private fun sampleRegionBackdrop(bitmap: Bitmap?, rect: RectF): Pair<Int, Boolean> {
        if (bitmap == null || bitmap.isRecycled) {
            return Color.argb(238, 13, 20, 42) to false
        }
        val w = bitmap.width
        val h = bitmap.height
        val xStart = (rect.left * w).toInt().coerceIn(0, (w - 1).coerceAtLeast(0))
        val xEnd = (rect.right * w).toInt().coerceIn(xStart, (w - 1).coerceAtLeast(0))
        val yStart = (rect.top * h).toInt().coerceIn(0, (h - 1).coerceAtLeast(0))
        val yEnd = (rect.bottom * h).toInt().coerceIn(yStart, (h - 1).coerceAtLeast(0))

        val stepX = max(1, (xEnd - xStart) / 4)
        val stepY = max(1, (yEnd - yStart) / 4)
        val samples = mutableListOf<Triple<Int, Int, Int>>()
        var y = yStart
        while (y <= yEnd) {
            var x = xStart
            while (x <= xEnd) {
                val px = bitmap.getPixel(x, y)
                samples.add(Triple((px ushr 16) and 0xFF, (px ushr 8) and 0xFF, px and 0xFF))
                x += stepX
            }
            y += stepY
        }
        if (samples.isEmpty()) return Color.argb(238, 13, 20, 42) to false

        // Pick median luminance sample as representative box background (avoids thin dark/light ink strokes)
        val sortedByLuma = samples.sortedBy { (r, g, b) -> (r * 77 + g * 150 + b * 29) ushr 8 }
        val midIdx = (sortedByLuma.size * 0.55f).toInt().coerceIn(0, sortedByLuma.lastIndex)
        val (mr, mg, mb) = sortedByLuma[midIdx]
        val luma = (mr * 77 + mg * 150 + mb * 29) ushr 8
        val isLight = luma >= 140
        val cardColor = if (isLight) {
            Color.argb(244, mr.coerceIn(228, 252), mg.coerceIn(232, 254), mb.coerceIn(236, 255))
        } else {
            Color.argb(240, mr.coerceIn(10, 36), mg.coerceIn(14, 44), mb.coerceIn(26, 62))
        }
        return cardColor to isLight
    }

    fun release() {
        bengaliOcrEngine.release()
    }

    companion object {
        private val latinRecognizer by lazy {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }

        private val devanagariRecognizer by lazy {
            TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
        }
    }
}
