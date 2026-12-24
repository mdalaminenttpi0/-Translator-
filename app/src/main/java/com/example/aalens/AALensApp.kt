package com.example.aalens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.ui.screens.BijoyStudioScreen
import com.example.ui.screens.OfflinePacksScreen
import com.example.ui.screens.ScreenScanScreen
import com.example.ui.screens.TranslatorScreen
import kotlinx.serialization.Serializable

@Serializable
sealed interface AALensDestination {
    @Serializable
    data object Translator : AALensDestination

    @Serializable
    data object ScreenScan : AALensDestination

    @Serializable
    data object BijoyLab : AALensDestination

    @Serializable
    data object OfflinePacks : AALensDestination
}

private data class AALensNavTab(
    val route: AALensDestination,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun AALensApp(
    viewModel: AALensViewModel,
    startDestination: AALensDestination = AALensDestination.Translator
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val translatorState by viewModel.translatorState.collectAsStateWithLifecycle()
    val screenScanState by viewModel.screenScanState.collectAsStateWithLifecycle()
    val bijoyLabState by viewModel.bijoyLabState.collectAsStateWithLifecycle()
    val downloadedModels by viewModel.downloadedModels.collectAsStateWithLifecycle()
    val downloadingModels by viewModel.downloadingModels.collectAsStateWithLifecycle()
    val isPairOfflineReady by viewModel.isCurrentPairOfflineReady.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val historyList by viewModel.historyList.collectAsStateWithLifecycle()

    val tabs = listOf(
        AALensNavTab(
            route = AALensDestination.Translator,
            labelRes = R.string.nav_translator,
            selectedIcon = Icons.Rounded.Translate,
            unselectedIcon = Icons.Outlined.Translate,
            testTag = "nav_tab_translator"
        ),
        AALensNavTab(
            route = AALensDestination.ScreenScan,
            labelRes = R.string.nav_screen_ocr,
            selectedIcon = Icons.Rounded.DocumentScanner,
            unselectedIcon = Icons.Outlined.DocumentScanner,
            testTag = "nav_tab_screen_scan"
        ),
        AALensNavTab(
            route = AALensDestination.BijoyLab,
            labelRes = R.string.nav_bijoy_studio,
            selectedIcon = Icons.Rounded.AutoFixHigh,
            unselectedIcon = Icons.Outlined.AutoFixHigh,
            testTag = "nav_tab_bijoy_lab"
        ),
        AALensNavTab(
            route = AALensDestination.OfflinePacks,
            labelRes = R.string.nav_offline_packs,
            selectedIcon = Icons.Rounded.CloudDownload,
            unselectedIcon = Icons.Outlined.CloudDownload,
            testTag = "nav_tab_offline"
        )
    )

    val navigateToTab: (AALensDestination) -> Unit = { dest ->
        navController.navigate(dest) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
        ) {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (!useNavigationRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                        ) {
                            tabs.forEach { tab ->
                                val selected = currentDestination?.hasRoute(tab.route::class) == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
                        ) {
                            tabs.forEach { tab ->
                                val selected = currentDestination?.hasRoute(tab.route::class) == true
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = startDestination,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable<AALensDestination.Translator> {
                            TranslatorScreen(
                                uiState = translatorState,
                                preferences = preferences,
                                downloadedModels = downloadedModels,
                                isPairOfflineReady = isPairOfflineReady,
                                isOnline = isOnline,
                                voiceState = voiceState,
                                historyList = historyList,
                                onSourceTextChange = viewModel::onSourceTextChanged,
                                onTranslateClick = { viewModel.translateCurrentText("TEXT") },
                                onStartVoice = viewModel::startVoiceTranslation,
                                onStopVoice = viewModel::stopVoiceTranslation,
                                onVoiceFallbackResult = viewModel::handleVoiceFallbackResult,
                                onCreateFallbackSpeechIntent = viewModel.voiceManager::createFallbackSpeechIntent,
                                onSpeakSource = viewModel::speakSourceText,
                                onSpeakTarget = viewModel::speakTranslatedText,
                                onSwapLanguages = viewModel::swapLanguages,
                                onSelectSourceLanguage = viewModel::setSourceLanguage,
                                onSelectTargetLanguage = viewModel::setTargetLanguage,
                                onClearText = viewModel::clearTranslator,
                                onToggleFavorite = viewModel::toggleCurrentFavorite,
                                onToggleHistoryFavorite = viewModel::toggleHistoryFavorite,
                                onClearNonFavoriteHistory = viewModel::clearNonFavoriteHistory,
                                onSpeakCustomText = viewModel::speakCustomText,
                                onHistoryItemClick = viewModel::loadHistoryItem,
                                onDeleteHistoryItem = viewModel::deleteHistoryEntry,
                                onNavigateToScreenScan = { navigateToTab(AALensDestination.ScreenScan) },
                                onNavigateToOfflinePacks = { navigateToTab(AALensDestination.OfflinePacks) }
                            )
                        }

                        composable<AALensDestination.ScreenScan> {
                            ScreenScanScreen(
                                uiState = screenScanState,
                                preferences = preferences,
                                onImageSelected = { uri -> viewModel.scanScreenImage(uri, deepLensMode = false) },
                                onDeepLensScan = { uri -> viewModel.scanScreenImage(uri, deepLensMode = true) },
                                onSelectBlock = viewModel::selectScannedBlock,
                                onToggleArOverlay = viewModel::toggleArOverlay,
                                onSpeakText = viewModel::speakCustomText,
                                onOpenInTranslator = {
                                    viewModel.sendScannedResultToTranslator()
                                    navigateToTab(AALensDestination.Translator)
                                }
                            )
                        }

                        composable<AALensDestination.BijoyLab> {
                            BijoyStudioScreen(
                                uiState = bijoyLabState,
                                onBijoyInputChange = viewModel::onBijoyAnsiChanged,
                                onUnicodeInputChange = viewModel::onUnicodeInputChanged,
                                onSendUnicodeToTranslator = { unicode ->
                                    viewModel.sendUnicodeToTranslator(unicode)
                                    navigateToTab(AALensDestination.Translator)
                                }
                            )
                        }

                        composable<AALensDestination.OfflinePacks> {
                            OfflinePacksScreen(
                                preferences = preferences,
                                downloadedModels = downloadedModels,
                                downloadingModels = downloadingModels,
                                onDownloadPack = viewModel::downloadLanguagePack,
                                onDownloadRecommendedEnBn = viewModel::downloadRecommendedEnBnBundle,
                                onDeletePack = viewModel::deleteLanguagePack,
                                onSetAutoDecodeBijoy = viewModel::setAutoDecodeBijoy,
                                onSetOfflineOnly = viewModel::setOfflineOnlyMode,
                                onSetBijoyOnlyOutput = viewModel::setBijoyOnlyOutput,
                                onSetInstantTranslate = viewModel::setInstantTranslateEnabled,
                                onSetThemeMode = viewModel::setThemeMode,
                                onSetDigitalBlurBoost = viewModel::setDigitalBlurBoost
                            )
                        }
                    }
                }
            }
        }
    }
}
