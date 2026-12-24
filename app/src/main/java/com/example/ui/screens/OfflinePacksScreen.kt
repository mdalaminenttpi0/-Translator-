package com.example.ui.screens

import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.aalens.AALensPreferences
import com.example.aalens.AALensTileService
import com.example.translation.LanguageCatalog
import com.example.ui.components.StatusBadge3D
import com.example.ui.components.Tactile3DCard
import com.example.ui.theme.EmeraldOffline

@Composable
fun OfflinePacksScreen(
    preferences: AALensPreferences,
    downloadedModels: Set<String>,
    downloadingModels: Set<String>,
    onDownloadPack: (String) -> Unit,
    onDownloadRecommendedEnBn: () -> Unit,
    onDeletePack: (String) -> Unit,
    onSetAutoDecodeBijoy: (Boolean) -> Unit,
    onSetOfflineOnly: (Boolean) -> Unit,
    onSetBijoyOnlyOutput: (Boolean) -> Unit,
    onSetInstantTranslate: (Boolean) -> Unit,
    onSetThemeMode: (String) -> Unit,
    onSetDigitalBlurBoost: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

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
            Column {
                Text(
                    text = "Settings & Offline Packs",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Choose output format (Bijoy Only vs Exact Copy), Quick Settings drawer tile, & offline models",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Preferences 3D Card
            Tactile3DCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Translation & Output Settings",
                        style = MaterialTheme.typography.titleLarge
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Translation Output & Copy Format",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (preferences.bijoyOnlyOutput) {
                                "Bijoy Only selected: Translations & copy output ONLY Bijoy (SutonnyMJ)."
                            } else {
                                "Exact Copy selected: Translations show & copy verbatim without Bijoy conversion."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilterChip(
                                selected = !preferences.bijoyOnlyOutput,
                                onClick = { onSetBijoyOnlyOutput(false) },
                                label = { Text("Exact Copy (Default)") },
                                modifier = Modifier.testTag("chip_output_exact")
                            )
                            FilterChip(
                                selected = preferences.bijoyOnlyOutput,
                                onClick = { onSetBijoyOnlyOutput(true) },
                                label = { Text("Bijoy Only (বিজয়)") },
                                modifier = Modifier.testTag("chip_output_bijoy_only")
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    SettingToggleRow(
                        title = "Instant Live Typing Translation",
                        subtitle = "Automatically translate as you type or paste without extra clicks",
                        checked = preferences.instantTranslateEnabled,
                        onCheckedChange = onSetInstantTranslate,
                        testTag = "toggle_instant_translate"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "App Theme Appearance",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("SYSTEM" to "System", "LIGHT" to "Light", "DARK" to "Dark").forEach { (modeKey, label) ->
                                FilterChip(
                                    selected = preferences.themeMode == modeKey,
                                    onClick = { onSetThemeMode(modeKey) },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("theme_chip_$modeKey")
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    SettingToggleRow(
                        title = "Digital Blur & Low-Contrast OCR",
                        subtitle = "5x5 unsharp deblurring, auto-upscale, mixed light/dark polarity, & Sauvola rescue pass",
                        checked = preferences.digitalBlurBoost,
                        onCheckedChange = onSetDigitalBlurBoost,
                        testTag = "toggle_digital_blur_boost"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    SettingToggleRow(
                        title = "Auto-Detect Bijoy Input",
                        subtitle = "Automatically decode SutonnyMJ / Bijoy input text before translating",
                        checked = preferences.autoDecodeBijoy,
                        onCheckedChange = onSetAutoDecodeBijoy,
                        testTag = "toggle_auto_bijoy"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    SettingToggleRow(
                        title = "Strict Offline-Only Mode",
                        subtitle = "Block network model downloads and prefer offline speech recognition",
                        checked = preferences.offlineOnlyMode,
                        onCheckedChange = onSetOfflineOnly,
                        testTag = "toggle_offline_only"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Notification Panel Quick Tile",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Add AA Lens to your swipe-down Notification Drawer (Quick Settings) to activate from any screen.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    val sbm = context.getSystemService(StatusBarManager::class.java)
                                    sbm?.requestAddTileService(
                                        ComponentName(context, AALensTileService::class.java),
                                        context.getString(R.string.app_name),
                                        Icon.createWithResource(context, R.drawable.ic_aa_lens_tile),
                                        context.mainExecutor
                                    ) { result ->
                                        val msg = if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                                            result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                                        ) {
                                            "AA Lens Quick Tile ready in your Notification Panel!"
                                        } else {
                                            "You can add 'AA Lens' anytime by tapping Edit in your Notification Panel."
                                        }
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    Toast.makeText(
                                        context,
                                        "Swipe down Notification Panel -> Edit -> drag 'AA Lens' tile to activate anytime.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            modifier = Modifier.testTag("add_quick_tile_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddToHomeScreen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = " Add to Notification Panel",
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }
                }
            }

            // Language Packs List
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "On-Device Language Models",
                    style = MaterialTheme.typography.titleLarge
                )
                StatusBadge3D(
                    text = "${downloadedModels.size} Installed",
                    icon = Icons.Rounded.CloudDone,
                    tint = EmeraldOffline
                )
            }

            if ("en" !in downloadedModels || "bn" !in downloadedModels) {
                val bundleDownloading = "en" in downloadingModels || "bn" in downloadingModels
                Tactile3DCard(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = "Essential Offline Bundle (EN + BN)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "One tap to make Bangla <-> English text & screen translation 100% offline.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = onDownloadRecommendedEnBn,
                            enabled = !bundleDownloading,
                            modifier = Modifier.testTag("download_en_bn_bundle_button")
                        ) {
                            Text(if (bundleDownloading) "Downloading..." else "Install Both")
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LanguageCatalog.languages.forEach { lang ->
                    val isDownloaded = lang.code in downloadedModels
                    val isDownloading = lang.code in downloadingModels

                    Tactile3DCard(
                        bevelDepth = 3.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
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

                            when {
                                isDownloading -> {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(26.dp),
                                        strokeWidth = 2.5.dp
                                    )
                                }
                                isDownloaded -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        StatusBadge3D(
                                            text = "Ready",
                                            icon = Icons.Rounded.CheckCircle,
                                            tint = EmeraldOffline
                                        )
                                        if (lang.code != "en") {
                                            IconButton(
                                                onClick = { onDeletePack(lang.code) },
                                                modifier = Modifier.testTag("delete_pack_${lang.code}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete ${lang.name} offline pack",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    IconButton(
                                        onClick = { onDownloadPack(lang.code) },
                                        modifier = Modifier.testTag("download_pack_${lang.code}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = "Download ${lang.name} offline pack",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
