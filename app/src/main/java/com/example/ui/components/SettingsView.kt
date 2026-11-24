package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import com.example.BuildConfig
import com.example.R
import com.example.data.repository.AdminCloudDatabaseRepository
import com.example.data.repository.CloudAppInstallation
import com.example.data.repository.CloudAppUpdateConfig
import com.example.data.repository.CloudAppUpdateRecord
import com.example.data.repository.CloudUpdateDownload
import com.example.ui.theme.*
import com.example.util.ApkExportHelper
import com.example.util.AppUpdateInstaller
import com.example.util.BiometricAuthManager
import com.example.util.UserAccountManager
import com.example.util.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Returns true only when there is at least one actually released app update
 * (excluding the default disabled v1_0_initial / v1.0 baseline placeholder).
 */
fun hasReleasedAppUpdates(
    updatesHistory: List<CloudAppUpdateRecord>,
    appUpdateConfig: CloudAppUpdateConfig?
): Boolean {
    val hasHistoryRelease = updatesHistory.any { rel ->
        rel.id != "v1_0_initial" ||
            rel.versionCode > 1L ||
            rel.isUpdateEnabled ||
            rel.apkDownloadUrl.isNotBlank()
    }
    val hasActiveConfigRelease = appUpdateConfig != null && (
        appUpdateConfig.isUpdateEnabled ||
            appUpdateConfig.latestVersionCode > 1L ||
            appUpdateConfig.apkDownloadUrl.isNotBlank()
    )
    return hasHistoryRelease || hasActiveConfigRelease
}

/**
 * Formats the user's last app activity timestamp with clear date and time (e.g. "18 Nov 2026, 09:06 PM").
 */
fun formatLastUsedDateTime(
    timestampMillis: Long?,
    timeZone: TimeZone = TimeZone.getDefault()
): String {
    if (timestampMillis == null || timestampMillis <= 0L) {
        return "Not recorded yet"
    }
    val formatter = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).apply {
        this.timeZone = timeZone
    }
    return formatter.format(Date(timestampMillis))
}

