package com.example.aalens

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R

/**
 * Full-screen intro animation player (no skip button) that automatically adjusts
 * video aspect ratio to fill the display and transitions into the main app on completion.
 */
@Composable
fun AALensIntroScreen(
    onIntroCompleted: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentOnComplete by rememberUpdatedState(onIntroCompleted)
    val videoUri = remember(context) {
        Uri.parse("android.resource://${context.packageName}/${R.raw.aa_lens_intro}")
    }

    val mediaPlayerHolder = remember { arrayOfNulls<MediaPlayer>(1) }
    val isPreparedHolder = remember { booleanArrayOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            isPreparedHolder[0] = false
            runCatching {
                mediaPlayerHolder[0]?.let { mp ->
                    if (mp.isPlaying) mp.stop()
                    mp.release()
                }
            }
            mediaPlayerHolder[0] = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TextureView(ctx).apply {
                    val textureView = this
                    isOpaque = true
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            val surface = Surface(surfaceTexture)
                            isPreparedHolder[0] = false
                            val player = MediaPlayer().apply {
                                setSurface(surface)
                                runCatching { setDataSource(ctx, videoUri) }
                                    .onFailure {
                                        currentOnComplete()
                                        return@apply
                                    }
                                isLooping = false
                                setOnPreparedListener { mp ->
                                    isPreparedHolder[0] = true
                                    runCatching {
                                        applyCenterCropTransform(textureView, mp.videoWidth, mp.videoHeight)
                                        mp.start()
                                    }.onFailure { currentOnComplete() }
                                }
                                setOnVideoSizeChangedListener { _, vw, vh ->
                                    applyCenterCropTransform(textureView, vw, vh)
                                }
                                setOnCompletionListener {
                                    currentOnComplete()
                                }
                                setOnErrorListener { _, _, _ ->
                                    currentOnComplete()
                                    true
                                }
                                runCatching { prepareAsync() }.onFailure { currentOnComplete() }
                            }
                            mediaPlayerHolder[0] = player
                        }

                        override fun onSurfaceTextureSizeChanged(
                            surface: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            if (isPreparedHolder[0]) {
                                mediaPlayerHolder[0]?.let { mp ->
                                    runCatching {
                                        applyCenterCropTransform(this@apply, mp.videoWidth, mp.videoHeight)
                                    }
                                }
                            }
                        }

                        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                            isPreparedHolder[0] = false
                            runCatching {
                                mediaPlayerHolder[0]?.let { mp ->
                                    if (mp.isPlaying) mp.stop()
                                    mp.release()
                                }
                            }
                            mediaPlayerHolder[0] = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                    }
                }
            }
        )
    }
}

private fun applyCenterCropTransform(textureView: TextureView, videoWidth: Int, videoHeight: Int) {
    if (videoWidth <= 0 || videoHeight <= 0) return
    val viewWidth = textureView.width.toFloat()
    val viewHeight = textureView.height.toFloat()
    if (viewWidth <= 0f || viewHeight <= 0f) return

    val videoRatio = videoWidth.toFloat() / videoHeight.toFloat()
    val viewRatio = viewWidth / viewHeight

    val scaleX: Float
    val scaleY: Float
    if (videoRatio > viewRatio) {
        scaleX = videoRatio / viewRatio
        scaleY = 1f
    } else {
        scaleX = 1f
        scaleY = viewRatio / videoRatio
    }

    val matrix = Matrix().apply {
        setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
    }
    textureView.setTransform(matrix)
}
