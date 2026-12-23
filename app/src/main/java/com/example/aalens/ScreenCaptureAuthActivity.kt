package com.example.aalens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * Transparent trampoline activity invoked from the notification "Turn ON" button or app UI
 * to request Overlay permission (if missing) and MediaProjection screen capture consent.
 */
class ScreenCaptureAuthActivity : ComponentActivity() {

    private var waitingForOverlayReturn = false

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, AALensOverlayService::class.java).apply {
                action = AALensOverlayService.ACTION_START_PROJECTION
                putExtra(AALensOverlayService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(AALensOverlayService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
        } else {
            Toast.makeText(this, "Screen capture permission is needed to translate screen.", Toast.LENGTH_SHORT).show()
            AALensOverlayService.postStandbyNotification(this)
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        proceedWithPermissions()
    }

    override fun onResume() {
        super.onResume()
        if (waitingForOverlayReturn) {
            waitingForOverlayReturn = false
            window.decorView.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    if (Settings.canDrawOverlays(this)) {
                        requestMediaProjection()
                    } else {
                        Toast.makeText(
                            this,
                            "Overlay permission required for floating screen translation.",
                            Toast.LENGTH_SHORT
                        ).show()
                        AALensOverlayService.postStandbyNotification(this)
                        finish()
                    }
                }
            }, 150L)
        }
    }

    private fun proceedWithPermissions() {
        if (!Settings.canDrawOverlays(this)) {
            waitingForOverlayReturn = true
            Toast.makeText(
                this,
                "Allow 'Display over other apps' so AA Lens can translate your screen.",
                Toast.LENGTH_LONG
            ).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } else {
            requestMediaProjection()
        }
    }

    private fun requestMediaProjection() {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mgr.createScreenCaptureIntent(
                android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay()
            )
        } else {
            mgr.createScreenCaptureIntent()
        }
        screenCaptureLauncher.launch(captureIntent)
    }
}
