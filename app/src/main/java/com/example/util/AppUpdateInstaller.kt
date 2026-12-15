package com.example.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileInputStream

sealed class ApkDownloadState {
    data object Idle : ApkDownloadState()
    data class Downloading(val progressPercent: Int, val downloadedMb: String, val totalMb: String) : ApkDownloadState()
    data class ReadyToInstall(val apkFile: File, val versionName: String) : ApkDownloadState()
    data class Installing(val versionName: String) : ApkDownloadState()
    data class OpenedBrowserFallback(val url: String) : ApkDownloadState()
    data class Error(val message: String) : ApkDownloadState()
}

data class ApkArchiveInspection(
    val isZipValid: Boolean,
    val fileSizeBytes: Long,
    val packageName: String? = null,
    val versionCode: Long = 0L,
    val versionName: String? = null,
    val errorReason: String? = null
) {
    val isInstallable: Boolean
        get() = isZipValid && errorReason == null
}

/**
 * Play-compliant release update helper.
 * Opens verified HTTPS official Play Store or release listing links in the system browser
 * without binary sideloading or PackageInstaller usage.
 */
object AppUpdateInstaller {

    private val _downloadState = MutableStateFlow<ApkDownloadState>(ApkDownloadState.Idle)
    val downloadState: StateFlow<ApkDownloadState> = _downloadState.asStateFlow()

    fun resetState() {
        _downloadState.value = ApkDownloadState.Idle
    }

    fun extractGoogleDriveFileId(rawUrl: String): String? {
        val clean = rawUrl.trim()
        val fileRegex = Regex("https?://drive\\.google\\.com/file/d/([^/?#]+)")
        fileRegex.find(clean)?.let { return it.groupValues[1] }
        val openRegex = Regex("[?&]id=([^&#]+)")
        if (clean.contains("drive.google.com", ignoreCase = true) ||
            clean.contains("drive.usercontent.google.com", ignoreCase = true)
        ) {
            return openRegex.find(clean)?.groupValues?.get(1)
        }
        return null
    }

    fun buildDriveUserContentFallbackUrl(fileId: String): String =
        "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"

    fun normalizeDirectApkUrl(rawUrl: String): String {
        val clean = rawUrl.trim()
        if (clean.isBlank()) return ""

        val driveRegex = Regex("https?://drive\\.google\\.com/file/d/([^/?#]+)")
        val driveMatch = driveRegex.find(clean)
        if (driveMatch != null) {
            val fileId = driveMatch.groupValues[1]
            return "https://drive.google.com/uc?export=download&confirm=t&id=$fileId"
        }

        if (clean.contains("dropbox.com", ignoreCase = true) && clean.contains("dl=0")) {
            return clean.replace("dl=0", "dl=1")
        }

        return clean
    }

    fun hasZipMagicHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        return try {
            FileInputStream(file).use { input ->
                val header = ByteArray(2)
                val read = input.read(header)
                read == 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun inspectApkArchive(context: Context, apkFile: File): ApkArchiveInspection {
        val size = apkFile.length()
        if (!apkFile.exists() || size < 50_000L) {
            return ApkArchiveInspection(
                isZipValid = false,
                fileSizeBytes = size,
                errorReason = "Archive is incomplete ($size bytes)."
            )
        }
        if (!hasZipMagicHeader(apkFile)) {
            return ApkArchiveInspection(
                isZipValid = false,
                fileSizeBytes = size,
                errorReason = "File does not contain a valid ZIP archive header."
            )
        }

        val pkgInfo: PackageInfo? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
        } catch (_: Throwable) {
            null
        }

        if (pkgInfo != null) {
            val archivePkg = pkgInfo.packageName
            val archiveCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
            val archiveVerName = pkgInfo.versionName
            if (!archivePkg.isNullOrBlank() && archivePkg != context.packageName) {
                return ApkArchiveInspection(
                    isZipValid = true,
                    fileSizeBytes = size,
                    packageName = archivePkg,
                    versionCode = archiveCode,
                    versionName = archiveVerName,
                    errorReason = "Package mismatch ($archivePkg cannot update ${context.packageName})."
                )
            }
            return ApkArchiveInspection(
                isZipValid = true,
                fileSizeBytes = size,
                packageName = archivePkg,
                versionCode = archiveCode,
                versionName = archiveVerName
            )
        }

        return ApkArchiveInspection(
            isZipValid = true,
            fileSizeBytes = size
        )
    }

    fun startUpdateDownloadAndInstall(
        context: Context,
        rawUrl: String,
        versionName: String,
        onDownloadCompleted: ((method: String) -> Unit)? = null
    ) {
        val cleanUrl = rawUrl.trim()
        AppCrashlyticsManager.logUpdateDownloadStart(versionName, cleanUrl, isForce = true)
        if (!AdminSecurityHelper.isSafeHttpsUrl(cleanUrl)) {
            val err = "Invalid update link. Only verified https:// Play Store or release URLs are permitted."
            AppCrashlyticsManager.logUpdateError("validate_url", IllegalArgumentException(err), "rawUrl=$cleanUrl")
            _downloadState.value = ApkDownloadState.Error(err)
            return
        }

        openUrlInBrowser(context, cleanUrl)
        _downloadState.value = ApkDownloadState.OpenedBrowserFallback(cleanUrl)
        onDownloadCompleted?.invoke("browser")
    }

    fun openUrlInBrowser(context: Context, url: String): Boolean {
        val clean = url.trim()
        if (!AdminSecurityHelper.isSafeHttpsUrl(clean)) return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clean)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }
}
