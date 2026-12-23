package com.example.ui.screens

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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.aalens.AALensPreferences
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
    onDeletePack: (String) -> Unit,
    onSetAutoDecodeBijoy: (Boolean) -> Unit,
    onSetOfflineOnly: (Boolean) -> Unit,
    onSetShowBijoyOutput: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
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
                    text = "Offline Packs & Bijoy Engine",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Download compact on-device ML Kit models (~30 MB each) for 100% airplane-mode translation",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Preferences 3D Card
            Tactile3DCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Engine Preferences",
                        style = MaterialTheme.typography.titleLarge
                    )

                    SettingToggleRow(
                        title = "Auto-Detect Bijoy ANSI",
                        subtitle = "Automatically decode SutonnyMJ / Bijoy text before translating",
                        checked = preferences.autoDecodeBijoy,
                        onCheckedChange = onSetAutoDecodeBijoy,
                        testTag = "toggle_auto_bijoy"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    SettingToggleRow(
                        title = "Show Bijoy Output Card",
                        subtitle = "Generate 1-tap copyable Bijoy ANSI alongside Bengali Unicode",
                        checked = preferences.showBijoyOutput,
                        onCheckedChange = onSetShowBijoyOutput,
                        testTag = "toggle_show_bijoy"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    SettingToggleRow(
                        title = "Strict Offline-Only Mode",
                        subtitle = "Block network model downloads and prefer offline speech recognition",
                        checked = preferences.offlineOnlyMode,
                        onCheckedChange = onSetOfflineOnly,
                        testTag = "toggle_offline_only"
                    )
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
