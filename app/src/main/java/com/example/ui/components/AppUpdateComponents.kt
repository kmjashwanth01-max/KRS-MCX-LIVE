package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.util.AppCrashlyticsManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.R
import com.example.data.repository.AdminCloudDatabaseRepository
import com.example.data.repository.CloudAppUpdateConfig
import com.example.ui.theme.*
import com.example.util.ApkDownloadState
import com.example.util.AppUpdateInstaller

fun compareSemanticVersions(v1: String, v2: String): Int {
    val parts1 = v1.trim().removePrefix("v").removePrefix("V")
        .split('.', '-', '_')
        .mapNotNull { it.toIntOrNull() }
    val parts2 = v2.trim().removePrefix("v").removePrefix("V")
        .split('.', '-', '_')
        .mapNotNull { it.toIntOrNull() }
    val maxLen = maxOf(parts1.size, parts2.size)
    for (i in 0 until maxLen) {
        val a = parts1.getOrElse(i) { 0 }
        val b = parts2.getOrElse(i) { 0 }
        if (a != b) return a.compareTo(b)
    }
    return 0
}

fun isRemoteUpdateAvailable(
    config: CloudAppUpdateConfig?,
    currentUsername: String? = null,
    downloadedReleaseKey: String? = null,
    completedVersionCode: Long = 0L,
    completedReleaseKeys: Set<String> = emptySet(),
    completedVersionName: String? = null,
    installedVersionCode: Long = BuildConfig.VERSION_CODE.toLong(),
    installedVersionName: String = BuildConfig.VERSION_NAME
): Boolean {
    if (config == null || !config.isUpdateEnabled) return false
    if (!config.appliesToUser(currentUsername)) return false

    val key = config.releaseKey()
    if (!downloadedReleaseKey.isNullOrBlank() && downloadedReleaseKey == key) {
        return false
    }
    if (key in completedReleaseKeys) {
        return false
    }

    val isSemanticallyNewerThanCompleted = !completedVersionName.isNullOrBlank() &&
        compareSemanticVersions(config.latestVersionName, completedVersionName) > 0 &&
        compareSemanticVersions(config.latestVersionName, installedVersionName) > 0

    if (completedVersionCode >= config.latestVersionCode && !isSemanticallyNewerThanCompleted) {
        return false
    }

    val effectiveInstalledCode = maxOf(installedVersionCode, completedVersionCode)
    val effectiveInstalledName = if (completedVersionCode > installedVersionCode && !completedVersionName.isNullOrBlank()) {
        completedVersionName
    } else {
        installedVersionName
    }
    if (config.latestVersionCode <= effectiveInstalledCode &&
        compareSemanticVersions(config.latestVersionName, effectiveInstalledName) <= 0
    ) {
        return false
    }
    return config.latestVersionCode > effectiveInstalledCode ||
        compareSemanticVersions(config.latestVersionName, effectiveInstalledName) > 0
}

/**
 * Compact in-app update banner (WhatsApp/Instagram style) shown when an update is available
 * and the user tapped "Later", allowing 1-tap return to the update prompt.
 */
