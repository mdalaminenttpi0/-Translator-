package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.aalens.AALensApp
import com.example.aalens.AALensDestination
import com.example.aalens.AALensIntroScreen
import com.example.aalens.AALensOverlayService
import com.example.aalens.AALensViewModel
import com.example.ui.theme.AALensTheme

class MainActivity : ComponentActivity() {

    private val viewModel: AALensViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialRoute = handleIncomingIntent(intent)
        val skipIntroForShareIntent = intent?.action == Intent.ACTION_SEND

        setContent {
            val preferences by viewModel.preferences.collectAsStateWithLifecycle()
            val useDarkTheme = when (preferences.themeMode) {
                "DARK" -> true
                "LIGHT" -> false
                else -> isSystemInDarkTheme()
            }

            AALensTheme(darkTheme = useDarkTheme) {
                var showIntro by rememberSaveable { mutableStateOf(!skipIntroForShareIntent) }

                LaunchedEffect(Unit) {
                    val notifGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                    if (notifGranted) {
                        AALensOverlayService.postStandbyNotification(this@MainActivity)
                    }
                }

                AnimatedContent(
                    targetState = showIntro,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(450)) togetherWith fadeOut(animationSpec = tween(450))
                    },
                    label = "introToApp"
                ) { isIntroVisible ->
                    if (isIntroVisible) {
                        AALensIntroScreen(
                            onIntroCompleted = { showIntro = false }
                        )
                    } else {
                        AALensApp(
                            viewModel = viewModel,
                            startDestination = initialRoute
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?): AALensDestination {
        if (intent == null) return AALensDestination.Translator
        if (intent.action == Intent.ACTION_SEND) {
            val type = intent.type.orEmpty()
            if (type.startsWith("image/")) {
                val imageUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (imageUri != null) {
                    viewModel.scanScreenImage(imageUri)
                    return AALensDestination.ScreenScan
                }
            } else if (type == "text/plain") {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                if (sharedText.isNotBlank()) {
                    viewModel.onSourceTextChanged(sharedText)
                    viewModel.translateCurrentText("SCREEN")
                    return AALensDestination.Translator
                }
            }
        }
        return AALensDestination.Translator
    }
}
