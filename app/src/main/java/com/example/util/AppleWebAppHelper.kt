package com.example.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Base64
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Provides cross-platform access for Apple iPhone & iPad users via an installable
 * Mobile Safari Liquid Glass Web App standalone HTML bundle (`KRS_Bullion_iPhone_Safari_App.html`)
 * or optional custom-hosted HTTPS URL (never routing to broken 404 URLs or un-openable data URIs).
 */
object AppleWebAppHelper {

    private const val PREFS_NAME = "krs_ios_webapp_prefs"
    private const val KEY_CUSTOM_IOS_URL = "custom_ios_hosted_url"

    const val SHARE_IOS_WEB_APP_FILENAME = "KRS_Bullion_iPhone_Safari_App.html"

    /**
     * Retained for API compatibility; empty unless the user hosts the /ios web bundle on their
     * own HTTPS domain, preventing broken 404 links.
     */
    const val IOS_WEB_APP_URL = ""

    fun isValidPublicIosUrl(url: String?): Boolean {
        val trimmed = url?.trim().orEmpty()
        if (!AdminSecurityHelper.isSafeHttpsUrl(trimmed)) {
            return false
        }
        val lower = trimmed.lowercase()
        // Reject dead AI Studio emulator preview proxy URLs that return HTTP 404
        if (lower.contains(".run.app/ios")) return false
        return trimmed.length > 10
    }

