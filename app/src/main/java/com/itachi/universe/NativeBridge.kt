package com.itachi.universe

import android.app.Activity
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.widget.Toast

class NativeBridge(
    private val activity: Activity,
    private val userAgentProvider: () -> String
) {

    @JavascriptInterface
    fun isNative(): Boolean = true

    @JavascriptInterface
    fun deviceId(): String = DeviceId.get(activity)

    @JavascriptInterface
    fun deviceModel(): String {
        val brand = (Build.MANUFACTURER ?: "").trim()
        val model = (Build.MODEL ?: "").trim()
        return when {
            model.isEmpty() -> brand.ifEmpty { "Android" }
            brand.isEmpty() || model.startsWith(brand, ignoreCase = true) -> model
            else -> "${brand.replaceFirstChar { it.uppercase() }} $model"
        }
    }

    @JavascriptInterface
    fun versionCode(): Int = BuildConfig.VERSION_CODE

    @JavascriptInterface
    fun versionName(): String = BuildConfig.VERSION_NAME

    @JavascriptInterface
    fun downloadFile(url: String?, filename: String?) {
        if (url.isNullOrBlank()) {
            toast("Invalid download URL")
            return
        }
        activity.runOnUiThread {
            try {
                val absUrl = resolveUrl(url)
                val uri = Uri.parse(absUrl)
                val cleanName = sanitizeFilename(
                    filename?.takeIf { it.isNotBlank() }
                        ?: URLUtil.guessFileName(absUrl, null, null)
                )

                val request = DownloadManager.Request(uri).apply {
                    setTitle(cleanName)
                    setDescription("Downloading via Itachi Universe")
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, cleanName)
                    setAllowedOverMetered(true)
                    setAllowedOverRoaming(true)

                    val cookies = CookieManager.getInstance().getCookie(absUrl)
                    if (!cookies.isNullOrBlank()) {
                        addRequestHeader("Cookie", cookies)
                    }
                    val ua = userAgentProvider()
                    if (ua.isNotBlank()) {
                        addRequestHeader("User-Agent", ua)
                    }
                    addRequestHeader("X-Itachi-App", "native-android")
                    val devId = DeviceId.get(activity)
                    addRequestHeader("X-Itachi-Device-Id", devId)
                    addRequestHeader("X-Device-Id", devId)

                    val ext = MimeTypeMap.getFileExtensionFromUrl(cleanName)
                    val mime = if (!ext.isNullOrBlank()) {
                        MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase())
                    } else null
                    if (!mime.isNullOrBlank()) {
                        setMimeType(mime)
                    }
                }

                val dm = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                Toast.makeText(activity, "Downloading $cleanName", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(activity, "Download failed: ${e.localizedMessage ?: "error"}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @JavascriptInterface
    fun setScreenSecure(enabled: Boolean) {
        activity.runOnUiThread {
            if (enabled) {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    @JavascriptInterface
    fun openExternalUrl(url: String?) {
        if (url.isNullOrBlank()) return
        activity.runOnUiThread {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(resolveUrl(url))).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activity.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(activity, "No app found to open link", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(activity, "Unable to open link", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @JavascriptInterface
    fun toast(message: String?) {
        if (message.isNullOrBlank()) return
        activity.runOnUiThread {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        }
    }


    private fun resolveUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.contains("://") ||
            trimmed.startsWith("mailto:", ignoreCase = true) ||
            trimmed.startsWith("tel:", ignoreCase = true)
        ) {
            return trimmed
        }
        val base = Uri.parse(BuildConfig.WEB_APP_URL)
        val origin = buildString {
            append(base.scheme ?: "https")
            append("://")
            append(base.authority ?: "")
        }
        return if (trimmed.startsWith("/")) "$origin$trimmed" else "$origin/$trimmed"
    }

    private fun sanitizeFilename(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
            .replace(Regex("\\s+"), " ")
            .trim('.', ' ')
        return if (cleaned.isNotEmpty()) cleaned else "download_${System.currentTimeMillis()}"
    }
}
