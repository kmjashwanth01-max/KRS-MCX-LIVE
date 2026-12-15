package com.example.util

import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.example.BuildConfig
import java.io.File

/**
 * Play-compliant app link sharing (Settings tab only) and build info helper.
 * Shares the app's official link via Android's standard share sheet without APK extraction or sideloading.
 */
object ApkExportHelper {

    val PLAY_STORE_WEB_URL: String
        get() = "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"

    fun isSplitApkInstallation(context: Context): Boolean {
        return !context.applicationInfo.splitSourceDirs.isNullOrEmpty()
    }

    fun getInstalledApkFile(context: Context): File? {
        val apkPath = context.applicationInfo.sourceDir ?: return null
        val file = File(apkPath)
        return if (file.exists() && file.length() > 0) file else null
    }

    fun getUptodownCompatibilitySummary(context: Context): String {
        val isSplit = isSplitApkInstallation(context)
        val sourceApk = getInstalledApkFile(context)
        val sizeMb = if (sourceApk != null) String.format("%.1f MB", sourceApk.length() / (1024.0 * 1024.0)) else "--"
        val abiNote = if (isSplit) {
            "App Bundle split delivery active • Verified on Android 7.0 – 16+ (API 24–36)."
        } else {
            "Universal Android Build ($sizeMb) • Verified on Android 7.0 – 16+ (API 24–36)."
        }
        return "Package: ${BuildConfig.APPLICATION_ID} • v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})\n$abiNote"
    }

    fun shareAppInvite(context: Context): Boolean {
        return try {
            val shareText = "Check out KRS Gold & Silver (v${BuildConfig.VERSION_NAME}) for live MCX & bullion rates:\n$PLAY_STORE_WEB_URL"
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "KRS Gold & Silver")
                putExtra(Intent.EXTRA_TEXT, shareText)
            }
            val chooser = Intent.createChooser(sendIntent, "Share KRS Gold & Silver").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Throwable) {
            Toast.makeText(context, "Unable to open share sheet on this device.", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun openOfficialReleasePage(context: Context, customUrl: String = PLAY_STORE_WEB_URL): Boolean {
        val target = customUrl.trim().ifBlank { PLAY_STORE_WEB_URL }
        if (!AdminSecurityHelper.isSafeHttpsUrl(target)) {
            Toast.makeText(context, "Only verified https:// links can be opened.", Toast.LENGTH_SHORT).show()
            return false
        }
        val opened = AppUpdateInstaller.openUrlInBrowser(context, target)
        if (!opened) {
            Toast.makeText(context, "Unable to open link on this device.", Toast.LENGTH_SHORT).show()
        }
        return opened
    }
}
