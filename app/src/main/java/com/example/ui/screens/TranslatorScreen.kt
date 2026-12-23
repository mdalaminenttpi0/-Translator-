package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.aalens.AALensLiveState
import com.example.aalens.AALensOverlayService
import com.example.aalens.AALensPreferences
import com.example.aalens.ScreenCaptureAuthActivity
import com.example.aalens.TranslatorUiState
import com.example.data.local.TranslationHistoryEntity
import com.example.translation.LanguageCatalog
import com.example.translation.SupportedLanguage
import com.example.ui.components.LanguageSelectorPill3D
import com.example.ui.components.Pulsing3DVoiceOrb
import com.example.ui.components.StatusBadge3D
import com.example.ui.components.Tactile3DButton
import com.example.ui.components.Tactile3DCard
import com.example.ui.theme.EmeraldOffline
import com.example.ui.theme.HindSiliguriFontFamily
import com.example.voice.VoiceState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.Switch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslatorScreen(
    uiState: TranslatorUiState,
    preferences: AALensPreferences,
    downloadedModels: Set<String>,
    isPairOfflineReady: Boolean,
    isOnline: Boolean,
    voiceState: VoiceState,
    historyList: List<TranslationHistoryEntity>,
    onSourceTextChange: (String) -> Unit,
    onTranslateClick: () -> Unit,
    onStartVoice: () -> Unit,
    onStopVoice: () -> Unit,
    onVoiceFallbackResult: (String) -> Unit,
    onCreateFallbackSpeechIntent: (String, Boolean) -> android.content.Intent,
    onSpeakSource: () -> Unit,
    onSpeakTarget: () -> Unit,
    onSwapLanguages: () -> Unit,
    onSelectSourceLanguage: (String) -> Unit,
    onSelectTargetLanguage: (String) -> Unit,
    onClearText: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleHistoryFavorite: (TranslationHistoryEntity) -> Unit,
    onClearNonFavoriteHistory: () -> Unit,
    onSpeakCustomText: (String, String) -> Unit,
    onHistoryItemClick: (TranslationHistoryEntity) -> Unit,
    onDeleteHistoryItem: (Long) -> Unit,
    onNavigateToScreenScan: () -> Unit,
    onNavigateToOfflinePacks: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var pickingSourceLang by remember { mutableStateOf<Boolean?>(null) }
    var historyQuery by remember { mutableStateOf("") }
    var showOnlyFavorites by remember { mutableStateOf(false) }

    val fallbackSpeechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        val spoken = matches?.firstOrNull().orEmpty()
        if (spoken.isNotBlank()) {
            onVoiceFallbackResult(spoken)
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onStartVoice()
        } else {
            Toast.makeText(context, "Microphone permission is required for voice input.", Toast.LENGTH_SHORT).show()
        }
    }

    val isLiveScreenActive by AALensLiveState.isLiveActive.collectAsStateWithLifecycle()

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            AALensOverlayService.postStandbyNotification(context)
            context.startActivity(Intent(context, ScreenCaptureAuthActivity::class.java))
        } else {
            Toast.makeText(context, "Notification permission lets you toggle AA Lens from anywhere.", Toast.LENGTH_SHORT).show()
            context.startActivity(Intent(context, ScreenCaptureAuthActivity::class.java))
        }
    }

    val sourceLang = LanguageCatalog.byCode(preferences.sourceLangCode)
    val targetLang = LanguageCatalog.byCode(preferences.targetLangCode)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 3D Studio Header with Live Offline / Network Status
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "AA Lens 3D",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Screen, Voice & Bijoy Offline Translator",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                StatusBadge3D(
                    text = when {
                        isPairOfflineReady -> "Offline Ready"
                        isOnline -> "Online Mode"
                        else -> "Pack Needed"
                    },
                    icon = when {
                        isPairOfflineReady -> Icons.Rounded.CheckCircle
                        isOnline -> Icons.Rounded.Wifi
                        else -> Icons.Rounded.CloudOff
                    },
                    tint = when {
                        isPairOfflineReady -> EmeraldOffline
                        isOnline -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.tertiary
                    },
                    modifier = Modifier.clickable { onNavigateToOfflinePacks() }
                )
            }

            // Interactive 3D Language Switcher Card
            Tactile3DCard(
                enableInteractiveTilt = true,
                contentPadding = PaddingValues(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LanguageSelectorPill3D(
                        label = "FROM",
                        languageName = sourceLang.name,
                        isOfflineReady = sourceLang.code in downloadedModels,
                        onClick = { pickingSourceLang = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("source_language_pill")
                    )

                    Surface(
                        onClick = onSwapLanguages,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("swap_languages_button"),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = stringResource(R.string.cd_swap_languages),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    LanguageSelectorPill3D(
                        label = "TO",
                        languageName = targetLang.name,
                        isOfflineReady = targetLang.code in downloadedModels,
                        onClick = { pickingSourceLang = false },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("target_language_pill")
                    )
                }
            }

            // 3D Input Studio Card (Text + Bijoy Auto-Detect + Voice Orb + Screen OCR Shortcut)
            Tactile3DCard(
                contentPadding = PaddingValues(16.dp),
                highlightColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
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
                                text = sourceLang.nativeName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (uiState.detectedBijoyInput) {
                                StatusBadge3D(
                                    text = "Bijoy ANSI Decoded",
                                    icon = Icons.Rounded.AutoAwesome,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val pasted = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                    if (pasted.isNotEmpty()) {
                                        onSourceTextChange(pasted)
                                    } else {
                                        Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.testTag("paste_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = stringResource(R.string.cd_paste_text),
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            if (uiState.sourceText.isNotEmpty()) {
                                IconButton(
                                    onClick = onSpeakSource,
                                    modifier = Modifier.testTag("speak_source_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = stringResource(R.string.cd_speak_source),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = onClearText,
                                    modifier = Modifier.testTag("clear_text_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Clear,
                                        contentDescription = stringResource(R.string.cd_clear_text),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = uiState.sourceText,
                        onValueChange = onSourceTextChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("source_text_input"),
                        minLines = 3,
                        maxLines = 6,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = if (sourceLang.code == "bn") HindSiliguriFontFamily else MaterialTheme.typography.bodyLarge.fontFamily
                        ),
                        placeholder = {
                            Text(
                                text = "Type text, paste Bijoy (e.g. Avgvi †mvbvi evsjv), or tap the 3D mic...",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                        )
                    )

                    // Live Bijoy -> Unicode decoded preview inside input card
                    AnimatedVisibility(visible = uiState.detectedBijoyInput && !uiState.decodedBijoyPreview.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "Decoded Unicode Preview",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = uiState.decodedBijoyPreview.orEmpty(),
                                    style = MaterialTheme.typography.bodyLarge.copy(fontFamily = HindSiliguriFontFamily),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    // Live Voice Listening Waveform Banner
                    AnimatedVisibility(visible = voiceState is VoiceState.Listening) {
                        val listening = voiceState as? VoiceState.Listening
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = listening?.partialText?.ifBlank { "Listening (${sourceLang.name})..." }
                                        ?: "Listening...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    if (voiceState is VoiceState.Error) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = voiceState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f)
                                )
                                if (voiceState.canUseSystemDialog) {
                                    TextButton(onClick = {
                                        runCatching {
                                            fallbackSpeechLauncher.launch(
                                                onCreateFallbackSpeechIntent(
                                                    sourceLang.speechLocale,
                                                    preferences.offlineOnlyMode
                                                )
                                            )
                                        }
                                    }) {
                                        Text("Try Dialog")
                                    }
                                }
                            }
                        }
                    }

                    // Bottom Action Bar inside Input Card: Quick Sample + Screen Scan + Voice Orb + Translate 3D Button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Pulsing3DVoiceOrb(
                            isListening = voiceState is VoiceState.Listening,
                            rmsDb = (voiceState as? VoiceState.Listening)?.rmsDb ?: 0f,
                            icon = if (voiceState is VoiceState.Listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = if (voiceState is VoiceState.Listening) {
                                stringResource(R.string.cd_stop_voice)
                            } else {
                                stringResource(R.string.cd_voice_input)
                            },
                            onClick = {
                                if (voiceState is VoiceState.Listening) {
                                    onStopVoice()
                                } else {
                                    val hasPerm = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasPerm) {
                                        onStartVoice()
                                    } else {
                                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            },
                            modifier = Modifier.testTag("voice_input_button")
                        )

                        Surface(
                            onClick = onNavigateToScreenScan,
                            modifier = Modifier
                                .size(50.dp)
                                .testTag("quick_screen_scan_button"),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.DocumentScanner,
                                    contentDescription = stringResource(R.string.cd_pick_screenshot),
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }

                        Tactile3DButton(
                            onClick = onTranslateClick,
                            enabled = !uiState.isTranslating,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("translate_button")
                        ) {
                            if (uiState.isTranslating) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                    Text("Translating...", fontWeight = FontWeight.Bold)
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Translate, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Text("Translate", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    // Quick Bijoy test chip for instant demonstration
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            AssistChip(
                                onClick = {
                                    onSelectSourceLanguage("bn")
                                    onSelectTargetLanguage("en")
                                    onSourceTextChange("Avgvi †mvbvi evsjv, Avwg †Zvgvq fv‡jvevwm|")
                                },
                                label = { Text("Sample Bijoy") }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    onSelectSourceLanguage("en")
                                    onSelectTargetLanguage("bn")
                                    onSourceTextChange("Screen translation works completely offline with Bijoy font support.")
                                },
                                label = { Text("Sample English -> বাংলা") }
                            )
                        }
                    }
                }
            }

            // Error Card if model missing / offline notice
            AnimatedVisibility(visible = uiState.errorMessage != null) {
                Tactile3DCard(
                    containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.1f),
                    bevelColor = MaterialTheme.colorScheme.error.copy(alpha = 0.25f),
                    highlightColor = MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = uiState.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        if (uiState.needsModelDownload) {
                            TextButton(onClick = onNavigateToOfflinePacks) {
                                Text("Get Pack")
                            }
                        }
                    }
                }
            }

            // 3D Translation Output Card (Exact Translation by default, or Bijoy-Only when selected in Settings)
            AnimatedVisibility(visible = uiState.translatedUnicode.isNotBlank()) {
                val useBijoyOnly = preferences.bijoyOnlyOutput &&
                    targetLang.code == "bn" &&
                    !uiState.translatedBijoy.isNullOrBlank()
                val outputText = if (useBijoyOnly) uiState.translatedBijoy!! else uiState.translatedUnicode

                Tactile3DCard(
                    enableInteractiveTilt = true,
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    highlightColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f),
                    contentPadding = PaddingValues(16.dp)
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
                                    text = if (useBijoyOnly) "${targetLang.name} • Bijoy" else "${targetLang.name} Output",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (useBijoyOnly) {
                                    StatusBadge3D(
                                        text = "Bijoy Only",
                                        icon = Icons.Rounded.AutoAwesome,
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                            Row {
                                IconButton(
                                    onClick = onSpeakTarget,
                                    modifier = Modifier.testTag("speak_target_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = stringResource(R.string.cd_speak_target)
                                    )
                                }
                                IconButton(
                                    onClick = onToggleFavorite,
                                    modifier = Modifier.testTag("favorite_button")
                                ) {
                                    Icon(
                                        imageVector = if (uiState.lastSavedIsFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = stringResource(R.string.cd_save_favorite),
                                        tint = if (uiState.lastSavedIsFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        copyToClipboard(
                                            context,
                                            if (useBijoyOnly) "Bijoy Translation" else "Exact Translation",
                                            outputText
                                        )
                                    },
                                    modifier = Modifier.testTag("copy_unicode_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = if (useBijoyOnly) {
                                            stringResource(R.string.cd_copy_bijoy)
                                        } else {
                                            stringResource(R.string.cd_copy_unicode)
                                        }
                                    )
                                }
                            }
                        }

                        Text(
                            text = outputText,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = if (!useBijoyOnly && targetLang.code == "bn") {
                                    HindSiliguriFontFamily
                                } else {
                                    MaterialTheme.typography.headlineSmall.fontFamily
                                }
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("translated_unicode_text")
                        )
                    }
                }
            }

            // Interactive 3D Live Screen & Notification Controller Card
            Tactile3DCard(
                containerColor = if (isLiveScreenActive) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surface
                },
                highlightColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
                contentPadding = PaddingValues(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = if (isLiveScreenActive) EmeraldOffline else MaterialTheme.colorScheme.secondary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Live Screen & Home Translator",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (isLiveScreenActive) {
                                    "ON • Notification button & floating orb auto-detect words on any screen."
                                } else {
                                    "Turn ON to add the notification button & translate your main screen or any app."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isLiveScreenActive,
                            onCheckedChange = { enable ->
                                if (enable) {
                                    val needsNotifPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS
                                        ) != PackageManager.PERMISSION_GRANTED
                                    if (needsNotifPerm) {
                                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        AALensOverlayService.postStandbyNotification(context)
                                        context.startActivity(Intent(context, ScreenCaptureAuthActivity::class.java))
                                    }
                                } else {
                                    context.startService(
                                        Intent(context, AALensOverlayService::class.java).apply {
                                            action = AALensOverlayService.ACTION_TURN_OFF
                                        }
                                    )
                                }
                            },
                            modifier = Modifier.testTag("live_screen_translator_switch")
                        )
                    }
                }
            }

            // Offline History & Saved Phrasebook with Search & Favorites Filter
            if (historyList.isNotEmpty()) {
                val favoritesCount = remember(historyList) { historyList.count { it.isFavorite } }
                val filteredHistory = remember(historyList, historyQuery, showOnlyFavorites) {
                    historyList.filter { entry ->
                        val matchesFav = !showOnlyFavorites || entry.isFavorite
                        val q = historyQuery.trim()
                        val matchesQuery = q.isEmpty() ||
                            entry.normalizedSourceText.contains(q, ignoreCase = true) ||
                            entry.translatedText.contains(q, ignoreCase = true)
                        matchesFav && matchesQuery
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "History & Phrasebook (${historyList.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    if (historyList.size > favoritesCount) {
                        TextButton(
                            onClick = onClearNonFavoriteHistory,
                            modifier = Modifier.testTag("clear_history_button")
                        ) {
                            Text("Clear Non-Saved")
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !showOnlyFavorites,
                        onClick = { showOnlyFavorites = false },
                        label = { Text("All (${historyList.size})") },
                        modifier = Modifier.testTag("history_filter_all")
                    )
                    FilterChip(
                        selected = showOnlyFavorites,
                        onClick = { showOnlyFavorites = true },
                        label = { Text("★ Saved ($favoritesCount)") },
                        modifier = Modifier.testTag("history_filter_saved")
                    )
                }

                OutlinedTextField(
                    value = historyQuery,
                    onValueChange = { historyQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("history_search_input"),
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    trailingIcon = {
                        if (historyQuery.isNotEmpty()) {
                            IconButton(onClick = { historyQuery = "" }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    placeholder = { Text("Search saved or past translations...") },
                    shape = RoundedCornerShape(16.dp)
                )

                if (filteredHistory.isEmpty()) {
                    Text(
                        text = if (showOnlyFavorites) "No starred phrases match your filter." else "No matching translations found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        filteredHistory.take(15).forEach { entry ->
                            val useEntryBijoy = preferences.bijoyOnlyOutput &&
                                entry.targetLangCode == "bn" &&
                                !entry.bijoyOutputText.isNullOrBlank()
                            val entryDisplayText = if (useEntryBijoy) entry.bijoyOutputText!! else entry.translatedText

                            Tactile3DCard(
                                bevelDepth = 3.dp,
                                contentPadding = PaddingValues(12.dp),
                                modifier = Modifier.clickable { onHistoryItemClick(entry) }
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${entry.sourceLangCode.uppercase()} -> ${entry.targetLangCode.uppercase()}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            if (entry.wasBijoyInput) {
                                                Text(
                                                    text = "• BIJOY",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.secondary
                                                )
                                            }
                                            Text(
                                                text = "• ${entry.inputMode}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(onClick = { onToggleHistoryFavorite(entry) }) {
                                                Icon(
                                                    imageVector = if (entry.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                                    contentDescription = stringResource(R.string.cd_save_favorite),
                                                    tint = if (entry.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            }
                                            IconButton(onClick = {
                                                onSpeakCustomText(entry.translatedText, entry.targetLangCode)
                                            }) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                                    contentDescription = stringResource(R.string.cd_speak_target),
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            }
                                            IconButton(onClick = {
                                                copyToClipboard(
                                                    context,
                                                    if (useEntryBijoy) "Bijoy Translation" else "Exact Translation",
                                                    entryDisplayText
                                                )
                                            }) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ContentCopy,
                                                    contentDescription = if (useEntryBijoy) {
                                                        stringResource(R.string.cd_copy_bijoy)
                                                    } else {
                                                        stringResource(R.string.cd_copy_unicode)
                                                    },
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            }
                                            IconButton(onClick = { onDeleteHistoryItem(entry.id) }) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete history entry",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            }
                                        }
                                    }

                                    Text(
                                        text = entry.normalizedSourceText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = entryDisplayText,
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontFamily = if (!useEntryBijoy && entry.targetLangCode == "bn") {
                                                HindSiliguriFontFamily
                                            } else {
                                                MaterialTheme.typography.bodyLarge.fontFamily
                                            }
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    // Searchable Language Picker Sheet
    if (pickingSourceLang != null) {
        val isSource = pickingSourceLang == true
        LanguagePickerSheet(
            title = if (isSource) "Translate From" else "Translate To",
            selectedCode = if (isSource) preferences.sourceLangCode else preferences.targetLangCode,
            downloadedModels = downloadedModels,
            onSelect = { lang ->
                if (isSource) onSelectSourceLanguage(lang.code) else onSelectTargetLanguage(lang.code)
                pickingSourceLang = null
            },
            onDismiss = { pickingSourceLang = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguagePickerSheet(
    title: String,
    selectedCode: String,
    downloadedModels: Set<String>,
    onSelect: (SupportedLanguage) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            LazyColumn(
                modifier = Modifier.height(420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(LanguageCatalog.languages, key = { it.code }) { lang ->
                    val isSelected = lang.code == selectedCode
                    val isOffline = lang.code in downloadedModels
                    Surface(
                        onClick = { onSelect(lang) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = lang.name,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = lang.nativeName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isOffline) {
                                StatusBadge3D(
                                    text = "Offline",
                                    icon = Icons.Rounded.CheckCircle,
                                    tint = EmeraldOffline
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}
