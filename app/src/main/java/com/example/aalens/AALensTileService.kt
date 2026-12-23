package com.example.aalens

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.example.R

/**
 * Quick Settings Tile in the Android Notification Panel / Drawer allowing the user
 * to activate or deactivate AA Lens Live Screen Translator from anywhere.
 */
@RequiresApi(Build.VERSION_CODES.N)
class AALensTileService : TileService() {

    override fun onTileAdded() {
        super.onTileAdded()
        syncTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        if (AALensLiveState.isLiveActive.value) {
            runCatching {
                startService(
                    Intent(this, AALensOverlayService::class.java).apply {
                        action = AALensOverlayService.ACTION_TURN_OFF
                    }
                )
            }
            updateTileUi(isActive = false)
        } else {
            val authIntent = Intent(this, ScreenCaptureAuthActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    101,
                    authIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(authIntent)
            }
        }
    }

    private fun syncTileState() {
        updateTileUi(AALensLiveState.isLiveActive.value)
    }

    private fun updateTileUi(isActive: Boolean) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.app_name)
        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (isActive) {
                getString(R.string.tile_subtitle_active)
            } else {
                getString(R.string.tile_subtitle_inactive)
            }
        }
        runCatching { tile.updateTile() }
    }

    companion object {
        fun requestTileSync(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching {
                    requestListeningState(
                        context,
                        ComponentName(context, AALensTileService::class.java)
                    )
                }
            }
        }
    }
}
