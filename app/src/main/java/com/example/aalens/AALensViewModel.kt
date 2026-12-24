package com.example.aalens

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.bijoy.BijoyConverter
import com.example.data.TranslationRepository
import com.example.data.local.TranslationHistoryEntity
import com.example.ocr.ScreenOcrEngine
import com.example.ocr.ScreenScanResult
import com.example.translation.LanguageCatalog
import com.example.translation.LanguageDetectionHelper
import com.example.translation.OfflineTranslatorManager
import com.example.translation.TranslationOutcome
import com.example.voice.TtsManager
import com.example.voice.VoiceInputManager
import com.example.voice.VoiceState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TranslatorUiState(
    val sourceText: String = "",
    val decodedBijoyPreview: String? = null,
    val detectedBijoyInput: Boolean = false,
    val translatedUnicode: String = "",
    val translatedBijoy: String? = null,
    val isTranslating: Boolean = false,
    val lastSavedEntryId: Long? = null,
    val lastSavedIsFavorite: Boolean = false,
    val errorMessage: String? = null,
    val needsModelDownload: Boolean = false,
    val lastInputMode: String = "TEXT"
)

data class ScreenScanUiState(
    val selectedImageUri: Uri? = null,
    val isScanning: Boolean = false,
    val scanResult: ScreenScanResult? = null,
    val selectedBlockId: Int? = null,
    val showArOverlay: Boolean = true,
    val errorMessage: String? = null
)

data class BijoyLabUiState(
    val bijoyAnsiText: String = "Avgvi †mvbvi evsjv, Avwg †Zvgvq fv‡jvevwm|",
    val unicodeResult: String = BijoyConverter.bijoyToUnicode("Avgvi †mvbvi evsjv, Avwg †Zvgvq fv‡jvevwm|"),
    val unicodeInputText: String = "ডিজিটাল বাংলা ও অফলাইন অনুবাদ",
    val bijoyResult: String = BijoyConverter.unicodeToBijoy("ডিজিটাল বাংলা ও অফলাইন অনুবাদ")
)

class AALensViewModel(application: Application) : AndroidViewModel(application) {

    private val context: Context = application.applicationContext
    private val prefsRepo = AALensPreferencesRepository(context)
    private val translationRepo = TranslationRepository(AALensDatabase.getInstance(context).translationHistoryDao())
    val translatorManager = OfflineTranslatorManager()
    private val screenOcrEngine = ScreenOcrEngine(context, translatorManager)
    val voiceManager = VoiceInputManager(context)
    val ttsManager = TtsManager(context)

