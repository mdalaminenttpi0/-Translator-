package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import androidx.compose.material3.Switch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.aalens.AALensLiveState
import com.example.aalens.AALensOverlayService
import com.example.aalens.AALensPreferences
import com.example.aalens.ScreenCaptureAuthActivity
import com.example.aalens.ScreenScanUiState
import com.example.ocr.GoogleLensHelper
import com.example.translation.LanguageCatalog
import kotlinx.coroutines.launch
import com.example.ui.components.StatusBadge3D
import com.example.ui.components.Tactile3DButton
import com.example.ui.components.Tactile3DCard
import com.example.ui.theme.EmeraldOffline
import com.example.ui.theme.HindSiliguriFontFamily
import java.io.File
import kotlin.math.roundToInt

@Composable
fun ScreenScanScreen(
    uiState: ScreenScanUiState,
    preferences: AALensPreferences,
    onImageSelected: (Uri) -> Unit,
    onDeepLensScan: (Uri) -> Unit,
    onSelectBlock: (Int?) -> Unit,
    onToggleArOverlay: (Boolean) -> Unit,
    onSpeakText: (String, String) -> Unit,
    onOpenInTranslator: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }

    val openCurrentImageInGoogleLens: () -> Unit = {
        val uri = uiState.selectedImageUri
        if (uri != null) {
            coroutineScope.launch {
                val shareUri = GoogleLensHelper.prepareShareableUriFromSource(context, uri) ?: uri
                val launched = GoogleLensHelper.openUriInGoogleLens(context, shareUri)
                if (!launched) {
                    Toast.makeText(
                        context,
                        "Google Lens app not installed • Running built-in Deep Lens Scan",
                        Toast.LENGTH_SHORT
                    ).show()
                    onDeepLensScan(uri)
                }
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let(onImageSelected)
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            pendingCaptureUri?.let(onImageSelected)
        }
    }

    val isLiveScreenActive by AALensLiveState.isLiveActive.collectAsStateWithLifecycle()

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            AALensOverlayService.postStandbyNotification(context)
        } else {
            Toast.makeText(context, "Allow notifications for quick screen toggle.", Toast.LENGTH_SHORT).show()
        }
        context.startActivity(Intent(context, ScreenCaptureAuthActivity::class.java))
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
            Column {
                Text(
                    text = "3D Screen & Photo OCR",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Auto-detects words, sentences & Bijoy ANSI -> ${targetLang.name}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Live Mobile Screen & Notification Toggle Card
            Tactile3DCard(
                containerColor = if (isLiveScreenActive) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surface
                },
                highlightColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f),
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
                                text = "Live Mobile Screen Translator",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (isLiveScreenActive) {
                                    "ON • Floating orb & notification button active across all apps."
                                } else {
                                    "Turn ON to translate your home screen or any app automatically."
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
                            modifier = Modifier.testTag("screen_tab_live_switch")
                        )
                    }
                    if (isLiveScreenActive) {
                        Tactile3DButton(
                            onClick = {
                                if (AALensLiveState.isLiveActive.value) {
                                    runCatching {
                                        context.startService(
                                            Intent(context, AALensOverlayService::class.java).apply {
                                                action = AALensOverlayService.ACTION_SCAN_SCREEN
                                            }
                                        )
                                    }
                                } else {
                                    context.startActivity(Intent(context, ScreenCaptureAuthActivity::class.java))
                                }
                            },
                            containerColor = EmeraldOffline,
                            modifier = Modifier.testTag("scan_current_screen_button")
                        ) {
                            Text("Scan Screen Now", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Pick Screenshot / Camera Capture 3D Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Tactile3DButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pick_screenshot_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = stringResource(R.string.cd_pick_screenshot),
                            modifier = Modifier.size(20.dp)
                        )
                        Text("Pick Screenshot", fontWeight = FontWeight.Bold)
                    }
                }

                Tactile3DButton(
                    onClick = {
                        val captureDir = File(context.cacheDir, "captures").apply { mkdirs() }
                        val photoFile = File(captureDir, "screen_${System.currentTimeMillis()}.jpg")
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            photoFile
                        )
                        pendingCaptureUri = uri
                        takePictureLauncher.launch(uri)
                    },
                    containerColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("capture_screen_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = stringResource(R.string.cd_capture_photo),
                            modifier = Modifier.size(20.dp)
                        )
                        Text("Capture Camera", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Hero Empty State or Live 3D AR Screenshot Viewport
            if (uiState.selectedImageUri == null) {
                Tactile3DCard(
                    enableInteractiveTilt = true,
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Column {
                        Image(
                            painter = painterResource(id = R.drawable.img_hero_translator_1798031313070),
                            contentDescription = stringResource(R.string.cd_hero_banner),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                        )
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Instant On-Device Screen Overlay",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Pick any screenshot or photo from your gallery, or share a screenshot directly from Android's screenshot preview to translate every block in 3D AR cards—even Bijoy ANSI text.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                val scanResult = uiState.scanResult
                val ratio = if (scanResult != null && scanResult.imageHeight > 0) {
                    (scanResult.imageWidth.toFloat() / scanResult.imageHeight.toFloat()).coerceIn(0.45f, 1.8f)
                } else {
                    0.65f
                }

                // Mode toggles
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = uiState.showArOverlay,
                        onClick = { onToggleArOverlay(true) },
                        label = { Text("3D AR Overlay") },
                        leadingIcon = { Icon(Icons.Rounded.ViewInAr, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = !uiState.showArOverlay,
                        onClick = { onToggleArOverlay(false) },
                        label = { Text("Clean Text List") }
                    )
                    FilterChip(
                        selected = false,
                        onClick = openCurrentImageInGoogleLens,
                        label = { Text(stringResource(R.string.action_google_lens)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.CenterFocusStrong,
                                contentDescription = stringResource(R.string.cd_open_google_lens),
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("open_google_lens_chip")
                    )
                    if (scanResult?.usedBlurRescue == true) {
                        StatusBadge3D(
                            text = "Blur Boost",
                            icon = Icons.Rounded.AutoAwesome,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (scanResult?.containsBijoyBlocks == true) {
                        StatusBadge3D(
                            text = "Bijoy Detected",
                            icon = Icons.Rounded.AutoAwesome,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                // Interactive Screenshot with AR Bounding Box Overlays
                Tactile3DCard(contentPadding = PaddingValues(8.dp)) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(ratio)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.Black.copy(alpha = 0.25f))
                    ) {
                        val boxWidthPx = constraints.maxWidth.toFloat()
                        val boxHeightPx = constraints.maxHeight.toFloat()

                        AsyncImage(
                            model = uiState.selectedImageUri,
                            contentDescription = "Selected screenshot for translation",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )

                        if (uiState.isScanning) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.45f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary)
                                    Text(
                                        text = "Scanning & translating on-device...",
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                            }
                        }

                        if (!uiState.isScanning && uiState.showArOverlay && scanResult != null) {
                            var holdingBlockId by remember(scanResult) { mutableStateOf<Int?>(null) }
                            scanResult.blocks.forEach { block ->
                                val isSelected = uiState.selectedBlockId == block.id
                                val isHolding = holdingBlockId == block.id
                                val useBijoyOnly = preferences.bijoyOnlyOutput && !block.translatedBijoyText.isNullOrBlank()
                                val displayBlockText = if (isHolding) {
                                    block.unicodeSourceText
                                } else if (useBijoyOnly) {
                                    block.translatedBijoyText!!
                                } else {
                                    block.translatedText
                                }
                                val outIsBn = block.translatedBijoyText != null || (targetLang.code == "bn" && block.detectedSourceLang != "bn")
                                val showBengaliFont = if (isHolding) {
                                    block.detectedSourceLang == "bn"
                                } else {
                                    !useBijoyOnly && outIsBn
                                }

                                val leftPx = (block.normalizedBounds.left * boxWidthPx).roundToInt().coerceAtLeast(2)
                                val topPx = (block.normalizedBounds.top * boxHeightPx).roundToInt().coerceAtLeast(2)
                                val widthDp = ((block.normalizedBounds.width() * maxWidth.value) + 8f).coerceIn(48f, maxWidth.value - 8f).dp
                                val heightDp = ((block.normalizedBounds.height() * maxHeight.value) + 4f).coerceAtLeast(22f).dp

                                Surface(
                                    modifier = Modifier
                                        .offset { IntOffset(leftPx, topPx) }
                                        .widthIn(min = 48.dp, max = widthDp)
                                        .padding(end = 2.dp)
                                        .pointerInput(block.id) {
                                            detectTapGestures(
                                                onPress = {
                                                    holdingBlockId = block.id
                                                    tryAwaitRelease()
                                                    holdingBlockId = null
                                                },
                                                onTap = { onSelectBlock(block.id) }
                                            )
                                        },
                                    shape = RoundedCornerShape(8.dp),
                                    color = when {
                                        isHolding -> Color(0xFF1E1B4B).copy(alpha = 0.96f)
                                        isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.94f)
                                        else -> Color(0xFF0D142A).copy(alpha = 0.90f)
                                    },
                                    border = BorderStroke(
                                        if (isHolding) 1.5.dp else 1.dp,
                                        when {
                                            isHolding -> Color(0xFFFBBF24)
                                            isSelected -> Color.White
                                            else -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.75f)
                                        }
                                    ),
                                    shadowElevation = if (isHolding) 10.dp else 5.dp
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .widthIn(min = 48.dp, max = widthDp)
                                            .padding(horizontal = 6.dp, vertical = 3.dp)
                                    ) {
                                        if (isHolding) {
                                            Text(
                                                text = "ORIGINAL • ${block.detectedSourceLang.uppercase()}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFFFBBF24),
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = displayBlockText,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFamily = if (showBengaliFont) {
                                                    HindSiliguriFontFamily
                                                } else {
                                                    MaterialTheme.typography.labelMedium.fontFamily
                                                }
                                            ),
                                            color = if (isHolding) Color(0xFFFEF08A) else Color.White,
                                            maxLines = if (isHolding) 6 else 4,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = if (heightDp > 28.dp) 1.dp else 0.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Error / Google Lens fallback notice
                AnimatedVisibility(visible = uiState.errorMessage != null) {
                    Tactile3DCard(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = uiState.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                            Tactile3DButton(
                                onClick = openCurrentImageInGoogleLens,
                                containerColor = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.testTag("fallback_google_lens_button")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CenterFocusStrong,
                                        contentDescription = stringResource(R.string.cd_open_google_lens),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text("Detect with Google Lens", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // Selected Block or Full Combined Extracted Translation Card
                if (scanResult != null && scanResult.blocks.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Extracted Blocks (${scanResult.blocks.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        TextButton(onClick = onOpenInTranslator) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open in Translator")
                        }
                    }

                    scanResult.blocks.forEach { block ->
                        val isSelected = uiState.selectedBlockId == block.id
                        val useBijoyOnly = preferences.bijoyOnlyOutput && !block.translatedBijoyText.isNullOrBlank()
                        val displayBlockText = if (useBijoyOnly) block.translatedBijoyText!! else block.translatedText

                        Tactile3DCard(
                            bevelDepth = if (isSelected) 6.dp else 3.dp,
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            contentPadding = PaddingValues(14.dp),
                            modifier = Modifier.clickable { onSelectBlock(block.id) }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "Block #${block.id + 1}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (block.isBijoyEncoded) {
                                            Text(
                                                text = "• Bijoy Input",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                        if (useBijoyOnly) {
                                            Text(
                                                text = "• Bijoy Only",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                    }

                                    Row {
                                        IconButton(onClick = { onSpeakText(block.translatedText, targetLang.code) }) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                                contentDescription = stringResource(R.string.cd_speak_target),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        IconButton(onClick = {
                                            copyToClipboard(
                                                context,
                                                if (useBijoyOnly) "Bijoy Translation" else "Exact Translation",
                                                displayBlockText
                                            )
                                        }) {
                                            Icon(
                                                imageVector = Icons.Rounded.ContentCopy,
                                                contentDescription = if (useBijoyOnly) {
                                                    stringResource(R.string.cd_copy_bijoy)
                                                } else {
                                                    stringResource(R.string.cd_copy_unicode)
                                                },
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = block.unicodeSourceText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = displayBlockText,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = if (!useBijoyOnly && targetLang.code == "bn") {
                                            HindSiliguriFontFamily
                                        } else {
                                            MaterialTheme.typography.titleMedium.fontFamily
                                        }
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