@Composable
fun SettingsView(
    isDarkMode: Boolean,
    onToggleTheme: () -> Unit,
    onLockAppNow: () -> Unit = {},
    onTestBiometric: (() -> Unit)? = null,
    onSignOut: () -> Unit = {},
    appUpdateConfig: CloudAppUpdateConfig? = null,
    updatesHistory: List<CloudAppUpdateRecord> = emptyList(),
    appInstallations: List<CloudAppInstallation> = emptyList(),
    updateDownloads: List<CloudUpdateDownload> = emptyList(),
    downloadedUpdateKey: String? = null,
    completedUpdateVersionCode: Long = 0L,
    completedUpdateVersionName: String? = null,
    isCheckingForUpdate: Boolean = false,
    updateCheckMessage: String? = null,
    isPublishingUpdate: Boolean = false,
    updatePublishMessage: String? = null,
    onCheckForUpdates: () -> Unit = {},
    onOpenUpdateDialog: () -> Unit = {},
    onLoadInstallations: () -> Unit = {},
    onLoadUpdateDownloads: () -> Unit = {},
    onAdminVerified: () -> Unit = {},
    onUpdateDownloaded: ((CloudAppUpdateConfig, String) -> Unit)? = null,
    onPublishAppUpdate: (
        latestVersionCode: Long,
        latestVersionName: String,
        apkDownloadUrl: String,
        releaseNotes: String,
        isForceUpdate: Boolean,
        isUpdateEnabled: Boolean,
        targetUsername: String,
        alsoBroadcastAnnouncement: Boolean
    ) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onDeleteAppUpdate: (CloudAppUpdateRecord) -> Unit = {},
    onDeleteAllReleasedUpdates: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentUser by UserAccountManager.currentUser.collectAsState()
    val allAccounts by UserAccountManager.allAccounts.collectAsState()

    var showCreateAccountDialog by remember { mutableStateOf(false) }
    var accountToDelete by remember { mutableStateOf<UserProfile?>(null) }
    var releaseToDelete by remember { mutableStateOf<CloudAppUpdateRecord?>(null) }
    var showDeleteAllUpdatesConfirm by remember { mutableStateOf(false) }
    var showAdminVerifyDialog by remember { mutableStateOf(false) }
    var showGitHubPublishDialog by remember { mutableStateOf(false) }

    var googleSignedInEmail by remember {
        mutableStateOf(
            try { Firebase.auth.currentUser?.email.orEmpty() } catch (_: Throwable) { "" }
        )
    }
    DisposableEffect(Unit) {
        val authInstance = try { Firebase.auth } catch (_: Throwable) { null }
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            googleSignedInEmail = firebaseAuth.currentUser?.email.orEmpty()
        }
        authInstance?.addAuthStateListener(listener)
        onDispose {
            authInstance?.removeAuthStateListener(listener)
        }
    }

    // Strictly restrict release & delete update controls to authorized Admin emails
    val isGoogleAdmin = AdminCloudDatabaseRepository.isAuthorizedAdminEmail(googleSignedInEmail)
    val isAdminAccount = isGoogleAdmin || AdminCloudDatabaseRepository.isAuthorizedAdminEmail(currentUser?.email)
    val hasReleasedUpdates = hasReleasedAppUpdates(updatesHistory, appUpdateConfig)
    val effectiveInstalledCode = maxOf(BuildConfig.VERSION_CODE.toLong(), completedUpdateVersionCode)
    val effectiveInstalledName = if (completedUpdateVersionCode > BuildConfig.VERSION_CODE.toLong() && !completedUpdateVersionName.isNullOrBlank()) {
        completedUpdateVersionName
    } else {
        BuildConfig.VERSION_NAME
    }

    var versionCodeInput by remember { mutableStateOf((maxOf(BuildConfig.VERSION_CODE.toLong() + 1L, appUpdateConfig?.latestVersionCode ?: 2L)).toString()) }
    var versionNameInput by remember { mutableStateOf(appUpdateConfig?.latestVersionName?.takeIf { it != BuildConfig.VERSION_NAME } ?: "1.1") }
    var apkUrlInput by remember { mutableStateOf(appUpdateConfig?.apkDownloadUrl.orEmpty()) }
    var releaseNotesInput by remember {
        mutableStateOf(
            appUpdateConfig?.releaseNotes?.ifBlank { null }
                ?: "• Real-time market open/closed red & green sync\n• Physical Bullion closes automatically when market is closed\n• Performance & stability improvements"
        )
    }
    var targetUsernameInput by remember { mutableStateOf(appUpdateConfig?.targetUsername.orEmpty()) }
    var updateEnabledInput by remember { mutableStateOf(appUpdateConfig?.isUpdateEnabled ?: true) }
    var forceUpdateInput by remember { mutableStateOf(appUpdateConfig?.isForceUpdate ?: false) }
    var alsoBroadcastNoticeInput by remember { mutableStateOf(true) }

    LaunchedEffect(isAdminAccount, isGoogleAdmin) {
        if (isAdminAccount || isGoogleAdmin) {
            onLoadInstallations()
            onLoadUpdateDownloads()
        }
    }

    LaunchedEffect(appUpdateConfig) {
        if (appUpdateConfig != null) {
            if (appUpdateConfig.latestVersionCode > BuildConfig.VERSION_CODE.toLong()) {
                versionCodeInput = appUpdateConfig.latestVersionCode.toString()
                versionNameInput = appUpdateConfig.latestVersionName
            }
            if (apkUrlInput.isBlank() && appUpdateConfig.apkDownloadUrl.isNotBlank()) {
                apkUrlInput = appUpdateConfig.apkDownloadUrl
            }
            if (appUpdateConfig.releaseNotes.isNotBlank() && appUpdateConfig.latestVersionCode > 1L) {
                releaseNotesInput = appUpdateConfig.releaseNotes
            }
            if (targetUsernameInput.isBlank() && appUpdateConfig.targetUsername.isNotBlank()) {
                targetUsernameInput = appUpdateConfig.targetUsername
            }
            updateEnabledInput = if (appUpdateConfig.latestVersionCode > BuildConfig.VERSION_CODE.toLong()) appUpdateConfig.isUpdateEnabled else true
            forceUpdateInput = appUpdateConfig.isForceUpdate
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. ACTIVE USER PROFILE & ACCOUNT CARD
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = TitaniumDarkSurface),
            border = androidx.compose.foundation.BorderStroke(1.dp, GoldPrimary.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth().testTag("active_account_card")
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(GoldPrimary)
                                .border(1.5.dp, GoldLight, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = currentUser?.initials ?: "KR",
                                color = Color.Black,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column {
                            Text(
                                text = currentUser?.name ?: "K.M. Jashwanth",
                                color = TextWhitePrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "@${currentUser?.username ?: "jashwanth"} • ${currentUser?.role ?: "Bullion Trader"} • ${currentUser?.city ?: "Coimbatore"}",
                                color = GoldLight,
                                fontSize = 11.sp
                            )
                            Text(
                                text = "Saved Theme: ${if (isDarkMode) "Dark Titanium" else "Light Platinum"}",
                                color = MarketGreen,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Account Actions: Create New Account or Sign Out to Login Screen
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showCreateAccountDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = Color.Black),
                        modifier = Modifier.weight(1f).height(38.dp).testTag("btn_create_individual_account")
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Create Account", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            UserAccountManager.signOut()
                            onSignOut()
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, GoldPrimary),
                        modifier = Modifier.weight(1f).height(38.dp).testTag("btn_sign_out_account")
                    ) {
                        Icon(Icons.Default.Logout, contentDescription = null, tint = GoldPrimary, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Sign Out / Login", color = GoldPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                com.example.util.GoogleSignInButton(
                    onAuthSuccess = { firebaseUser ->
                        googleSignedInEmail = firebaseUser.email.orEmpty()
                        UserAccountManager.onGoogleSignIn(
                            uid = firebaseUser.uid,
                            email = firebaseUser.email,
                            displayName = firebaseUser.displayName
                        )
                        Toast.makeText(
                            context,
                            "Signed in to Cloud Account as ${firebaseUser.displayName ?: firebaseUser.email ?: "Trader"}",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onAuthError = { err ->
                        Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                    }
                )

                if (googleSignedInEmail.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isGoogleAdmin) MarketGreenGlow else TitaniumBackground,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (isGoogleAdmin) MarketGreen else TitaniumBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cloud_account_status_badge")
                    ) {
                        Text(
                            text = if (isGoogleAdmin) {
                                "ADMIN CLOUD VERIFIED: $googleSignedInEmail"
                            } else {
                                "Cloud Account: $googleSignedInEmail"
                            },
                            color = if (isGoogleAdmin) MarketGreen else Color.LightGray,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }



        // 4. PERSONAL ACCOUNT DATA ISOLATION & SECURITY (WhatsApp-Style Architecture)
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = TitaniumDarkSurface),
            border = androidx.compose.foundation.BorderStroke(1.dp, TitaniumBorder),
            modifier = Modifier.fillMaxWidth().testTag("registered_accounts_card")
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Device-Isolated Account Security",
                        color = TextWhitePrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(shape = RoundedCornerShape(4.dp), color = MarketGreenGlow) {
                        Text(
                            "SINGLE OWNER PRIVACY",
                            color = MarketGreen,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Like WhatsApp, this installation is strictly bound to your device. No other user can see, access, or switch into your account, PIN, or private JASHX AI histories from their device.",
                    color = Color.LightGray,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = { accountToDelete = currentUser },
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF5252).copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A80)),
                    modifier = Modifier.fillMaxWidth().height(38.dp).testTag("btn_reset_account_on_device")
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reset / Unlink My Account from this Device", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // 5. THEME & DISPLAY SETTINGS
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = TitaniumDarkSurface),
            border = androidx.compose.foundation.BorderStroke(1.dp, TitaniumBorder),
            modifier = Modifier.fillMaxWidth().testTag("theme_settings_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isDarkMode) Icons.Default.DarkMode else Icons.Default.LightMode,
                        contentDescription = "Theme Mode",
                        tint = GoldPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = if (isDarkMode) "Dark Titanium Mode" else "Light Platinum Mode",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "High-contrast bullion display • Rates untouched",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextDimTertiary,
                            fontSize = 10.5.sp
                        )
                    }
                }
                Switch(
                    checked = isDarkMode,
                    onCheckedChange = { onToggleTheme() },
                    colors = SwitchDefaults.colors(checkedThumbColor = GoldPrimary)
                )
            }
        }

        // 5b. APK EXPORT & GITHUB PUBLISHING FOR PUBLIC ACCESS
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = TitaniumDarkSurface),
            border = androidx.compose.foundation.BorderStroke(1.2.dp, GoldPrimary.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth().testTag("apk_export_settings_card")
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(GoldPrimary.copy(alpha = 0.2f))
                                .border(1.dp, GoldPrimary, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "Download APK",
                                tint = GoldPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Installable APK & Public Release",
                                color = TextWhitePrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Direct download, share & GitHub access",
                                color = GoldLight,
                                fontSize = 10.5.sp
                            )
                        }
                    }
                    Surface(shape = RoundedCornerShape(6.dp), color = MarketGreenGlow) {
                        Text(
                            "v1.0 APK",
                            color = MarketGreen,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Share the exact installed APK file from this device via WhatsApp, Drive, or Telegram, or publish to GitHub so the general public can download without login or page not found errors.",
                    color = Color.LightGray,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )

                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 1. Direct Save APK to Downloads Folder (Physical .apk file on device)
                    Button(
                        onClick = {
                            ApkExportHelper.saveApkToDownloads(context)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = Color.Black),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(40.dp).testTag("btn_save_apk_to_downloads")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Save APK to Phone Downloads", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // 2. Share APK File (Attaches actual 28MB .apk file via ClipData & FileProvider)
                        OutlinedButton(
                            onClick = {
                                ApkExportHelper.shareApkFile(context)
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, GoldPrimary),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = GoldLight),
                            modifier = Modifier.weight(1f).height(38.dp).testTag("btn_share_apk_file")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, tint = GoldLight, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Share APK File", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        // 3. GitHub & Public Release Guide Button
                        OutlinedButton(
                            onClick = { showGitHubPublishDialog = true },
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, GoldPrimary),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = GoldLight),
                            modifier = Modifier.weight(1f).height(38.dp).testTag("btn_github_release_guide")
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, tint = GoldLight, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("GitHub Links", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 5c. IN-APP UPDATES (OTA FROM CLOUD DATABASE `/updates`)
        val hasRemoteUpdate = isRemoteUpdateAvailable(
            config = appUpdateConfig,
            currentUsername = currentUser?.username,
            downloadedReleaseKey = downloadedUpdateKey,
            completedVersionCode = completedUpdateVersionCode
        )
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = TitaniumDarkSurface),
            border = androidx.compose.foundation.BorderStroke(
                1.2.dp,
                if (hasRemoteUpdate) MarketGreen else TitaniumBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("app_update_settings_card")
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    if (hasRemoteUpdate) MarketGreen.copy(alpha = 0.2f)
                                    else GoldPrimary.copy(alpha = 0.18f)
                                )
                                .border(
                                    1.dp,
                                    if (hasRemoteUpdate) MarketGreen else GoldPrimary,
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.SystemUpdate,
                                contentDescription = "App Updates",
                                tint = if (hasRemoteUpdate) MarketGreen else GoldPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "App Updates",
                                color = TextWhitePrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Installed: v$effectiveInstalledName (Build $effectiveInstalledCode)",
                                color = GoldLight,
                                fontSize = 10.5.sp,
                                modifier = Modifier.testTag("settings_installed_version_text")
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (hasRemoteUpdate) MarketGreenGlow else TitaniumBackground
                    ) {
                        Text(
                            text = if (hasRemoteUpdate) "v${appUpdateConfig?.latestVersionName} NEW" else "UP TO DATE",
                            color = if (hasRemoteUpdate) MarketGreen else Color.LightGray,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = if (hasRemoteUpdate) {
                        "A newer release (v${appUpdateConfig?.latestVersionName} • Build ${appUpdateConfig?.latestVersionCode}) is stored in Cloud Database (/updates). Tap Update Now to download and install."
                    } else {
                        "You are up to date on v$effectiveInstalledName (Build $effectiveInstalledCode). You will not be prompted again until a new version is released."
                    },
                    color = Color.LightGray,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )

                if (!updateCheckMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = updateCheckMessage,
                        color = if (hasRemoteUpdate) MarketGreen else GoldLight,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCheckForUpdates,
                        enabled = !isCheckingForUpdate,
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, GoldPrimary),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = GoldLight),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("btn_check_for_updates")
                    ) {
                        if (isCheckingForUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = GoldPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Checking...", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Check for Updates", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (hasRemoteUpdate) {
                        Button(
                            onClick = onOpenUpdateDialog,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MarketGreen,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_settings_update_now")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Update Now", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                // Admin-Only Delete All Released Updates action — shown ONLY when at least one update is released
                if (isAdminAccount && hasReleasedUpdates) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            if (!isGoogleAdmin) {
                                showAdminVerifyDialog = true
                            } else {
                                showDeleteAllUpdatesConfirm = true
                            }
                        },
                        enabled = !isPublishingUpdate,
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.2.dp, MarketRed),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A80)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_top_delete_all_updates")
                    ) {
                        if (isPublishingUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MarketRed
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Updating Database...", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.DeleteForever, contentDescription = "Delete All Released Updates", tint = MarketRed, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Delete All Released Updates (Admin)", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                if (isAdminAccount && !updatePublishMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = updatePublishMessage,
                        color = if (updatePublishMessage.startsWith("Publish failed", ignoreCase = true) ||
                            updatePublishMessage.startsWith("Delete failed", ignoreCase = true)
                        ) {
                            Color(0xFFFF8A80)
                        } else {
                            MarketGreen
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Release History from `/updates` database collection
                // Admin sees ALL stored releases (including targeted releases) so none are hidden from deletion
                val visibleUpdates = if (isAdminAccount) {
                    updatesHistory
                } else {
                    updatesHistory.filter { it.toConfig().appliesToUser(currentUser?.username) }
                }
                if (visibleUpdates.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = TitaniumBorder)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "STORED RELEASES IN DATABASE (/updates • ${visibleUpdates.size})",
                        color = GoldLight,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    visibleUpdates.take(if (isAdminAccount) 20 else 5).forEach { rel ->
                        val relKey = rel.toConfig().releaseKey()
                        val isAlreadyCompletedRelease = !downloadedUpdateKey.isNullOrBlank() && downloadedUpdateKey == relKey
                        val isInstalledOrOlder = rel.versionCode <= effectiveInstalledCode || isAlreadyCompletedRelease
                        val isCurrentInstalledRelease = rel.versionCode == effectiveInstalledCode || isAlreadyCompletedRelease
                        val isDeletableRelease = rel.id != "v1_0_initial" ||
                            rel.versionCode > 1L ||
                            rel.isUpdateEnabled ||
                            rel.apkDownloadUrl.isNotBlank()
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = TitaniumBackground,
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (rel.isUpdateEnabled && !isInstalledOrOlder) MarketGreen.copy(alpha = 0.7f) else TitaniumBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "v${rel.versionName} (Build ${rel.versionCode})",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (rel.targetUsername.isNotBlank()) {
                                            Surface(shape = RoundedCornerShape(4.dp), color = GoldPrimary.copy(alpha = 0.2f)) {
                                                Text(
                                                    text = "@${rel.targetUsername}",
                                                    color = GoldLight,
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = when {
                                                !isInstalledOrOlder && rel.isUpdateEnabled -> MarketGreenGlow
                                                isCurrentInstalledRelease -> GoldPrimary.copy(alpha = 0.2f)
                                                else -> Color(0xFF1E293B)
                                            }
                                        ) {
                                            Text(
                                                text = when {
                                                    !isInstalledOrOlder && rel.isUpdateEnabled -> "AVAILABLE"
                                                    isCurrentInstalledRelease -> "INSTALLED"
                                                    !rel.isUpdateEnabled -> "DRAFT"
                                                    else -> "ARCHIVE"
                                                },
                                                color = when {
                                                    !isInstalledOrOlder && rel.isUpdateEnabled -> MarketGreen
                                                    isCurrentInstalledRelease -> GoldPrimary
                                                    else -> Color.LightGray
                                                },
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                                                    .testTag("release_status_badge_${rel.id}")
                                            )
                                        }
                                    }
                                }
                                if (rel.releaseNotes.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = rel.releaseNotes,
                                        color = Color.LightGray,
                                        fontSize = 10.5.sp,
                                        lineHeight = 14.sp
                                    )
                                }
                                if (!isInstalledOrOlder && rel.isUpdateEnabled && rel.apkDownloadUrl.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Button(
                                        onClick = {
                                            AppUpdateInstaller.startUpdateDownloadAndInstall(
                                                context = context,
                                                rawUrl = rel.apkDownloadUrl,
                                                versionName = rel.versionName,
                                                onDownloadCompleted = { method ->
                                                    onUpdateDownloaded?.invoke(rel.toConfig(), method)
                                                }
                                            )
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MarketGreen,
                                            contentColor = Color.Black
                                        ),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Install v${rel.versionName}", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                                // Full-width unclipped Delete button strictly for Admin (kmjashwanth01@gmail.com / krsmcxofficial@gmail.com)
                                if (isAdminAccount && isDeletableRelease) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    OutlinedButton(
                                        onClick = {
                                            if (!isGoogleAdmin) {
                                                showAdminVerifyDialog = true
                                            } else {
                                                releaseToDelete = rel
                                            }
                                        },
                                        enabled = !isPublishingUpdate,
                                        shape = RoundedCornerShape(8.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, MarketRed),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A80)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("btn_delete_update_${rel.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Delete update v${rel.versionName}",
                                            tint = MarketRed,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Delete Update v${rel.versionName} (Admin)",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5c-bis. ADMIN UPDATE STATUS TRACKER (SHOWS EXACTLY WHICH ADMINS UPDATED THE LATEST RELEASE VS NOT UPDATED YET)
        if (isAdminAccount) {
            val latestTargetBuild = maxOf(
                BuildConfig.VERSION_CODE.toLong(),
                appUpdateConfig?.latestVersionCode ?: BuildConfig.VERSION_CODE.toLong()
            )
            val latestTargetName = appUpdateConfig?.latestVersionName?.takeIf { it.isNotBlank() } ?: BuildConfig.VERSION_NAME
            val latestTargetKey = appUpdateConfig?.releaseKey().orEmpty()

            data class AdminStatusRow(
                val handleKey: String,
                val email: String,
                val displayName: String,
                val isUpdated: Boolean,
                val installedVersionLabel: String,
                val deviceModel: String,
                val lastActivityText: String
            )

            val adminStatusRows = remember(appInstallations, updateDownloads, latestTargetBuild, latestTargetKey) {
                val orderedAdminEmails = listOf(
                    "kmjashwanth01@gmail.com",
                    "krsmcxofficial@gmail.com",
                    "ks95025@gmail.com"
                )
                val rows = mutableListOf<AdminStatusRow>()
                val matchedHandles = mutableSetOf<String>()

                for (adminEmail in orderedAdminEmails) {
                    val handle = adminEmail.substringBefore("@").lowercase()
                    matchedHandles.add(handle)

                    val matchingDls = updateDownloads.filter { dl ->
                        dl.email.equals(adminEmail, ignoreCase = true) ||
                            dl.username.trim().removePrefix("@").equals(handle, ignoreCase = true) ||
                            dl.id.startsWith("${handle}_v", ignoreCase = true)
                    }
                    val matchingInsts = appInstallations.filter { inst ->
                        inst.email.equals(adminEmail, ignoreCase = true) ||
                            inst.username.trim().removePrefix("@").equals(handle, ignoreCase = true) ||
                            inst.id.equals(handle, ignoreCase = true)
                    }

                    val bestDl = matchingDls.maxByOrNull { it.versionCode * 1_000_000L + ((it.downloadedAt?.toDate()?.time ?: 0L) / 1000L) }
                    val bestInst = matchingInsts.maxByOrNull { it.versionCode * 1_000_000L + ((it.updatedAt?.toDate()?.time ?: 0L) / 1000L) }

                    val dlMatchesLatest = bestDl != null && (
                        bestDl.versionCode >= latestTargetBuild ||
                            (latestTargetKey.isNotBlank() && bestDl.releaseKey == latestTargetKey)
                        )
                    val instMatchesLatest = bestInst != null && bestInst.versionCode >= latestTargetBuild
                    val isUpdated = dlMatchesLatest || instMatchesLatest

                    val highestCode = maxOf(bestDl?.versionCode ?: 0L, bestInst?.versionCode ?: 0L)
                    val highestName = when {
                        bestDl != null && bestDl.versionCode >= (bestInst?.versionCode ?: 0L) -> bestDl.versionName
                        bestInst != null -> bestInst.versionName
                        else -> ""
                    }
                    val versionLabel = if (highestCode > 0L) {
                        "v${highestName.ifBlank { "1.0" }} (Build $highestCode)"
                    } else {
                        "No activity recorded yet"
                    }
                    val device = bestDl?.deviceModel?.ifBlank { null }
                        ?: bestInst?.deviceModel?.ifBlank { null }
                        ?: "Not synced yet"
                    val activityMs = maxOf(
                        bestDl?.downloadedAt?.toDate()?.time ?: 0L,
                        bestInst?.updatedAt?.toDate()?.time ?: 0L
                    ).takeIf { it > 0L }
                    val displayName = bestDl?.name?.takeIf { it.isNotBlank() && !it.equals(handle, ignoreCase = true) }
                        ?: bestInst?.name?.takeIf { it.isNotBlank() && !it.equals(handle, ignoreCase = true) }
                        ?: handle

                    rows.add(
                        AdminStatusRow(
                            handleKey = handle,
                            email = adminEmail,
                            displayName = displayName,
                            isUpdated = isUpdated,
                            installedVersionLabel = versionLabel,
                            deviceModel = device,
                            lastActivityText = formatLastUsedDateTime(activityMs)
                        )
                    )
                }

                // Also include any other Admin record present in Firestore under a custom handle
                val extraAdminHandles = (
                    updateDownloads.filter { it.isAdminDownload() }.map { it.username.trim().removePrefix("@").lowercase() } +
                        appInstallations.filter { it.isAdminInstallation() }.map { it.username.trim().removePrefix("@").lowercase() }
                    ).distinct().filter { h ->
                    h.isNotBlank() && h !in matchedHandles &&
                        orderedAdminEmails.none { email ->
                            updateDownloads.any { it.username.trim().removePrefix("@").equals(h, ignoreCase = true) && it.email.equals(email, ignoreCase = true) } ||
                                appInstallations.any { it.username.trim().removePrefix("@").equals(h, ignoreCase = true) && it.email.equals(email, ignoreCase = true) }
                        }
                }

                for (extraHandle in extraAdminHandles) {
                    val bestDl = updateDownloads
                        .filter { it.username.trim().removePrefix("@").equals(extraHandle, ignoreCase = true) }
                        .maxByOrNull { it.versionCode }
                    val bestInst = appInstallations
                        .filter { it.username.trim().removePrefix("@").equals(extraHandle, ignoreCase = true) }
                        .maxByOrNull { it.versionCode }
                    val highestCode = maxOf(bestDl?.versionCode ?: 0L, bestInst?.versionCode ?: 0L)
                    val isUpdated = highestCode >= latestTargetBuild
                    val highestName = bestDl?.versionName?.ifBlank { null } ?: bestInst?.versionName?.ifBlank { null } ?: "1.0"
                    val activityMs = maxOf(
                        bestDl?.downloadedAt?.toDate()?.time ?: 0L,
                        bestInst?.updatedAt?.toDate()?.time ?: 0L
                    ).takeIf { it > 0L }
                    rows.add(
                        AdminStatusRow(
                            handleKey = extraHandle,
                            email = bestDl?.email?.ifBlank { null } ?: bestInst?.email.orEmpty(),
                            displayName = bestDl?.name?.ifBlank { null } ?: bestInst?.name?.ifBlank { null } ?: "@$extraHandle",
                            isUpdated = isUpdated,
                            installedVersionLabel = "v$highestName (Build $highestCode)",
                            deviceModel = bestDl?.deviceModel?.ifBlank { null } ?: bestInst?.deviceModel?.ifBlank { null } ?: "Android",
                            lastActivityText = formatLastUsedDateTime(activityMs)
                        )
                    )
                }

                rows
            }

            val updatedAdminsCount = adminStatusRows.count { it.isUpdated }
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = TitaniumDarkSurface),
                border = androidx.compose.foundation.BorderStroke(1.2.dp, GoldPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_update_status_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Admin Update Status",
                                color = GoldPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Latest Release: v$latestTargetName (Build $latestTargetBuild) • $updatedAdminsCount/${adminStatusRows.size} Admins Updated",
                                color = GoldLight,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag("admin_status_summary_text")
                            )
                        }
                        TextButton(
                            onClick = {
                                onLoadUpdateDownloads()
                                onLoadInstallations()
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("btn_refresh_admin_status")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh Admin Status", tint = GoldPrimary, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Refresh", color = GoldPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    adminStatusRows.forEach { row ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = TitaniumBackground,
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (row.isUpdated) MarketGreen.copy(alpha = 0.65f) else GoldPrimary.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_status_row_${row.handleKey}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = row.displayName,
                                            color = Color.White,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = GoldPrimary
                                        ) {
                                            Text(
                                                text = "ADMIN",
                                                color = Color.Black,
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                                            )
                                        }
                                    }
                                    if (row.email.isNotBlank()) {
                                        Text(
                                            text = row.email,
                                            color = GoldLight,
                                            fontSize = 10.sp
                                        )
                                    }
                                    Text(
                                        text = "${row.installedVersionLabel} • ${row.deviceModel}",
                                        color = Color.LightGray,
                                        fontSize = 9.5.sp
                                    )
                                    Text(
                                        text = "Last synced: ${row.lastActivityText}",
                                        color = Color.LightGray.copy(alpha = 0.8f),
                                        fontSize = 9.sp
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (row.isUpdated) MarketGreenGlow else Color(0xFF451A03)
                                ) {
                                    Text(
                                        text = if (row.isUpdated) "UPDATED" else "NOT UPDATED",
                                        color = if (row.isUpdated) MarketGreen else GoldPrimary,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier
                                            .padding(horizontal = 6.dp, vertical = 3.dp)
                                            .testTag("admin_status_pill_${row.handleKey}")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5d. ADMIN CLOUD UPDATE PUBLISHER (STORES IN `/updates` COLLECTION + NOTIFIES USERS)
        if (isAdminAccount) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = TitaniumDarkSurface),
                border = androidx.compose.foundation.BorderStroke(1.2.dp, GoldPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_app_update_publisher_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Admin: Push App Update (Database)",
                                color = GoldPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Stores release in Firestore /updates & pushes to users",
                                color = Color.LightGray,
                                fontSize = 10.5.sp
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isGoogleAdmin) MarketGreenGlow else Color(0xFF450A0A)
                        ) {
                            Text(
                                text = if (isGoogleAdmin) "ADMIN VERIFIED" else "CLOUD SIGN-IN NEEDED",
                                color = if (isGoogleAdmin) MarketGreen else Color(0xFFFF8A80),
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }

                    if (!isGoogleAdmin) {
                        Text(
                            text = "Sign in with Admin Cloud account (kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com) to publish/delete updates and view all regular users:",
                            color = Color(0xFFFFC5C5),
                            fontSize = 11.sp
                        )
                        com.example.util.GoogleSignInButton(
                            onAuthSuccess = { firebaseUser ->
                                val signedEmail = firebaseUser.email.orEmpty()
                                googleSignedInEmail = signedEmail
                                UserAccountManager.onGoogleSignIn(
                                    uid = firebaseUser.uid,
                                    email = firebaseUser.email,
                                    displayName = firebaseUser.displayName
                                )
                                if (AdminCloudDatabaseRepository.isAuthorizedAdminEmail(signedEmail)) {
                                    onAdminVerified()
                                    onLoadInstallations()
                                    onLoadUpdateDownloads()
                                }
                            },
                            onAuthError = { err ->
                                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = versionCodeInput,
                            onValueChange = { versionCodeInput = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Version Code (e.g. 2)", fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = GoldPrimary,
                                unfocusedBorderColor = TitaniumBorder,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = versionNameInput,
                            onValueChange = { versionNameInput = it },
                            label = { Text("Version Name (e.g. 1.1)", fontSize = 11.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = GoldPrimary,
                                unfocusedBorderColor = TitaniumBorder,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = apkUrlInput,
                        onValueChange = { apkUrlInput = it },
                        label = { Text("APK Download URL (GitHub / Drive / Direct https://)", fontSize = 11.sp) },
                        placeholder = { Text("https://github.com/.../releases/latest/download/KRS-Gold-Silver-Live-MCX.apk", fontSize = 10.5.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GoldPrimary,
                            unfocusedBorderColor = TitaniumBorder,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = targetUsernameInput,
                        onValueChange = { targetUsernameInput = it },
                        label = { Text("Target User (@username, blank = ALL Users)", fontSize = 11.sp) },
                        placeholder = { Text("Leave blank to push to ALL 20+ users", fontSize = 10.5.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GoldPrimary,
                            unfocusedBorderColor = TitaniumBorder,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = releaseNotesInput,
                        onValueChange = { releaseNotesInput = it },
                        label = { Text("Release Notes (What's New)", fontSize = 11.sp) },
                        minLines = 2,
                        maxLines = 4,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GoldPrimary,
                            unfocusedBorderColor = TitaniumBorder,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable In-App Update Prompt", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("Notify targeted users with older builds", color = Color.LightGray, fontSize = 10.sp)
                        }
                        Switch(
                            checked = updateEnabledInput,
                            onCheckedChange = { updateEnabledInput = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = GoldPrimary)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Force Required Update", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("Hide 'Later' button until user updates", color = Color.LightGray, fontSize = 10.sp)
                        }
                        Switch(
                            checked = forceUpdateInput,
                            onCheckedChange = { forceUpdateInput = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFFFF5252))
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Also Notify in Notices Tab", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("Auto-post release announcement to Notices", color = Color.LightGray, fontSize = 10.sp)
                        }
                        Switch(
                            checked = alsoBroadcastNoticeInput,
                            onCheckedChange = { alsoBroadcastNoticeInput = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = GoldPrimary)
                        )
                    }

                    if (!updatePublishMessage.isNullOrBlank()) {
                        Text(
                            text = updatePublishMessage,
                            color = if (updatePublishMessage.startsWith("Publish failed", ignoreCase = true) ||
                                updatePublishMessage.startsWith("Delete failed", ignoreCase = true)
                            ) {
                                Color(0xFFFF8A80)
                            } else {
                                MarketGreen
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Button(
                        onClick = {
                            if (!isGoogleAdmin) {
                                showAdminVerifyDialog = true
                            } else {
                                val code = versionCodeInput.toLongOrNull() ?: (BuildConfig.VERSION_CODE.toLong() + 1L)
                                onPublishAppUpdate(
                                    code,
                                    versionNameInput.ifBlank { "1.1" },
                                    apkUrlInput.trim(),
                                    releaseNotesInput.trim(),
                                    forceUpdateInput,
                                    updateEnabledInput,
                                    targetUsernameInput.trim(),
                                    alsoBroadcastNoticeInput
                                )
                            }
                        },
                        enabled = !isPublishingUpdate,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GoldPrimary,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_publish_app_update")
                    ) {
                        if (isPublishingUpdate) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.Black)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Updating /updates...", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Save & Push Update to Database", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }

                    // Show Delete All Released Updates ONLY when at least one update has been released
                    if (hasReleasedUpdates) {
                        OutlinedButton(
                            onClick = {
                                if (!isGoogleAdmin) {
                                    showAdminVerifyDialog = true
                                } else {
                                    showDeleteAllUpdatesConfirm = true
                                }
                            },
                            enabled = !isPublishingUpdate,
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.2.dp, MarketRed),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A80)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("btn_delete_active_update")
                        ) {
                            Icon(Icons.Default.DeleteForever, contentDescription = "Delete All Released Updates", tint = MarketRed, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Delete All Released Updates", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }

                    if (appUpdateConfig != null && hasReleasedUpdates) {
                        OutlinedButton(
                            onClick = onOpenUpdateDialog,
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, GoldPrimary),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = GoldLight),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("btn_preview_update_popup")
                        ) {
                            Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Preview Update Popup", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (isAdminAccount || isGoogleAdmin || updateDownloads.isNotEmpty()) {
                        val adminsDownloadedCount = updateDownloads.count { it.isAdminDownload() }
                        val usersDownloadedCount = updateDownloads.size - adminsDownloadedCount
                        HorizontalDivider(color = TitaniumBorder)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Update Downloads (${updateDownloads.size})",
                                    color = MarketGreen,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.testTag("admin_update_downloads_header")
                                )
                                if (updateDownloads.isNotEmpty()) {
                                    Text(
                                        text = "Admins Updated: $adminsDownloadedCount • Users Updated: $usersDownloadedCount",
                                        color = GoldLight,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.testTag("admin_update_downloads_summary")
                                    )
                                }
                            }
                            TextButton(
                                onClick = onLoadUpdateDownloads,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("btn_refresh_update_downloads")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh Update Downloads", tint = MarketGreen, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Refresh", color = MarketGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (updateDownloads.isEmpty()) {
                            Text(
                                text = "Both Admins and Users who install/download an app update will appear here and in Cloud Database (/update_downloads).",
                                color = Color.LightGray,
                                fontSize = 10.5.sp
                            )
                        } else {
                            updateDownloads.take(100).forEach { dl ->
                                val isAdminEntry = dl.isAdminDownload()
                                val downloadedAtText = formatLastUsedDateTime(dl.downloadedAt?.toDate()?.time)
                                val displayName = dl.name.takeIf { it.isNotBlank() && !it.equals(dl.username, ignoreCase = true) }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = TitaniumBackground,
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        if (isAdminEntry) GoldPrimary.copy(alpha = 0.7f) else MarketGreen.copy(alpha = 0.4f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                        .testTag("update_download_item_${dl.username}_v${dl.versionCode}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = if (displayName != null) "$displayName (@${dl.username})" else "@${dl.username}",
                                                    color = Color.White,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                if (isAdminEntry) {
                                                    Surface(
                                                        shape = RoundedCornerShape(4.dp),
                                                        color = GoldPrimary
                                                    ) {
                                                        Text(
                                                            text = "ADMIN",
                                                            color = Color.Black,
                                                            fontSize = 8.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            modifier = Modifier
                                                                .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                                .testTag("admin_download_badge_${dl.username}")
                                                        )
                                                    }
                                                }
                                            }
                                            if (dl.email.isNotBlank()) {
                                                Text(
                                                    text = dl.email,
                                                    color = GoldLight.copy(alpha = 0.85f),
                                                    fontSize = 9.5.sp
                                                )
                                            }
                                            Text(
                                                text = "Installed v${dl.versionName} (Build ${dl.versionCode}) • ${dl.deviceModel}",
                                                color = Color.LightGray,
                                                fontSize = 10.sp
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.DownloadDone,
                                                    contentDescription = "Downloaded time",
                                                    tint = MarketGreen,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    text = "Updated: $downloadedAtText",
                                                    color = GoldLight,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = MarketGreenGlow
                                        ) {
                                            Text(
                                                text = if (dl.downloadMethod.equals("browser", ignoreCase = true)) "BROWSER" else "IN-APP",
                                                color = MarketGreen,
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isAdminAccount || isGoogleAdmin || appInstallations.isNotEmpty()) {
                        val adminsInstalledCount = appInstallations.count { it.isAdminInstallation() }
                        val usersInstalledCount = appInstallations.size - adminsInstalledCount
                        HorizontalDivider(color = TitaniumBorder)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "User & Admin App Versions (${appInstallations.size})",
                                    color = GoldLight,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.testTag("admin_app_versions_header")
                                )
                                if (appInstallations.isNotEmpty()) {
                                    Text(
                                        text = "Admins: $adminsInstalledCount • Users: $usersInstalledCount",
                                        color = Color.LightGray,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.testTag("admin_app_versions_summary")
                                    )
                                }
                            }
                            TextButton(
                                onClick = onLoadInstallations,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh User Versions", tint = GoldPrimary, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Refresh", color = GoldPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (appInstallations.isEmpty()) {
                            Text(
                                text = "Both Admin and User build versions and last-used date & time appear here automatically from Cloud Database (/app_installations).",
                                color = Color.LightGray,
                                fontSize = 10.5.sp
                            )
                        } else {
                            val latestTargetBuild = appUpdateConfig?.latestVersionCode ?: BuildConfig.VERSION_CODE.toLong()
                            val downloadedUsernamesForLatest = remember(updateDownloads, latestTargetBuild) {
                                updateDownloads
                                    .filter { it.versionCode >= latestTargetBuild }
                                    .map { it.username.trim().removePrefix("@").lowercase() }
                                    .toSet()
                            }
                            appInstallations.take(50).forEach { inst ->
                                val isAdminEntry = inst.isAdminInstallation()
                                val isCurrent = inst.versionCode >= latestTargetBuild
                                val hasDownloadedLatest = inst.username.trim().removePrefix("@").lowercase() in downloadedUsernamesForLatest
                                val lastUsedFormatted = formatLastUsedDateTime(inst.updatedAt?.toDate()?.time)
                                val displayName = inst.name.takeIf { it.isNotBlank() && !it.equals(inst.username, ignoreCase = true) }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = TitaniumBackground,
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        if (isAdminEntry) GoldPrimary.copy(alpha = 0.7f) else TitaniumBorder
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                        .testTag("user_app_version_item_${inst.username}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = if (displayName != null) "$displayName (@${inst.username})" else "@${inst.username}",
                                                    color = Color.White,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                if (isAdminEntry) {
                                                    Surface(
                                                        shape = RoundedCornerShape(4.dp),
                                                        color = GoldPrimary
                                                    ) {
                                                        Text(
                                                            text = "ADMIN",
                                                            color = Color.Black,
                                                            fontSize = 8.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            modifier = Modifier
                                                                .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                                .testTag("admin_install_badge_${inst.username}")
                                                        )
                                                    }
                                                }
                                            }
                                            if (inst.email.isNotBlank()) {
                                                Text(
                                                    text = inst.email,
                                                    color = GoldLight.copy(alpha = 0.85f),
                                                    fontSize = 9.5.sp
                                                )
                                            }
                                            Text(
                                                text = "v${inst.versionName} (Build ${inst.versionCode}) • ${inst.deviceModel}",
                                                color = Color.LightGray,
                                                fontSize = 10.sp
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Schedule,
                                                    contentDescription = "Last used date and time",
                                                    tint = GoldPrimary,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    text = "Last used: $lastUsedFormatted",
                                                    color = GoldLight,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    modifier = Modifier.testTag("user_last_used_${inst.username}")
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = when {
                                                isCurrent -> MarketGreenGlow
                                                hasDownloadedLatest -> Color(0xFF0C4A6E)
                                                else -> Color(0xFF451A03)
                                            }
                                        ) {
                                            Text(
                                                text = when {
                                                    isCurrent -> "LATEST"
                                                    hasDownloadedLatest -> "UPDATED"
                                                    else -> "OUTDATED"
                                                },
                                                color = when {
                                                    isCurrent -> MarketGreen
                                                    hasDownloadedLatest -> Color(0xFF38BDF8)
                                                    else -> GoldPrimary
                                                },
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 6. JASHX AI ENGINE BRANDING & LOGO CARD
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = TitaniumDarkSurface),
            border = androidx.compose.foundation.BorderStroke(1.2.dp, GoldPrimary),
            modifier = Modifier.fillMaxWidth().testTag("jashx_ai_settings_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_jashx_ai_logo),
                    contentDescription = "JASHX AI Logo",
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.5.dp, GoldPrimary, RoundedCornerShape(12.dp))
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Powered by JashX AI",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = GoldPrimary,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "Think • Create • Achieve • Your AI Companion",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Autonomous Intelligence Engine v1.0 • Built by K.M. Jashwanth",
                        color = TextDimTertiary,
                        fontSize = 9.5.sp
                    )
                }
            }
        }
    }

    // CONFIRM UNLINK ACCOUNT FROM DEVICE DIALOG (KEEPS ACCOUNT SYNCED IN DATABASE)
    val deletingUser = accountToDelete
    if (deletingUser != null) {
        AlertDialog(
            onDismissRequest = { accountToDelete = null },
            title = {
                Text("Unlink Account from Device", fontWeight = FontWeight.Bold, color = GoldPrimary)
            },
            text = {
                Text(
                    text = "Unlink '@${deletingUser.username}' (${deletingUser.name}) from the active session on this device?\n\nYour account details and saved theme remain safely synced in the database so you can sign back in anytime on the Sign In page.",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        UserAccountManager.deleteAccount(deletingUser.id)
                        Toast.makeText(
                            context,
                            "Account '@${deletingUser.username}' unlinked from session. Sign in anytime with your Username.",
                            Toast.LENGTH_LONG
                        ).show()
                        accountToDelete = null
                        onSignOut()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = Color.Black)
                ) {
                    Text("Unlink & Go to Sign In", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { accountToDelete = null }) {
                    Text("Cancel", color = Color.Gray)
                }
            },
            containerColor = TitaniumDarkSurface
        )
    }

    // CREATE ACCOUNT MODAL DIALOG
    if (showCreateAccountDialog) {
        CreateAccountDialog(
            onDismiss = { showCreateAccountDialog = false },
            onAccountCreated = { newProfile ->
                showCreateAccountDialog = false
                Toast.makeText(context, "Welcome, ${newProfile.name}! Account registered.", Toast.LENGTH_LONG).show()
            }
        )
    }

    // GITHUB PUBLISHING & PUBLIC DOWNLOAD DIALOG
    if (showGitHubPublishDialog) {
        AlertDialog(
            onDismissRequest = { showGitHubPublishDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Public, contentDescription = null, tint = GoldPrimary, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Public APK Download & GitHub", fontWeight = FontWeight.Bold, color = GoldPrimary, fontSize = 16.sp)
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "To allow ANY public user to download your app without encountering 'Page not found' or permission errors:",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = TitaniumBackground,
                        border = androidx.compose.foundation.BorderStroke(1.dp, TitaniumBorder)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "1. AI Studio Top Menu Download:",
                                color = GoldLight,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp
                            )
                            Text(
                                text = "In the AI Studio top navigation bar, click the 'Export' or 'Download' icon (next to Share) -> select 'Download APK' or 'Export as ZIP' to download the APK file directly to your computer or phone.",
                                color = Color.LightGray,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = TitaniumBackground,
                        border = androidx.compose.foundation.BorderStroke(1.dp, TitaniumBorder)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "2. Automated Public GitHub Release:",
                                color = GoldLight,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp
                            )
                            Text(
                                text = "In the top menu, click 'Push to GitHub'. Once pushed, open your repo on GitHub.com -> Actions -> 'set up a workflow yourself' and paste 'docs/android-apk-release.yml' to build and publish 'KRS-Gold-Silver-Live-MCX.apk' under GitHub Releases.",
                                color = Color.LightGray,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = TitaniumBackground,
                        border = androidx.compose.foundation.BorderStroke(1.dp, TitaniumBorder)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "3. Instant Device-to-Device Share:",
                                color = GoldLight,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp
                            )
                            Text(
                                text = "Tap the 'Share APK' button above to send the APK file directly via WhatsApp, Telegram, Email, Bluetooth, or Save to Downloads.",
                                color = Color.LightGray,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        val clip = android.content.ClipData.newPlainText(
                            "KRS Bullion APK Download Guide",
                            "KRS Gold & Silver Live MCX APK: Download via AI Studio Top Toolbar > Export APK, or Push to GitHub to get a direct public release APK link under GitHub Releases."
                        )
                        clipboard?.setPrimaryClip(clip)
                        Toast.makeText(context, "Instructions copied to clipboard!", Toast.LENGTH_SHORT).show()
                        showGitHubPublishDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = Color.Black)
                ) {
                    Text("Copy Guide & Close", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showGitHubPublishDialog = false }) {
                    Text("Close", color = Color.LightGray)
                }
            },
            containerColor = TitaniumDarkSurface
        )
    }

    // ADMIN-ONLY CONFIRM DELETE SINGLE UPDATE DIALOG
    val deletingRelease = releaseToDelete
    if (isAdminAccount && deletingRelease != null) {
        AlertDialog(
            onDismissRequest = { releaseToDelete = null },
            title = {
                Text("Delete Released Update?", fontWeight = FontWeight.Bold, color = Color(0xFFFF8A80))
            },
            text = {
                Text(
                    text = "Remove release v${deletingRelease.versionName} (Build ${deletingRelease.versionCode}) from Cloud Database (/updates) and clear its update popup & announcement?",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteAppUpdate(deletingRelease)
                        releaseToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MarketRed, contentColor = Color.White),
                    modifier = Modifier.testTag("btn_confirm_delete_single_update")
                ) {
                    Text("Delete Update", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { releaseToDelete = null }) {
                    Text("Cancel", color = Color.LightGray)
                }
            },
            containerColor = TitaniumDarkSurface
        )
    }

    // ADMIN-ONLY CONFIRM DELETE ALL RELEASED UPDATES DIALOG
    if (isAdminAccount && showDeleteAllUpdatesConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteAllUpdatesConfirm = false },
            title = {
                Text("Delete Released Update(s)?", fontWeight = FontWeight.Bold, color = Color(0xFFFF8A80))
            },
            text = {
                Text(
                    text = "This will delete all released updates from Cloud Database (/updates), remove update announcements, and disable the in-app update prompt for all users.",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteAllReleasedUpdates()
                        showDeleteAllUpdatesConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MarketRed, contentColor = Color.White),
                    modifier = Modifier.testTag("btn_confirm_delete_all_updates")
                ) {
                    Text("Delete All Released", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showDeleteAllUpdatesConfirm = false }) {
                    Text("Cancel", color = Color.LightGray)
                }
            },
            containerColor = TitaniumDarkSurface
        )
    }

    // ADMIN CLOUD VERIFICATION DIALOG (ONLY kmjashwanth01@gmail.com or krsmcxofficial@gmail.com)
    if (isAdminAccount && showAdminVerifyDialog) {
        AlertDialog(
            onDismissRequest = { showAdminVerifyDialog = false },
            title = {
                Text("Verify Admin Cloud Account", fontWeight = FontWeight.Bold, color = GoldPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Only authorized Admin accounts (kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com) can release or delete updates in Cloud Database. Tap below to verify your Admin Cloud session:",
                        color = Color.White,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp
                    )
                    com.example.util.GoogleSignInButton(
                        onAuthSuccess = { firebaseUser ->
                            val signedEmail = firebaseUser.email.orEmpty()
                            googleSignedInEmail = signedEmail
                            UserAccountManager.onGoogleSignIn(
                                uid = firebaseUser.uid,
                                email = firebaseUser.email,
                                displayName = firebaseUser.displayName
                            )
                            if (AdminCloudDatabaseRepository.isAuthorizedAdminEmail(signedEmail)) {
                                showAdminVerifyDialog = false
                                onAdminVerified()
                                onLoadInstallations()
                                onLoadUpdateDownloads()
                                Toast.makeText(
                                    context,
                                    "Admin verified ($signedEmail). You can now release or delete updates.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                Toast.makeText(
                                    context,
                                    "Access denied: $signedEmail is not an authorized Admin email.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        onAuthError = { err ->
                            Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                        }
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                OutlinedButton(onClick = { showAdminVerifyDialog = false }) {
                    Text("Close", color = Color.LightGray)
                }
            },
            containerColor = TitaniumDarkSurface
        )
    }
}



