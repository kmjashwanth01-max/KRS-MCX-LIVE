package com.example.util

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.BuildConfig
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

/**
 * Prepares and shares the installed KRS Gold & Silver APK via FileProvider (zero extra permissions),
 * alongside build metadata and link sharing helpers.
 */
object ApkExportHelper {

    private const val SHARED_EXPORTS_DIR = "shared_exports"
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    val PLAY_STORE_WEB_URL: String
        get() = "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"

    fun isSplitApkInstallation(context: Context): Boolean {
        return !context.applicationInfo.splitSourceDirs.isNullOrEmpty()
    }

    fun getInstalledApkFile(context: Context): File? {
        val apkPath = context.applicationInfo.sourceDir ?: return null
        val file = File(apkPath)
        return if (file.exists() && file.length() > 0L) file else null
    }

    fun getInstalledApkSizeLabel(context: Context): String? {
        val sourceApk = getInstalledApkFile(context) ?: return null
        return String.format(Locale.US, "%.1f MB", sourceApk.length() / (1024.0 * 1024.0))
    }

    fun buildExportApkFileName(versionName: String = BuildConfig.VERSION_NAME): String {
        val safeVersion = versionName.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "latest" }
        return "KRS_Gold_Silver_v$safeVersion.apk"
    }

    fun isValidApkArchive(file: File): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        return try {
            FileInputStream(file).use { input ->
                val header = ByteArray(4)
                val read = input.read(header)
                read == 4 &&
                    header[0] == 0x50.toByte() && // 'P'
                    header[1] == 0x4B.toByte() && // 'K'
                    header[2] == 0x03.toByte() &&
                    header[3] == 0x04.toByte()
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Copies the installed APK into the app's FileProvider-exposed shared_exports folder
     * and returns the exported file alongside its content:// URI.
     * Call off the main thread (Dispatchers.IO) for smooth UI responsiveness.
     */
    fun prepareShareableApk(
        context: Context,
        sourceApkOverride: File? = null
    ): Pair<File, Uri>? {
        val sourceApk = sourceApkOverride ?: getInstalledApkFile(context) ?: return null
        if (!sourceApk.exists() || sourceApk.length() <= 0L) return null

        return try {
            val exportDir = File(context.filesDir, SHARED_EXPORTS_DIR).apply {
                if (!exists()) mkdirs()
            }
            val fileName = buildExportApkFileName()
            val outFile = File(exportDir, fileName)

            // Clean up older exported APK files to prevent cache/storage bloat
            exportDir.listFiles()?.forEach { candidate ->
                if (candidate.isFile &&
                    candidate.name.startsWith("KRS_Gold_Silver_") &&
                    (candidate.name.endsWith(".apk") || candidate.name.endsWith(".apk.tmp")) &&
                    candidate.name != fileName
                ) {
                    candidate.delete()
                }
            }

            val canReuse = outFile.exists() &&
                outFile.length() == sourceApk.length() &&
                outFile.lastModified() >= sourceApk.lastModified() &&
                isValidApkArchive(outFile)

            if (!canReuse) {
                val tempFile = File(exportDir, "$fileName.tmp")
                BufferedInputStream(FileInputStream(sourceApk), 64 * 1024).use { input ->
                    BufferedOutputStream(FileOutputStream(tempFile), 64 * 1024).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val bytesRead = input.read(buffer)
                            if (bytesRead <= 0) break
                            output.write(buffer, 0, bytesRead)
                        }
                        output.flush()
                    }
                }
                if (outFile.exists()) outFile.delete()
                if (!tempFile.renameTo(outFile)) {
                    tempFile.copyTo(outFile, overwrite = true)
                    tempFile.delete()
                }
            }

            if (!outFile.exists() || outFile.length() <= 0L) return null

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                outFile
            )
            outFile to uri
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Builds a standards-compliant ACTION_SEND chooser intent carrying ONLY the binary .apk stream
     * (no EXTRA_TEXT so Google Drive / Quick Share / WhatsApp always save or transmit the .apk file
     * instead of creating a plain text note).
     */
    fun buildShareApkChooserIntent(context: Context, apkFile: File, uri: Uri): Intent {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = APK_MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, apkFile.name)
            putExtra(Intent.EXTRA_TITLE, apkFile.name)
            clipData = ClipData.newUri(context.contentResolver, apkFile.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Share ${apkFile.name}").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun launchPreparedApkShare(context: Context, apkFile: File, uri: Uri): Boolean {
        return try {
            val chooser = buildShareApkChooserIntent(context, apkFile, uri)
            context.startActivity(chooser)
            true
        } catch (_: Throwable) {
            Toast.makeText(context, "Unable to open share sheet for APK on this device.", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun shareInstalledApk(context: Context): Boolean {
        val prepared = prepareShareableApk(context)
        if (prepared == null) {
            Toast.makeText(context, "Unable to prepare APK file on this device.", Toast.LENGTH_SHORT).show()
            return false
        }
        return launchPreparedApkShare(context, prepared.first, prepared.second)
    }

    fun getUptodownCompatibilitySummary(context: Context): String {
        val isSplit = isSplitApkInstallation(context)
        val sizeMb = getInstalledApkSizeLabel(context) ?: "--"
        val abiNote = if (isSplit) {
            "App Bundle split delivery active ($sizeMb base APK) • Verified on Android 7.0 – 16+ (API 24–36)."
        } else {
            "Universal Android APK ($sizeMb) • Verified on Android 7.0 – 16+ (API 24–36)."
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
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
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
