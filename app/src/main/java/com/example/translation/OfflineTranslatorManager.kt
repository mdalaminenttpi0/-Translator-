package com.example.translation

import com.example.bijoy.BijoyConverter
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await

data class TranslationOutput(
    val normalizedSourceText: String,
    val translatedUnicode: String,
    val translatedBijoy: String?,
    val detectedBijoyInput: Boolean,
    val usedOfflineModel: Boolean
)

sealed interface TranslationOutcome {
    data class Success(val output: TranslationOutput) : TranslationOutcome
    data class Error(val message: String, val needsModelDownload: Boolean = false) : TranslationOutcome
}

/**
 * Manages Google ML Kit on-device offline translation models and Bijoy ANSI <-> Unicode
 * preprocessing/postprocessing.
 */
class OfflineTranslatorManager {

    private val modelManager = RemoteModelManager.getInstance()

    private val _downloadedModels = MutableStateFlow<Set<String>>(emptySet())
    val downloadedModels: StateFlow<Set<String>> = _downloadedModels.asStateFlow()

    private val _downloadingModels = MutableStateFlow<Set<String>>(emptySet())
    val downloadingModels: StateFlow<Set<String>> = _downloadingModels.asStateFlow()

    suspend fun refreshDownloadedModels() {
        runCatching {
            val models = modelManager.getDownloadedModels(TranslateRemoteModel::class.java).await()
            _downloadedModels.value = models.map { it.language }.toSet()
        }
    }

    suspend fun downloadModel(languageCode: String): Result<Unit> {
        _downloadingModels.update { it + languageCode }
        return try {
            val model = TranslateRemoteModel.Builder(languageCode).build()
            val conditions = DownloadConditions.Builder().build()
            modelManager.download(model, conditions).await()
            refreshDownloadedModels()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            _downloadingModels.update { it - languageCode }
        }
    }

    suspend fun deleteModel(languageCode: String): Result<Unit> {
        return try {
            val model = TranslateRemoteModel.Builder(languageCode).build()
            modelManager.deleteDownloadedModel(model).await()
            refreshDownloadedModels()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun isPairOfflineReady(sourceCode: String, targetCode: String): Boolean {
        refreshDownloadedModels()
        val downloaded = _downloadedModels.value
        return sourceCode in downloaded && targetCode in downloaded
    }

    /**
     * Opens and warms a reusable ML Kit Translator for batch screen scanning.
     * Caller is responsible for closing the returned Translator.
     */
    suspend fun acquireTranslator(
        sourceCode: String,
        targetCode: String,
        offlineOnly: Boolean
    ): Result<Translator> {
        refreshDownloadedModels()
        val pairReady = sourceCode in _downloadedModels.value && targetCode in _downloadedModels.value
        if (offlineOnly && !pairReady) {
            val missing = buildList {
                if (sourceCode !in _downloadedModels.value) add(LanguageCatalog.byCode(sourceCode).name)
                if (targetCode !in _downloadedModels.value) add(LanguageCatalog.byCode(targetCode).name)
            }.joinToString(" & ")
            return Result.failure(
                IllegalStateException("Offline mode active: download $missing pack(s) first.")
            )
        }

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceCode)
            .setTargetLanguage(targetCode)
            .build()
        val translator = Translation.getClient(options)
        return try {
            if (!pairReady) {
                _downloadingModels.update { it + sourceCode + targetCode }
                val conditions = DownloadConditions.Builder().build()
                translator.downloadModelIfNeeded(conditions).await()
                refreshDownloadedModels()
            }
            Result.success(translator)
        } catch (e: Exception) {
            translator.close()
            Result.failure(e)
        } finally {
            _downloadingModels.update { it - sourceCode - targetCode }
        }
    }

    suspend fun translateWithClient(
        translator: Translator,
        rawInput: String,
        targetCode: String,
        autoDecodeBijoy: Boolean
    ): TranslationOutcome {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return TranslationOutcome.Error("Empty text")
        }
        val isBijoyInput = autoDecodeBijoy && BijoyConverter.isLikelyBijoyAnsi(trimmed)
        val normalizedInput = if (isBijoyInput) BijoyConverter.bijoyToUnicode(trimmed) else trimmed
        return try {
            val translated = translator.translate(normalizedInput).await()
            val bijoyOutput = if (targetCode == "bn") {
                BijoyConverter.unicodeToBijoy(translated)
            } else {
                null
            }
            TranslationOutcome.Success(
                TranslationOutput(
                    normalizedSourceText = normalizedInput,
                    translatedUnicode = translated,
                    translatedBijoy = bijoyOutput,
                    detectedBijoyInput = isBijoyInput,
                    usedOfflineModel = true
                )
            )
        } catch (e: Exception) {
            TranslationOutcome.Error(e.localizedMessage ?: "Translation failed.")
        }
    }

    suspend fun translate(
        rawInput: String,
        sourceCode: String,
        targetCode: String,
        autoDecodeBijoy: Boolean,
        offlineOnly: Boolean
    ): TranslationOutcome {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return TranslationOutcome.Error("Enter or capture text to translate.")
        }

        val isBijoyInput = autoDecodeBijoy && BijoyConverter.isLikelyBijoyAnsi(trimmed)
        val normalizedInput = if (isBijoyInput) BijoyConverter.bijoyToUnicode(trimmed) else trimmed

        if (sourceCode == targetCode) {
            val bijoyOut = if (targetCode == "bn") BijoyConverter.unicodeToBijoy(normalizedInput) else null
            return TranslationOutcome.Success(
                TranslationOutput(
                    normalizedSourceText = normalizedInput,
                    translatedUnicode = normalizedInput,
                    translatedBijoy = bijoyOut,
                    detectedBijoyInput = isBijoyInput,
                    usedOfflineModel = true
                )
            )
        }

        val clientResult = acquireTranslator(sourceCode, targetCode, offlineOnly)
        val translator = clientResult.getOrElse { err ->
            return TranslationOutcome.Error(
                message = err.localizedMessage ?: "Translation failed. Check language packs.",
                needsModelDownload = true
            )
        }

        return try {
            translateWithClient(translator, trimmed, targetCode, autoDecodeBijoy)
        } finally {
            translator.close()
        }
    }
}
