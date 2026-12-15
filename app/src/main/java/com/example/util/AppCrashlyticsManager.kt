package com.example.util

import android.util.Log
import com.example.BuildConfig
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Centralized Firebase Crashlytics manager for monitoring runtime health,
 * breadcrumbs, user identification, and non-fatal errors during the force-update flow.
 *
 * All FirebaseCrashlytics calls are safely guarded with runCatching to ensure safe operation
 * in both live app runtime and local unit/Robolectric test environments.
 */
object AppCrashlyticsManager {

    private const val TAG = "KrsCrashlytics"

    val crashlyticsInstance: FirebaseCrashlytics?
        get() = runCatching { FirebaseCrashlytics.getInstance() }.getOrNull()

    fun log(message: String) {
        Log.i(TAG, message)
        runCatching { crashlyticsInstance?.log(message) }
    }

    fun setCustomKey(key: String, value: String) {
        runCatching { crashlyticsInstance?.setCustomKey(key, value) }
    }

    fun setCustomKey(key: String, value: Long) {
        runCatching { crashlyticsInstance?.setCustomKey(key, value) }
    }

    fun setCustomKey(key: String, value: Boolean) {
        runCatching { crashlyticsInstance?.setCustomKey(key, value) }
    }

    fun setCustomKey(key: String, value: Int) {
        runCatching { crashlyticsInstance?.setCustomKey(key, value) }
    }

    fun setUserId(userId: String) {
        val clean = userId.trim().removePrefix("@")
        if (clean.isNotBlank()) {
            runCatching { crashlyticsInstance?.setUserId(clean) }
            setCustomKey("user_id", clean)
        }
    }

    fun recordException(throwable: Throwable, contextTag: String? = null) {
        Log.e(TAG, "Error recorded [tag=${contextTag ?: "none"}]: ${throwable.localizedMessage ?: throwable.message}", throwable)
        if (!contextTag.isNullOrBlank()) {
            log("Exception context: $contextTag")
        }
        runCatching { crashlyticsInstance?.recordException(throwable) }
    }

    // Force-update specific telemetry & logs

    fun logUpdateCheck(
        currentVersionCode: Long,
        currentVersionName: String,
        targetVersionCode: Long?,
        targetVersionName: String?,
        isForceUpdate: Boolean?,
        isAvailable: Boolean,
        username: String? = null
    ) {
        val userLabel = username?.ifBlank { "anonymous" } ?: "anonymous"
        log("ForceUpdate: Check for [$userLabel] - installed=v$currentVersionName($currentVersionCode), target=v$targetVersionName($targetVersionCode), isForce=$isForceUpdate, available=$isAvailable")
        setCustomKey("update_client_version_code", currentVersionCode)
        setCustomKey("update_client_version_name", currentVersionName)
        targetVersionCode?.let { setCustomKey("update_target_version_code", it) }
        targetVersionName?.let { setCustomKey("update_target_version_name", it) }
        isForceUpdate?.let { setCustomKey("update_is_force", it) }
        setCustomKey("update_available", isAvailable)
        setCustomKey("update_stage", if (isAvailable) "update_available" else "up_to_date")
    }

    fun logUpdateDownloadStart(versionName: String, url: String, isForce: Boolean) {
        log("ForceUpdate: Starting download for v$versionName, force=$isForce, url=${url.take(120)}")
        setCustomKey("update_stage", "downloading")
        setCustomKey("update_download_url", url.take(200))
        setCustomKey("update_is_force", isForce)
    }

    fun logUpdateDownloadProgress(percent: Int, dlMb: String, totMb: String) {
        if (percent % 25 == 0 || percent == 100) {
            log("ForceUpdate: Download progress $percent% ($dlMb / $totMb)")
            setCustomKey("update_download_percent", percent)
        }
    }

    fun logUpdateDownloadSuccess(versionName: String, fileSize: Long, isZipValid: Boolean) {
        log("ForceUpdate: Download succeeded for v$versionName, size=$fileSize bytes, zipValid=$isZipValid")
        setCustomKey("update_stage", "download_verified")
        setCustomKey("update_file_size_bytes", fileSize)
        setCustomKey("update_zip_valid", isZipValid)
    }

    fun logUpdateInstallLaunch(versionName: String, canRequestPackageInstalls: Boolean) {
        log("ForceUpdate: Launching PackageInstaller for v$versionName, canRequestPackageInstalls=$canRequestPackageInstalls")
        setCustomKey("update_stage", "installing")
        setCustomKey("update_can_request_package_installs", canRequestPackageInstalls)
    }

    fun logUpdateInstallResult(versionName: String, success: Boolean, details: String? = null) {
        log("ForceUpdate: Install launch result for v$versionName: success=$success, details=$details")
        setCustomKey("update_stage", if (success) "installer_opened" else "install_failed")
        if (!success && details != null) {
            recordException(IllegalStateException("Package installer launch failed: $details"), contextTag = "Install Launch")
        }
    }

    fun logUpdateError(stage: String, error: Throwable, extraInfo: String? = null) {
        log("ForceUpdate ERROR at stage '$stage': ${error.localizedMessage ?: error.message} | extra: $extraInfo")
        setCustomKey("update_stage", "error_$stage")
        setCustomKey("update_last_error", error.localizedMessage ?: error.message ?: "Unknown error")
        recordException(error, contextTag = "Stage: $stage, info: $extraInfo")
    }

    fun logUpdateBroadcast(
        adminEmail: String,
        targetVersionName: String,
        targetVersionCode: Long,
        totalUsers: Int,
        bypassCache: Boolean
    ) {
        log("ForceUpdate: Admin broadcast initiated by $adminEmail -> v$targetVersionName(Build $targetVersionCode) to $totalUsers users (bypassCache=$bypassCache)")
        setCustomKey("update_broadcast_admin", adminEmail)
        setCustomKey("update_broadcast_version_name", targetVersionName)
        setCustomKey("update_broadcast_version_code", targetVersionCode)
        setCustomKey("update_broadcast_total_users", totalUsers.toLong())
        setCustomKey("update_broadcast_bypass_cache", bypassCache)
    }
}