    val preferences: StateFlow<AALensPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AALensPreferences())

    val historyList: StateFlow<List<TranslationHistoryEntity>> = translationRepo.allHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadedModels: StateFlow<Set<String>> = translatorManager.downloadedModels
    val downloadingModels: StateFlow<Set<String>> = translatorManager.downloadingModels
    val voiceState: StateFlow<VoiceState> = voiceManager.voiceState
    val isSpeaking: StateFlow<Boolean> = ttsManager.isSpeaking

    private val _isOnline = MutableStateFlow(checkCurrentNetwork())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _translatorState = MutableStateFlow(TranslatorUiState())
    val translatorState: StateFlow<TranslatorUiState> = _translatorState.asStateFlow()

    private val _screenScanState = MutableStateFlow(ScreenScanUiState())
    val screenScanState: StateFlow<ScreenScanUiState> = _screenScanState.asStateFlow()

    private val _bijoyLabState = MutableStateFlow(BijoyLabUiState())
    val bijoyLabState: StateFlow<BijoyLabUiState> = _bijoyLabState.asStateFlow()

    private var instantTranslateJob: Job? = null

    val isCurrentPairOfflineReady: StateFlow<Boolean> = combine(
        preferences,
        downloadedModels
    ) { prefs, downloaded ->
        prefs.sourceLangCode in downloaded && prefs.targetLangCode in downloaded
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _isOnline.value = true
        }

        override fun onLost(network: Network) {
            _isOnline.value = checkCurrentNetwork()
        }
    }

    init {
        viewModelScope.launch {
            translatorManager.refreshDownloadedModels()
            if (checkCurrentNetwork() && !preferences.value.offlineOnlyMode) {
                runCatching { translatorManager.acquireTranslator("en", "bn", offlineOnly = false) }
                runCatching { translatorManager.acquireTranslator("bn", "en", offlineOnly = false) }
            }
        }
        runCatching {
            connectivityManager.registerDefaultNetworkCallback(networkCallback)
        }
    }

    private fun checkCurrentNetwork(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun onSourceTextChanged(text: String) {
        val autoBijoy = preferences.value.autoDecodeBijoy
        val isBijoy = autoBijoy && BijoyConverter.isLikelyBijoyAnsi(text)
        val decoded = if (isBijoy) BijoyConverter.bijoyToUnicode(text) else null
        _translatorState.update {
            it.copy(
                sourceText = text,
                detectedBijoyInput = isBijoy,
                decodedBijoyPreview = decoded,
                translatedUnicode = if (text.isBlank()) "" else it.translatedUnicode,
                translatedBijoy = if (text.isBlank()) null else it.translatedBijoy,
                errorMessage = null
            )
        }
        instantTranslateJob?.cancel()
        if (preferences.value.instantTranslateEnabled && text.trim().length >= 2) {
            instantTranslateJob = viewModelScope.launch {
                delay(480L)
                translateCurrentText(inputMode = "TEXT", saveToHistory = false)
            }
        }
    }

    fun translateCurrentText(
        inputMode: String = _translatorState.value.lastInputMode,
        saveToHistory: Boolean = true
    ) {
        val raw = _translatorState.value.sourceText
        if (raw.isBlank()) {
            _translatorState.update { it.copy(errorMessage = "Enter text, speak, or scan a screen first.") }
            return
        }
        val prefs = preferences.value
        viewModelScope.launch {
            val detectedSource = LanguageDetectionHelper.detectLanguage(
                text = raw,
                autoDecodeBijoy = prefs.autoDecodeBijoy,
                fallback = prefs.sourceLangCode
            )
            val catalogCodes = LanguageCatalog.languages.map { it.code }.toSet()
            val effectiveSource = if (detectedSource in catalogCodes) {
                detectedSource
            } else {
                prefs.sourceLangCode
            }
            val effectiveTarget = if (effectiveSource == prefs.targetLangCode) {
                if (prefs.sourceLangCode != effectiveSource) {
                    prefs.sourceLangCode
                } else if (effectiveSource == "bn") {
                    "en"
                } else {
                    "bn"
                }
            } else {
                prefs.targetLangCode
            }

            if (effectiveSource != prefs.sourceLangCode || effectiveTarget != prefs.targetLangCode) {
                prefsRepo.updateLanguages(effectiveSource, effectiveTarget)
            }
            _translatorState.update { it.copy(isTranslating = true, errorMessage = null, lastInputMode = inputMode) }
            when (
                val outcome = translatorManager.translate(
                    rawInput = raw,
                    sourceCode = effectiveSource,
                    targetCode = effectiveTarget,
                    autoDecodeBijoy = prefs.autoDecodeBijoy,
                    offlineOnly = prefs.offlineOnlyMode
                )
            ) {
                is TranslationOutcome.Success -> {
                    val out = outcome.output
                    val entryId = if (saveToHistory) {
                        translationRepo.saveTranslation(
                            TranslationHistoryEntity(
                                sourceText = raw.trim(),
                                normalizedSourceText = out.normalizedSourceText,
                                translatedText = out.translatedUnicode,
                                bijoyOutputText = out.translatedBijoy,
                                sourceLangCode = effectiveSource,
                                targetLangCode = effectiveTarget,
                                wasBijoyInput = out.detectedBijoyInput,
                                inputMode = inputMode
                            )
                        )
                    } else {
                        _translatorState.value.lastSavedEntryId
                    }
                    _translatorState.update {
                        it.copy(
                            isTranslating = false,
                            decodedBijoyPreview = if (out.detectedBijoyInput) out.normalizedSourceText else null,
                            detectedBijoyInput = out.detectedBijoyInput,
                            translatedUnicode = out.translatedUnicode,
                            translatedBijoy = out.translatedBijoy,
                            lastSavedEntryId = entryId,
                            lastSavedIsFavorite = if (saveToHistory) false else it.lastSavedIsFavorite,
                            needsModelDownload = false,
                            errorMessage = null
                        )
                    }
                }
                is TranslationOutcome.Error -> {
                    _translatorState.update {
                        it.copy(
                            isTranslating = false,
                            errorMessage = outcome.message,
                            needsModelDownload = outcome.needsModelDownload
                        )
                    }
                }
            }
        }
    }

    fun startVoiceTranslation() {
        val sourceLang = LanguageCatalog.byCode(preferences.value.sourceLangCode)
        voiceManager.startListening(
            languageTag = sourceLang.speechLocale,
            preferOffline = preferences.value.offlineOnlyMode
        ) { transcript ->
            onSourceTextChanged(transcript)
            translateCurrentText(inputMode = "VOICE")
        }
    }

    fun stopVoiceTranslation() {
        voiceManager.stopListening()
    }

    fun handleVoiceFallbackResult(transcript: String) {
        if (transcript.isNotBlank()) {
            onSourceTextChanged(transcript)
            translateCurrentText(inputMode = "VOICE")
        }
    }

    fun speakSourceText() {
        val state = _translatorState.value
        val toSpeak = state.decodedBijoyPreview ?: state.sourceText
        val locale = LanguageCatalog.byCode(preferences.value.sourceLangCode).speechLocale
        ttsManager.speak(toSpeak, locale)
    }

    fun speakTranslatedText() {
        val text = _translatorState.value.translatedUnicode
        val locale = LanguageCatalog.byCode(preferences.value.targetLangCode).speechLocale
        ttsManager.speak(text, locale)
    }

    fun speakCustomText(text: String, langCode: String) {
        val locale = LanguageCatalog.byCode(langCode).speechLocale
        ttsManager.speak(text, locale)
    }

    fun swapLanguages() {
        val prefs = preferences.value
        val currentTranslated = _translatorState.value.translatedUnicode
        viewModelScope.launch {
            prefsRepo.updateLanguages(prefs.targetLangCode, prefs.sourceLangCode)
            if (currentTranslated.isNotBlank()) {
                _translatorState.update {
                    it.copy(
                        sourceText = currentTranslated,
                        translatedUnicode = "",
                        translatedBijoy = null,
                        decodedBijoyPreview = null,
                        detectedBijoyInput = false
                    )
                }
            }
        }
    }

    fun setSourceLanguage(code: String) {
        val prefs = preferences.value
        viewModelScope.launch {
            if (code == prefs.targetLangCode) {
                prefsRepo.updateLanguages(code, prefs.sourceLangCode)
            } else {
                prefsRepo.updateLanguages(code, prefs.targetLangCode)
            }
        }
    }

    fun setTargetLanguage(code: String) {
        val prefs = preferences.value
        viewModelScope.launch {
            if (code == prefs.sourceLangCode) {
                prefsRepo.updateLanguages(prefs.targetLangCode, code)
            } else {
                prefsRepo.updateLanguages(prefs.sourceLangCode, code)
            }
        }
    }

    fun clearTranslator() {
        _translatorState.value = TranslatorUiState()
    }

    fun loadHistoryItem(entry: TranslationHistoryEntity) {
        viewModelScope.launch {
            prefsRepo.updateLanguages(entry.sourceLangCode, entry.targetLangCode)
        }
        _translatorState.value = TranslatorUiState(
            sourceText = entry.sourceText,
            decodedBijoyPreview = if (entry.wasBijoyInput) entry.normalizedSourceText else null,
            detectedBijoyInput = entry.wasBijoyInput,
            translatedUnicode = entry.translatedText,
            translatedBijoy = entry.bijoyOutputText,
            lastSavedEntryId = entry.id,
            lastSavedIsFavorite = entry.isFavorite,
            lastInputMode = entry.inputMode
        )
    }

    fun toggleCurrentFavorite() {
        val currentState = _translatorState.value
        val existingId = currentState.lastSavedEntryId
        if (existingId != null) {
            val currentFav = currentState.lastSavedIsFavorite
            viewModelScope.launch {
                translationRepo.toggleFavorite(existingId, currentFav)
                _translatorState.update { it.copy(lastSavedIsFavorite = !currentFav) }
            }
        } else if (currentState.translatedUnicode.isNotBlank()) {
            val prefs = preferences.value
            viewModelScope.launch {
                val id = translationRepo.saveTranslation(
                    TranslationHistoryEntity(
                        sourceText = currentState.sourceText.trim(),
                        normalizedSourceText = currentState.decodedBijoyPreview ?: currentState.sourceText.trim(),
                        translatedText = currentState.translatedUnicode,
                        bijoyOutputText = currentState.translatedBijoy,
                        sourceLangCode = prefs.sourceLangCode,
                        targetLangCode = prefs.targetLangCode,
                        wasBijoyInput = currentState.detectedBijoyInput,
                        inputMode = currentState.lastInputMode,
                        isFavorite = true
                    )
                )
                _translatorState.update { it.copy(lastSavedEntryId = id, lastSavedIsFavorite = true) }
            }
        }
    }

    fun toggleHistoryFavorite(entry: TranslationHistoryEntity) {
        viewModelScope.launch {
            translationRepo.toggleFavorite(entry.id, entry.isFavorite)
            if (_translatorState.value.lastSavedEntryId == entry.id) {
                _translatorState.update { it.copy(lastSavedIsFavorite = !entry.isFavorite) }
            }
        }
    }

    fun clearNonFavoriteHistory() {
        viewModelScope.launch {
            translationRepo.clearHistory()
        }
    }

    fun deleteHistoryEntry(id: Long) {
        viewModelScope.launch {
            translationRepo.deleteEntry(id)
        }
    }

    fun scanScreenImage(uri: Uri, deepLensMode: Boolean = false) {
        val prefs = preferences.value
        viewModelScope.launch {
            _screenScanState.update {
                it.copy(
                    selectedImageUri = uri,
                    isScanning = true,
                    scanResult = null,
                    selectedBlockId = null,
                    errorMessage = null
                )
            }
            val result = screenOcrEngine.scanAndTranslate(
                imageUri = uri,
                sourceCode = prefs.sourceLangCode,
                targetCode = prefs.targetLangCode,
                autoDecodeBijoy = prefs.autoDecodeBijoy,
                offlineOnly = prefs.offlineOnlyMode,
                digitalBlurBoost = prefs.digitalBlurBoost,
                deepLensMode = deepLensMode
            )
            result.onSuccess { scanResult ->
                if (scanResult.combinedTranslatedText.isNotBlank()) {
                    translationRepo.saveTranslation(
                        TranslationHistoryEntity(
                            sourceText = scanResult.combinedSourceText.take(400),
                            normalizedSourceText = scanResult.combinedSourceText.take(400),
                            translatedText = scanResult.combinedTranslatedText.take(400),
                            bijoyOutputText = scanResult.combinedTranslatedBijoy?.take(400),
                            sourceLangCode = prefs.sourceLangCode,
                            targetLangCode = prefs.targetLangCode,
                            wasBijoyInput = scanResult.containsBijoyBlocks,
                            inputMode = "SCREEN"
                        )
                    )
                }
                _screenScanState.update {
                    it.copy(
                        isScanning = false,
                        scanResult = scanResult,
                        selectedBlockId = scanResult.blocks.firstOrNull()?.id,
                        errorMessage = if (scanResult.blocks.isEmpty()) {
                            "No readable text detected. Try cropping a clearer region or opening Google Lens."
                        } else {
                            null
                        }
                    )
                }
            }.onFailure { err ->
                _screenScanState.update {
                    it.copy(
                        isScanning = false,
                        errorMessage = err.localizedMessage ?: "Failed to scan screen image."
                    )
                }
            }
        }
    }

    fun selectScannedBlock(blockId: Int?) {
        _screenScanState.update { it.copy(selectedBlockId = blockId) }
    }

    fun toggleArOverlay(showAr: Boolean) {
        _screenScanState.update { it.copy(showArOverlay = showAr) }
    }

    fun sendScannedResultToTranslator() {
        val scan = _screenScanState.value.scanResult ?: return
        _translatorState.update {
            it.copy(
                sourceText = scan.combinedSourceText,
                translatedUnicode = scan.combinedTranslatedText,
                translatedBijoy = scan.combinedTranslatedBijoy,
                detectedBijoyInput = scan.containsBijoyBlocks,
                lastInputMode = "SCREEN"
            )
        }
    }

    fun onBijoyAnsiChanged(input: String) {
        _bijoyLabState.update {
            it.copy(
                bijoyAnsiText = input,
                unicodeResult = BijoyConverter.bijoyToUnicode(input)
            )
        }
    }

    fun onUnicodeInputChanged(input: String) {
        _bijoyLabState.update {
            it.copy(
                unicodeInputText = input,
                bijoyResult = BijoyConverter.unicodeToBijoy(input)
            )
        }
    }

    fun sendUnicodeToTranslator(text: String) {
        viewModelScope.launch {
            prefsRepo.updateLanguages("bn", "en")
        }
        onSourceTextChanged(text)
        translateCurrentText("TEXT")
    }

    fun downloadLanguagePack(code: String) {
        viewModelScope.launch {
            translatorManager.downloadModel(code)
        }
    }

    fun deleteLanguagePack(code: String) {
        viewModelScope.launch {
            translatorManager.deleteModel(code)
        }
    }

    fun downloadRecommendedEnBnBundle() {
        viewModelScope.launch {
            translatorManager.downloadModel("en")
            translatorManager.downloadModel("bn")
        }
    }

    fun setAutoDecodeBijoy(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoDecodeBijoy(enabled) }
    }

    fun setOfflineOnlyMode(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setOfflineOnlyMode(enabled) }
    }

    fun setBijoyOnlyOutput(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setBijoyOnlyOutput(enabled) }
    }

    fun setInstantTranslateEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setInstantTranslateEnabled(enabled) }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun setDigitalBlurBoost(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setDigitalBlurBoost(enabled) }
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
        screenOcrEngine.release()
        translatorManager.release()
        voiceManager.release()
        ttsManager.release()
    }
}