@Composable
fun AppUpdateBanner(
    config: CloudAppUpdateConfig,
    onOpenDialog: () -> Unit,
    isAdmin: Boolean = false,
    onAdminDeleteUpdate: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    LiquidGlassCard(
        shape = RoundedCornerShape(16.dp),
        isDarkMode = isDark,
        accentTint = MarketGreen,
        elevated = true,
        borderWidth = 1.1.dp,
        onClick = onOpenDialog,
        modifier = modifier
            .fillMaxWidth()
            .testTag("app_update_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MarketGreen.copy(alpha = 0.2f))
                        .border(1.dp, MarketGreen, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = "App Update Available",
                        tint = if (isDark) MarketGreen else MarketGreenDark,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Update Available • v${config.latestVersionName}",
                        color = if (isDark) Color.White else Color(0xFF0F172A),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Tap to update from v${BuildConfig.VERSION_NAME} to v${config.latestVersionName}",
                        color = if (isDark) MarketGreen else MarketGreenDark,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MarketGreen
                ) {
                    Text(
                        text = "UPDATE",
                        color = Color.Black,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                if (isAdmin && onAdminDeleteUpdate != null) {
                    IconButton(
                        onClick = onAdminDeleteUpdate,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_banner_delete_update")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete Released Update (Admin)",
                            tint = MarketRed,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * WhatsApp/Instagram-style App Update Modal Dialog driven by `/app_config/app_update` in Firestore.
 * Supports direct in-app APK download & Android Package Installer launch + browser fallback.
 * Admin accounts (kmjashwanth01@gmail.com / krsmcxofficial@gmail.com) also see an Admin-only Delete button.
 */
@Composable
fun AppUpdateDialog(
    config: CloudAppUpdateConfig,
    onDismiss: () -> Unit,
    isAdmin: Boolean = false,
    isPreviewMode: Boolean = false,
    isDeletingUpdate: Boolean = false,
    onAdminDeleteUpdate: (() -> Unit)? = null,
    onUpdateDownloaded: ((CloudAppUpdateConfig, String) -> Unit)? = null
) {
    val context = LocalContext.current
    val isDark = LocalIsDarkTheme.current
    val downloadState by AppUpdateInstaller.downloadState.collectAsState()
    var showAdminDeleteConfirm by remember { mutableStateOf(false) }
    val hasValidUrl = com.example.util.AdminSecurityHelper.isSafeHttpsUrl(config.apkDownloadUrl)

    LaunchedEffect(config.latestVersionCode, config.latestVersionName, isPreviewMode) {
        AppCrashlyticsManager.log("ForceUpdate: AppUpdateDialog shown (v${config.latestVersionName}, code=${config.latestVersionCode}, isForce=${config.isForceUpdate}, preview=$isPreviewMode)")
        AppCrashlyticsManager.setCustomKey("update_dialog_active", true)
        AppCrashlyticsManager.setCustomKey("update_target_version", config.latestVersionName)
        AppCrashlyticsManager.setCustomKey("update_is_force", config.isForceUpdate)
    }

    Dialog(
        onDismissRequest = {
            if ((!config.isForceUpdate || isPreviewMode) && downloadState !is ApkDownloadState.Downloading) {
                AppCrashlyticsManager.log("ForceUpdate: AppUpdateDialog dismissed by user")
                AppCrashlyticsManager.setCustomKey("update_dialog_active", false)
                onDismiss()
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = !config.isForceUpdate || isPreviewMode,
            dismissOnClickOutside = !config.isForceUpdate || isPreviewMode
        )
    ) {
        LiquidGlassDialogShell(
            isDarkMode = isDark,
            accentTint = GoldPrimary,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("app_update_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(GoldPrimary.copy(alpha = 0.25f), GoldLight.copy(alpha = 0.1f))
                            )
                        )
                        .border(1.5.dp, GoldPrimary, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_krs_app_logo),
                        contentDescription = "KRS Gold & Silver Update",
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = when {
                        isPreviewMode -> GoldPrimary.copy(alpha = 0.22f)
                        config.isForceUpdate -> Color(0xFF7F1D1D)
                        else -> MarketGreenGlow
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.NewReleases,
                            contentDescription = null,
                            tint = when {
                                isPreviewMode -> GoldLight
                                config.isForceUpdate -> Color(0xFFFF8A80)
                                else -> MarketGreen
                            },
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = when {
                                isPreviewMode -> "ADMIN LIVE PREVIEW • ACTIVE FOR V1–V5"
                                config.isForceUpdate -> "REQUIRED UPDATE"
                                else -> "NEW UPDATE AVAILABLE"
                            },
                            color = when {
                                isPreviewMode -> GoldLight
                                config.isForceUpdate -> Color(0xFFFFC5C5)
                                else -> MarketGreen
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp,
                            modifier = Modifier.testTag("app_update_badge_pill")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Update KRS Gold & Silver",
                    color = if (isDark) Color.White else Color(0xFF0F172A),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})  →  v${config.latestVersionName} (Build ${config.latestVersionCode})",
                    color = GoldPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Release Notes Box
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(14.dp),
                            isDarkMode = isDark,
                            accentTint = GoldPrimary,
                            elevated = false,
                            borderWidth = 0.85.dp
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 150.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "WHAT'S NEW IN v${config.latestVersionName}",
                            color = if (isDark) GoldLight else Color(0xFFB45309),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = config.releaseNotes.ifBlank {
                                "• Complete price accuracy review: widened High/Low bounds, live Bid/Ask spread & Spot USD/INR validation\n• Home screen widgets & in-app previews always show Open first and Close second\n• Smart non-repeat OTA updates + Firebase Crashlytics monitoring"
                            },
                            color = if (isDark) Color.LightGray else Color(0xFF334155),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }

                // In-App Download Progress / Ready-to-Install Feedback
                when (val state = downloadState) {
                    is ApkDownloadState.OpenedBrowserFallback -> {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Opened official release page for v${config.latestVersionName} in your browser.",
                            color = MarketGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    is ApkDownloadState.Error -> {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = state.message,
                            color = Color(0xFFFF8A80),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    else -> {}
                }

                if (!hasValidUrl) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Admin has enabled v${config.latestVersionName}, awaiting a verified https:// Play Store or release link.",
                        color = Color(0xFFFF8A80),
                        fontSize = 11.sp
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = {
                        AppCrashlyticsManager.log("Update: Opening official release page for v${config.latestVersionName}")
                        AppUpdateInstaller.startUpdateDownloadAndInstall(
                            context = context,
                            rawUrl = config.apkDownloadUrl,
                            versionName = config.latestVersionName,
                            onDownloadCompleted = { method ->
                                onUpdateDownloaded?.invoke(config, method)
                            }
                        )
                    },
                    enabled = hasValidUrl,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MarketGreen,
                        contentColor = Color.Black,
                        disabledContainerColor = Color.Gray.copy(alpha = 0.3f),
                        disabledContentColor = Color.LightGray
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("btn_update_now")
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Open Update Page (v${config.latestVersionName})",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                if (hasValidUrl) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            onClick = {
                                onUpdateDownloaded?.invoke(config, "browser")
                                AppUpdateInstaller.openUrlInBrowser(context, config.apkDownloadUrl.trim())
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_open_update_browser")
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInBrowser,
                                contentDescription = "Open in Browser",
                                tint = GoldLight,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Browser", color = GoldLight, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("APK Update Link", config.apkDownloadUrl.trim()))
                                Toast.makeText(context, "Download link copied to clipboard", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_copy_update_link")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy Download Link",
                                tint = GoldLight,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copy Link", color = GoldLight, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                if (!config.isForceUpdate || isPreviewMode) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, TitaniumBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_update_later")
                        ) {
                            Text(
                                text = if (isPreviewMode) "Close Preview" else "Later",
                                color = if (isDark) Color.LightGray else Color(0xFF475569),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (onUpdateDownloaded != null && !isPreviewMode) {
                            OutlinedButton(
                                onClick = { onUpdateDownloaded.invoke(config, "manual") },
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, MarketGreen.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_already_updated")
                            ) {
                                Text(
                                    text = "Already Updated",
                                    color = if (isDark) MarketGreen else MarketGreenDark,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Strictly Admin-Only Delete Released Update Button
                if (isAdmin && onAdminDeleteUpdate != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { showAdminDeleteConfirm = true },
                        enabled = !isDeletingUpdate,
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.2.dp, MarketRed),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A80)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_dialog_delete_update")
                    ) {
                        if (isDeletingUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MarketRed
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Deleting Update...", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.DeleteForever, contentDescription = null, tint = MarketRed, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Delete Update (Admin)",
                                color = Color(0xFFFF8A80),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }
    }

    if (isAdmin && onAdminDeleteUpdate != null && showAdminDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showAdminDeleteConfirm = false },
            title = {
                Text("Delete Released Update?", fontWeight = FontWeight.Bold, color = Color(0xFFFF8A80))
            },
            text = {
                Text(
                    text = "Delete all released updates (including v${config.latestVersionName}) from Cloud Database and disable the update popup for all users?",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAdminDeleteConfirm = false
                        onAdminDeleteUpdate()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MarketRed, contentColor = Color.White),
                    modifier = Modifier.testTag("btn_confirm_dialog_delete_update")
                ) {
                    Text("Delete Update", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showAdminDeleteConfirm = false }) {
                    Text("Cancel", color = Color.LightGray)
                }
            },
            containerColor = if (isDark) Color(0xEB07090D) else Color(0xF5FFFFFF)
        )
    }
}

/**
 * Shown automatically to an authorized Admin after Google sign-in on v4.0 when Cloud Firestore is still
 * on an older release (e.g. v3.0 Build 3), allowing 1-tap paste of the exported v4.0 APK URL and publishing
 * an optional update (with 'Later' button) to all users and Admins.
 */
@Composable
fun AdminV4PublishPromptDialog(
    currentCloudConfig: CloudAppUpdateConfig?,
    isPublishing: Boolean = false,
    errorMessage: String? = null,
    onDismiss: () -> Unit,
    onPublish: (
        apkDownloadUrl: String,
        releaseNotes: String,
        isForceUpdate: Boolean,
        bypassOldCacheLocks: Boolean
    ) -> Unit
) {
    val context = LocalContext.current
    val isDark = LocalIsDarkTheme.current
    var apkUrlInput by remember { mutableStateOf("") }
    var releaseNotesInput by remember { mutableStateOf(AdminCloudDatabaseRepository.V6_RELEASE_NOTES) }
    var isForceUpdate by remember { mutableStateOf(false) }
    var bypassOldCacheLocks by remember { mutableStateOf(true) }

    val existingCloudUrl = currentCloudConfig?.apkDownloadUrl?.trim().orEmpty()
    val hasValidUrl = com.example.util.AdminSecurityHelper.isSafeHttpsUrl(apkUrlInput)

    Dialog(
        onDismissRequest = { if (!isPublishing) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isPublishing,
            dismissOnClickOutside = !isPublishing
        )
    ) {
        LiquidGlassDialogShell(
            isDarkMode = isDark,
            accentTint = GoldPrimary,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("admin_v4_publish_prompt_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(GoldPrimary.copy(alpha = 0.2f))
                            .border(1.dp, GoldPrimary, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudUpload,
                            contentDescription = "Publish v6.0 Update",
                            tint = GoldPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ADMIN RELEASE STUDIO",
                            color = GoldPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp
                        )
                        Text(
                            text = "Push v${BuildConfig.VERSION_NAME} to All Users & Admins",
                            color = if (isDark) Color.White else Color(0xFF0F172A),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                Text(
                    text = "Live Cloud Database is currently on v${currentCloudConfig?.latestVersionName?.ifBlank { "3.0" } ?: "3.0"} (Build ${currentCloudConfig?.latestVersionCode ?: 3L}). Paste your new v${BuildConfig.VERSION_NAME} APK link below to push this optional update to everyone.",
                    color = if (isDark) Color.LightGray else Color(0xFF475569),
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )

                OutlinedTextField(
                    value = apkUrlInput,
                    onValueChange = { apkUrlInput = it },
                    label = { Text("New v${BuildConfig.VERSION_NAME} APK Download URL", fontSize = 11.sp) },
                    placeholder = { Text("Paste Drive / GitHub https:// link", fontSize = 11.sp) },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val pasted = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                                if (pasted.isNotBlank()) {
                                    apkUrlInput = pasted
                                } else {
                                    Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_paste_v4_apk_url")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = "Paste APK Link",
                                tint = GoldPrimary
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GoldPrimary,
                        unfocusedBorderColor = TitaniumBorder,
                        focusedTextColor = if (isDark) Color.White else Color(0xFF0F172A),
                        unfocusedTextColor = if (isDark) Color.White else Color(0xFF0F172A)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_admin_v4_apk_url")
                )

                if (existingCloudUrl.isNotBlank() && apkUrlInput.trim() != existingCloudUrl) {
                    TextButton(
                        onClick = { apkUrlInput = existingCloudUrl },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("btn_use_existing_v4_url")
                    ) {
                        Text(
                            text = "Use existing Cloud Drive link temporarily",
                            color = GoldLight,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                OutlinedTextField(
                    value = releaseNotesInput,
                    onValueChange = { releaseNotesInput = it },
                    label = { Text("v${BuildConfig.VERSION_NAME} Changelog (Shown to All Users)", fontSize = 11.sp) },
                    minLines = 3,
                    maxLines = 5,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GoldPrimary,
                        unfocusedBorderColor = TitaniumBorder,
                        focusedTextColor = if (isDark) Color.White else Color(0xFF0F172A),
                        unfocusedTextColor = if (isDark) Color.White else Color(0xFF0F172A)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_admin_v4_release_notes")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Force Required Update",
                            color = if (isDark) Color.White else Color(0xFF0F172A),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Off = Optional update with 'Later' button (Recommended)",
                            color = if (isDark) Color.LightGray else Color(0xFF64748B),
                            fontSize = 10.sp
                        )
                    }
                    Switch(
                        checked = isForceUpdate,
                        onCheckedChange = { isForceUpdate = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFFFF5252)),
                        modifier = Modifier.testTag("switch_v4_force_update")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Bypass old cache locks",
                            color = if (isDark) Color.White else Color(0xFF0F172A),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Unlocks all v1.0–v5.0 phones to receive v${BuildConfig.VERSION_NAME}",
                            color = if (isDark) MarketGreen else MarketGreenDark,
                            fontSize = 10.sp
                        )
                    }
                    Switch(
                        checked = bypassOldCacheLocks,
                        onCheckedChange = { bypassOldCacheLocks = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = MarketGreen),
                        modifier = Modifier.testTag("switch_v4_bypass_cache")
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        color = Color(0xFFFF8A80),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Button(
                    onClick = {
                        onPublish(
                            apkUrlInput.trim(),
                            releaseNotesInput.trim(),
                            isForceUpdate,
                            bypassOldCacheLocks
                        )
                    },
                    enabled = !isPublishing && hasValidUrl,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MarketGreen,
                        contentColor = Color.Black,
                        disabledContainerColor = Color.Gray.copy(alpha = 0.3f),
                        disabledContentColor = Color.LightGray
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("btn_publish_v4_prompt")
                ) {
                    if (isPublishing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.Black
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Publishing v${BuildConfig.VERSION_NAME}...", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                    } else {
                        Icon(Icons.Default.Campaign, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Publish v${BuildConfig.VERSION_NAME} & Notify Everyone", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }

                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !isPublishing,
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, TitaniumBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("btn_dismiss_v4_prompt")
                ) {
                    Text(
                        text = "Not Now",
                        color = if (isDark) Color.LightGray else Color(0xFF475569),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

