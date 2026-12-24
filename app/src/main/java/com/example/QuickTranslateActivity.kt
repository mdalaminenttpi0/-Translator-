package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.aalens.AALensPreferencesRepository
import com.example.bijoy.BijoyConverter
import com.example.translation.LanguageCatalog
import com.example.translation.LanguageDetectionHelper
import com.example.translation.OfflineTranslatorManager
import com.example.translation.TranslationOutcome
import com.example.ui.components.StatusBadge3D
import com.example.ui.components.Tactile3DCard
import com.example.ui.screens.copyToClipboard
import com.example.ui.theme.AALensTheme
import com.example.ui.theme.HindSiliguriFontFamily
import com.example.voice.TtsManager
import kotlinx.coroutines.flow.first

/**
 * Translucent floating 3D screen translation overlay launched from Android's system
 * text selection toolbar (ACTION_PROCESS_TEXT) across any app.
 */
class QuickTranslateActivity : ComponentActivity() {

    private lateinit var ttsManager: TtsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ttsManager = TtsManager(this)

        val selectedText = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()

        setContent {
            AALensTheme {
                val context = LocalContext.current
                val translator = remember { OfflineTranslatorManager() }
                val prefsRepo = remember { AALensPreferencesRepository(context) }

                androidx.compose.runtime.DisposableEffect(translator) {
                    onDispose { translator.release() }
                }

                var isLoading by remember { mutableStateOf(true) }
                var decodedBijoy by remember { mutableStateOf<String?>(null) }
                var translatedUnicode by remember { mutableStateOf("") }
                var translatedBijoy by remember { mutableStateOf<String?>(null) }
                var bijoyOnlyOutput by remember { mutableStateOf(false) }
                var errorMsg by remember { mutableStateOf<String?>(null) }
                var sourceCode by remember { mutableStateOf("en") }
                var targetCode by remember { mutableStateOf("bn") }

                LaunchedEffect(selectedText) {
                    if (selectedText.isBlank()) {
                        isLoading = false
                        errorMsg = "No text selected."
                        return@LaunchedEffect
                    }

                    val prefs = prefsRepo.preferencesFlow.first()
                    bijoyOnlyOutput = prefs.bijoyOnlyOutput
                    val isBijoy = prefs.autoDecodeBijoy && BijoyConverter.isLikelyBijoyAnsi(selectedText)
                    val detectedSource = LanguageDetectionHelper.detectLanguage(
                        text = selectedText,
                        autoDecodeBijoy = prefs.autoDecodeBijoy,
                        fallback = prefs.sourceLangCode
                    )

                    // Smart directional routing for screen selection
                    sourceCode = detectedSource
                    targetCode = if (detectedSource == prefs.targetLangCode) {
                        if (detectedSource == "bn") "en" else "bn"
                    } else {
                        prefs.targetLangCode
                    }

                    if (isBijoy) {
                        decodedBijoy = BijoyConverter.bijoyToUnicode(selectedText)
                    }

                    when (
                        val outcome = translator.translate(
                            rawInput = selectedText,
                            sourceCode = sourceCode,
                            targetCode = targetCode,
                            autoDecodeBijoy = prefs.autoDecodeBijoy,
                            offlineOnly = prefs.offlineOnlyMode
                        )
                    ) {
                        is TranslationOutcome.Success -> {
                            translatedUnicode = outcome.output.translatedUnicode
                            translatedBijoy = outcome.output.translatedBijoy
                            errorMsg = null
                        }
                        is TranslationOutcome.Error -> {
                            errorMsg = outcome.message
                        }
                    }
                    isLoading = false
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { finish() }
                        )
                        .padding(16.dp)
                        .navigationBarsPadding(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Tactile3DCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 560.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            ),
                        contentPadding = PaddingValues(18.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "AA Lens Screen",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (decodedBijoy != null) {
                                        StatusBadge3D(
                                            text = "Bijoy",
                                            icon = Icons.Rounded.AutoAwesome,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                                IconButton(onClick = { finish() }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.cd_close_overlay)
                                    )
                                }
                            }

                            Text(
                                text = decodedBijoy ?: selectedText,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = if (decodedBijoy != null) HindSiliguriFontFamily else MaterialTheme.typography.bodyMedium.fontFamily
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3
                            )

                            if (isLoading) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Text("Translating offline...", style = MaterialTheme.typography.bodyMedium)
                                }
                            } else if (errorMsg != null) {
                                Text(
                                    text = errorMsg.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            } else {
                                val useBijoyOnly = bijoyOnlyOutput && !translatedBijoy.isNullOrBlank()
                                val displayText = if (useBijoyOnly) translatedBijoy!! else translatedUnicode

                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(
                                            text = if (useBijoyOnly) {
                                                "${LanguageCatalog.byCode(targetCode).name} • Bijoy Only"
                                            } else {
                                                LanguageCatalog.byCode(targetCode).name
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = displayText,
                                            style = MaterialTheme.typography.titleLarge.copy(
                                                fontFamily = if (!useBijoyOnly && targetCode == "bn") {
                                                    HindSiliguriFontFamily
                                                } else {
                                                    MaterialTheme.typography.titleLarge.fontFamily
                                                }
                                            )
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = {
                                        val locale = LanguageCatalog.byCode(targetCode).speechLocale
                                        ttsManager.speak(translatedUnicode, locale)
                                    }) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                            contentDescription = stringResource(R.string.cd_speak_target)
                                        )
                                    }
                                    TextButton(onClick = {
                                        copyToClipboard(
                                            context,
                                            if (useBijoyOnly) "Bijoy Translation" else "Exact Translation",
                                            displayText
                                        )
                                    }) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = if (useBijoyOnly) " Copy Bijoy" else " Copy",
                                            modifier = Modifier.padding(start = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ttsManager.release()
    }
}
