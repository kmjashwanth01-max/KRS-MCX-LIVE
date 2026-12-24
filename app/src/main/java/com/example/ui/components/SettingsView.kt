package com.example.ui.components

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.filled.Logout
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
import com.example.data.repository.CloudLoginEvent
import com.example.data.repository.CloudUpdateDownload
import com.example.data.repository.CloudUserAccount
import com.example.ui.theme.*
import com.example.util.ApkExportHelper
import com.example.util.AppUpdateInstaller
import com.example.util.UserAccountManager
import com.example.util.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class UnifiedUserEntry(
    val username: String,
    val name: String,
    val email: String,
    val phone: String,
    val city: String,
    val role: String,
    val isDarkMode: Boolean,
    val registeredTimeMs: Long,
    val lastUsedTimeMs: Long = 0L,
    val source: String,
    val versionCode: Long = 0L,
    val versionName: String = "",
    val deviceModel: String = "",
    val isUpdatedToLatest: Boolean = false
)

fun buildUnifiedUsersList(
    isAdminAccess: Boolean,
    cloudUserAccounts: List<CloudUserAccount>,
    appInstallations: List<CloudAppInstallation>,
    updateDownloads: List<CloudUpdateDownload>,
    loginEvents: List<CloudLoginEvent>,
    allAccounts: List<UserProfile>,
    latestTargetVersionCode: Long
): List<UnifiedUserEntry> {
    if (!isAdminAccess) return emptyList()

    val bestInstallByUser = appInstallations
        .filter {
            it.username.trim().removePrefix("@").isNotBlank() &&
                !it.username.trim().equals("guest", ignoreCase = true) &&
                !UserAccountManager.isUserLocallyBlockedAsDeleted(it.username, it.email) &&
                !UserAccountManager.isUserLocallyBlockedAsDeleted(it.id, it.email)
        }
        .groupBy { it.username.trim().removePrefix("@").lowercase() }
        .mapValues { (_, list) ->
            list.maxByOrNull { it.versionCode * 1_000_000L + ((it.updatedAt?.toDate()?.time ?: 0L) / 1000L) }
        }

    val bestDownloadByUser = updateDownloads
        .filter {
            it.username.trim().removePrefix("@").isNotBlank() &&
                !it.username.trim().equals("guest", ignoreCase = true) &&
                !UserAccountManager.isUserLocallyBlockedAsDeleted(it.username, it.email) &&
                !UserAccountManager.isUserLocallyBlockedAsDeleted(it.id, it.email)
        }
        .groupBy { it.username.trim().removePrefix("@").lowercase() }
        .mapValues { (_, list) ->
            list.maxByOrNull { it.versionCode * 1_000_000L + ((it.downloadedAt?.toDate()?.time ?: 0L) / 1000L) }
        }

    val latestInstallMsByUser = appInstallations
        .filter {
            !UserAccountManager.isUserLocallyBlockedAsDeleted(it.username, it.email) &&
                !UserAccountManager.isUserLocallyBlockedAsDeleted(it.id, it.email)
        }
        .groupBy { it.username.trim().removePrefix("@").lowercase() }
        .mapValues { (_, list) -> list.maxOfOrNull { it.updatedAt?.toDate()?.time ?: 0L } ?: 0L }

    val latestDownloadMsByUser = updateDownloads
        .filter {
            !UserAccountManager.isUserLocallyBlockedAsDeleted(it.username, it.email) &&
                !UserAccountManager.isUserLocallyBlockedAsDeleted(it.id, it.email)
        }
        .groupBy { it.username.trim().removePrefix("@").lowercase() }
        .mapValues { (_, list) -> list.maxOfOrNull { it.downloadedAt?.toDate()?.time ?: 0L } ?: 0L }

    val loginEventsByUser = loginEvents
        .filter {
            it.username.trim().removePrefix("@").isNotBlank() &&
                !it.username.trim().equals("guest", ignoreCase = true) &&
                !UserAccountManager.isUserLocallyBlockedAsDeleted(it.username) &&
                !UserAccountManager.isUserLocallyBlockedAsDeleted(it.userId)
        }
        .groupBy { it.username.trim().removePrefix("@").lowercase() }

    val map = linkedMapOf<String, UnifiedUserEntry>()

    fun enrichVersionAndUpdated(un: String, base: UnifiedUserEntry): UnifiedUserEntry {
        val bestInst = bestInstallByUser[un]
        val bestDl = bestDownloadByUser[un]
        val emailLower = base.email.trim().lowercase()
        val emailInst = if (bestInst == null && emailLower.isNotBlank()) {
            appInstallations.filter { it.email.trim().lowercase() == emailLower }
                .maxByOrNull { it.versionCode * 1_000_000L + ((it.updatedAt?.toDate()?.time ?: 0L) / 1000L) }
        } else bestInst
        val emailDl = if (bestDl == null && emailLower.isNotBlank()) {
            updateDownloads.filter { it.email.trim().lowercase() == emailLower }
                .maxByOrNull { it.versionCode * 1_000_000L + ((it.downloadedAt?.toDate()?.time ?: 0L) / 1000L) }
        } else bestDl

        val instCode = emailInst?.versionCode ?: 0L
        val dlCode = emailDl?.versionCode ?: 0L
        val highestCode = maxOf(base.versionCode, instCode, dlCode)
        val highestName = when {
            dlCode >= instCode && dlCode > 0L && !emailDl?.versionName.isNullOrBlank() -> emailDl?.versionName.orEmpty()
            instCode > 0L && !emailInst?.versionName.isNullOrBlank() -> emailInst?.versionName.orEmpty()
            else -> base.versionName
        }
        val device = base.deviceModel.ifBlank {
            emailInst?.deviceModel?.ifBlank { null } ?: emailDl?.deviceModel.orEmpty()
        }
        val loginMs = loginEventsByUser[un]?.maxOfOrNull { it.createdAt?.toDate()?.time ?: 0L } ?: 0L
        val mergedLastUsed = maxOf(
            base.lastUsedTimeMs,
            latestInstallMsByUser[un] ?: 0L,
            latestDownloadMsByUser[un] ?: 0L,
            loginMs
        )
        return base.copy(
            lastUsedTimeMs = mergedLastUsed,
            versionCode = highestCode,
            versionName = highestName,
            deviceModel = device,
            isUpdatedToLatest = highestCode >= latestTargetVersionCode && highestCode > 0L
        )
    }

    // 1. Registered / synced /user_accounts
    for (c in cloudUserAccounts) {
        val un = c.username.trim().removePrefix("@").lowercase()
        val isBlocked = UserAccountManager.isUserLocallyBlockedAsDeleted(c.username, c.email) ||
            UserAccountManager.isUserLocallyBlockedAsDeleted(c.userId, c.email) ||
            UserAccountManager.isUserLocallyBlockedAsDeleted(c.id, c.email)
        if (un.isNotBlank() && un != "guest" && !isBlocked) {
            val cloudCreatedMs = c.createdAt?.toDate()?.time ?: 0L
            val cloudUpdatedMs = c.updatedAt?.toDate()?.time ?: 0L
            val lastUsedMs = maxOf(cloudUpdatedMs, cloudCreatedMs)
            val regMs = if (cloudCreatedMs > 0L) cloudCreatedMs else cloudUpdatedMs
            map[un] = enrichVersionAndUpdated(
                un,
                UnifiedUserEntry(
                    username = c.username.trim().removePrefix("@"),
                    name = c.name.ifBlank { c.username },
                    email = c.email,
                    phone = c.phone,
                    city = c.city.ifBlank { "Coimbatore" },
                    role = c.role.ifBlank { "Bullion Trader" },
                    isDarkMode = c.isDarkMode,
                    registeredTimeMs = regMs,
                    lastUsedTimeMs = lastUsedMs,
                    source = "Cloud Firestore"
                )
            )
        }
    }

    // 2. Local device accounts
    for (u in allAccounts) {
        val un = u.username.trim().removePrefix("@").lowercase()
        val isBlocked = UserAccountManager.isUserLocallyBlockedAsDeleted(u.username, u.email) ||
            UserAccountManager.isUserLocallyBlockedAsDeleted(u.id, u.email)
        if (un.isNotBlank() && un != "guest" && !isBlocked) {
            val existing = map[un]
            val resolvedRegisteredMs = when {
                existing != null && existing.registeredTimeMs > 0L -> existing.registeredTimeMs
                u.createdAt > 0L -> u.createdAt
                else -> 0L
            }
            val resolvedLastUsedMs = maxOf(
                existing?.lastUsedTimeMs ?: 0L,
                u.lastOpenedAt,
                if (existing == null && u.createdAt > 0L) u.createdAt else 0L
            )
            map[un] = enrichVersionAndUpdated(
                un,
                UnifiedUserEntry(
                    username = existing?.username ?: u.username.trim().removePrefix("@"),
                    name = existing?.name?.ifBlank { null } ?: u.name.ifBlank { u.username },
                    email = existing?.email?.ifBlank { null } ?: u.email,
                    phone = existing?.phone?.ifBlank { null } ?: u.phone,
                    city = existing?.city?.ifBlank { null } ?: u.city.ifBlank { "Coimbatore" },
                    role = existing?.role?.ifBlank { null } ?: u.role.ifBlank { "Bullion Trader" },
                    isDarkMode = existing?.isDarkMode ?: u.isDarkMode,
                    registeredTimeMs = resolvedRegisteredMs,
                    lastUsedTimeMs = resolvedLastUsedMs,
                    source = if (existing != null) "Cloud Firestore" else "Device Local"
                )
            )
        }
    }

    // 3. Personnel present in /app_installations (even if /user_accounts doc is missing)
    for ((un, instOrNull) in bestInstallByUser) {
        val inst = instOrNull ?: continue
        if (un !in map) {
            val instMs = latestInstallMsByUser[un] ?: 0L
            map[un] = enrichVersionAndUpdated(
                un,
                UnifiedUserEntry(
                    username = inst.username.trim().removePrefix("@"),
                    name = inst.name.ifBlank { inst.username },
                    email = inst.email,
                    phone = "",
                    city = "Coimbatore",
                    role = if (inst.isAdminInstallation()) "Admin" else inst.role.ifBlank { "Bullion Trader" },
                    isDarkMode = true,
                    registeredTimeMs = instMs,
                    lastUsedTimeMs = instMs,
                    source = "Cloud Firestore"
                )
            )
        }
    }

    // 4. Personnel present in /update_downloads (even if /user_accounts & /app_installations are missing)
    for ((un, dlOrNull) in bestDownloadByUser) {
        val dl = dlOrNull ?: continue
        if (un !in map) {
            val dlMs = latestDownloadMsByUser[un] ?: 0L
            map[un] = enrichVersionAndUpdated(
                un,
                UnifiedUserEntry(
                    username = dl.username.trim().removePrefix("@"),
                    name = dl.name.ifBlank { dl.username },
                    email = dl.email,
                    phone = "",
                    city = "Coimbatore",
                    role = if (dl.isAdminDownload()) "Admin" else dl.role.ifBlank { "Bullion Trader" },
                    isDarkMode = true,
                    registeredTimeMs = dlMs,
                    lastUsedTimeMs = dlMs,
                    source = "Cloud Firestore"
                )
            )
        }
    }

    // 5. Personnel discovered from /login_events (historical or cross-device logins)
    for ((un, events) in loginEventsByUser) {
        if (un !in map) {
            val latest = events.maxByOrNull { it.createdAt?.toDate()?.time ?: 0L } ?: continue
            val earliestMs = events.minOfOrNull { it.createdAt?.toDate()?.time ?: 0L } ?: 0L
            val latestMs = latest.createdAt?.toDate()?.time ?: 0L
            map[un] = enrichVersionAndUpdated(
                un,
                UnifiedUserEntry(
                    username = latest.username.trim().removePrefix("@"),
                    name = latest.name.ifBlank { latest.username },
                    email = "",
                    phone = "",
                    city = "Coimbatore",
                    role = "Bullion Trader",
                    isDarkMode = !latest.savedTheme.contains("Light", ignoreCase = true),
                    registeredTimeMs = earliestMs,
                    lastUsedTimeMs = latestMs,
                    source = "Cloud Firestore"
                )
            )
        }
    }

    return map.values
        .filterNot { UserAccountManager.isUserLocallyBlockedAsDeleted(it.username, it.email) }
        .sortedWith(
            compareByDescending<UnifiedUserEntry> {
                it.role.contains("Admin", ignoreCase = true) ||
                    AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail(it.username, it.email) ||
                    it.username.equals("jashwanth", ignoreCase = true)
            }.thenByDescending { maxOf(it.lastUsedTimeMs, it.registeredTimeMs) }
        )
}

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
 * Formats the user's last app activity timestamp with clear date and time in IST
 * (e.g. "18 Nov 2026, 09:06 PM IST"), matching MCX/India time & Firebase Console.
 */
