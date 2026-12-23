package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface VoiceState {
    data object Idle : VoiceState
    data class Listening(val partialText: String = "", val rmsDb: Float = 0f) : VoiceState
    data class Error(val message: String, val canUseSystemDialog: Boolean = false) : VoiceState
}

/**
 * Manages real Android on-device / system SpeechRecognizer for voice translation input.
 */
class VoiceInputManager(private val context: Context) {

    private var speechRecognizer: SpeechRecognizer? = null

    private val _voiceState = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val voiceState: StateFlow<VoiceState> = _voiceState.asStateFlow()

    fun isRecognizerAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun createFallbackSpeechIntent(languageTag: String, preferOffline: Boolean): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (preferOffline) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to translate")
        }
    }

    fun startListening(
        languageTag: String,
        preferOffline: Boolean,
        onFinalResult: (String) -> Unit
    ) {
        if (!isRecognizerAvailable()) {
            _voiceState.value = VoiceState.Error(
                message = "Speech service unavailable on this device.",
                canUseSystemDialog = true
            )
            return
        }

        stopListening()

        val recognizer = SpeechRecognizer.createSpeechRecognizer(context).also {
            speechRecognizer = it
        }

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _voiceState.value = VoiceState.Listening()
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                val current = _voiceState.value
                val partial = (current as? VoiceState.Listening)?.partialText.orEmpty()
                _voiceState.value = VoiceState.Listening(
                    partialText = partial,
                    rmsDb = rmsdB.coerceIn(0f, 12f)
                )
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                val message = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        if (preferOffline) "Offline speech pack missing for this language" else "Network timeout during speech recognition"
                    SpeechRecognizer.ERROR_NO_MATCH -> "Could not hear clear speech. Try again."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
                    else -> "Voice recognition interrupted (code $error)"
                }
                _voiceState.value = VoiceState.Error(message, canUseSystemDialog = false)
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val transcript = matches?.firstOrNull().orEmpty().trim()
                _voiceState.value = VoiceState.Idle
                if (transcript.isNotEmpty()) {
                    onFinalResult(transcript)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val partial = matches?.firstOrNull().orEmpty()
                if (partial.isNotEmpty()) {
                    val rms = (_voiceState.value as? VoiceState.Listening)?.rmsDb ?: 2f
                    _voiceState.value = VoiceState.Listening(partialText = partial, rmsDb = rms)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = createFallbackSpeechIntent(languageTag, preferOffline)
        _voiceState.value = VoiceState.Listening()
        recognizer.startListening(intent)
    }

    fun stopListening() {
        speechRecognizer?.run {
            stopListening()
            destroy()
        }
        speechRecognizer = null
        if (_voiceState.value is VoiceState.Listening) {
            _voiceState.value = VoiceState.Idle
        }
    }

    fun clearError() {
        if (_voiceState.value is VoiceState.Error) {
            _voiceState.value = VoiceState.Idle
        }
    }

    fun release() {
        speechRecognizer?.destroy()
        speechRecognizer = null
    }
}
