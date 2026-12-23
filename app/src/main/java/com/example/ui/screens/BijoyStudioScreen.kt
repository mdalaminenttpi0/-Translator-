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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.aalens.BijoyLabUiState
import com.example.ui.components.Tactile3DButton
import com.example.ui.components.Tactile3DCard
import com.example.ui.theme.HindSiliguriFontFamily

private val bijoySamples = listOf(
    "Avgvi †mvbvi evsjv" to "আমার সোনার বাংলা",
    "evsjv‡`k" to "বাংলাদেশ",
    "cÖhyw³ I wkÿv" to "প্রযুক্তি ও শিক্ষা",
    "Kg©ms¯’vb" to "কর্মসংস্থান"
)

@Composable
fun BijoyStudioScreen(
    uiState: BijoyLabUiState,
    onBijoyInputChange: (String) -> Unit,
    onUnicodeInputChange: (String) -> Unit,
    onSendUnicodeToTranslator: (String) -> Unit,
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
                    text = "Bijoy (SutonnyMJ) Lab",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Instant offline Bijoy ANSI <-> Unicode Bengali converter & translator bridge",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Card 1: Bijoy ANSI -> Unicode Bengali
            Tactile3DCard(
                enableInteractiveTilt = true,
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
                            Icon(
                                imageVector = Icons.Rounded.AutoFixHigh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "Bijoy ANSI -> Unicode",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        IconButton(onClick = {
                            copyToClipboard(context, "Unicode Bengali", uiState.unicodeResult)
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = stringResource(R.string.cd_copy_unicode)
                            )
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(bijoySamples) { (ansi, label) ->
                            AssistChip(
                                onClick = { onBijoyInputChange(ansi) },
                                label = { Text(label, fontFamily = HindSiliguriFontFamily) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = uiState.bijoyAnsiText,
                        onValueChange = onBijoyInputChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bijoy_input_field"),
                        minLines = 2,
                        maxLines = 4,
                        label = { Text("Bijoy (SutonnyMJ) Text") },
                        shape = RoundedCornerShape(16.dp)
                    )

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "Converted Unicode Bengali",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = uiState.unicodeResult.ifBlank { "Type or paste Bijoy ANSI above..." },
                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = HindSiliguriFontFamily),
                                modifier = Modifier.testTag("bijoy_to_unicode_result")
                            )
                        }
                    }

                    Tactile3DButton(
                        onClick = { onSendUnicodeToTranslator(uiState.unicodeResult) },
                        enabled = uiState.unicodeResult.isNotBlank(),
                        modifier = Modifier.testTag("send_bijoy_to_translator_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("Translate Decoded Bengali", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Card 2: Unicode Bengali -> Bijoy ANSI
            Tactile3DCard(
                contentPadding = PaddingValues(16.dp),
                highlightColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Unicode -> Bijoy (SutonnyMJ)",
                            style = MaterialTheme.typography.titleLarge
                        )
                        IconButton(onClick = {
                            copyToClipboard(context, "Bijoy ANSI", uiState.bijoyResult)
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = stringResource(R.string.cd_copy_bijoy)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = uiState.unicodeInputText,
                        onValueChange = onUnicodeInputChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("unicode_input_field"),
                        minLines = 2,
                        maxLines = 4,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = HindSiliguriFontFamily),
                        label = { Text("Unicode Bengali Text") },
                        shape = RoundedCornerShape(16.dp)
                    )

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "Bijoy ANSI Output (Ready for SutonnyMJ)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = uiState.bijoyResult.ifBlank { "Type Unicode Bengali above..." },
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.testTag("unicode_to_bijoy_result")
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