    fun getCustomHostedUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_CUSTOM_IOS_URL, "").orEmpty().trim()
        return if (isValidPublicIosUrl(saved)) saved else ""
    }

    fun setCustomHostedUrl(context: Context, url: String): Boolean {
        val trimmed = url.trim()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (trimmed.isEmpty()) {
            prefs.edit().remove(KEY_CUSTOM_IOS_URL).apply()
            return true
        }
        if (!isValidPublicIosUrl(trimmed)) {
            return false
        }
        prefs.edit().putString(KEY_CUSTOM_IOS_URL, trimmed).apply()
        return true
    }

    fun buildIosDataUrl(context: Context): String? {
        return try {
            val htmlBytes = context.assets.open("ios_webapp.html").use { it.readBytes() }
            if (htmlBytes.isEmpty()) return null
            val b64 = Base64.encodeToString(htmlBytes, Base64.NO_WRAP)
            "data:text/html;charset=utf-8;base64,$b64"
        } catch (_: Throwable) {
            null
        }
    }

    fun buildIosShareMessage(url: String = IOS_WEB_APP_URL): String {
        val cleanUrl = url.trim()
        return if (isValidPublicIosUrl(cleanUrl)) {
            "KRS Gold & Silver Live Bullion — Developed by Jashwanth (iPhone & iPad Safari Web App)\n" +
                "Open in Safari -> Tap Share -> Tap 'Add to Home Screen':\n$cleanUrl"
        } else {
            "KRS Gold & Silver Live Bullion — Developed by Jashwanth (iPhone & iPad Safari Web App)\n" +
                "Open the attached '$SHARE_IOS_WEB_APP_FILENAME' file in Safari -> Tap Share -> Tap 'Add to Home Screen'."
        }
    }

    fun copyIosWebAppLink(context: Context, url: String = getCustomHostedUrl(context)) {
        val resolvedUrl = url.trim()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (isValidPublicIosUrl(resolvedUrl)) {
            clipboard?.setPrimaryClip(ClipData.newPlainText("KRS iPhone Safari Link", resolvedUrl))
            Toast.makeText(
                context,
                "Hosted Safari link copied! Open in Safari & tap 'Add to Home Screen'.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        // Export the standalone zero-404 HTML file and copy readable setup instructions
        // rather than a massive 20KB+ raw data:text/html URI that iOS Safari/Messages rejects.
        val saved = saveIosHtmlToDownloads(context)
        val prepared = prepareShareableIosHtml(context)
        val setupGuide = buildIosShareMessage("")
        clipboard?.setPrimaryClip(ClipData.newPlainText("KRS iPhone Safari Setup", setupGuide))
        val msg = when {
            saved -> "Saved '$SHARE_IOS_WEB_APP_FILENAME' to Downloads & copied setup guide! Send the file via WhatsApp/AirDrop and open in iPhone Safari."
            prepared != null -> "Copied setup guide! Tap 'Share iOS App' or 'Safari File' to send '$SHARE_IOS_WEB_APP_FILENAME' to your iPhone."
            else -> "Tap 'Safari File' to share the standalone iPhone Safari Web App."
        }
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
    }

    fun shareIosWebAppLink(context: Context, url: String = getCustomHostedUrl(context)) {
        val resolvedUrl = url.trim()
        if (!isValidPublicIosUrl(resolvedUrl)) {
            // Directly share the working standalone HTML bundle instead of a dead 404 URL
            shareIosStandaloneHtmlFile(context)
            return
        }
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "KRS Gold & Silver for iPhone & iPad (Safari)")
                putExtra(Intent.EXTRA_TEXT, buildIosShareMessage(resolvedUrl))
            }
            context.startActivity(Intent.createChooser(intent, "Share iPhone Safari Link"))
        } catch (e: Exception) {
            Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun prepareShareableIosHtml(context: Context): Pair<File, android.net.Uri>? {
        return try {
            val exportDir = File(context.filesDir, "shared_exports").apply { mkdirs() }
            val outFile = File(exportDir, SHARE_IOS_WEB_APP_FILENAME)
            context.assets.open("ios_webapp.html").use { input ->
                outFile.outputStream().use { out ->
                    input.copyTo(out)
                    out.flush()
                }
            }
            if (!outFile.exists() || outFile.length() == 0L) return null
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", outFile)
            Pair(outFile, uri)
        } catch (_: Throwable) {
            null
        }
    }

    fun shareIosStandaloneHtmlFile(context: Context) {
        try {
            val pair = prepareShareableIosHtml(context)
            if (pair == null) {
                Toast.makeText(context, "Could not prepare Safari HTML file.", Toast.LENGTH_SHORT).show()
                return
            }
            val (_, uri) = pair
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/html"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "KRS Gold & Silver — iPhone Safari Web App")
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Open this file in iPhone/iPad Safari and tap Share -> Add to Home Screen."
                )
                clipData = ClipData.newRawUri(SHARE_IOS_WEB_APP_FILENAME, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val resInfoList = context.packageManager.queryIntentActivities(
                sendIntent,
                PackageManager.MATCH_DEFAULT_ONLY
            )
            for (resolveInfo in resInfoList) {
                val pkg = resolveInfo.activityInfo.packageName
                context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Send iPhone Safari Web App").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(chooser)
        } catch (e: Exception) {
            Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun saveIosHtmlToDownloads(context: Context): Boolean {
        return try {
            val htmlBytes = context.assets.open("ios_webapp.html").use { it.readBytes() }
            if (htmlBytes.isEmpty()) return false
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, SHARE_IOS_WEB_APP_FILENAME)
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/html")
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
                    put(android.provider.MediaStore.MediaColumns.SIZE, htmlBytes.size.toLong())
                    put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri, "w")?.use { out ->
                        out.write(htmlBytes)
                        out.flush()
                    }
                    resolver.update(
                        uri,
                        android.content.ContentValues().apply {
                            put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                        },
                        null,
                        null
                    )
                    Toast.makeText(context, "Saved '$SHARE_IOS_WEB_APP_FILENAME' to Downloads.", Toast.LENGTH_LONG).show()
                    return true
                }
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    fun openIosWebAppInBrowser(context: Context, url: String = getCustomHostedUrl(context)): Boolean {
        val resolvedUrl = url.trim()
        return if (isValidPublicIosUrl(resolvedUrl)) {
            AppUpdateInstaller.openUrlInBrowser(context, resolvedUrl)
            true
        } else {
            false
        }
    }
}
