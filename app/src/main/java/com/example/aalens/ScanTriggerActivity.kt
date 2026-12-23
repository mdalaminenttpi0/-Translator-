package com.example.aalens

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity

/**
 * Transparent activity used by the notification "Scan Screen" button so Android
 * collapses the notification shade before capturing the underlying app or home screen.
 */
class ScanTriggerActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AALensLiveState.isLiveActive.value) {
            startActivity(Intent(this, ScreenCaptureAuthActivity::class.java))
            finish()
            return
        }
        handler.postDelayed({
            val scanIntent = Intent(applicationContext, AALensOverlayService::class.java).apply {
                action = AALensOverlayService.ACTION_SCAN_SCREEN
            }
            runCatching { applicationContext.startService(scanIntent) }
            if (!isFinishing && !isDestroyed) {
                finish()
            }
        }, 280L)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