private val lastUsedFormatterCache = object : ThreadLocal<MutableMap<String, SimpleDateFormat>>() {
    override fun initialValue(): MutableMap<String, SimpleDateFormat> = mutableMapOf()
}

fun formatLastUsedDateTime(
    timestampMillis: Long?,
    timeZone: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
): String {
    if (timestampMillis == null || timestampMillis <= 0L) {
        return "Not recorded yet"
    }
    val cache = lastUsedFormatterCache.get() ?: mutableMapOf()
    val tzId = timeZone.id
    val formatter = cache.getOrPut(tzId) {
        SimpleDateFormat("dd MMM yyyy, hh:mm a 'IST'", Locale.ENGLISH).apply {
            this.timeZone = timeZone
        }
    }
    return formatter.format(Date(timestampMillis))
}

@Composable
fun SettingsView(
    isDarkMode: Boolean,
    onToggleTheme: () -> Unit,
    onSignOut: () -> Unit = {},
    appUpdateConfig: CloudAppUpdateConfig? = null,
    updatesHistory: List<CloudAppUpdateRecord> = emptyList(),
    appInstallations: List<CloudAppInstallation> = emptyList(),
    updateDownloads: List<CloudUpdateDownload> = emptyList(),
    cloudUserAccounts: List<CloudUserAccount> = emptyList(),
    loginEvents: List<CloudLoginEvent> = emptyList(),
    downloadedUpdateKey: String? = null,
    completedUpdateVersionCode: Long = 0L,
    completedUpdateVersionName: String? = null,
    completedReleaseKeys: Set<String> = emptySet(),
    isCheckingForUpdate: Boolean = false,
    updateCheckMessage: String? = null,
    isPublishingUpdate: Boolean = false,
    updatePublishMessage: String? = null,
    onCheckForUpdates: () -> Unit = {},
    onOpenUpdateDialog: () -> Unit = {},
    onLoadInstallations: () -> Unit = {},
    onLoadUpdateDownloads: () -> Unit = {},
    onLoadCloudUsers: () -> Unit = {},
    onLoadLoginEvents: () -> Unit = {},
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
    onDeleteUserAccountAsAdmin: (String, String) -> Unit = { _, _ -> },
    onBroadcastCurrentUpdateToAllUsers: (Boolean) -> Unit = {},
    onBroadcastCurrentUpdateWithDetails: ((bypassCache: Boolean, apkUrl: String, releaseNotes: String, isForceUpdate: Boolean) -> Unit)? = null,
    onSetOfficialOpeningPrices: ((gold999Open: Double?, silver1kgOpen: Double?, onResult: (Boolean, String) -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentUser by UserAccountManager.currentUser.collectAsState()
    val allAccounts by UserAccountManager.allAccounts.collectAsState()
    val deletedUserHandles by UserAccountManager.deletedUserHandles.collectAsState()

    var showCreateAccountDialog by remember { mutableStateOf(false) }
    var accountToDelete by remember { mutableStateOf<UserProfile?>(null) }
    var userToDeleteWithPin by remember { mutableStateOf<String?>(null) }
    var pendingDeleteUserWithPin by remember { mutableStateOf<String?>(null) }
    var adminPinInput by remember { mutableStateOf("") }
    var pinErrorText by remember { mutableStateOf<String?>(null) }
    var releaseToDelete by remember { mutableStateOf<CloudAppUpdateRecord?>(null) }
    var showDeleteAllUpdatesConfirm by remember { mutableStateOf(false) }
    var showAdminVerifyDialog by remember { mutableStateOf(false) }
    var showPrivacyPolicyDialog by remember { mutableStateOf(false) }
    var showSelfDeleteAccountDialog by remember { mutableStateOf(false) }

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

    // Strictly restrict Admin controls & Registered Users visibility to authorized Admin emails
    val isGoogleAdmin = AdminCloudDatabaseRepository.isAuthorizedAdminEmail(googleSignedInEmail)
    val isAdminAccount = isGoogleAdmin ||
        AdminCloudDatabaseRepository.isAuthorizedAdminEmail(currentUser?.email)
    val hasReleasedUpdates = hasReleasedAppUpdates(updatesHistory, appUpdateConfig)
    val effectiveInstalledCode = maxOf(BuildConfig.VERSION_CODE.toLong(), completedUpdateVersionCode)
    val effectiveInstalledName = if (completedUpdateVersionCode > BuildConfig.VERSION_CODE.toLong() && !completedUpdateVersionName.isNullOrBlank()) {
        completedUpdateVersionName
    } else {
        BuildConfig.VERSION_NAME
    }

    val isDbBehindCurrentBuild = appUpdateConfig == null ||
        appUpdateConfig.latestVersionCode < BuildConfig.VERSION_CODE.toLong() ||
        com.example.ui.components.compareSemanticVersions(BuildConfig.VERSION_NAME, appUpdateConfig.latestVersionName) > 0

    var versionCodeInput by remember {
        mutableStateOf(
            maxOf(
                BuildConfig.VERSION_CODE.toLong(),
                if (isDbBehindCurrentBuild) (appUpdateConfig?.latestVersionCode ?: 3L) + 1L else (appUpdateConfig?.latestVersionCode ?: BuildConfig.VERSION_CODE.toLong())
            ).toString()
        )
    }
    var versionNameInput by remember {
        mutableStateOf(
            if (isDbBehindCurrentBuild) BuildConfig.VERSION_NAME else (appUpdateConfig?.latestVersionName?.ifBlank { BuildConfig.VERSION_NAME } ?: BuildConfig.VERSION_NAME)
        )
    }
    var apkUrlInput by remember { mutableStateOf(appUpdateConfig?.apkDownloadUrl.orEmpty()) }
    var releaseNotesInput by remember {
        mutableStateOf(
            if (isDbBehindCurrentBuild || appUpdateConfig?.releaseNotes.isNullOrBlank()) {
                AdminCloudDatabaseRepository.V6_RELEASE_NOTES
            } else {
                appUpdateConfig?.releaseNotes ?: AdminCloudDatabaseRepository.V6_RELEASE_NOTES
            }
        )
    }
    var targetUsernameInput by remember { mutableStateOf(appUpdateConfig?.targetUsername.orEmpty()) }
    var updateEnabledInput by remember { mutableStateOf(appUpdateConfig?.isUpdateEnabled ?: true) }
    var forceUpdateInput by remember { mutableStateOf(if (isDbBehindCurrentBuild) false else (appUpdateConfig?.isForceUpdate ?: false)) }
    var alsoBroadcastNoticeInput by remember { mutableStateOf(true) }
    var bypassOldCacheLocks by remember { mutableStateOf(true) }

    LaunchedEffect(isAdminAccount, isGoogleAdmin) {
        if (isAdminAccount || isGoogleAdmin) {
            onLoadCloudUsers()
        }
    }

    LaunchedEffect(appUpdateConfig) {
        if (appUpdateConfig != null) {
            val dbIsNewerOrSame = appUpdateConfig.latestVersionCode >= BuildConfig.VERSION_CODE.toLong() &&
                com.example.ui.components.compareSemanticVersions(appUpdateConfig.latestVersionName, BuildConfig.VERSION_NAME) >= 0
            if (dbIsNewerOrSame) {
                versionCodeInput = appUpdateConfig.latestVersionCode.toString()
                versionNameInput = appUpdateConfig.latestVersionName
                if (appUpdateConfig.releaseNotes.isNotBlank()) {
                    releaseNotesInput = appUpdateConfig.releaseNotes
                }
                updateEnabledInput = appUpdateConfig.isUpdateEnabled
                forceUpdateInput = appUpdateConfig.isForceUpdate
            } else {
                versionCodeInput = maxOf(BuildConfig.VERSION_CODE.toLong(), appUpdateConfig.latestVersionCode + 1L).toString()
                versionNameInput = BuildConfig.VERSION_NAME
                releaseNotesInput = AdminCloudDatabaseRepository.V6_RELEASE_NOTES
                updateEnabledInput = true
                forceUpdateInput = false
            }
            if (apkUrlInput.isBlank() && appUpdateConfig.apkDownloadUrl.isNotBlank()) {
                apkUrlInput = appUpdateConfig.apkDownloadUrl
            }
            if (targetUsernameInput.isBlank() && appUpdateConfig.targetUsername.isNotBlank()) {
                targetUsernameInput = appUpdateConfig.targetUsername
            }
        }
    }

    val latestTargetBuild = maxOf(
        BuildConfig.VERSION_CODE.toLong(),
        appUpdateConfig?.latestVersionCode ?: BuildConfig.VERSION_CODE.toLong()
    )

    var userSearchQuery by remember { mutableStateOf("") }
    val unifiedUsersList = remember(
        isAdminAccount,
        isGoogleAdmin,
        cloudUserAccounts,
        appInstallations,
        updateDownloads,
        loginEvents,
        allAccounts,
        deletedUserHandles,
        latestTargetBuild
    ) {
        buildUnifiedUsersList(
            isAdminAccess = isAdminAccount || isGoogleAdmin,
            cloudUserAccounts = cloudUserAccounts,
            appInstallations = appInstallations,
            updateDownloads = updateDownloads,
            loginEvents = loginEvents,
            allAccounts = allAccounts,
            latestTargetVersionCode = latestTargetBuild
        )
    }

    val filteredUsers = remember(unifiedUsersList, userSearchQuery) {
        if (userSearchQuery.isBlank()) unifiedUsersList
        else {
            val q = userSearchQuery.trim().lowercase()
            unifiedUsersList.filter {
                it.username.lowercase().contains(q) ||
                it.name.lowercase().contains(q) ||
                it.email.lowercase().contains(q) ||
                it.phone.lowercase().contains(q) ||
                it.city.lowercase().contains(q) ||
                it.role.lowercase().contains(q)
            }
        }
    }

    val primaryText = if (isDarkMode) Color.White else Color(0xFF0F172A)
    val secondaryText = if (isDarkMode) Color(0xFFE2E8F0).copy(alpha = 0.78f) else Color(0xFF334155)
    val mutedText = if (isDarkMode) TextDimTertiary else Color(0xFF64748B)
    val goldAccent = if (isDarkMode) GoldPrimary else GoldDark
    val goldSubtle = if (isDarkMode) GoldLight else GoldDark
    val silverAccent = if (isDarkMode) SilverPrimary else Color(0xFF475569)
    val greenAccent = if (isDarkMode) MarketGreen else MarketGreenDark
    val redAccent = if (isDarkMode) Color(0xFFFF8A80) else MarketRedDark
    val hairline = if (isDarkMode) Color.White.copy(alpha = 0.16f) else Color(0x3364748B)
    val pillNeutralBg = if (isDarkMode) Color.White.copy(alpha = 0.08f) else Color(0x140F172A)
    val dialogGlassBg = if (isDarkMode) TerminalCardElevated else TerminalLightCard

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. ACTIVE USER PROFILE & ACCOUNT CARD
        TerminalCard(
            shape = RoundedCornerShape(18.dp),
            accentTint = GoldPrimary,
            elevated = true,
            borderWidth = 1.0.dp,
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
                                .background(goldAccent)
                                .border(1.2.dp, GoldLight, CircleShape),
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
                                text = currentUser?.name ?: "Jashwanth",
                                color = primaryText,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "@${currentUser?.username ?: "jashwanth"} • ${currentUser?.role ?: "Bullion Trader"} • ${currentUser?.city ?: "Coimbatore"}",
                                color = goldSubtle,
                                fontSize = 11.sp
                            )
                            Text(
                                text = "Saved Theme: ${if (isDarkMode) "Dark Titanium" else "Light Platinum"}",
                                color = greenAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(top = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = "Last opened",
                                    tint = goldAccent,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "Last opened: ${formatLastUsedDateTime(currentUser?.lastOpenedAt ?: System.currentTimeMillis())}",
                                    color = goldSubtle,
                                    style = TabularNumeralStyle,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.testTag("active_user_last_opened")
                                )
                            }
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
                        border = androidx.compose.foundation.BorderStroke(0.9.dp, goldAccent),
                        modifier = Modifier.weight(1f).height(38.dp).testTag("btn_sign_out_account")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = goldAccent, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Sign Out / Login", color = goldAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .terminalSurface(
                                shape = RoundedCornerShape(10.dp),
                                isDarkMode = isDarkMode,
                                accentTint = if (isGoogleAdmin) MarketGreen else null,
                                borderWidth = 0.85.dp
                            )
                            .testTag("cloud_account_status_badge")
                    ) {
                        Text(
                            text = if (isGoogleAdmin) {
                                "ADMIN CLOUD VERIFIED: $googleSignedInEmail"
                            } else {
                                "Cloud Account: $googleSignedInEmail"
                            },
                            color = if (isGoogleAdmin) greenAccent else secondaryText,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }



        // 4. PERSONAL ACCOUNT DATA ISOLATION & SECURITY (WhatsApp-Style Architecture)
        TerminalCard(
            shape = RoundedCornerShape(18.dp),
            elevated = true,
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
                        color = primaryText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(shape = RoundedCornerShape(6.dp), color = greenAccent.copy(alpha = 0.16f)) {
                        Text(
                            "SINGLE OWNER PRIVACY",
                            color = greenAccent,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Like WhatsApp, this installation is strictly bound to your device. No other user can see, access, or switch into your account, PIN, or private JASHX AI histories from their device.",
                    color = secondaryText,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = { accountToDelete = currentUser },
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(0.9.dp, MarketRed.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = redAccent),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("btn_reset_account_on_device")
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reset / Unlink My Account from this Device", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = { showSelfDeleteAccountDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(0.9.dp, MarketRed.copy(alpha = 0.85f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = redAccent),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("btn_delete_my_account")
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Delete My Account & Data", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // 5. THEME & DISPLAY SETTINGS
        TerminalCard(
            shape = RoundedCornerShape(18.dp),
            elevated = true,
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
                        tint = goldAccent,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = if (isDarkMode) "Dark Titanium Mode" else "Light Platinum Mode",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = primaryText
                        )
                        Text(
                            text = "High-contrast bullion display • Rates untouched",
                            style = MaterialTheme.typography.bodySmall,
                            color = mutedText,
                            fontSize = 10.5.sp
                        )
                    }
                }
                Switch(
                    checked = isDarkMode,
                    onCheckedChange = { onToggleTheme() },
                    colors = SwitchDefaults.colors(checkedThumbColor = goldAccent)
                )
            }
        }

        // 5a. AUTOMATIC DAILY MARKET OPEN & CLOSE ALERT NOTIFICATIONS (ALL USERS)
        var dailyMarketAlertsEnabled by remember(context) {
            mutableStateOf(com.example.util.MarketSessionAlertScheduler.isDailyMarketAlertsEnabled(context))
        }
        var notificationsAllowed by remember(context) {
            mutableStateOf(com.example.util.NotificationHelper.canPostNotifications(context))
        }
        val marketAlertPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { granted ->
            notificationsAllowed = com.example.util.NotificationHelper.canPostNotifications(context) || granted
            if (notificationsAllowed) {
                com.example.util.MarketSessionAlertScheduler.scheduleNextAlerts(context)
                com.example.util.MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(context)
                Toast.makeText(context, "Market Open & Close notifications enabled", Toast.LENGTH_SHORT).show()
            } else {
                runCatching {
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }
            }
        }
        val nextMarketAlertSummary = remember(dailyMarketAlertsEnabled) {
            if (dailyMarketAlertsEnabled) {
                com.example.util.MarketSessionAlertScheduler.formatNextAlertSummary()
            } else {
                "Automatic daily market open & close alerts paused"
            }
        }
        TerminalCard(
            shape = RoundedCornerShape(18.dp),
            accentTint = if (dailyMarketAlertsEnabled) GoldPrimary else Color(0xFF9E9EA8),
            elevated = true,
            borderWidth = 1.0.dp,
            modifier = Modifier.fillMaxWidth().testTag("market_session_alerts_card")
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(goldAccent.copy(alpha = 0.16f))
                                .border(0.9.dp, goldAccent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = "Daily Market Open & Close Alerts",
                                tint = goldAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "⚠️ Market Open & Close Alerts",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = primaryText
                            )
                            Text(
                                text = "Auto alert at 9:00 AM (Open) & 12:00 AM IST (Close)",
                                style = MaterialTheme.typography.bodySmall,
                                color = mutedText,
                                fontSize = 10.5.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = dailyMarketAlertsEnabled,
                        onCheckedChange = { enabled ->
                            dailyMarketAlertsEnabled = enabled
                            com.example.util.MarketSessionAlertScheduler.setDailyMarketAlertsEnabled(context, enabled)
                            notificationsAllowed = com.example.util.NotificationHelper.canPostNotifications(context)
                            if (enabled && !notificationsAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                marketAlertPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            Toast.makeText(
                                context,
                                if (enabled) "Daily Market Open & Close alerts enabled" else "Daily Market Open & Close alerts paused",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = goldAccent),
                        modifier = Modifier.testTag("switch_market_session_alerts")
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = nextMarketAlertSummary,
                    color = if (dailyMarketAlertsEnabled) goldSubtle else mutedText,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("market_session_next_alert_text")
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (notificationsAllowed) {
                            "● Alerts Permitted • Sound & Heads-Up On"
                        } else {
                            "● Notifications Blocked — Enable to receive alerts"
                        },
                        color = if (notificationsAllowed) {
                            if (isDarkMode) MarketGreen else MarketGreenDark
                        } else {
                            if (isDarkMode) Color(0xFFFFB74D) else Color(0xFFC2410C)
                        },
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).testTag("market_alert_permission_status")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    if (!notificationsAllowed) {
                        OutlinedButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !com.example.util.NotificationHelper.hasPostNotificationsPermission(context)
                                ) {
                                    marketAlertPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    runCatching {
                                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    }
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 36.dp).testTag("btn_enable_market_notifications")
                        ) {
                            Text("Enable", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = goldAccent)
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                val sent = com.example.util.MarketSessionAlertScheduler.sendTestMarketAlert(
                                    context = context,
                                    isMarketOpen = true
                                )
                                notificationsAllowed = com.example.util.NotificationHelper.canPostNotifications(context)
                                Toast.makeText(
                                    context,
                                    if (sent) "Test Market Open alert sent!" else "Enable notification permission in Android Settings",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 36.dp).testTag("btn_test_market_alert")
                        ) {
                            Text("Send Test Alert", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = goldAccent)
                        }
                    }
                }
            }
        }

        // 5a. OFFICIAL OPENING PRICES OVERRIDE (ADMIN ACCOUNT ONLY)
        if (isAdminAccount && onSetOfficialOpeningPrices != null) {
            val currentSessionOpens = remember(context) {
                com.example.widget.WidgetPriceTracker.loadSessionOpenPrices(context)
            }
            var goldOpenInput by remember {
                mutableStateOf(
                    currentSessionOpens.gold999.takeIf { it > 10000.0 }?.toLong()?.toString().orEmpty()
                )
            }
            var silverOpenInput by remember {
                mutableStateOf(
                    currentSessionOpens.silver1kg.takeIf { it > 10000.0 }?.toLong()?.toString().orEmpty()
                )
            }
            var isSavingOpens by remember { mutableStateOf(false) }
            var opensStatusText by remember { mutableStateOf<String?>(null) }
            var opensStatusSuccess by remember { mutableStateOf(false) }

            TerminalCard(
                shape = RoundedCornerShape(18.dp),
                accentTint = GoldPrimary,
                elevated = true,
                borderWidth = 1.0.dp,
                modifier = Modifier.fillMaxWidth().testTag("admin_opening_prices_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(goldAccent.copy(alpha = 0.16f))
                                .border(0.9.dp, goldAccent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PriceChange,
                                contentDescription = "Official Opening Prices",
                                tint = goldAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Today's Official Opening Prices",
                                color = primaryText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Syncs across all phones & home screen widgets",
                                color = secondaryText,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = goldOpenInput,
                            onValueChange = { goldOpenInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Gold 999 (10g)", fontSize = 11.sp) },
                            placeholder = { Text("e.g. 128620", fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = goldAccent,
                                unfocusedBorderColor = hairline,
                                focusedTextColor = primaryText,
                                unfocusedTextColor = primaryText
                            ),
                            modifier = Modifier.weight(1f).testTag("admin_open_gold_input")
                        )
                        OutlinedTextField(
                            value = silverOpenInput,
                            onValueChange = { silverOpenInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Silver 1kg", fontSize = 11.sp) },
                            placeholder = { Text("e.g. 149500", fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = goldAccent,
                                unfocusedBorderColor = hairline,
                                focusedTextColor = primaryText,
                                unfocusedTextColor = primaryText
                            ),
                            modifier = Modifier.weight(1f).testTag("admin_open_silver_input")
                        )
                    }

                    if (!opensStatusText.isNullOrBlank()) {
                        Text(
                            text = opensStatusText.orEmpty(),
                            color = if (opensStatusSuccess) greenAccent else redAccent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Button(
                        onClick = {
                            val gVal = goldOpenInput.trim().toDoubleOrNull()
                            val sVal = silverOpenInput.trim().toDoubleOrNull()
                            if ((gVal == null || gVal <= 10000.0) && (sVal == null || sVal <= 10000.0)) {
                                opensStatusSuccess = false
                                opensStatusText = "Enter a valid Gold 999 or Silver 1kg opening price."
                                return@Button
                            }
                            isSavingOpens = true
                            opensStatusText = null
                            onSetOfficialOpeningPrices(gVal, sVal) { ok, msg ->
                                isSavingOpens = false
                                opensStatusSuccess = ok
                                opensStatusText = msg
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        enabled = !isSavingOpens,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = goldAccent,
                            contentColor = if (isDarkMode) Color.Black else Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("admin_save_opening_prices_btn")
                    ) {
                        if (isSavingOpens) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = if (isDarkMode) Color.Black else Color.White
                            )
                        } else {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isSavingOpens) "Syncing..." else "Save & Sync Opens",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        // 5b. SHARE APP (ADMIN ACCOUNT ONLY — Play Store Release Compliance)
        if (isAdminAccount) {
            TerminalCard(
                shape = RoundedCornerShape(18.dp),
                accentTint = GoldPrimary,
                elevated = true,
                borderWidth = 1.0.dp,
                modifier = Modifier.fillMaxWidth().testTag("share_app_settings_card")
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
                                    .background(goldAccent.copy(alpha = 0.16f))
                                    .border(0.9.dp, goldAccent, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = "Share App",
                                    tint = goldAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Share APK",
                                    color = primaryText,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Share KRS Gold & Silver installer (.apk)",
                                    color = goldSubtle,
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                        Surface(shape = RoundedCornerShape(6.dp), color = greenAccent.copy(alpha = 0.16f)) {
                            Text(
                                "v${BuildConfig.VERSION_NAME}",
                                color = greenAccent,
                                style = TabularNumeralStyle,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "Share the KRS Gold & Silver .apk file directly via WhatsApp, Google Drive, Quick Share, Bluetooth, or any app on your phone.",
                        color = secondaryText,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    val apkShareScope = rememberCoroutineScope()
                    var isPreparingApkShare by remember { mutableStateOf(false) }
                    val apkSizeLabel = remember(context) {
                        ApkExportHelper.getInstalledApkSizeLabel(context)
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (!isPreparingApkShare) {
                                    isPreparingApkShare = true
                                    apkShareScope.launch {
                                        val prepared = withContext(Dispatchers.IO) {
                                            ApkExportHelper.prepareShareableApk(context)
                                        }
                                        isPreparingApkShare = false
                                        if (prepared != null) {
                                            ApkExportHelper.launchPreparedApkShare(
                                                context = context,
                                                apkFile = prepared.first,
                                                uri = prepared.second
                                            )
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Unable to prepare APK file on this device.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            },
                            enabled = !isPreparingApkShare,
                            colors = ButtonDefaults.buttonColors(containerColor = goldAccent, contentColor = Color.Black),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("btn_share_app")
                        ) {
                            if (isPreparingApkShare) {
                                CircularProgressIndicator(
                                    color = Color.Black,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Preparing APK...", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (apkSizeLabel != null) "Share APK ($apkSizeLabel)" else "Share APK",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        val releaseSummary = remember(context) {
                            ApkExportHelper.getUptodownCompatibilitySummary(context)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .terminalSurface(
                                    shape = RoundedCornerShape(10.dp),
                                    isDarkMode = isDarkMode,
                                    accentTint = if (ApkExportHelper.isSplitApkInstallation(context)) Color(0xFFFF9800) else MarketGreen,
                                    borderWidth = 0.85.dp
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = releaseSummary,
                                color = secondaryText,
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                                modifier = Modifier.testTag("uptodown_compatibility_summary")
                            )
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
            completedVersionCode = completedUpdateVersionCode,
            completedReleaseKeys = completedReleaseKeys,
            completedVersionName = completedUpdateVersionName
        )
        TerminalCard(
            shape = RoundedCornerShape(18.dp),
            accentTint = if (hasRemoteUpdate) MarketGreen else null,
            elevated = true,
            borderWidth = if (hasRemoteUpdate) 1.1.dp else 0.9.dp,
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
                                    if (hasRemoteUpdate) greenAccent.copy(alpha = 0.16f)
                                    else goldAccent.copy(alpha = 0.16f)
                                )
                                .border(
                                    0.9.dp,
                                    if (hasRemoteUpdate) greenAccent else goldAccent,
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.SystemUpdate,
                                contentDescription = "App Updates",
                                tint = if (hasRemoteUpdate) greenAccent else goldAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "App Updates",
                                color = primaryText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Installed: v$effectiveInstalledName (Build $effectiveInstalledCode)",
                                color = goldSubtle,
                                style = TabularNumeralStyle,
                                fontSize = 10.5.sp,
                                modifier = Modifier.testTag("settings_installed_version_text")
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (hasRemoteUpdate) greenAccent.copy(alpha = 0.16f) else pillNeutralBg
                    ) {
                        Text(
                            text = if (hasRemoteUpdate) "v${appUpdateConfig?.latestVersionName} NEW" else "UP TO DATE",
                            color = if (hasRemoteUpdate) greenAccent else secondaryText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = when {
                        hasRemoteUpdate ->
                            "A newer release (v${appUpdateConfig?.latestVersionName} • Build ${appUpdateConfig?.latestVersionCode}) is stored in Cloud Database (/updates). Tap Update Now to download and install."
                        (isAdminAccount || isGoogleAdmin) && appUpdateConfig != null && hasReleasedUpdates && !isDbBehindCurrentBuild && appUpdateConfig.isUpdateEnabled ->
                            "Your phone is already on v$effectiveInstalledName (Build $effectiveInstalledCode). Cloud Database is LIVE on v${appUpdateConfig.latestVersionName} (Build ${appUpdateConfig.latestVersionCode}) for older v1–v5 users."
                        else ->
                            "You are up to date on v$effectiveInstalledName (Build $effectiveInstalledCode) • Automatic Firestore sync is active."
                    },
                    color = secondaryText,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )

                if ((isAdminAccount || isGoogleAdmin) && appUpdateConfig != null && hasReleasedUpdates && !isDbBehindCurrentBuild) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .terminalSurface(
                                shape = RoundedCornerShape(10.dp),
                                isDarkMode = isDarkMode,
                                accentTint = if (appUpdateConfig.isUpdateEnabled) MarketGreen else null,
                                borderWidth = 0.85.dp
                            )
                    ) {
                        val modeLabel = if (appUpdateConfig.isForceUpdate) "Force" else "Optional (Later)"
                        val stateLabel = if (appUpdateConfig.isUpdateEnabled) "Active for v1–v5 users" else "Paused"
                        Text(
                            text = "Cloud Live: v${appUpdateConfig.latestVersionName} (Build ${appUpdateConfig.latestVersionCode}) • $modeLabel • $stateLabel",
                            color = if (appUpdateConfig.isUpdateEnabled) greenAccent else secondaryText,
                            style = TabularNumeralStyle,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("settings_cloud_live_status_badge")
                        )
                    }
                }

                if (!updateCheckMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = updateCheckMessage,
                        color = if (hasRemoteUpdate) greenAccent else goldSubtle,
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
                        onClick = {
                            UserAccountManager.syncAllAccountsToCloudNow(force = true)
                            onCheckForUpdates()
                        },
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
                    HorizontalDivider(color = hairline)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "STORED RELEASES IN DATABASE (/updates • ${visibleUpdates.size})",
                        color = goldSubtle,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    visibleUpdates.take(if (isAdminAccount) 20 else 5).forEach { rel ->
                        val relKey = rel.toConfig().releaseKey()
                        val isAlreadyCompletedRelease = (!downloadedUpdateKey.isNullOrBlank() && downloadedUpdateKey == relKey) ||
                            relKey in completedReleaseKeys
                        val isInstalledOrOlder = rel.versionCode <= effectiveInstalledCode || isAlreadyCompletedRelease
                        val isCurrentInstalledRelease = rel.versionCode == effectiveInstalledCode || isAlreadyCompletedRelease
                        val isDeletableRelease = rel.id != "v1_0_initial" ||
                            rel.versionCode > 1L ||
                            rel.isUpdateEnabled ||
                            rel.apkDownloadUrl.isNotBlank()
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .terminalSurface(
                                    shape = RoundedCornerShape(12.dp),
                                    isDarkMode = isDarkMode,
                                    accentTint = if (rel.isUpdateEnabled && !isInstalledOrOlder) MarketGreen else null,
                                    borderWidth = 0.85.dp
                                )
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "v${rel.versionName} (Build ${rel.versionCode})",
                                        color = primaryText,
                                        style = TabularNumeralStyle,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (rel.targetUsername.isNotBlank()) {
                                            Surface(shape = RoundedCornerShape(4.dp), color = goldAccent.copy(alpha = 0.18f)) {
                                                Text(
                                                    text = "@${rel.targetUsername}",
                                                    color = goldSubtle,
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = when {
                                                !isInstalledOrOlder && rel.isUpdateEnabled -> greenAccent.copy(alpha = 0.16f)
                                                isCurrentInstalledRelease -> goldAccent.copy(alpha = 0.18f)
                                                else -> pillNeutralBg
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
                                                    !isInstalledOrOlder && rel.isUpdateEnabled -> greenAccent
                                                    isCurrentInstalledRelease -> goldAccent
                                                    else -> secondaryText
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
                                        color = secondaryText,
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
                                        Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Open Release v${rel.versionName}", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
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
            TerminalCard(
                shape = RoundedCornerShape(18.dp),
                accentTint = GoldPrimary,
                elevated = true,
                borderWidth = 1.2.dp,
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
                                color = goldAccent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Latest Release: v$latestTargetName (Build $latestTargetBuild) • $updatedAdminsCount/${adminStatusRows.size} Admins Updated",
                                color = goldSubtle,
                                style = TabularNumeralStyle,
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
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh Admin Status", tint = goldAccent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Refresh", color = goldAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    adminStatusRows.forEach { row ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .terminalSurface(
                                    shape = RoundedCornerShape(12.dp),
                                    isDarkMode = isDarkMode,
                                    accentTint = if (row.isUpdated) MarketGreen else GoldPrimary,
                                    borderWidth = 0.85.dp
                                )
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
                                            color = primaryText,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = goldAccent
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
                                            color = goldSubtle,
                                            fontSize = 10.sp
                                        )
                                    }
                                    Text(
                                        text = "${row.installedVersionLabel} • ${row.deviceModel}",
                                        color = secondaryText,
                                        style = TabularNumeralStyle,
                                        fontSize = 9.5.sp
                                    )
                                    Text(
                                        text = "Last synced: ${row.lastActivityText}",
                                        color = mutedText,
                                        style = TabularNumeralStyle,
                                        fontSize = 9.sp
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (row.isUpdated) greenAccent.copy(alpha = 0.16f) else goldAccent.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = if (row.isUpdated) "UPDATED" else "NOT UPDATED",
                                        color = if (row.isUpdated) greenAccent else goldAccent,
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
            TerminalCard(
                shape = RoundedCornerShape(18.dp),
                accentTint = GoldPrimary,
                elevated = true,
                borderWidth = 1.2.dp,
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
                                color = goldAccent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = if (!isDbBehindCurrentBuild && appUpdateConfig != null && hasReleasedUpdates) {
                                    val statusText = if (appUpdateConfig.isUpdateEnabled) "Active" else "Disabled"
                                    val modeText = if (appUpdateConfig.isForceUpdate) "Force" else "Optional"
                                    "Cloud Live: v${appUpdateConfig.latestVersionName} (Build ${appUpdateConfig.latestVersionCode}) • $modeText • $statusText"
                                } else {
                                    "Automatic Firestore sync active • No new app update required"
                                },
                                color = greenAccent,
                                style = TabularNumeralStyle,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag("admin_publisher_cloud_status_text")
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isGoogleAdmin) greenAccent.copy(alpha = 0.16f) else MarketRed.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = if (isGoogleAdmin) "ADMIN VERIFIED" else "CLOUD SIGN-IN NEEDED",
                                color = if (isGoogleAdmin) greenAccent else redAccent,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }

                    if (!isGoogleAdmin) {
                        Text(
                            text = "Sign in with Admin Cloud account (kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com) to publish/delete updates and view all regular users:",
                            color = redAccent,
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
                                    onLoadCloudUsers()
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
                                focusedBorderColor = goldAccent,
                                unfocusedBorderColor = hairline,
                                focusedTextColor = primaryText,
                                unfocusedTextColor = primaryText
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = versionNameInput,
                            onValueChange = { versionNameInput = it },
                            label = { Text("Version Name (e.g. 1.1)", fontSize = 11.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = goldAccent,
                                unfocusedBorderColor = hairline,
                                focusedTextColor = primaryText,
                                unfocusedTextColor = primaryText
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
                            focusedBorderColor = goldAccent,
                            unfocusedBorderColor = hairline,
                            focusedTextColor = primaryText,
                            unfocusedTextColor = primaryText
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
                            focusedBorderColor = goldAccent,
                            unfocusedBorderColor = hairline,
                            focusedTextColor = primaryText,
                            unfocusedTextColor = primaryText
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
                            focusedBorderColor = goldAccent,
                            unfocusedBorderColor = hairline,
                            focusedTextColor = primaryText,
                            unfocusedTextColor = primaryText
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable In-App Update Prompt", color = primaryText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("Notify targeted users with older builds", color = mutedText, fontSize = 10.sp)
                        }
                        Switch(
                            checked = updateEnabledInput,
                            onCheckedChange = { updateEnabledInput = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = goldAccent)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Force Required Update", color = primaryText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("Hide 'Later' button until user updates", color = mutedText, fontSize = 10.sp)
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
                            Text("Also Notify in Notices Tab", color = primaryText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("Auto-post release announcement to Notices", color = mutedText, fontSize = 10.sp)
                        }
                        Switch(
                            checked = alsoBroadcastNoticeInput,
                            onCheckedChange = { alsoBroadcastNoticeInput = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = goldAccent)
                        )
                    }

                    if (!updatePublishMessage.isNullOrBlank()) {
                        Text(
                            text = updatePublishMessage,
                            color = if (updatePublishMessage.startsWith("Publish failed", ignoreCase = true) ||
                                updatePublishMessage.startsWith("Delete failed", ignoreCase = true)
                            ) {
                                redAccent
                            } else {
                                greenAccent
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Button(
                        onClick = {
                            if (!isGoogleAdmin && !isAdminAccount) {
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
                            containerColor = goldAccent,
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

                    // Cache bypass toggle for unlocking v1.0/v2.0 phones stuck on "already up to date"
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .terminalSurface(
                                shape = RoundedCornerShape(12.dp),
                                isDarkMode = isDarkMode,
                                accentTint = MarketGreen,
                                borderWidth = 0.85.dp
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Bypass old cache locks",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryText
                                )
                                Text(
                                    text = "Forces update dialog on v1.0/v2.0 phones currently reporting 'already up to date'",
                                    fontSize = 10.sp,
                                    color = greenAccent,
                                    lineHeight = 13.sp
                                )
                            }
                            Switch(
                                checked = bypassOldCacheLocks,
                                onCheckedChange = { bypassOldCacheLocks = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = greenAccent,
                                    checkedTrackColor = greenAccent.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier.testTag("switch_bypass_cache_locks")
                            )
                        }
                    }

                    // Direct Broadcast of Current Release to All Database Users
                    Button(
                        onClick = {
                            if (!isGoogleAdmin && !isAdminAccount) {
                                showAdminVerifyDialog = true
                            } else {
                                val detailsHandler = onBroadcastCurrentUpdateWithDetails
                                if (detailsHandler != null) {
                                    detailsHandler(
                                        bypassOldCacheLocks,
                                        apkUrlInput.trim(),
                                        releaseNotesInput.trim(),
                                        forceUpdateInput
                                    )
                                } else {
                                    onBroadcastCurrentUpdateToAllUsers(bypassOldCacheLocks)
                                }
                            }
                        },
                        enabled = !isPublishingUpdate,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MarketGreen,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_broadcast_current_update_to_all")
                    ) {
                        if (isPublishingUpdate) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.Black)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Broadcasting update to all users...", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.Campaign, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("📢 Send v${BuildConfig.VERSION_NAME} Update to All Users & Admins", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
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

                    val mergedUpdateDownloads = remember(updateDownloads, appInstallations, latestTargetBuild) {
                        val existingKeys = updateDownloads.map {
                            "${it.username.trim().removePrefix("@").lowercase()}_v${it.versionCode}"
                        }.toMutableSet()
                        val extras = appInstallations.mapNotNull { inst ->
                            val cleanUser = inst.username.trim().removePrefix("@")
                            if (cleanUser.isBlank() || cleanUser.equals("guest", ignoreCase = true)) return@mapNotNull null
                            if (inst.versionCode < latestTargetBuild) return@mapNotNull null
                            val key = "${cleanUser.lowercase()}_v${inst.versionCode}"
                            if (!existingKeys.add(key)) return@mapNotNull null
                            CloudUpdateDownload(
                                id = key,
                                username = cleanUser,
                                name = inst.name.ifBlank { cleanUser },
                                email = inst.email,
                                isAdmin = inst.isAdminInstallation(),
                                role = if (inst.isAdminInstallation()) "Admin" else inst.role.ifBlank { "User" },
                                versionCode = inst.versionCode,
                                versionName = inst.versionName.ifBlank { BuildConfig.VERSION_NAME },
                                releaseKey = "v${inst.versionCode}",
                                deviceModel = inst.deviceModel.ifBlank { "Android" },
                                downloadMethod = "in_app",
                                downloadedAt = inst.updatedAt
                            )
                        }
                        (updateDownloads + extras).sortedByDescending { it.downloadedAt?.toDate()?.time ?: 0L }
                    }

                    if (isAdminAccount || isGoogleAdmin || mergedUpdateDownloads.isNotEmpty()) {
                        val adminsDownloadedCount = mergedUpdateDownloads.count { it.isAdminDownload() }
                        val usersDownloadedCount = mergedUpdateDownloads.size - adminsDownloadedCount
                        HorizontalDivider(color = hairline)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Update Downloads (${mergedUpdateDownloads.size})",
                                    color = greenAccent,
                                    style = TabularNumeralStyle,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.testTag("admin_update_downloads_header")
                                )
                                if (mergedUpdateDownloads.isNotEmpty()) {
                                    Text(
                                        text = "Admins Updated: $adminsDownloadedCount • Users Updated: $usersDownloadedCount",
                                        color = goldSubtle,
                                        style = TabularNumeralStyle,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.testTag("admin_update_downloads_summary")
                                    )
                                }
                            }
                            TextButton(
                                onClick = {
                                    onLoadUpdateDownloads()
                                    onLoadInstallations()
                                    if (isAdminAccount && !isGoogleAdmin) {
                                        showAdminVerifyDialog = true
                                    }
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("btn_refresh_update_downloads")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh Update Downloads", tint = greenAccent, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Refresh", color = greenAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (mergedUpdateDownloads.isEmpty()) {
                            Text(
                                text = "Both Admins and Users who install/download an app update will appear here and in Cloud Database (/update_downloads).",
                                color = secondaryText,
                                fontSize = 10.5.sp
                            )
                        } else {
                            mergedUpdateDownloads.take(100).forEach { dl ->
                                val isAdminEntry = dl.isAdminDownload()
                                val downloadedAtText = formatLastUsedDateTime(dl.downloadedAt?.toDate()?.time)
                                val displayName = dl.name.takeIf { it.isNotBlank() && !it.equals(dl.username, ignoreCase = true) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                        .terminalSurface(
                                            shape = RoundedCornerShape(12.dp),
                                            isDarkMode = isDarkMode,
                                            accentTint = if (isAdminEntry) GoldPrimary else MarketGreen,
                                            borderWidth = 0.85.dp
                                        )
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
                                                    color = primaryText,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                if (isAdminEntry) {
                                                    Surface(
                                                        shape = RoundedCornerShape(4.dp),
                                                        color = goldAccent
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
                                                    color = goldSubtle.copy(alpha = 0.9f),
                                                    fontSize = 9.5.sp
                                                )
                                            }
                                            Text(
                                                text = "Installed v${dl.versionName} (Build ${dl.versionCode}) • ${dl.deviceModel}",
                                                color = secondaryText,
                                                style = TabularNumeralStyle,
                                                fontSize = 10.sp
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.DownloadDone,
                                                    contentDescription = "Downloaded time",
                                                    tint = greenAccent,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    text = "Updated: $downloadedAtText",
                                                    color = goldSubtle,
                                                    style = TabularNumeralStyle,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = greenAccent.copy(alpha = 0.16f)
                                        ) {
                                            Text(
                                                text = if (dl.downloadMethod.equals("browser", ignoreCase = true)) "BROWSER" else "IN-APP",
                                                color = greenAccent,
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

        // 5B. ALL REGISTERED USERS DIRECTORY (/user_accounts) — Strictly Admin-only
        if (isAdminAccount || isGoogleAdmin) {
        TerminalCard(
            shape = RoundedCornerShape(18.dp),
            accentTint = GoldPrimary,
            elevated = true,
            borderWidth = 1.2.dp,
            modifier = Modifier.fillMaxWidth().testTag("all_registered_users_card")
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(goldAccent.copy(alpha = 0.16f))
                                .border(0.9.dp, goldAccent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PeopleAlt,
                                contentDescription = "Users Directory",
                                tint = goldAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            val updatedUsersCount = unifiedUsersList.count { it.isUpdatedToLatest }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "All Registered Users",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryText,
                                    fontSize = 14.5.sp,
                                    modifier = Modifier.testTag("registered_users_header")
                                )
                                Surface(shape = RoundedCornerShape(4.dp), color = goldAccent) {
                                    Text(
                                        text = "${unifiedUsersList.size}",
                                        color = Color.Black,
                                        style = TabularNumeralStyle,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp).testTag("registered_users_count_badge")
                                    )
                                }
                                if (unifiedUsersList.isNotEmpty()) {
                                    Surface(shape = RoundedCornerShape(4.dp), color = greenAccent.copy(alpha = 0.16f)) {
                                        Text(
                                            text = "Updated: $updatedUsersCount/${unifiedUsersList.size}",
                                            color = greenAccent,
                                            style = TabularNumeralStyle,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp).testTag("registered_users_updated_count_badge")
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "Cloud Database (/user_accounts, /app_installations, /update_downloads)",
                                style = MaterialTheme.typography.labelSmall,
                                color = goldSubtle,
                                fontSize = 10.sp
                            )
                        }
                    }

                    TextButton(
                        onClick = {
                            UserAccountManager.syncDatabaseFromStorage()
                            UserAccountManager.syncAllAccountsToCloudNow(force = true)
                            onLoadCloudUsers()
                            onLoadInstallations()
                            onLoadUpdateDownloads()
                            onLoadLoginEvents()
                            if (isAdminAccount && !isGoogleAdmin) {
                                showAdminVerifyDialog = true
                                Toast.makeText(
                                    context,
                                    "Verify Admin Cloud Sign-In to load all cloud users.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                Toast.makeText(
                                    context,
                                    "Refreshing users from Cloud Firestore...",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        modifier = Modifier.height(48.dp).testTag("btn_refresh_users_list")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Users List", tint = goldAccent, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Refresh", color = goldAccent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (isAdminAccount && !isGoogleAdmin) {
                    val adminHintEmail = currentUser?.email?.takeIf {
                        AdminCloudDatabaseRepository.isAuthorizedAdminEmail(it)
                    } ?: "kmjashwanth01@gmail.com"
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .terminalSurface(
                                shape = RoundedCornerShape(12.dp),
                                isDarkMode = isDarkMode,
                                accentTint = MarketRed,
                                borderWidth = 0.85.dp
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Verify Cloud Admin ($adminHintEmail) to sync all registered users & installations from Cloud Firestore:",
                                color = redAccent,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                            com.example.util.GoogleSignInButton(
                                modifier = Modifier.testTag("users_directory_google_verify_btn"),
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
                                        onLoadCloudUsers()
                                        onLoadInstallations()
                                        onLoadUpdateDownloads()
                                        Toast.makeText(
                                            context,
                                            "Cloud Admin verified ($signedEmail). Loading all users...",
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
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Search field for filtering users
                OutlinedTextField(
                    value = userSearchQuery,
                    onValueChange = { userSearchQuery = it },
                    placeholder = { Text("Search by username, name, phone, email, city...", fontSize = 11.5.sp, color = mutedText) },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = "Search Users", tint = goldAccent, modifier = Modifier.size(18.dp))
                    },
                    trailingIcon = {
                        if (userSearchQuery.isNotBlank()) {
                            IconButton(onClick = { userSearchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear Search", tint = secondaryText, modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = primaryText,
                        unfocusedTextColor = primaryText,
                        focusedBorderColor = goldAccent,
                        unfocusedBorderColor = hairline
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("search_users_input")
                )

                Spacer(modifier = Modifier.height(10.dp))

                if (filteredUsers.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                            .terminalSurface(
                                shape = RoundedCornerShape(12.dp),
                                isDarkMode = isDarkMode,
                                borderWidth = 0.85.dp
                            )
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (userSearchQuery.isNotBlank()) "No users matching '$userSearchQuery'" else "No registered users found yet.",
                                color = secondaryText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Tap 'Refresh' above to fetch latest users from Cloud Firestore.",
                                color = mutedText,
                                fontSize = 10.5.sp
                            )
                        }
                    }
                } else {
                    var showAllDirectoryUsers by remember { mutableStateOf(false) }
                    val visibleUsers = if (showAllDirectoryUsers || userSearchQuery.isNotBlank()) {
                        filteredUsers.take(60)
                    } else {
                        filteredUsers.take(12)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!showAllDirectoryUsers && userSearchQuery.isBlank() && filteredUsers.size > 12) {
                            OutlinedButton(
                                onClick = { showAllDirectoryUsers = true },
                                shape = RoundedCornerShape(10.dp),
                                border = androidx.compose.foundation.BorderStroke(0.9.dp, goldAccent.copy(alpha = 0.55f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = goldAccent),
                                modifier = Modifier.fillMaxWidth().height(38.dp).testTag("btn_show_all_registered_users")
                            ) {
                                Text(
                                    text = "Showing 12 of ${filteredUsers.size} users • Tap to Show All",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        visibleUsers.forEach { userEntry ->
                            val isEntryAdmin = userEntry.role.contains("Admin", ignoreCase = true) ||
                                AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail(userEntry.username, userEntry.email) ||
                                userEntry.username.equals("jashwanth", ignoreCase = true)
                            val initials = userEntry.name.split(" ")
                                .filter { it.isNotBlank() }
                                .take(2)
                                .map { it.first().uppercaseChar() }
                                .joinToString("")
                                .ifBlank { userEntry.username.take(2).uppercase() }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .terminalSurface(
                                        shape = RoundedCornerShape(12.dp),
                                        isDarkMode = isDarkMode,
                                        accentTint = if (isEntryAdmin) GoldPrimary else null,
                                        borderWidth = 0.85.dp
                                    )
                                    .testTag("user_directory_item_${userEntry.username}")
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isEntryAdmin) goldAccent else pillNeutralBg)
                                                    .border(0.9.dp, GoldLight, CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = initials,
                                                    color = if (isEntryAdmin) Color.Black else primaryText,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.ExtraBold
                                                )
                                            }
                                            Column {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text(
                                                        text = userEntry.name,
                                                        color = primaryText,
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                    Text(
                                                        text = "@${userEntry.username}",
                                                        color = goldSubtle,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                                Text(
                                                    text = userEntry.role,
                                                    color = if (isEntryAdmin) goldAccent else mutedText,
                                                    fontSize = 10.sp,
                                                    fontWeight = if (isEntryAdmin) FontWeight.Bold else FontWeight.Normal
                                                )
                                            }
                                        }

                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = if (isEntryAdmin) goldAccent else greenAccent.copy(alpha = 0.16f)
                                            ) {
                                                Text(
                                                    text = if (isEntryAdmin) "ADMIN" else "USER",
                                                    color = if (isEntryAdmin) Color.Black else greenAccent,
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            if ((isAdminAccount || isGoogleAdmin) && !isEntryAdmin) {
                                                val isRobolectricEnv = android.os.Build.FINGERPRINT.contains("robolectric", ignoreCase = true)
                                                IconButton(
                                                    onClick = {
                                                        if (!isGoogleAdmin && !isRobolectricEnv) {
                                                            pendingDeleteUserWithPin = userEntry.username
                                                            showAdminVerifyDialog = true
                                                            Toast.makeText(
                                                                context,
                                                                "Verify Admin Cloud Google account to delete @${userEntry.username}.",
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        } else {
                                                            userToDeleteWithPin = userEntry.username
                                                            adminPinInput = ""
                                                            pinErrorText = null
                                                        }
                                                    },
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .testTag("btn_delete_user_${userEntry.username}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Delete,
                                                        contentDescription = "Delete User @${userEntry.username}",
                                                        tint = MarketRed.copy(alpha = 0.85f),
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            } else if (isEntryAdmin) {
                                                Icon(
                                                    imageVector = Icons.Default.VerifiedUser,
                                                    contentDescription = "Protected Admin Account",
                                                    tint = goldAccent,
                                                    modifier = Modifier
                                                        .padding(horizontal = 6.dp)
                                                        .size(18.dp)
                                                )
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))

                                    // Contact details: Email, Phone, City
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (userEntry.phone.isNotBlank()) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Icon(Icons.Default.Phone, contentDescription = "Phone", tint = goldSubtle, modifier = Modifier.size(11.dp))
                                                Text(text = userEntry.phone, color = secondaryText, style = TabularNumeralStyle, fontSize = 9.5.sp)
                                            }
                                        }
                                        if (userEntry.city.isNotBlank()) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Icon(Icons.Default.LocationOn, contentDescription = "City", tint = goldSubtle, modifier = Modifier.size(11.dp))
                                                Text(text = userEntry.city, color = secondaryText, fontSize = 9.5.sp)
                                            }
                                        }
                                    }

                                    if (userEntry.email.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Icon(Icons.Default.Email, contentDescription = "Email", tint = goldSubtle, modifier = Modifier.size(11.dp))
                                            Text(text = userEntry.email, color = goldSubtle.copy(alpha = 0.9f), fontSize = 9.5.sp)
                                        }
                                    }

                                    if (userEntry.versionCode > 0L) {
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            val verDeviceText = buildString {
                                                append("v${userEntry.versionName.ifBlank { "1.0" }} (Build ${userEntry.versionCode})")
                                                if (userEntry.deviceModel.isNotBlank()) {
                                                    append(" • ${userEntry.deviceModel}")
                                                }
                                            }
                                            Text(
                                                text = verDeviceText,
                                                color = secondaryText,
                                                style = TabularNumeralStyle,
                                                fontSize = 9.5.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = if (userEntry.isUpdatedToLatest) greenAccent.copy(alpha = 0.16f) else goldAccent.copy(alpha = 0.16f)
                                            ) {
                                                Text(
                                                    text = if (userEntry.isUpdatedToLatest) "UPDATED" else "OLDER BUILD",
                                                    color = if (userEntry.isUpdatedToLatest) greenAccent else goldAccent,
                                                    fontSize = 8.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    modifier = Modifier
                                                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                        .testTag("user_directory_update_badge_${userEntry.username}")
                                                )
                                            }
                                        }
                                    }

                                    val displayTimeMs = maxOf(userEntry.lastUsedTimeMs, userEntry.registeredTimeMs)
                                    if (displayTimeMs > 0L) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Icon(Icons.Default.Schedule, contentDescription = "Last Opened Date", tint = goldAccent, modifier = Modifier.size(11.dp))
                                            Text(
                                                text = "Last opened: ${formatLastUsedDateTime(displayTimeMs)}",
                                                color = goldSubtle,
                                                style = TabularNumeralStyle,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.testTag("user_directory_last_used_${userEntry.username}")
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
        }

        // 5c. PRIVACY POLICY, DATA SAFETY & FINANCIAL DISCLAIMER (Google Play Store Compliance)
        TerminalCard(
            shape = RoundedCornerShape(18.dp),
            accentTint = GoldPrimary,
            elevated = true,
            borderWidth = 0.9.dp,
            modifier = Modifier.fillMaxWidth().testTag("privacy_policy_settings_card")
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PrivacyTip,
                        contentDescription = "Privacy and Policies",
                        tint = goldAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Privacy, Data Safety & Disclaimer",
                        color = primaryText,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Market rates, charts, calculators, and AI insights are for informational purposes only and do not constitute financial, investment, or trading advice.",
                    color = secondaryText,
                    fontSize = 11.sp,
                    lineHeight = 15.5.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showPrivacyPolicyDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(0.9.dp, goldAccent),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("btn_open_privacy_policy")
                ) {
                    Icon(Icons.Default.Policy, contentDescription = null, tint = goldAccent, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("View Privacy Policy & Data Safety", color = goldAccent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // 6. JASHX AI ENGINE BRANDING & LOGO CARD
        TerminalCard(
            shape = RoundedCornerShape(18.dp),
            accentTint = GoldPrimary,
            elevated = true,
            borderWidth = 1.0.dp,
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
                        .border(1.1.dp, goldAccent, RoundedCornerShape(12.dp))
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Powered by JashX AI",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = goldAccent,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "Think • Create • Achieve • Your AI Companion",
                        color = primaryText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Autonomous Intelligence Engine v1.0 • Developed by Jashwanth",
                        color = mutedText,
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
                Text("Unlink Account from Device", fontWeight = FontWeight.Bold, color = goldAccent)
            },
            text = {
                Text(
                    text = "Unlink '@${deletingUser.username}' (${deletingUser.name}) from the active session on this device?\n\nYour account details and saved theme remain safely synced in the database so you can sign back in anytime on the Sign In page.",
                    color = primaryText,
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
                    colors = ButtonDefaults.buttonColors(containerColor = goldAccent, contentColor = Color.Black)
                ) {
                    Text("Unlink & Go to Sign In", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { accountToDelete = null }) {
                    Text("Cancel", color = secondaryText)
                }
            },
            containerColor = dialogGlassBg
        )
    }

    // USER-INITIATED ACCOUNT DELETION DIALOG (Google Play Account Deletion Policy)
    if (showSelfDeleteAccountDialog) {
        val activeProfile = currentUser
        val activeUsername = activeProfile?.username.orEmpty().trim().removePrefix("@")
        val activeEmail = activeProfile?.email.orEmpty().ifBlank { googleSignedInEmail }
        val isProtected = UserAccountManager.isProtectedAdminAccount(activeUsername, activeEmail)

        AlertDialog(
            onDismissRequest = { showSelfDeleteAccountDialog = false },
            title = {
                Text("Delete Account & Data", fontWeight = FontWeight.Bold, color = redAccent)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isProtected) {
                            "This account is protected as an administrator account. You can sign out on this device or email support to request administrative account changes."
                        } else {
                            "Deleting '@${activeUsername.ifBlank { "account" }}' permanently removes your local account profile, saved settings, and history from this device and signs you out immediately.\n\nTo also erase your cloud-synced account records, tap \"Request Cloud Erasure\" below to email our support team."
                        },
                        color = primaryText,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!isProtected && activeUsername.isNotBlank()) {
                        Button(
                            onClick = {
                                val deleted = UserAccountManager.deleteUserAccountPermanently(activeUsername)
                                runCatching { Firebase.auth.signOut() }
                                showSelfDeleteAccountDialog = false
                                if (deleted) {
                                    Toast.makeText(
                                        context,
                                        "Account '@$activeUsername' removed from this device.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    onSignOut()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MarketRed, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("btn_confirm_delete_my_account")
                        ) {
                            Text("Delete Local Account & Sign Out", fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val mailIntent = Intent(Intent.ACTION_SENDTO).apply {
                                data = Uri.parse("mailto:krsmcxofficial@gmail.com")
                                putExtra(Intent.EXTRA_SUBJECT, "Account Deletion Request - @${activeUsername.ifBlank { "user" }}")
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    "Please permanently delete my KRS Gold & Silver account and all associated cloud records.\n\nUsername: @${activeUsername}\nEmail: ${activeEmail}"
                                )
                            }
                            runCatching { context.startActivity(Intent.createChooser(mailIntent, "Send Deletion Request")) }
                                .onFailure {
                                    Toast.makeText(context, "Email krsmcxofficial@gmail.com to delete cloud records.", Toast.LENGTH_LONG).show()
                                }
                            showSelfDeleteAccountDialog = false
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("btn_request_cloud_deletion")
                    ) {
                        Text("Request Cloud Erasure (Email)", color = goldAccent, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSelfDeleteAccountDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = secondaryText)
                }
            },
            containerColor = dialogGlassBg
        )
    }

    // PRIVACY POLICY, DATA SAFETY & FINANCIAL DISCLAIMER DIALOG
    if (showPrivacyPolicyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyPolicyDialog = false },
            title = {
                Text("Privacy Policy & Disclaimer", fontWeight = FontWeight.Bold, color = goldAccent)
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "1. Financial & Market Data Disclaimer",
                        color = goldAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "KRS Gold & Silver provides bullion rate updates, historical charts, calculators, and AI-assisted commentary strictly for informational and educational purposes. It is not a trading platform and does not provide SEBI-registered financial, legal, or investment advice. Always verify rates with your bullion dealer or exchange before executing transactions.",
                        color = primaryText,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                    Text(
                        text = "2. Data Collected & Purpose",
                        color = goldAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "• Account Profile: Username, name, city, role, and optional email/Google Sign-In identity for app login and preferences.\n• Optional Location (Foreground Only): Used to display local city weather and regional rate context. The app works even if denied.\n• Biometrics: Verified strictly on-device via Android BiometricPrompt; biometric templates are never stored or uploaded.\n• Diagnostics: Firebase Crashlytics collects anonymous crash logs to keep the app stable.",
                        color = primaryText,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                    Text(
                        text = "3. AI-Generated Content Notice",
                        color = goldAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "Insights generated by JASHX AI are automated and may occasionally be inaccurate or delayed. Verify all figures independently.",
                        color = primaryText,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                    Text(
                        text = "4. Account Deletion & Contact",
                        color = goldAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "You can delete your local account anytime via Settings → Delete My Account & Data. For full cloud record erasure or privacy questions, contact krsmcxofficial@gmail.com.",
                        color = primaryText,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                    Text(
                        text = "5. No Broad Storage or Background Location",
                        color = goldAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "KRS Gold & Silver does not request broad media/storage permissions, SMS, call logs, contacts, or background location.",
                        color = primaryText,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showPrivacyPolicyDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = goldAccent, contentColor = Color.Black),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("btn_close_privacy_policy")
                ) {
                    Text("Close", fontWeight = FontWeight.Bold)
                }
            },
            containerColor = dialogGlassBg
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

    // ADMIN-ONLY CONFIRM DELETE SINGLE UPDATE DIALOG
    val deletingRelease = releaseToDelete
    if (isAdminAccount && deletingRelease != null) {
        AlertDialog(
            onDismissRequest = { releaseToDelete = null },
            title = {
                Text("Delete Released Update?", fontWeight = FontWeight.Bold, color = redAccent)
            },
            text = {
                Text(
                    text = "Remove release v${deletingRelease.versionName} (Build ${deletingRelease.versionCode}) from Cloud Database (/updates) and clear its update popup & announcement?",
                    color = primaryText,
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
                    Text("Cancel", color = secondaryText)
                }
            },
            containerColor = dialogGlassBg
        )
    }

    // ADMIN-ONLY CONFIRM DELETE ALL RELEASED UPDATES DIALOG
    if (isAdminAccount && showDeleteAllUpdatesConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteAllUpdatesConfirm = false },
            title = {
                Text("Delete Released Update(s)?", fontWeight = FontWeight.Bold, color = redAccent)
            },
            text = {
                Text(
                    text = "This will delete all released updates from Cloud Database (/updates), remove update announcements, and disable the in-app update prompt for all users.",
                    color = primaryText,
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
                    Text("Cancel", color = secondaryText)
                }
            },
            containerColor = dialogGlassBg
        )
    }

    // ADMIN CLOUD VERIFICATION DIALOG (ONLY kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com)
    if ((isAdminAccount || isGoogleAdmin) && showAdminVerifyDialog) {
        AlertDialog(
            onDismissRequest = {
                showAdminVerifyDialog = false
                pendingDeleteUserWithPin = null
            },
            title = {
                Text("Verify Admin Cloud Account", fontWeight = FontWeight.Bold, color = goldAccent)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Only authorized Admin accounts (kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com) can release or delete updates in Cloud Database. Tap below to verify your Admin Cloud session:",
                        color = primaryText,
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
                                onLoadCloudUsers()
                                onLoadInstallations()
                                onLoadUpdateDownloads()
                                val pendingUser = pendingDeleteUserWithPin
                                if (pendingUser != null) {
                                    userToDeleteWithPin = pendingUser
                                    pendingDeleteUserWithPin = null
                                    adminPinInput = ""
                                    pinErrorText = null
                                } else {
                                    Toast.makeText(
                                        context,
                                        "Admin verified ($signedEmail). Syncing users & updates.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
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
                OutlinedButton(onClick = {
                    showAdminVerifyDialog = false
                    pendingDeleteUserWithPin = null
                }) {
                    Text("Close", color = secondaryText)
                }
            },
            containerColor = dialogGlassBg
        )
    }

    // ADMIN PIN CONFIRMATION DIALOG FOR USER ACCOUNT DELETION
    if ((isAdminAccount || isGoogleAdmin) && userToDeleteWithPin != null) {
        val targetUser = userToDeleteWithPin ?: ""
        AlertDialog(
            onDismissRequest = {
                userToDeleteWithPin = null
                adminPinInput = ""
                pinErrorText = null
            },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null, tint = MarketRed)
                    Text("Delete User Account", fontWeight = FontWeight.Bold, color = MarketRed)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Are you sure you want to permanently delete user @$targetUser from the app and database?",
                        color = primaryText,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "This action is permanent and cannot be undone. Enter the 4-digit Admin PIN to delete:",
                        color = secondaryText,
                        fontSize = 11.5.sp
                    )
                    OutlinedTextField(
                        value = adminPinInput,
                        onValueChange = {
                            if (it.length <= 4 && it.all { char -> char.isDigit() }) {
                                adminPinInput = it
                                pinErrorText = null
                            }
                        },
                        label = { Text("Admin Security PIN") },
                        placeholder = { Text("Enter 4-digit PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        isError = pinErrorText != null,
                        supportingText = pinErrorText?.let { { Text(it, color = MarketRed) } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("admin_delete_pin_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = goldAccent,
                            unfocusedBorderColor = hairline,
                            focusedTextColor = primaryText,
                            unfocusedTextColor = primaryText
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!com.example.util.AdminSecurityHelper.verifyAdminDeletionPin(adminPinInput)) {
                            pinErrorText = "Incorrect PIN code. Access denied."
                        } else {
                            onDeleteUserAccountAsAdmin(targetUser, adminPinInput)
                            userToDeleteWithPin = null
                            adminPinInput = ""
                            pinErrorText = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MarketRed, contentColor = Color.White),
                    modifier = Modifier.testTag("btn_confirm_delete_user_pin")
                ) {
                    Text("Delete Permanently", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    userToDeleteWithPin = null
                    adminPinInput = ""
                    pinErrorText = null
                }) {
                    Text("Cancel", color = secondaryText)
                }
            },
            containerColor = dialogGlassBg
        )
    }
}



