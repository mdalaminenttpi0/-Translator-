package com.example.ocr

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Helper to save captured screenshots/crops to FileProvider cache and launch
 * Google Lens reliably across devices. Returns false when no external Google Lens
 * app is installed so AA Lens can seamlessly run its built-in Deep Lens Scan.
 */
object GoogleLensHelper {

    private const val LENS_PACKAGE = "com.google.ar.lens"
    private const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"

    fun saveBitmapForLens(
        context: Context,
        bitmap: Bitmap,
        cropNormalizedRect: RectF? = null
    ): Uri? {
        if (bitmap.isRecycled) return null
        var cropped: Bitmap? = null
        return try {
            val fullW = bitmap.width.coerceAtLeast(1)
            val fullH = bitmap.height.coerceAtLeast(1)
            val isCrop = cropNormalizedRect != null &&
                cropNormalizedRect.width() > 0.03f &&
                cropNormalizedRect.height() > 0.03f

            val targetBitmap = if (isCrop && cropNormalizedRect != null) {
                val left = (cropNormalizedRect.left.coerceIn(0f, 0.95f) * fullW).toInt()
                val top = (cropNormalizedRect.top.coerceIn(0f, 0.95f) * fullH).toInt()
                val cropW = (cropNormalizedRect.width() * fullW).toInt().coerceIn(8, fullW - left)
                val cropH = (cropNormalizedRect.height() * fullH).toInt().coerceIn(8, fullH - top)
                Bitmap.createBitmap(bitmap, left, top, cropW, cropH).also { cropped = it }
            } else {
                bitmap
            }

            val captureDir = File(context.cacheDir, "captures").apply { mkdirs() }
            val outFile = File(captureDir, "aa_lens_capture.jpg")
            FileOutputStream(outFile).use { fos ->
                targetBitmap.compress(Bitmap.CompressFormat.JPEG, 94, fos)
            }
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
        } catch (_: Exception) {
            null
        } finally {
            val toRecycle = cropped
            if (toRecycle != null && !toRecycle.isRecycled) {
                toRecycle.recycle()
            }
        }
    }

    suspend fun prepareShareableUriFromSource(context: Context, sourceUri: Uri): Uri? =
        withContext(Dispatchers.IO) {
            val authority = "${context.packageName}.fileprovider"
            if (sourceUri.authority == authority) {
                return@withContext sourceUri
            }
            try {
                val captureDir = File(context.cacheDir, "captures").apply { mkdirs() }
                val outFile = File(captureDir, "aa_lens_capture.jpg")
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                } ?: return@withContext null
                FileProvider.getUriForFile(context, authority, outFile)
            } catch (_: Exception) {
                null
            }
        }

    fun isGoogleLensInstalled(context: Context): Boolean {
        val pm = context.packageManager
        val sendProbe = Intent(Intent.ACTION_SEND).setType("image/*")
        val resolved = queryActivitiesCompat(pm, sendProbe)
        val hasSendLens = resolved.any { info ->
            val pkg = info.activityInfo?.packageName.orEmpty()
            val cls = info.activityInfo?.name.orEmpty().lowercase()
            val label = runCatching { info.loadLabel(pm).toString().lowercase() }.getOrDefault("")
            pkg == LENS_PACKAGE ||
                (pkg == GOOGLE_APP_PACKAGE && (cls.contains("lens") || label.contains("lens"))) ||
                cls.contains("lens") ||
                label.contains("google lens")
        }
        if (hasSendLens) return true

        val hasStandaloneLauncher = pm.getLaunchIntentForPackage(LENS_PACKAGE) != null
        val hasDeepLink = Intent(Intent.ACTION_VIEW, Uri.parse("googleapp://lens")).resolveActivity(pm) != null
        return hasStandaloneLauncher || hasDeepLink
    }

    fun openUriInGoogleLens(context: Context, imageUri: Uri): Boolean {
        val pm = context.packageManager
        val baseSendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, imageUri)
            clipData = ClipData.newUri(context.contentResolver, "AA Lens Capture", imageUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        val resolved = queryActivitiesCompat(pm, baseSendIntent)

        // 1. Standalone Google Lens activity
        resolved.firstOrNull { it.activityInfo?.packageName == LENS_PACKAGE }?.let { info ->
            if (launchTargetedSend(context, baseSendIntent, imageUri, info)) return true
        }

        // 2. Google App's specific Lens activity (e.g. LensShareEntryPointActivity)
        resolved.firstOrNull { info ->
            val pkg = info.activityInfo?.packageName.orEmpty()
            val cls = info.activityInfo?.name.orEmpty().lowercase()
            val label = runCatching { info.loadLabel(pm).toString().lowercase() }.getOrDefault("")
            pkg == GOOGLE_APP_PACKAGE && (cls.contains("lens") || label.contains("lens"))
        }?.let { info ->
            if (launchTargetedSend(context, baseSendIntent, imageUri, info)) return true
        }

        // 3. Any other resolved activity explicitly naming Lens
        resolved.firstOrNull { info ->
            val pkg = info.activityInfo?.packageName.orEmpty().lowercase()
            val cls = info.activityInfo?.name.orEmpty().lowercase()
            val label = runCatching { info.loadLabel(pm).toString().lowercase() }.getOrDefault("")
            pkg != context.packageName && (pkg.contains("lens") || cls.contains("lens") || label.contains("lens"))
        }?.let { info ->
            if (launchTargetedSend(context, baseSendIntent, imageUri, info)) return true
        }

        // 4. Google App general image handler if installed
        resolved.firstOrNull { it.activityInfo?.packageName == GOOGLE_APP_PACKAGE }?.let { info ->
            if (launchTargetedSend(context, baseSendIntent, imageUri, info)) return true
        }

        // 5. Fallback deep link / launcher directly into Google Lens app if send filter wasn't exposed
        val deepLinkIntent = Intent(Intent.ACTION_VIEW, Uri.parse("googleapp://lens")).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (deepLinkIntent.resolveActivity(pm) != null) {
            if (runCatching { context.startActivity(deepLinkIntent); true }.getOrDefault(false)) {
                return true
            }
        }

        pm.getLaunchIntentForPackage(LENS_PACKAGE)?.let { launchIntent ->
            if (context !is Activity) launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(launchIntent); true }.getOrDefault(false)) {
                return true
            }
        }

        return false
    }

    private fun launchTargetedSend(
        context: Context,
        baseIntent: Intent,
        imageUri: Uri,
        info: ResolveInfo
    ): Boolean {
        val pkg = info.activityInfo?.packageName ?: return false
        val cls = info.activityInfo?.name ?: return false
        val targeted = Intent(baseIntent).setClassName(pkg, cls)
        return runCatching {
            context.grantUriPermission(pkg, imageUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(targeted)
            true
        }.getOrDefault(false)
    }

    private fun queryActivitiesCompat(pm: PackageManager, intent: Intent): List<ResolveInfo> {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            }
        }.getOrElse {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(intent, 0)
                }
            }.getOrDefault(emptyList())
        }
    }
}
