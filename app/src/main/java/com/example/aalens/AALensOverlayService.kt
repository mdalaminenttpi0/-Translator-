package com.example.aalens

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.res.ResourcesCompat
import com.example.MainActivity
import com.example.R
import com.example.ocr.ScreenOcrEngine
import com.example.ocr.ScreenScanMode
import com.example.ocr.ScreenScanResult
import com.example.ocr.ScreenTextBlock
import com.example.translation.LanguageCatalog
import com.example.translation.OfflineTranslatorManager
import com.example.voice.TtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object AALensLiveState {
    private val _isLiveActive = MutableStateFlow(false)
    val isLiveActive: StateFlow<Boolean> = _isLiveActive.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    internal fun setLiveActive(active: Boolean) {
        _isLiveActive.value = active
    }

    internal fun setScanning(scanning: Boolean) {
        _isScanning.value = scanning
    }
}

/**
 * Foreground service managing:
 * 1. Persistent interactive notification with Turn ON / Scan Screen / Turn OFF buttons.
 * 2. Draggable 3D floating AA Lens orb over the home screen and any app.
 * 3. Persistent MediaProjection + ImageReader capture pipeline + ML Kit auto word/sentence/language + Bijoy OCR overlay.
 */
class AALensOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private lateinit var windowManager: WindowManager
    private lateinit var prefsRepo: AALensPreferencesRepository
    private lateinit var translatorManager: OfflineTranslatorManager
    private lateinit var ocrEngine: ScreenOcrEngine
    private lateinit var ttsManager: TtsManager

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private val frameLock = Any()
    private var latestFrameBitmap: Bitmap? = null
    @Volatile
    private var lastCachedFrameAtMs: Long = 0L
    private val captureRequested = AtomicBoolean(false)
    private var pendingCaptureCallback: ((Bitmap?) -> Unit)? = null
    private var captureTimeoutRunnable: Runnable? = null

    private var floatingOrbView: View? = null
    private var scanningBannerView: View? = null
    private var overlayResultsView: View? = null
    private var areaSelectorView: View? = null
    private var currentScanMode: ScreenScanMode = ScreenScanMode.AUTO
    private var useReaderListMode: Boolean = false
    private var lastCropRect: RectF? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            mainHandler.post {
                turnOffLiveOverlay(postStandby = true)
            }
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            mainHandler.post {
                val safeW = width.coerceAtLeast(1)
                val safeH = height.coerceAtLeast(1)
                val projection = mediaProjection ?: return@post
                resizeOrRebuildVirtualDisplay(projection, safeW, safeH)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        prefsRepo = AALensPreferencesRepository(applicationContext)
        translatorManager = OfflineTranslatorManager()
        ocrEngine = ScreenOcrEngine(applicationContext, translatorManager)
        ttsManager = TtsManager(applicationContext)
        captureThread = HandlerThread("AALensCaptureThread").apply {
            start()
            captureHandler = Handler(looper)
        }
        createNotificationChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_PROJECTION -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode == Activity.RESULT_OK && resultData != null) {
                    startForegroundProjection(resultCode, resultData)
                } else {
                    turnOffLiveOverlay(postStandby = true)
                }
            }

            ACTION_SCAN_SCREEN -> {
                if (mediaProjection != null) {
                    captureAndTranslateCurrentScreen()
                } else {
                    val authIntent = Intent(this, ScreenCaptureAuthActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(authIntent)
                }
            }

            ACTION_TURN_OFF -> {
                turnOffLiveOverlay(postStandby = true)
            }

            ACTION_STOP_COMPLETELY -> {
                turnOffLiveOverlay(postStandby = false)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundProjection(resultCode: Int, resultData: Intent) {
        try {
            val activeNotif = buildActiveNotification(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    activeNotif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, activeNotif)
            }

            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            releaseCaptureResources()
            runCatching {
                mediaProjection?.unregisterCallback(projectionCallback)
                mediaProjection?.stop()
            }

            val projection = mgr.getMediaProjection(resultCode, resultData)?.apply {
                registerCallback(projectionCallback, mainHandler)
            }
            mediaProjection = projection

            if (projection != null) {
                val (w, h) = getScreenBounds()
                rebuildVirtualDisplay(projection, w, h)
                AALensLiveState.setLiveActive(true)
                AALensTileService.requestTileSync(this)
                if (Settings.canDrawOverlays(this)) {
                    showFloatingOrb()
                }
                // Warm EN <-> BN offline models in background so Bangla -> English is instant
                serviceScope.launch(Dispatchers.IO) {
                    val prefs = prefsRepo.preferencesFlow.first()
                    if (!prefs.offlineOnlyMode) {
                        runCatching { translatorManager.acquireTranslator("bn", "en", offlineOnly = false) }
                        runCatching { translatorManager.acquireTranslator("en", "bn", offlineOnly = false) }
                    }
                }
                Toast.makeText(
                    this,
                    "AA Lens ON! Tap orb to scan • Long-press orb for Area Crop.",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                turnOffLiveOverlay(postStandby = true)
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Could not start screen capture permission.", Toast.LENGTH_SHORT).show()
            turnOffLiveOverlay(postStandby = true)
        }
    }

    private fun resizeOrRebuildVirtualDisplay(projection: MediaProjection, width: Int, height: Int) {
        val currentVd = virtualDisplay
        if (currentVd == null) {
            rebuildVirtualDisplay(projection, width, height)
            return
        }
        val oldReader = imageReader
        if (oldReader != null && oldReader.width == width && oldReader.height == height) {
            return
        }
        try {
            val newReader = createConfiguredImageReader(width, height)
            val densityDpi = resources.displayMetrics.densityDpi
            currentVd.resize(width, height, densityDpi)
            currentVd.surface = newReader.surface
            imageReader = newReader
            runCatching { oldReader?.setOnImageAvailableListener(null, null) }
            runCatching { oldReader?.close() }
        } catch (_: Exception) {
            rebuildVirtualDisplay(projection, width, height)
        }
    }

    private fun createConfiguredImageReader(width: Int, height: Int): ImageReader {
        lastCachedFrameAtMs = 0L
        return ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).also { reader ->
            reader.setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                val now = SystemClock.elapsedRealtime()
                val needsImmediateCapture = captureRequested.compareAndSet(true, false)
                val cacheStale = (now - lastCachedFrameAtMs) >= 400L

                if (!needsImmediateCapture && !cacheStale) {
                    image.close()
                    return@setOnImageAvailableListener
                }

                val bmp = try {
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride.coerceAtLeast(1)
                    val rowStride = plane.rowStride
                    val imgW = image.width.coerceAtLeast(1)
                    val imgH = image.height.coerceAtLeast(1)
                    val rowPadding = (rowStride - pixelStride * imgW).coerceAtLeast(0)
                    val fullWidth = imgW + rowPadding / pixelStride
                    val rawBitmap = Bitmap.createBitmap(fullWidth, imgH, Bitmap.Config.ARGB_8888)
                    rawBitmap.copyPixelsFromBuffer(buffer)
                    val cropW = minOf(width, rawBitmap.width).coerceAtLeast(1)
                    val cropH = minOf(height, rawBitmap.height).coerceAtLeast(1)
                    if (fullWidth != cropW || imgH != cropH) {
                        Bitmap.createBitmap(rawBitmap, 0, 0, cropW, cropH).also {
                            rawBitmap.recycle()
                        }
                    } else {
                        rawBitmap
                    }
                } catch (_: Throwable) {
                    null
                } finally {
                    image.close()
                }

                if (bmp != null) {
                    val copyForLatest = runCatching { bmp.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                    if (copyForLatest != null) {
                        synchronized(frameLock) {
                            latestFrameBitmap?.recycle()
                            latestFrameBitmap = copyForLatest
                            lastCachedFrameAtMs = now
                        }
                    }

                    if (needsImmediateCapture) {
                        mainHandler.post {
                            captureTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                            captureTimeoutRunnable = null
                            val cb = pendingCaptureCallback
                            pendingCaptureCallback = null
                            cb?.invoke(bmp) ?: bmp.recycle()
                        }
                    } else {
                        bmp.recycle()
                    }
                } else if (needsImmediateCapture) {
                    // Re-arm so the timeout fallback can supply latestFrameBitmap if decode failed
                    captureRequested.set(true)
                }
            }, captureHandler)
        }
    }

    private fun rebuildVirtualDisplay(projection: MediaProjection, width: Int, height: Int) {
        releaseCaptureResources()
        val densityDpi = resources.displayMetrics.densityDpi

        try {
            val reader = createConfiguredImageReader(width, height)
            imageReader = reader
            virtualDisplay = projection.createVirtualDisplay(
                "AALensScreenCapture",
                width,
                height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                captureHandler
            )
        } catch (_: Exception) {
            releaseCaptureResources()
        }
    }

    private fun turnOffLiveOverlay(postStandby: Boolean) {
        captureRequested.set(false)
        captureTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        captureTimeoutRunnable = null
        pendingCaptureCallback = null

        hideScanningBanner()
        removeAreaSelector()
        removeResultsOverlay()
        removeFloatingOrb()
        releaseCaptureResources()
        synchronized(frameLock) {
            latestFrameBitmap?.recycle()
            latestFrameBitmap = null
        }
        runCatching {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        }
        mediaProjection = null
        AALensLiveState.setLiveActive(false)
        AALensLiveState.setScanning(false)
        AALensTileService.requestTileSync(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }

        if (postStandby) {
            postStandbyNotification(this)
        } else {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFICATION_ID)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showFloatingOrb() {
        if (floatingOrbView != null || !Settings.canDrawOverlays(this)) return

        val orbSizePx = dpToPx(58)
        val container = FrameLayout(this).apply {
            val bg = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#22D3EE"), Color.parseColor("#4F46E5"))
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dpToPx(2), Color.argb(225, 255, 255, 255))
            }
            background = bg
            elevation = dpToPx(12).toFloat()

            val icon = ImageView(context).apply {
                setImageResource(R.drawable.ic_aa_lens_tile)
                setColorFilter(Color.WHITE)
                val pad = dpToPx(13)
                setPadding(pad, pad, pad, pad)
            }
            addView(icon, FrameLayout.LayoutParams(orbSizePx, orbSizePx))
        }

        val (screenW, screenH) = getScreenBounds()
        val params = WindowManager.LayoutParams(
            orbSizePx,
            orbSizePx,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenW - orbSizePx - dpToPx(14)
            y = screenH / 3
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isClick = true
        var longPressTriggered = false
        val longPressRunnable = Runnable {
            if (isClick) {
                longPressTriggered = true
                showAreaSelectorOverlay()
            }
        }

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isClick = true
                    longPressTriggered = false
                    mainHandler.postDelayed(longPressRunnable, 480L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 12 || abs(dy) > 12) {
                        isClick = false
                        mainHandler.removeCallbacks(longPressRunnable)
                    }
                    if (!longPressTriggered) {
                        params.x = initialX + dx
                        params.y = initialY + dy
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    if (!longPressTriggered) {
                        if (isClick && event.action == MotionEvent.ACTION_UP) {
                            lastCropRect = null
                            captureAndTranslateCurrentScreen(null)
                        } else {
                            params.x = if (params.x + orbSizePx / 2 < screenW / 2) {
                                dpToPx(12)
                            } else {
                                screenW - orbSizePx - dpToPx(12)
                            }
                            runCatching { windowManager.updateViewLayout(container, params) }
                        }
                    }
                    true
                }
                else -> false
            }
        }

        floatingOrbView = container
        runCatching { windowManager.addView(container, params) }
    }

    private fun removeFloatingOrb() {
        floatingOrbView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        floatingOrbView = null
    }

    private fun showScanningBanner() {
        if (scanningBannerView != null || !Settings.canDrawOverlays(this)) return
        val banner = TextView(this).apply {
            text = "AA Lens • Auto-detecting & translating..."
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpToPx(16), dpToPx(10), dpToPx(16), dpToPx(10))
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 15, 23, 42))
                cornerRadius = dpToPx(24).toFloat()
                setStroke(dpToPx(1), Color.parseColor("#22D3EE"))
            }
            elevation = dpToPx(10).toFloat()
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dpToPx(44)
        }
        scanningBannerView = banner
        runCatching { windowManager.addView(banner, params) }
    }

    private fun hideScanningBanner() {
        scanningBannerView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        scanningBannerView = null
    }

    private fun removeResultsOverlay() {
        overlayResultsView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        overlayResultsView = null
    }

    private fun removeAreaSelector() {
        areaSelectorView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        areaSelectorView = null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showAreaSelectorOverlay() {
        if (!Settings.canDrawOverlays(this)) return
        removeResultsOverlay()
        removeAreaSelector()

        val (screenW, screenH) = getScreenBounds()
        val selectedRectPx = RectF(
            screenW * 0.1f,
            screenH * 0.28f,
            screenW * 0.9f,
            screenH * 0.56f
        )

        val scrimPaint = Paint().apply { color = Color.argb(145, 6, 10, 26) }
        val clearPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#22D3EE")
            style = Paint.Style.STROKE
            strokeWidth = dpToPx(3).toFloat()
        }

        val root = FrameLayout(this)
        val drawCanvas = object : View(this) {
            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)
                canvas.drawRoundRect(selectedRectPx, dpToPx(14).toFloat(), dpToPx(14).toFloat(), clearPaint)
                canvas.drawRoundRect(selectedRectPx, dpToPx(14).toFloat(), dpToPx(14).toFloat(), strokePaint)
            }
        }.apply {
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            var startX = 0f
            var startY = 0f
            setOnTouchListener { _, ev ->
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = ev.x
                        startY = ev.y
                        selectedRectPx.set(startX, startY, startX + dpToPx(24), startY + dpToPx(24))
                        invalidate()
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        selectedRectPx.set(
                            min(startX, ev.x).coerceIn(0f, width.toFloat()),
                            min(startY, ev.y).coerceIn(0f, height.toFloat()),
                            max(startX, ev.x).coerceIn(0f, width.toFloat()),
                            max(startY, ev.y).coerceIn(0f, height.toFloat())
                        )
                        invalidate()
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (selectedRectPx.width() < dpToPx(40) || selectedRectPx.height() < dpToPx(30)) {
                            val halfW = dpToPx(130).toFloat()
                            val halfH = dpToPx(55).toFloat()
                            selectedRectPx.set(
                                (ev.x - halfW).coerceIn(0f, width.toFloat()),
                                (ev.y - halfH).coerceIn(0f, height.toFloat()),
                                (ev.x + halfW).coerceIn(0f, width.toFloat()),
                                (ev.y + halfH).coerceIn(0f, height.toFloat())
                            )
                            invalidate()
                        }
                        true
                    }
                    else -> false
                }
            }
        }
        root.addView(drawCanvas, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val hintBanner = TextView(this).apply {
            text = "Drag box over any Bangla or English text"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpToPx(16), dpToPx(10), dpToPx(16), dpToPx(10))
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 15, 23, 42))
                cornerRadius = dpToPx(24).toFloat()
                setStroke(dpToPx(1), Color.parseColor("#22D3EE"))
            }
        }
        root.addView(
            hintBanner,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = dpToPx(44)
            }
        )

        val actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dpToPx(14), dpToPx(10), dpToPx(14), dpToPx(10))
            background = GradientDrawable().apply {
                setColor(Color.argb(242, 15, 23, 42))
                cornerRadius = dpToPx(28).toFloat()
                setStroke(dpToPx(1), Color.parseColor("#38BDF8"))
            }
            elevation = dpToPx(12).toFloat()
        }

        val translateAreaBtn = TextView(this).apply {
            text = "Translate Area"
            setTextColor(Color.parseColor("#34D399"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpToPx(16), dpToPx(8), dpToPx(16), dpToPx(8))
            setOnClickListener {
                val norm = RectF(
                    (selectedRectPx.left / screenW).coerceIn(0f, 1f),
                    (selectedRectPx.top / screenH).coerceIn(0f, 1f),
                    (selectedRectPx.right / screenW).coerceIn(0f, 1f),
                    (selectedRectPx.bottom / screenH).coerceIn(0f, 1f)
                )
                removeAreaSelector()
                lastCropRect = norm
                captureAndTranslateCurrentScreen(norm)
            }
        }

        val cancelBtn = TextView(this).apply {
            text = "Cancel"
            setTextColor(Color.parseColor("#FB7185"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpToPx(16), dpToPx(8), dpToPx(16), dpToPx(8))
            setOnClickListener { removeAreaSelector() }
        }

        actionBar.addView(translateAreaBtn)
        actionBar.addView(cancelBtn)

        root.addView(
            actionBar,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = dpToPx(44)
            }
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        areaSelectorView = root
        runCatching { windowManager.addView(root, params) }
    }

    private fun captureAndTranslateCurrentScreen(cropNormalizedRect: RectF? = lastCropRect) {
        val projection = mediaProjection
        if (projection == null) {
            val authIntent = Intent(this, ScreenCaptureAuthActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(authIntent)
            return
        }
        if (AALensLiveState.isScanning.value) return

        if (virtualDisplay == null || imageReader == null) {
            val (w, h) = getScreenBounds()
            rebuildVirtualDisplay(projection, w, h)
        }

        AALensLiveState.setScanning(true)
        removeAreaSelector()
        removeResultsOverlay()
        floatingOrbView?.visibility = View.GONE

        requestNextOrLatestFrame { bitmap ->
            floatingOrbView?.visibility = View.VISIBLE
            if (bitmap == null) {
                AALensLiveState.setScanning(false)
                Toast.makeText(this, "Could not capture screen frame. Try again.", Toast.LENGTH_SHORT).show()
                return@requestNextOrLatestFrame
            }

            showScanningBanner()
            serviceScope.launch {
                val prefs = prefsRepo.preferencesFlow.first()
                val result = try {
                    ocrEngine.scanBitmapAndTranslate(
                        bitmap = bitmap,
                        sourceCode = prefs.sourceLangCode,
                        targetCode = prefs.targetLangCode,
                        autoDecodeBijoy = prefs.autoDecodeBijoy,
                        offlineOnly = prefs.offlineOnlyMode,
                        autoDetectSourceLanguage = true,
                        scanMode = currentScanMode,
                        cropNormalizedRect = cropNormalizedRect
                    )
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
                hideScanningBanner()
                AALensLiveState.setScanning(false)

                result.onSuccess { scanResult ->
                    if (scanResult.blocks.isEmpty()) {
                        Toast.makeText(
                            this@AALensOverlayService,
                            "No readable Bangla or English text detected here.",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        showTranslatedOverlayCards(
                            scanResult = scanResult,
                            targetLangCode = prefs.targetLangCode,
                            bijoyOnlyOutput = prefs.bijoyOnlyOutput
                        )
                    }
                }.onFailure { err ->
                    Toast.makeText(
                        this@AALensOverlayService,
                        err.localizedMessage ?: "Screen translation failed.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun requestNextOrLatestFrame(onBitmapReady: (Bitmap?) -> Unit) {
        pendingCaptureCallback = onBitmapReady
        captureRequested.set(true)

        val timeout = Runnable {
            if (captureRequested.compareAndSet(true, false)) {
                val fallback = synchronized(frameLock) {
                    latestFrameBitmap?.let { bmp ->
                        if (!bmp.isRecycled) bmp.copy(Bitmap.Config.ARGB_8888, false) else null
                    }
                }
                val cb = pendingCaptureCallback
                pendingCaptureCallback = null
                cb?.invoke(fallback) ?: fallback?.recycle()
            }
        }
        captureTimeoutRunnable = timeout
        // Wait briefly for SurfaceFlinger to push a fresh frame without the orb; if static screen, use cached frame
        mainHandler.postDelayed(timeout, 320L)
    }

    private fun releaseCaptureResources() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { imageReader?.close() }
        imageReader = null
    }

    private fun showTranslatedOverlayCards(
        scanResult: ScreenScanResult,
        targetLangCode: String,
        bijoyOnlyOutput: Boolean
    ) {
        if (!Settings.canDrawOverlays(this)) return
        removeResultsOverlay()

        val (screenW, screenH) = getScreenBounds()
        val bengaliTypeface: Typeface? = runCatching {
            ResourcesCompat.getFont(this, R.font.hind_siliguri)
        }.getOrNull()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(105, 6, 10, 26))
            setOnClickListener { removeResultsOverlay() }
        }

        val controlBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val padH = dpToPx(10)
            val padV = dpToPx(8)
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                setColor(Color.argb(245, 15, 23, 42))
                cornerRadius = dpToPx(24).toFloat()
                setStroke(dpToPx(1), Color.parseColor("#38BDF8"))
            }
            elevation = dpToPx(12).toFloat()
        }

        val modeBtn = TextView(this).apply {
            text = currentScanMode.label
            setTextColor(Color.parseColor("#FBBF24"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpToPx(8), dpToPx(6), dpToPx(8), dpToPx(6))
            background = GradientDrawable().apply {
                setColor(Color.argb(45, 251, 191, 36))
                cornerRadius = dpToPx(12).toFloat()
            }
            setOnClickListener {
                val modes = ScreenScanMode.entries
                currentScanMode = modes[(modes.indexOf(currentScanMode) + 1) % modes.size]
                Toast.makeText(this@AALensOverlayService, "Mode: ${currentScanMode.label}", Toast.LENGTH_SHORT).show()
                captureAndTranslateCurrentScreen(lastCropRect)
            }
        }

        val areaBtn = TextView(this).apply {
            text = "Area"
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpToPx(8), dpToPx(6), dpToPx(8), dpToPx(6))
            setOnClickListener { showAreaSelectorOverlay() }
        }

        val viewModeBtn = TextView(this).apply {
            text = if (useReaderListMode) "AR" else "List"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpToPx(8), dpToPx(6), dpToPx(8), dpToPx(6))
            setOnClickListener {
                useReaderListMode = !useReaderListMode
                showTranslatedOverlayCards(scanResult, targetLangCode, bijoyOnlyOutput)
            }
        }

        val copyAllBtn = TextView(this).apply {
            text = "Copy"
            setTextColor(Color.parseColor("#34D399"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpToPx(8), dpToPx(6), dpToPx(8), dpToPx(6))
            setOnClickListener {
                val allText = scanResult.blocks.joinToString("\n") { block ->
                    if (bijoyOnlyOutput && !block.translatedBijoyText.isNullOrBlank()) {
                        block.translatedBijoyText
                    } else {
                        block.translatedText
                    }
                }
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("AA Lens Screen Translation", allText))
                Toast.makeText(
                    this@AALensOverlayService,
                    if (bijoyOnlyOutput) "Copied Bijoy text" else "Copied exact translation",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        val rescanBtn = TextView(this).apply {
            text = "Scan"
            setTextColor(Color.parseColor("#22D3EE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpToPx(8), dpToPx(6), dpToPx(8), dpToPx(6))
            setOnClickListener {
                lastCropRect = null
                captureAndTranslateCurrentScreen(null)
            }
        }

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#FB7185"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpToPx(8), dpToPx(6), dpToPx(6), dpToPx(6))
            setOnClickListener { removeResultsOverlay() }
        }

        controlBar.addView(modeBtn)
        controlBar.addView(spacer)
        controlBar.addView(areaBtn)
        controlBar.addView(viewModeBtn)
        controlBar.addView(copyAllBtn)
        controlBar.addView(rescanBtn)
        controlBar.addView(closeBtn)

        val barParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP
            setMargins(dpToPx(10), dpToPx(38), dpToPx(10), 0)
        }
        root.addView(controlBar, barParams)

        if (useReaderListMode) {
            val scrollView = ScrollView(this).apply {
                isVerticalScrollBarEnabled = true
            }
            val listCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(24))
            }
            scanResult.blocks.forEach { block ->
                val card = buildReaderListCard(block, targetLangCode, bijoyOnlyOutput, bengaliTypeface)
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dpToPx(10)
                }
                listCol.addView(card, lp)
            }
            scrollView.addView(listCol)
            val listParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                (screenH * 0.72f).toInt()
            ).apply {
                gravity = Gravity.TOP
                setMargins(dpToPx(8), dpToPx(96), dpToPx(8), dpToPx(16))
            }
            root.addView(scrollView, listParams)
        } else {
            val minCardWidth = minOf(dpToPx(130), (screenW - dpToPx(16)).coerceAtLeast(1))
            val minLeft = dpToPx(6)
            val maxLeft = (screenW - minCardWidth - dpToPx(8)).coerceAtLeast(minLeft)
            val minTop = dpToPx(96).coerceAtMost((screenH - dpToPx(40)).coerceAtLeast(0))
            val maxTop = (screenH - dpToPx(80)).coerceAtLeast(minTop)

            // Resolve vertical overlaps so floating cards never stack on top of each other
            val placedBoxes = mutableListOf<RectF>()
            val estRowHeight = dpToPx(54).toFloat()

            scanResult.blocks.forEach { block ->
                val card = buildOverlayBlockCard(block, targetLangCode, bijoyOnlyOutput, bengaliTypeface)
                val leftPx = (block.normalizedBounds.left * screenW).toInt().coerceIn(minLeft, maxLeft)
                var topPx = (block.normalizedBounds.top * screenH).toInt().coerceIn(minTop, maxTop)
                val maxAvailWidth = (screenW - leftPx - dpToPx(8)).coerceAtLeast(minCardWidth)
                val maxCardWidth = ((block.normalizedBounds.width() * screenW).toInt() + dpToPx(24))
                    .coerceIn(minCardWidth, maxAvailWidth)

                val rightPx = (leftPx + maxCardWidth).toFloat()
                placedBoxes.forEach { prev ->
                    val horizOverlap = leftPx < prev.right && rightPx > prev.left
                    if (horizOverlap && topPx < prev.bottom + dpToPx(6)) {
                        topPx = (prev.bottom + dpToPx(6)).toInt().coerceIn(minTop, maxTop)
                    }
                }
                val boxHeight = max(estRowHeight, block.normalizedBounds.height() * screenH)
                placedBoxes.add(RectF(leftPx.toFloat(), topPx.toFloat(), rightPx, topPx + boxHeight))

                val cardParams = FrameLayout.LayoutParams(
                    maxCardWidth,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    leftMargin = leftPx
                    topMargin = topPx
                }
                root.addView(card, cardParams)
            }
        }

        val overlayParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        overlayResultsView = root
        runCatching { windowManager.addView(root, overlayParams) }
    }

    private fun buildReaderListCard(
        block: ScreenTextBlock,
        targetLangCode: String,
        bijoyOnlyOutput: Boolean,
        bengaliTypeface: Typeface?
    ): View {
        val useBijoyOnly = bijoyOnlyOutput && !block.translatedBijoyText.isNullOrBlank()
        val displayText = if (useBijoyOnly) block.translatedBijoyText!! else block.translatedText
        val outIsBn = block.translatedBijoyText != null || (targetLangCode == "bn" && block.detectedSourceLang != "bn")

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(14), dpToPx(12), dpToPx(14), dpToPx(12))
            background = GradientDrawable().apply {
                setColor(Color.argb(242, 15, 23, 42))
                cornerRadius = dpToPx(16).toFloat()
                setStroke(dpToPx(1), Color.parseColor("#38BDF8"))
            }
            elevation = dpToPx(6).toFloat()

            val header = TextView(context).apply {
                text = buildString {
                    append(block.detectedSourceLang.uppercase())
                    append(" -> ")
                    append(if (outIsBn) "BN" else "EN")
                    if (useBijoyOnly) append(" • BIJOY ONLY")
                }
                setTextColor(Color.parseColor("#38BDF8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTypeface(typeface, Typeface.BOLD)
            }

            val sourceView = TextView(context).apply {
                text = block.unicodeSourceText
                setTextColor(Color.parseColor("#CBD5E1"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding(0, dpToPx(4), 0, dpToPx(4))
            }

            val translatedView = TextView(context).apply {
                text = displayText
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTypeface(
                    if (!useBijoyOnly && outIsBn && bengaliTypeface != null) bengaliTypeface else typeface,
                    Typeface.BOLD
                )
            }

            addView(header)
            addView(sourceView)
            addView(translatedView)

            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("AA Lens Translation", displayText))
                val speechCode = if (outIsBn) "bn" else "en"
                ttsManager.speak(block.translatedText, LanguageCatalog.byCode(speechCode).speechLocale)
                Toast.makeText(
                    context,
                    if (useBijoyOnly) "Copied Bijoy & speaking" else "Copied exact translation & speaking",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun buildOverlayBlockCard(
        block: ScreenTextBlock,
        targetLangCode: String,
        bijoyOnlyOutput: Boolean,
        bengaliTypeface: Typeface?
    ): View {
        val useBijoyOnly = bijoyOnlyOutput && !block.translatedBijoyText.isNullOrBlank()
        val displayText = if (useBijoyOnly) block.translatedBijoyText!! else block.translatedText
        val outIsBn = block.translatedBijoyText != null || (targetLangCode == "bn" && block.detectedSourceLang != "bn")

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(10), dpToPx(7), dpToPx(10), dpToPx(7))
            background = GradientDrawable().apply {
                setColor(Color.argb(232, 17, 24, 52))
                cornerRadius = dpToPx(12).toFloat()
                setStroke(
                    dpToPx(1),
                    if (block.isBijoyEncoded || useBijoyOnly) Color.parseColor("#22D3EE") else Color.parseColor("#818CF8")
                )
            }
            elevation = dpToPx(6).toFloat()

            val tagText = buildString {
                append(block.detectedSourceLang.uppercase())
                append("→")
                append(if (outIsBn) "BN" else "EN")
                if (useBijoyOnly) append(" • BIJOY ONLY")
                else if (block.isBijoyEncoded) append(" • BIJOY INPUT")
            }
            val badge = TextView(context).apply {
                text = tagText
                setTextColor(Color.parseColor("#38BDF8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                setTypeface(typeface, Typeface.BOLD)
            }

            val translatedView = TextView(context).apply {
                text = displayText
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                if (!useBijoyOnly && outIsBn && bengaliTypeface != null) {
                    typeface = bengaliTypeface
                }
            }

            addView(badge)
            addView(translatedView)

            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("AA Lens Translation", displayText))
                val speechCode = if (outIsBn) "bn" else "en"
                ttsManager.speak(block.translatedText, LanguageCatalog.byCode(speechCode).speechLocale)
                Toast.makeText(
                    context,
                    if (useBijoyOnly) "Copied Bijoy & speaking" else "Copied exact translation & speaking",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun getScreenBounds(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
        }
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        captureTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        hideScanningBanner()
        removeAreaSelector()
        removeResultsOverlay()
        removeFloatingOrb()
        releaseCaptureResources()
        synchronized(frameLock) {
            latestFrameBitmap?.recycle()
            latestFrameBitmap = null
        }
        runCatching {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        }
        captureThread?.quitSafely()
        captureThread = null
        ocrEngine.release()
        translatorManager.release()
        ttsManager.release()
        serviceScope.cancel()
    }

    companion object {
        const val CHANNEL_ID = "aa_lens_screen_translator"
        const val NOTIFICATION_ID = 7071

        const val ACTION_START_PROJECTION = "com.example.aalens.ACTION_START_PROJECTION"
        const val ACTION_SCAN_SCREEN = "com.example.aalens.ACTION_SCAN_SCREEN"
        const val ACTION_TURN_OFF = "com.example.aalens.ACTION_TURN_OFF"
        const val ACTION_STOP_COMPLETELY = "com.example.aalens.ACTION_STOP_COMPLETELY"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        fun createNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.notif_channel_desc)
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }

        fun postStandbyNotification(context: Context) {
            createNotificationChannel(context)
            val openAppIntent = PendingIntent.getActivity(
                context,
                1,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val turnOnIntent = PendingIntent.getActivity(
                context,
                2,
                Intent(context, ScreenCaptureAuthActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_aa_lens_tile)
                .setContentTitle(context.getString(R.string.notif_title))
                .setContentText(context.getString(R.string.notif_text_standby))
                .setContentIntent(openAppIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(
                    android.R.drawable.ic_media_play,
                    context.getString(R.string.notif_action_turn_on),
                    turnOnIntent
                )
                .build()

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            runCatching { nm.notify(NOTIFICATION_ID, notification) }
        }

        fun buildActiveNotification(context: Context): Notification {
            createNotificationChannel(context)
            val openAppIntent = PendingIntent.getActivity(
                context,
                1,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            // Use ScanTriggerActivity so Android automatically collapses the notification shade before capture
            val scanIntent = PendingIntent.getActivity(
                context,
                3,
                Intent(context, ScanTriggerActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val turnOffIntent = PendingIntent.getService(
                context,
                4,
                Intent(context, AALensOverlayService::class.java).apply { action = ACTION_TURN_OFF },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_aa_lens_tile)
                .setContentTitle(context.getString(R.string.notif_title))
                .setContentText(context.getString(R.string.notif_text_active))
                .setContentIntent(openAppIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(
                    android.R.drawable.ic_menu_camera,
                    context.getString(R.string.notif_action_scan_now),
                    scanIntent
                )
                .addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    context.getString(R.string.notif_action_turn_off),
                    turnOffIntent
                )
                .build()
        }
    }
}
