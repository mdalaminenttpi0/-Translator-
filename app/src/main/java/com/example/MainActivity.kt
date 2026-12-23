package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.aalens.AALensApp
import com.example.aalens.AALensDestination
import com.example.aalens.AALensViewModel
import com.example.ui.theme.AALensTheme

class MainActivity : ComponentActivity() {

    private val viewModel: AALensViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialRoute = handleIncomingIntent(intent)

        setContent {
            AALensTheme {
                AALensApp(
                    viewModel = viewModel,
                    startDestination = initialRoute
                )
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
