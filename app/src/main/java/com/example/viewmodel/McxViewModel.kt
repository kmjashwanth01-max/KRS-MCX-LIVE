package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.JashxAiEngine
import com.example.data.JashxKnowledgeDatabase
import com.example.data.JashxLiveVoiceManager
import com.example.data.JashxVoicePersona
import com.example.data.LiveVoiceUiState
import com.example.data.McxRatesRepository
import com.example.data.VijayBullionFeed
import com.example.model.BullionCityRate
import com.example.model.ChatMessage
import com.example.model.CommodityContract
import com.example.model.IndicativeInrRates
import com.example.model.MarketPrediction
import com.example.model.MarketStatusMode
import com.example.data.repository.AdminCloudDatabaseRepository
import com.example.data.repository.CloudAnnouncement
import com.example.data.repository.CloudAppInstallation
import com.example.data.repository.CloudAppUpdateConfig
import com.example.data.repository.CloudAppUpdateRecord
import com.example.data.repository.CloudLoginEvent
import com.example.data.repository.CloudUpdateDownload
import com.example.data.repository.CloudUserAccount
import com.example.model.OrderBookEntry
import com.example.model.PricePoint
import com.example.ui.components.isRemoteUpdateAvailable
import com.example.util.AppCrashlyticsManager
import com.example.util.BrandSanitizer
import com.example.util.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class McxViewModel(application: Application? = null) : AndroidViewModel(application ?: Application()) {

    companion object {
        // Application-scoped IO scope so Firestore update/install writes finish even if
        // Android PackageInstaller kills or restarts the Activity immediately after APK launch.
        private val updateTrackingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun provideFactory(application: Application): androidx.lifecycle.ViewModelProvider.Factory =
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                    return McxViewModel(application) as T
                }
            }
    }

    private val repository = McxRatesRepository(application)
    private val jashxEngine = JashxAiEngine()
    private val liveVoiceManager = JashxLiveVoiceManager(
        scope = viewModelScope,
        application = application,
        onVoiceTurnCompleted = { userText, aiText ->
            appendVoiceTurnToChat(userText, aiText)
        }
    )

    val liveVoiceState: StateFlow<LiveVoiceUiState> = liveVoiceManager.uiState

    val contracts: StateFlow<List<CommodityContract>> = repository.contracts
    val activeVijayFeed: StateFlow<VijayBullionFeed> = repository.activeVijayFeed
    val historyMap: StateFlow<Map<String, List<PricePoint>>> = repository.historyMap
    val orderBook: StateFlow<List<OrderBookEntry>> = repository.orderBook
    val cityRates: StateFlow<List<BullionCityRate>> = repository.cityRates
    val isMarketOpen: StateFlow<Boolean> = repository.isMarketOpen
    val isPhysicalBullionOpen: StateFlow<Boolean> = repository.isPhysicalBullionOpen
    val marketStatusMode: StateFlow<MarketStatusMode> = repository.marketStatusMode
    val indicativeRates: StateFlow<IndicativeInrRates?> = repository.indicativeRates
    val lastValidSyncMs: StateFlow<Long> = repository.lastValidSyncMs
    val marketStatusText: StateFlow<String> = repository.marketStatusText
    val liveIstClock: StateFlow<String> = repository.liveIstClock
    val marketSessionDetail: StateFlow<String> = repository.marketSessionDetail
    val priceAlerts: StateFlow<List<com.example.data.ActivePriceAlert>> = repository.priceAlerts

    private val _selectedContractId = MutableStateFlow("gold_999")
    val selectedContractId: StateFlow<String> = _selectedContractId.asStateFlow()

    val isDarkMode: StateFlow<Boolean> = com.example.util.UserAccountManager.isDarkMode

    fun toggleTheme() {
        com.example.util.UserAccountManager.toggleDarkModePreference()
    }

    fun setDarkMode(enabled: Boolean) {
        com.example.util.UserAccountManager.setDarkModePreference(enabled)
    }

    val selectedContract: StateFlow<CommodityContract?> = combine(contracts, selectedContractId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // JASHX AI Commentary States
    private val _aiAnalysisText = MutableStateFlow("")
    val aiAnalysisText: StateFlow<String> = _aiAnalysisText.asStateFlow()

    private val _isGeneratingAi = MutableStateFlow(false)
    val isGeneratingAi: StateFlow<Boolean> = _isGeneratingAi.asStateFlow()

    private val _aiErrorMessage = MutableStateFlow<String?>(null)
    val aiErrorMessage: StateFlow<String?> = _aiErrorMessage.asStateFlow()

    // Live Market Prediction State
    private val _livePrediction = MutableStateFlow<MarketPrediction?>(null)
    val livePrediction: StateFlow<MarketPrediction?> = _livePrediction.asStateFlow()

    // Multi-turn Conversational Chat History
    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(
        listOf(
            ChatMessage(
                text = "Vanakkam! 🙏 I am JASHX AI, your autonomous market intelligence assistant developed by Jashwanth. Ask me anything from live bullion rates to current affairs, weather, or math!",
                isFromUser = false
            )
        )
    )
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    // Official Announcements passed from the separate Admin Firestore Database (streamed for ALL users)
    private val _announcements = MutableStateFlow<List<CloudAnnouncement>>(emptyList())
    val announcements: StateFlow<List<CloudAnnouncement>> = _announcements.asStateFlow()
    private var announcementsJob: Job? = null

    private val _isRefreshingAnnouncements = MutableStateFlow(false)
    val isRefreshingAnnouncements: StateFlow<Boolean> = _isRefreshingAnnouncements.asStateFlow()

    private val _isDeletingAnnouncement = MutableStateFlow(false)
    val isDeletingAnnouncement: StateFlow<Boolean> = _isDeletingAnnouncement.asStateFlow()

    private val _isMutatingAnnouncement = MutableStateFlow(false)
    val isMutatingAnnouncement: StateFlow<Boolean> = _isMutatingAnnouncement.asStateFlow()

    private val _announcementActionMessage = MutableStateFlow<String?>(null)
    val announcementActionMessage: StateFlow<String?> = _announcementActionMessage.asStateFlow()

    private val _showAnnouncementLaunchDialog = MutableStateFlow(false)
    val showAnnouncementLaunchDialog: StateFlow<Boolean> = _showAnnouncementLaunchDialog.asStateFlow()

    private val _launchPopupAnnouncements = MutableStateFlow<List<CloudAnnouncement>>(emptyList())
    val launchPopupAnnouncements: StateFlow<List<CloudAnnouncement>> = _launchPopupAnnouncements.asStateFlow()

    private val seenAnnouncementsLock = Any()

    // Remote OTA App Update State synced with Firestore /app_config/app_update
    private val _appUpdateConfig = MutableStateFlow<CloudAppUpdateConfig?>(null)
    val appUpdateConfig: StateFlow<CloudAppUpdateConfig?> = _appUpdateConfig.asStateFlow()

    private var lastSeenReleaseKey: String = ""

    private fun updateAppConfigState(newConfig: CloudAppUpdateConfig?) {
        val oldKey = _appUpdateConfig.value?.releaseKey()
        val newKey = newConfig?.releaseKey()
        _appUpdateConfig.value = newConfig
        val identity = resolveActiveIdentity()
        val currentUsername = identity.username.takeIf { it != "guest" }
        val available = isRemoteUpdateAvailable(
            config = newConfig,
            currentUsername = currentUsername,
            downloadedReleaseKey = _downloadedUpdateKey.value,
            completedVersionCode = _completedUpdateVersionCode.value,
            completedReleaseKeys = _completedReleaseKeys.value,
            completedVersionName = _completedUpdateVersionName.value
        )
        if (!available && !_isPreviewingUpdateDialog.value) {
            _showUpdateDialogExplicitly.value = false
            return
        }
        if (available && (oldKey != newKey || newKey != lastSeenReleaseKey)) {
            lastSeenReleaseKey = newKey ?: ""
            _updateDismissedForSession.value = false
            _showUpdateDialogExplicitly.value = true
        }
    }

    private val _isCheckingForUpdate = MutableStateFlow(false)
    val isCheckingForUpdate: StateFlow<Boolean> = _isCheckingForUpdate.asStateFlow()

    private val _updateCheckMessage = MutableStateFlow<String?>(null)
    val updateCheckMessage: StateFlow<String?> = _updateCheckMessage.asStateFlow()

    private val _isPublishingUpdate = MutableStateFlow(false)
    val isPublishingUpdate: StateFlow<Boolean> = _isPublishingUpdate.asStateFlow()

    private val _updatePublishMessage = MutableStateFlow<String?>(null)
    val updatePublishMessage: StateFlow<String?> = _updatePublishMessage.asStateFlow()

    private val _updateDismissedForSession = MutableStateFlow(false)
    val updateDismissedForSession: StateFlow<Boolean> = _updateDismissedForSession.asStateFlow()

    private val _showUpdateDialogExplicitly = MutableStateFlow(false)
    val showUpdateDialogExplicitly: StateFlow<Boolean> = _showUpdateDialogExplicitly.asStateFlow()

    private val _isPreviewingUpdateDialog = MutableStateFlow(false)
    val isPreviewingUpdateDialog: StateFlow<Boolean> = _isPreviewingUpdateDialog.asStateFlow()

    private val _appInstallations = MutableStateFlow<List<CloudAppInstallation>>(emptyList())
    val appInstallations: StateFlow<List<CloudAppInstallation>> = _appInstallations.asStateFlow()

    private val _updateDownloads = MutableStateFlow<List<CloudUpdateDownload>>(emptyList())
    val updateDownloads: StateFlow<List<CloudUpdateDownload>> = _updateDownloads.asStateFlow()

    private val _cloudUserAccounts = MutableStateFlow<List<CloudUserAccount>>(emptyList())
    val cloudUserAccounts: StateFlow<List<CloudUserAccount>> = _cloudUserAccounts.asStateFlow()

    private val _loginEvents = MutableStateFlow<List<CloudLoginEvent>>(emptyList())
    val loginEvents: StateFlow<List<CloudLoginEvent>> = _loginEvents.asStateFlow()

    private val _downloadedUpdateKey = MutableStateFlow<String?>(null)
    val downloadedUpdateKey: StateFlow<String?> = _downloadedUpdateKey.asStateFlow()

    private val _completedUpdateVersionCode = MutableStateFlow(0L)
    val completedUpdateVersionCode: StateFlow<Long> = _completedUpdateVersionCode.asStateFlow()

    private val _completedUpdateVersionName = MutableStateFlow<String?>(null)
    val completedUpdateVersionName: StateFlow<String?> = _completedUpdateVersionName.asStateFlow()

    private val _completedReleaseKeys = MutableStateFlow<Set<String>>(emptySet())
    val completedReleaseKeys: StateFlow<Set<String>> = _completedReleaseKeys.asStateFlow()

    private val _updatesHistory = MutableStateFlow<List<CloudAppUpdateRecord>>(emptyList())
    val updatesHistory: StateFlow<List<CloudAppUpdateRecord>> = _updatesHistory.asStateFlow()

    private val _showAdminV4PublishPrompt = MutableStateFlow(false)
    val showAdminV4PublishPrompt: StateFlow<Boolean> = _showAdminV4PublishPrompt.asStateFlow()

    private val _adminV4PublishError = MutableStateFlow<String?>(null)
    val adminV4PublishError: StateFlow<String?> = _adminV4PublishError.asStateFlow()

    private var lastForegroundUpdateCheckMs: Long = 0L
    @Volatile
    private var lastForegroundHandledMs: Long = 0L
    @Volatile
    private var lastAppOpenRecordedMs: Long = 0L
    private var lastNotifiedUpdateReleaseKey: String = ""
    private var lastReportedIdentityKey: String? = null
    private var lastReportedHeartbeatMs: Long = 0L
    private var appUpdateObserverJob: kotlinx.coroutines.Job? = null
    private var adminUserAccountsJob: kotlinx.coroutines.Job? = null
    private var adminAppInstallationsJob: kotlinx.coroutines.Job? = null
    private var adminUpdateDownloadsJob: kotlinx.coroutines.Job? = null
    private var adminLoginEventsJob: kotlinx.coroutines.Job? = null
    private var firebaseAuthStateListener: com.google.firebase.auth.FirebaseAuth.AuthStateListener? = null
    private var lastVerifiedAdminAuthEmail: String? = null

    @Volatile
    private var hasCompletedInitialCloudUpdateSync: Boolean = false

    @Volatile
    private var hasDismissedAdminV4PromptThisSession: Boolean = false

    private val sessionSyncedDownloadKeys = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private data class ActiveUserIdentity(
        val username: String,
        val name: String,
        val email: String,
        val isAdmin: Boolean,
        val role: String
    )

    private fun resolveActiveIdentity(): ActiveUserIdentity {
        val localUser = com.example.util.UserAccountManager.currentUser.value
        val firebaseUser = runCatching { Firebase.auth.currentUser }.getOrNull()
        val firebaseEmail = firebaseUser?.email?.trim().orEmpty()
        val localEmail = localUser?.email?.trim().orEmpty()
        val firebaseIsAdmin = AdminCloudDatabaseRepository.isAuthorizedAdminEmail(firebaseEmail)
        val localIsAdmin = AdminCloudDatabaseRepository.isAuthorizedAdminEmail(localEmail)
        val isAdmin = firebaseIsAdmin || localIsAdmin

        val resolvedEmail = when {
            firebaseIsAdmin -> firebaseEmail
            localEmail.isNotBlank() -> localEmail
            else -> firebaseEmail
        }

        val cleanLocalUsername = localUser?.username?.trim()?.removePrefix("@").orEmpty()
        val fallbackEmailUsername = resolvedEmail.substringBefore("@").trim()
        val resolvedUsername = when {
            cleanLocalUsername.isNotBlank() -> cleanLocalUsername
            fallbackEmailUsername.isNotBlank() -> fallbackEmailUsername
            else -> "guest"
        }

        val resolvedName = localUser?.name?.trim().orEmpty()
            .ifBlank { firebaseUser?.displayName?.trim().orEmpty() }
            .ifBlank { resolvedUsername }

        val resolvedRole = if (isAdmin) {
            "Admin"
        } else {
            localUser?.role?.trim().orEmpty().ifBlank { "User" }
        }

        return ActiveUserIdentity(
            username = resolvedUsername,
            name = resolvedName,
            email = resolvedEmail,
            isAdmin = isAdmin,
            role = resolvedRole
        )
    }

    private fun getDownloadedUpdatePrefs(application: Application?): android.content.SharedPreferences? {
        return application?.applicationContext?.getSharedPreferences(
            "krs_downloaded_updates_prefs",
            android.content.Context.MODE_PRIVATE
        )
    }

    private fun loadCompletedReleaseKeys(application: Application?): Set<String> {
        val prefs = getDownloadedUpdatePrefs(application) ?: return emptySet()
        return prefs.getStringSet("completed_release_keys_all", emptySet())
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: emptySet()
    }

    private fun loadDownloadedReleaseKey(application: Application?, username: String?): String? {
        val prefs = getDownloadedUpdatePrefs(application) ?: return null
        val cleanUser = username.orEmpty().trim().removePrefix("@").lowercase()
        val deviceCode = prefs.getLong("completed_version_code_device", 0L)
        val deviceKey = prefs.getString("downloaded_release_device", null)?.takeIf { it.isNotBlank() }
        if (cleanUser.isNotBlank() && cleanUser != "guest") {
            val userCode = prefs.getLong("completed_version_code_user_$cleanUser", 0L)
            val userKey = prefs.getString("downloaded_release_user_$cleanUser", null)?.takeIf { it.isNotBlank() }
            if (deviceCode > userCode && deviceKey != null) return deviceKey
            if (userKey != null) return userKey
        }
        return deviceKey
    }

    private fun loadCompletedVersionCode(application: Application?, username: String?): Long {
        val prefs = getDownloadedUpdatePrefs(application) ?: return 0L
        val cleanUser = username.orEmpty().trim().removePrefix("@").lowercase()
        val deviceCode = prefs.getLong("completed_version_code_device", 0L)
        val userCode = if (cleanUser.isNotBlank() && cleanUser != "guest") {
            prefs.getLong("completed_version_code_user_$cleanUser", 0L)
        } else 0L
        return maxOf(deviceCode, userCode)
    }

    private fun loadCompletedVersionName(application: Application?, username: String?): String? {
        val prefs = getDownloadedUpdatePrefs(application) ?: return null
        val cleanUser = username.orEmpty().trim().removePrefix("@").lowercase()
        val deviceCode = prefs.getLong("completed_version_code_device", 0L)
        val userCode = if (cleanUser.isNotBlank() && cleanUser != "guest") {
            prefs.getLong("completed_version_code_user_$cleanUser", 0L)
        } else 0L
        return if (userCode >= deviceCode && cleanUser.isNotBlank() && cleanUser != "guest") {
            prefs.getString("completed_version_name_user_$cleanUser", null)
                ?.takeIf { it.isNotBlank() }
                ?: prefs.getString("completed_version_name_device", null)?.takeIf { it.isNotBlank() }
        } else {
            prefs.getString("completed_version_name_device", null)?.takeIf { it.isNotBlank() }
        }
    }

    private fun refreshLocalCompletedUpdateState(application: Application?, username: String?) {
        _downloadedUpdateKey.value = loadDownloadedReleaseKey(application, username)
        _completedUpdateVersionCode.value = loadCompletedVersionCode(application, username)
        _completedUpdateVersionName.value = loadCompletedVersionName(application, username)
        _completedReleaseKeys.value = loadCompletedReleaseKeys(application)
    }

    private fun persistCompletedUpdateLocally(
        application: Application?,
        username: String,
        releaseKey: String,
        versionCode: Long,
        versionName: String
    ) {
        val prefs = getDownloadedUpdatePrefs(application)
        val cleanUser = username.trim().removePrefix("@").lowercase()
        val currentDeviceCode = prefs?.getLong("completed_version_code_device", 0L) ?: 0L
        val currentUserCode = if (cleanUser.isNotBlank() && cleanUser != "guest") {
            prefs?.getLong("completed_version_code_user_$cleanUser", 0L) ?: 0L
        } else 0L
        val bestCode = maxOf(versionCode, currentDeviceCode, currentUserCode, _completedUpdateVersionCode.value)
        val bestName = if (versionCode >= maxOf(currentDeviceCode, currentUserCode) && versionName.isNotBlank()) {
            versionName.trim()
        } else {
            _completedUpdateVersionName.value ?: versionName.trim().ifBlank { BuildConfig.VERSION_NAME }
        }
        val updatedKeys = HashSet(loadCompletedReleaseKeys(application) + _completedReleaseKeys.value).apply {
            if (releaseKey.isNotBlank()) add(releaseKey)
        }

        // Use synchronous commit() so completion state is flushed to disk immediately before
        // Android PackageInstaller restarts or replaces the app process.
        prefs?.edit()?.apply {
            if (releaseKey.isNotBlank()) {
                putString("downloaded_release_device", releaseKey)
                putStringSet("completed_release_keys_all", updatedKeys)
            }
            putLong("completed_version_code_device", bestCode)
            putString("completed_version_name_device", bestName)
            if (cleanUser.isNotBlank() && cleanUser != "guest") {
                if (releaseKey.isNotBlank()) {
                    putString("downloaded_release_user_$cleanUser", releaseKey)
                }
                putLong("completed_version_code_user_$cleanUser", bestCode)
                putString("completed_version_name_user_$cleanUser", bestName)
            }
            commit()
        }

        if (releaseKey.isNotBlank()) {
            _downloadedUpdateKey.value = releaseKey
            _completedReleaseKeys.value = updatedKeys.toSet()
            lastNotifiedUpdateReleaseKey = releaseKey
        }
        _completedUpdateVersionCode.value = bestCode
        _completedUpdateVersionName.value = bestName
    }

    private fun effectiveInstalledVersionCode(application: Application?, username: String?): Long {
        val completedCode = maxOf(_completedUpdateVersionCode.value, loadCompletedVersionCode(application, username))
        return maxOf(BuildConfig.VERSION_CODE.toLong(), completedCode)
    }

    private fun effectiveInstalledVersionName(application: Application?, username: String?): String {
        val completedCode = maxOf(_completedUpdateVersionCode.value, loadCompletedVersionCode(application, username))
        val completedName = _completedUpdateVersionName.value
            ?.takeIf { it.isNotBlank() }
            ?: loadCompletedVersionName(application, username)
        return if (completedCode > BuildConfig.VERSION_CODE.toLong() && !completedName.isNullOrBlank()) {
            completedName
        } else {
            BuildConfig.VERSION_NAME
        }
    }

    private fun isReleaseAlreadyCompleted(
        application: Application?,
        config: CloudAppUpdateConfig,
        username: String?
    ): Boolean {
        val localKey = _downloadedUpdateKey.value ?: loadDownloadedReleaseKey(application, username)
        val localCode = maxOf(_completedUpdateVersionCode.value, loadCompletedVersionCode(application, username))
        val localKeys = _completedReleaseKeys.value + loadCompletedReleaseKeys(application)
        val localName = _completedUpdateVersionName.value ?: loadCompletedVersionName(application, username)
        return !isRemoteUpdateAvailable(
            config = config,
            currentUsername = username,
            downloadedReleaseKey = localKey,
            completedVersionCode = localCode,
            completedReleaseKeys = localKeys,
            completedVersionName = localName
        )
    }

    private fun resolveCanonicalAdminHandle(identity: ActiveUserIdentity): String? {
        if (!identity.isAdmin) return null
        val email = identity.email.trim().lowercase()
        if (AdminCloudDatabaseRepository.isAuthorizedAdminEmail(email)) {
            return email.substringBefore("@")
        }
        val cleanUser = identity.username.trim().removePrefix("@").lowercase()
        return cleanUser.takeIf { it in AdminCloudDatabaseRepository.ADMIN_USERNAMES }
    }

    private fun loadLastNotifiedReleaseKey(application: Application?): String {
        return getDownloadedUpdatePrefs(application)
            ?.getString("last_notified_release_key", "")
            .orEmpty()
    }

    private fun saveLastNotifiedReleaseKey(application: Application?, key: String) {
        lastNotifiedUpdateReleaseKey = key
        getDownloadedUpdatePrefs(application)?.edit()?.putString("last_notified_release_key", key)?.apply()
    }

    private fun checkPackageStampAndForceReportIfUpdated(application: Application?) {
        if (application == null) return
        val prefs = getDownloadedUpdatePrefs(application) ?: return
        val pkgInfo = runCatching {
            application.packageManager.getPackageInfo(application.packageName, 0)
        }.getOrNull() ?: return
        val longVerCode = androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pkgInfo)
        val stamp = "${longVerCode}_${pkgInfo.lastUpdateTime}"
        val savedStamp = prefs.getString("last_reported_apk_stamp", "").orEmpty()
        if (stamp != savedStamp) {
            prefs.edit().putString("last_reported_apk_stamp", stamp).apply()
            reportUserAppVersion(application, force = true)
        }
    }

    /**
     * Detects when Android has actually installed an updated APK on top of the app (via PackageInfo.lastUpdateTime)
     * — even if the user updated via browser, Copy Link, WhatsApp, or direct APK install where BuildConfig.VERSION_CODE
     * stayed constant. Automatically marks the current release completed and syncs to Firestore.
     */
    private fun detectApkUpgradeFromPackageManager(
        application: Application,
        config: CloudAppUpdateConfig?
    ) {
        val prefs = getDownloadedUpdatePrefs(application) ?: return
        val pkgInfo = runCatching {
            application.packageManager.getPackageInfo(application.packageName, 0)
        }.getOrNull() ?: return

        val currentUpdateTime = pkgInfo.lastUpdateTime
        val firstInstallTime = pkgInfo.firstInstallTime
        if (currentUpdateTime <= 0L) return

        val savedUpdateTime = prefs.getLong("last_seen_apk_update_time", 0L)
        if (savedUpdateTime == 0L) {
            // Wait until config (and its release timestamp when enabled) is available before latching
            // last_seen_apk_update_time so an initial REST response can't skip external upgrade detection,
            // while still reporting the current installed version immediately.
            if (config == null || (config.isUpdateEnabled && config.updatedAt == null)) {
                reportUserAppVersion(application, force = false)
                return
            }
            prefs.edit().putLong("last_seen_apk_update_time", currentUpdateTime).apply()
            // If Android reports this install was upgraded AFTER the remote release was published,
            // auto-mark it completed so the user is not nagged after updating externally.
            val releaseTimeMs = config.updatedAt?.toDate()?.time ?: 0L
            val wasUpgradedInPlace = currentUpdateTime > firstInstallTime + 10_000L
            val upgradedAfterRelease = releaseTimeMs > 0L && currentUpdateTime > releaseTimeMs + 5_000L
            if (config.isUpdateEnabled && wasUpgradedInPlace && upgradedAfterRelease) {
                val identity = resolveActiveIdentity()
                if (!isReleaseAlreadyCompleted(application, config, identity.username)) {
                    recordUserUpdateDownload(config, "in_app")
                }
            }
            reportUserAppVersion(application, force = true)
            return
        }

        if (currentUpdateTime > savedUpdateTime) {
            prefs.edit().putLong("last_seen_apk_update_time", currentUpdateTime).apply()
            val releaseTimeMs = config?.updatedAt?.toDate()?.time ?: 0L
            val installedAtOrAfterRelease = releaseTimeMs == 0L || currentUpdateTime >= releaseTimeMs - 5_000L
            if (config != null && config.isUpdateEnabled && installedAtOrAfterRelease) {
                val identity = resolveActiveIdentity()
                if (!isReleaseAlreadyCompleted(application, config, identity.username)) {
                    recordUserUpdateDownload(config, "in_app")
                }
            }
            reportUserAppVersion(application, force = true)
        }
    }

    /**
     * Checks Cloud Firestore (`/update_downloads` + `/app_installations`) for the active user/admin
     * so even after a clean APK reinstall or cleared local storage, anyone who already completed
     * the current release is NOT prompted to update again until a NEW version is released.
     */
    private suspend fun syncCompletedUpdateStateFromCloud(
        application: Application,
        config: CloudAppUpdateConfig?
    ) {
        try {
            val identity = resolveActiveIdentity()
            if (identity.username == "guest") return
            if (com.example.util.UserAccountManager.checkAccountDeletedInCloud(
                    application.applicationContext,
                    identity.username,
                    identity.email
                )
            ) {
                return
            }
            val repo = AdminCloudDatabaseRepository(application.applicationContext)
            val lookupHandles = buildList {
                add(identity.username)
                val emailPrefix = identity.email.trim().substringBefore("@").trim()
                if (emailPrefix.isNotBlank() &&
                    none { it.equals(emailPrefix, ignoreCase = true) }
                ) {
                    add(emailPrefix)
                }
                val canonicalAdmin = resolveCanonicalAdminHandle(identity)
                if (!canonicalAdmin.isNullOrBlank() &&
                    none { it.equals(canonicalAdmin, ignoreCase = true) }
                ) {
                    add(canonicalAdmin)
                }
            }

            for (handle in lookupHandles) {
                if (config != null && config.isUpdateEnabled) {
                    val existingDownload = runCatching {
                        repo.getUserCompletedUpdateDownload(handle, config.latestVersionCode).getOrNull()
                    }.getOrNull()
                    if (existingDownload != null &&
                        (existingDownload.releaseKey == config.releaseKey() ||
                            (existingDownload.releaseKey.isBlank() && existingDownload.versionCode >= config.latestVersionCode))
                    ) {
                        persistCompletedUpdateLocally(
                            application = application,
                            username = identity.username,
                            releaseKey = config.releaseKey(),
                            versionCode = maxOf(existingDownload.versionCode, config.latestVersionCode),
                            versionName = existingDownload.versionName.ifBlank { config.latestVersionName }
                        )
                        NotificationHelper.cancelAppUpdateNotification(application.applicationContext)
                        return
                    }
                }

                val existingInstall = runCatching {
                    repo.getUserAppInstallation(handle).getOrNull()
                }.getOrNull()
                if (existingInstall != null) {
                    val activeConfig = config
                    val matchesActiveRelease = activeConfig != null &&
                        activeConfig.isUpdateEnabled &&
                        (existingInstall.versionCode > activeConfig.latestVersionCode ||
                            (existingInstall.versionCode == activeConfig.latestVersionCode &&
                                existingInstall.versionName == activeConfig.latestVersionName))
                    if (matchesActiveRelease) {
                        persistCompletedUpdateLocally(
                            application = application,
                            username = identity.username,
                            releaseKey = activeConfig.releaseKey(),
                            versionCode = existingInstall.versionCode,
                            versionName = existingInstall.versionName
                        )
                        NotificationHelper.cancelAppUpdateNotification(application.applicationContext)
                        return
                    } else if (config == null && existingInstall.versionCode > BuildConfig.VERSION_CODE.toLong()) {
                        persistCompletedUpdateLocally(
                            application = application,
                            username = identity.username,
                            releaseKey = "",
                            versionCode = existingInstall.versionCode,
                            versionName = existingInstall.versionName
                        )
                    }
                }
            }
        } finally {
            hasCompletedInitialCloudUpdateSync = true
        }
    }

    init {
        // Offload startup SharedPreferences, PackageInfo, and baseline checks to Dispatchers.IO so cold start never stalls
        viewModelScope.launch(Dispatchers.IO) {
            val initialIdentity = resolveActiveIdentity()
            refreshLocalCompletedUpdateState(application, initialIdentity.username)
            lastNotifiedUpdateReleaseKey = loadLastNotifiedReleaseKey(application)
            ensureAnnouncementBaselineInitialized(application)
            checkPackageStampAndForceReportIfUpdated(application)
        }

        // Start 1s live bullion stream immediately, then stagger secondary cloud/AI warm-ups past initial frame draw
        startOneSecondLiveFeedAndGeminiSync()
        viewModelScope.launch {
            kotlinx.coroutines.delay(550L)
            JashxKnowledgeDatabase.refreshLiveFeedsAsync(force = false)
            requestAiAnalysis()
            refreshPrediction()
            bootstrapAndObserveAnnouncements(application)
            bootstrapAndObserveAppUpdate(application)
            startAdminCloudRealtimeSync()
            startLiveRatesCloudMirror(application)
        }

        // Continuously update JASHX AI (text & live voice) with the latest 1-second KRS live bullion feeds
        viewModelScope.launch {
            activeVijayFeed.collect { feed ->
                val current = selectedContract.value ?: contracts.value.firstOrNull { it.id == selectedContractId.value }
                val pred = jashxEngine.calculateLivePrediction(current, feed)
                _livePrediction.value = pred
                liveVoiceManager.updateLiveTelemetry(
                    feed = feed,
                    isMarketOpen = isMarketOpen.value,
                    marketStatusText = marketStatusText.value,
                    prediction = pred
                )
            }
        }

        // Isolate chat history per individual user profile and sync installed app version telemetry
        viewModelScope.launch {
            com.example.util.UserAccountManager.currentUser.collect { user ->
                val identity = resolveActiveIdentity()
                if (identity.username != "guest" &&
                    com.example.util.UserAccountManager.checkAccountDeletedInCloud(
                        application?.applicationContext,
                        identity.username,
                        identity.email
                    )
                ) {
                    clearAdminOnlyData()
                    return@collect
                }
                withContext(Dispatchers.IO) {
                    refreshLocalCompletedUpdateState(application, identity.username)
                }
                if (user != null) {
                    val saved = withContext(Dispatchers.IO) {
                        com.example.util.UserAccountManager.loadUserChat(user.id)
                    }
                    if (saved.isNotEmpty()) {
                        _chatMessages.value = saved
                    } else {
                        _chatMessages.value = listOf(
                            ChatMessage(
                                text = "Vanakkam, ${user.name}! 🙏 I am JASHX AI, your personal autonomous market assistant developed by Jashwanth. Ask me anything from live bullion rates to current affairs, weather, or math!",
                                isFromUser = false
                            )
                        )
                    }
                }
                if (application != null && identity.username != "guest") {
                    syncCompletedUpdateStateFromCloud(application, _appUpdateConfig.value)
                    _appUpdateConfig.value?.let { cfg ->
                        handleIncomingAppUpdateConfig(application, cfg)
                    }
                    reportUserAppVersion(application, force = true)
                    if (identity.isAdmin) {
                        loadAppInstallationsForAdmin()
                        loadUpdateDownloadsForAdmin()
                        loadCloudUserAccountsForAdmin()
                        loadLoginEventsForAdmin()
                    } else {
                        clearAdminOnlyData()
                    }
                } else {
                    clearAdminOnlyData()
                }
            }
        }
        runCatching {
            val authInstance = Firebase.auth
            val listener = com.google.firebase.auth.FirebaseAuth.AuthStateListener { firebaseAuth ->
                val email = firebaseAuth.currentUser?.email?.trim().orEmpty()
                if (AdminCloudDatabaseRepository.isAuthorizedAdminEmail(email)) {
                    if (!email.equals(lastVerifiedAdminAuthEmail, ignoreCase = true)) {
                        lastVerifiedAdminAuthEmail = email
                        onAdminAuthVerified()
                    }
                } else {
                    lastVerifiedAdminAuthEmail = null
                    if (firebaseAuth.currentUser != null && application != null) {
                        reportUserAppVersion(application, force = true)
                    } else if (!resolveActiveIdentity().isAdmin) {
                        clearAdminOnlyData()
                    }
                }
            }
            firebaseAuthStateListener = listener
            authInstance.addAuthStateListener(listener)
        }
    }

    private fun reportUserAppVersion(application: Application?, force: Boolean = false) {
        if (application == null) return
        val identity = resolveActiveIdentity()
        if (identity.username == "guest") return
        if (com.example.util.UserAccountManager.isUserLocallyBlockedAsDeleted(identity.username, identity.email)) return
        val effectiveCode = effectiveInstalledVersionCode(application, identity.username)
        val effectiveName = effectiveInstalledVersionName(application, identity.username)
        val identityKey = "${identity.username.lowercase()}_${identity.isAdmin}_$effectiveCode"
        val now = System.currentTimeMillis()
        if (!force && identityKey == lastReportedIdentityKey && (now - lastReportedHeartbeatMs) < 15_000L) {
            return
        }
        lastReportedIdentityKey = identityKey
        lastReportedHeartbeatMs = now
        val canonicalAdminHandle = resolveCanonicalAdminHandle(identity)
        val activeLocalUser = com.example.util.UserAccountManager.currentUser.value
        updateTrackingScope.launch {
            if (com.example.util.UserAccountManager.checkAccountDeletedInCloud(
                    application.applicationContext,
                    identity.username,
                    identity.email
                )
            ) {
                return@launch
            }
            if (!force && !hasCompletedInitialCloudUpdateSync) {
                runCatching { syncCompletedUpdateStateFromCloud(application, _appUpdateConfig.value) }
            }
            val syncedCode = effectiveInstalledVersionCode(application, identity.username)
            val syncedName = effectiveInstalledVersionName(application, identity.username)
            val repo = AdminCloudDatabaseRepository(application.applicationContext)
            val model = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim()
            runCatching {
                repo.reportAppInstallation(
                    username = identity.username,
                    versionCode = syncedCode,
                    versionName = syncedName,
                    deviceModel = model,
                    name = identity.name,
                    email = identity.email,
                    isAdmin = identity.isAdmin,
                    role = identity.role
                )
            }
            // Refresh `/user_accounts` & `/user_files` `updatedAt` with serverTimestamp (preserving `createdAt`)
            // so the user's Last Used Date & Time is always accurate in Cloud Firestore even after APK updates.
            if (activeLocalUser != null && activeLocalUser.username.isNotBlank()) {
                runCatching {
                    repo.saveUserAccount(
                        username = activeLocalUser.username,
                        name = activeLocalUser.name,
                        city = activeLocalUser.city,
                        role = activeLocalUser.role,
                        isDarkMode = activeLocalUser.isDarkMode,
                        isAppLockEnabled = activeLocalUser.isAppLockEnabled,
                        isBiometricEnabled = activeLocalUser.isBiometricEnabled,
                        email = activeLocalUser.email,
                        phone = activeLocalUser.phone,
                        pin4Digit = activeLocalUser.pin4Digit
                    )
                }
            }
            // Mirror Admin's status under their canonical Admin handle (e.g. kmjashwanth01, krsmcxofficial, ks95025)
            // so even if they chose a custom local username, their Admin email status is ALWAYS updated in Firestore & App!
            if (!canonicalAdminHandle.isNullOrBlank() &&
                AdminCloudDatabaseRepository.normalizeAccountId(identity.username) != AdminCloudDatabaseRepository.normalizeAccountId(canonicalAdminHandle)
            ) {
                runCatching {
                    repo.reportAppInstallation(
                        username = canonicalAdminHandle,
                        versionCode = syncedCode,
                        versionName = syncedName,
                        deviceModel = model,
                        name = identity.name,
                        email = identity.email,
                        isAdmin = true,
                        role = "Admin"
                    )
                }
            }
            // Auto-sync `/update_downloads/{user}_v{syncedCode}` for users running an updated build (>= v2)
            // so updated users always appear in Cloud Firestore without requiring another update or manual tap.
            val currentCfg = _appUpdateConfig.value
            val isRunningLatestOrNoPendingNewer = currentCfg == null ||
                !currentCfg.isUpdateEnabled ||
                currentCfg.latestVersionCode < syncedCode ||
                (currentCfg.latestVersionCode == syncedCode &&
                    com.example.ui.components.compareSemanticVersions(syncedName, currentCfg.latestVersionName) >= 0) ||
                isReleaseAlreadyCompleted(application, currentCfg, identity.username)
            if (syncedCode >= 2L && isRunningLatestOrNoPendingNewer) {
                val dlPrefs = getDownloadedUpdatePrefs(application)
                val cleanUserNorm = AdminCloudDatabaseRepository.normalizeAccountId(identity.username)
                val syncedPrefKey = "auto_synced_dl_${cleanUserNorm}_v$syncedCode"
                val alreadySyncedThisSession = !force && sessionSyncedDownloadKeys.contains(syncedPrefKey)
                val dlReleaseKey = currentCfg
                    ?.takeIf { it.latestVersionCode == syncedCode }
                    ?.releaseKey()
                    ?: "v${syncedCode}_${syncedName.trim().lowercase()}"

                if (!alreadySyncedThisSession) {
                    val existingDl = runCatching {
                        repo.getUserCompletedUpdateDownload(identity.username, syncedCode).getOrNull()
                    }.getOrNull()
                    var dlOk = existingDl != null
                    if (existingDl == null) {
                        val writeRes = runCatching {
                            repo.recordUpdateDownload(
                                username = identity.username,
                                name = identity.name,
                                email = identity.email,
                                versionCode = syncedCode,
                                versionName = syncedName,
                                releaseKey = dlReleaseKey,
                                deviceModel = model,
                                downloadMethod = "in_app",
                                isAdmin = identity.isAdmin,
                                role = identity.role
                            )
                        }.getOrNull()
                        dlOk = writeRes?.isSuccess == true
                    }
                    if (!canonicalAdminHandle.isNullOrBlank() &&
                        cleanUserNorm != AdminCloudDatabaseRepository.normalizeAccountId(canonicalAdminHandle)
                    ) {
                        val existingAdminDl = runCatching {
                            repo.getUserCompletedUpdateDownload(canonicalAdminHandle, syncedCode).getOrNull()
                        }.getOrNull()
                        if (existingAdminDl == null) {
                            runCatching {
                                repo.recordUpdateDownload(
                                    username = canonicalAdminHandle,
                                    name = identity.name,
                                    email = identity.email,
                                    versionCode = syncedCode,
                                    versionName = syncedName,
                                    releaseKey = dlReleaseKey,
                                    deviceModel = model,
                                    downloadMethod = "in_app",
                                    isAdmin = true,
                                    role = "Admin"
                                )
                            }
                        }
                    }
                    if (dlOk) {
                        sessionSyncedDownloadKeys.add(syncedPrefKey)
                        dlPrefs?.edit()?.putBoolean(syncedPrefKey, true)?.apply()
                    }
                }
            }
            // Also refresh displayed installations & cloud user timestamps after serverTimestamp writes finish
            if (identity.isAdmin || repo.hasVerifiedCloudAdminAuth()) {
                runCatching {
                    val targetCode = _appUpdateConfig.value?.latestVersionCode ?: syncedCode
                    repo.fetchKnownAdminsUpdateStatus(targetCode).onSuccess { (adminDls, adminInsts) ->
                        if (adminInsts.isNotEmpty()) {
                            _appInstallations.value = mergeAppInstallations(_appInstallations.value, adminInsts, preferIncoming = true)
                        }
                        if (adminDls.isNotEmpty()) {
                            _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, adminDls, preferIncoming = true)
                        }
                    }
                    if (repo.hasVerifiedCloudAdminAuth()) {
                        repo.listAppInstallationsForAdmin().onSuccess { list ->
                            if (list.isNotEmpty()) {
                                _appInstallations.value = mergeAppInstallations(_appInstallations.value, list, preferIncoming = true)
                            }
                        }
                        repo.listUpdateDownloadsForAdmin().onSuccess { list ->
                            if (list.isNotEmpty()) {
                                _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, list, preferIncoming = true)
                            }
                        }
                        repo.listAllUserAccountsForAdmin().onSuccess { list ->
                            if (list.isNotEmpty()) {
                                _cloudUserAccounts.value = mergeCloudUserAccounts(_cloudUserAccounts.value, list)
                            }
                        }
                        repo.listLoginEventsForAdmin().onSuccess { list ->
                            if (list.isNotEmpty()) {
                                _loginEvents.value = mergeLoginEvents(_loginEvents.value, list)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun clearAdminOnlyData() {
        adminUserAccountsJob?.cancel()
        adminAppInstallationsJob?.cancel()
        adminUpdateDownloadsJob?.cancel()
        adminLoginEventsJob?.cancel()
        _cloudUserAccounts.value = emptyList()
        _appInstallations.value = emptyList()
        _updateDownloads.value = emptyList()
        _loginEvents.value = emptyList()
    }

    private val deletedHandlesCache = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private fun isBlockedDeletedHandle(username: String?, email: String? = null): Boolean {
        if (AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail(username, email)) {
            return false
        }
        if (com.example.util.UserAccountManager.isUserLocallyBlockedAsDeleted(username.orEmpty(), email.orEmpty())) {
            return true
        }
        val rawUserLower = username.orEmpty().trim().removePrefix("@").lowercase()
        if (rawUserLower.isNotBlank() && deletedHandlesCache.contains(rawUserLower)) return true
        val cleanUser = AdminCloudDatabaseRepository.normalizeAccountId(username.orEmpty())
        if (cleanUser.isNotBlank() && cleanUser != "trader" && deletedHandlesCache.contains(cleanUser)) return true
        val rawEmailPrefix = email.orEmpty().trim().lowercase().substringBefore("@")
        if (rawEmailPrefix.isNotBlank() && rawEmailPrefix != "trader" && deletedHandlesCache.contains(rawEmailPrefix)) return true
        val cleanEmailPrefix = AdminCloudDatabaseRepository.normalizeAccountId(rawEmailPrefix)
        if (cleanEmailPrefix.isNotBlank() && cleanEmailPrefix != "trader" && deletedHandlesCache.contains(cleanEmailPrefix)) return true
        return false
    }

    private suspend fun refreshDeletedHandlesCacheFromCloud(repo: AdminCloudDatabaseRepository) {
        val protectedAdmins = (AdminCloudDatabaseRepository.ADMIN_USERNAMES + listOf("jashwanth", "kmjashwanth01_gmail_com")).toSet()
        deletedHandlesCache.removeAll(protectedAdmins)
        deletedHandlesCache.addAll(
            com.example.util.UserAccountManager.getLocallyDeletedHandles().map {
                AdminCloudDatabaseRepository.normalizeAccountId(it)
            }.filter { it.isNotBlank() && it !in protectedAdmins }
        )
        if (!repo.hasVerifiedCloudAdminAuth()) return
        runCatching {
            val deletedIds = repo.listDeletedAccountIdsForAdmin()
            val hasMistakenAdminTombstone = deletedIds.any { raw ->
                val norm = AdminCloudDatabaseRepository.normalizeAccountId(raw)
                norm in protectedAdmins || AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail(raw, "")
            }
            if (hasMistakenAdminTombstone) {
                com.example.util.UserAccountManager.clearDeletedBlocklistForAdmin()
                repo.purgeMistakenAdminTombstones()
            }
            val normalized = deletedIds.flatMap { raw ->
                val lower = raw.trim().lowercase()
                val norm = AdminCloudDatabaseRepository.normalizeAccountId(raw)
                listOf(lower, norm)
            }.filter { it.isNotBlank() && it != "trader" && it !in protectedAdmins }
            deletedHandlesCache.addAll(normalized)
            if (normalized.isNotEmpty()) {
                _cloudUserAccounts.value = _cloudUserAccounts.value.filterNot {
                    isBlockedDeletedHandle(it.username, it.email) ||
                        isBlockedDeletedHandle(it.userId) ||
                        isBlockedDeletedHandle(it.id)
                }
                _appInstallations.value = _appInstallations.value.filterNot {
                    isBlockedDeletedHandle(it.username, it.email) || isBlockedDeletedHandle(it.id)
                }
                _updateDownloads.value = _updateDownloads.value.filterNot {
                    isBlockedDeletedHandle(it.username, it.email)
                }
                _loginEvents.value = _loginEvents.value.filterNot {
                    isBlockedDeletedHandle(it.username) || isBlockedDeletedHandle(it.userId)
                }
            }
        }
    }

    private fun startAdminCloudRealtimeSync(forceRestart: Boolean = false) {
        val appCtx = getApplication<Application>().applicationContext
        val repo = AdminCloudDatabaseRepository(appCtx)
        if (!repo.hasVerifiedCloudAdminAuth()) {
            if (!resolveActiveIdentity().isAdmin) {
                clearAdminOnlyData()
            }
            return
        }

        viewModelScope.launch {
            refreshDeletedHandlesCacheFromCloud(repo)
        }

        if (forceRestart || adminUserAccountsJob?.isActive != true) {
            adminUserAccountsJob?.cancel()
            adminUserAccountsJob = viewModelScope.launch {
                try {
                    repo.observeAllUserAccountsForAdmin().collect { list ->
                        _cloudUserAccounts.value = mergeCloudUserAccounts(emptyList(), list)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    android.util.Log.w("McxViewModel", "Admin user_accounts stream warning: ${t.message}")
                }
            }
        }

        if (forceRestart || adminAppInstallationsJob?.isActive != true) {
            adminAppInstallationsJob?.cancel()
            adminAppInstallationsJob = viewModelScope.launch {
                try {
                    repo.observeAppInstallationsForAdmin().collect { list ->
                        _appInstallations.value = mergeAppInstallations(emptyList(), list, preferIncoming = true)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    android.util.Log.w("McxViewModel", "Admin app_installations stream warning: ${t.message}")
                }
            }
        }

        if (forceRestart || adminUpdateDownloadsJob?.isActive != true) {
            adminUpdateDownloadsJob?.cancel()
            adminUpdateDownloadsJob = viewModelScope.launch {
                try {
                    repo.observeUpdateDownloadsForAdmin().collect { list ->
                        _updateDownloads.value = mergeUpdateDownloads(emptyList(), list, preferIncoming = true)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    android.util.Log.w("McxViewModel", "Admin update_downloads stream warning: ${t.message}")
                }
            }
        }

        if (forceRestart || adminLoginEventsJob?.isActive != true) {
            adminLoginEventsJob?.cancel()
            adminLoginEventsJob = viewModelScope.launch {
                try {
                    repo.observeLoginEventsForAdmin().collect { list ->
                        _loginEvents.value = mergeLoginEvents(emptyList(), list)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    android.util.Log.w("McxViewModel", "Admin login_events stream warning: ${t.message}")
                }
            }
        }
    }

    /**
     * Called when an Admin verifies their Google Cloud account so the Admin's own installation
     * (with isAdmin=true, role="Admin") is immediately synced to Firestore and real-time Cloud Firestore streams start.
     */
    fun onAdminAuthVerified() {
        val app = getApplication<Application>()
        val identity = resolveActiveIdentity()
        com.example.util.UserAccountManager.clearDeletedBlocklistForAdmin(identity.username, identity.email)
        refreshLocalCompletedUpdateState(app, identity.username)
        startAdminCloudRealtimeSync(forceRestart = true)
        com.example.util.UserAccountManager.syncAllAccountsToCloudNow(force = true)
        refreshAnnouncements()
        checkForAppUpdate(manualTrigger = false)
        viewModelScope.launch {
            runCatching {
                AdminCloudDatabaseRepository(app.applicationContext).purgeMistakenAdminTombstones(
                    adminEmail = identity.email,
                    localUsername = identity.username
                )
            }
            syncCompletedUpdateStateFromCloud(app, _appUpdateConfig.value)
            autoSyncV4ReleaseIfAuthorizedAdmin(app, _appUpdateConfig.value)
            reportUserAppVersion(app, force = true)
            loadAppInstallationsForAdmin()
            loadUpdateDownloadsForAdmin()
            loadCloudUserAccountsForAdmin()
            loadLoginEventsForAdmin()
        }
    }

    /**
     * Never auto-pop an app-update publish dialog when viewing or syncing the live v6.0 database;
     * Admin can still open it explicitly from Settings if needed in the future.
     */
    private suspend fun autoSyncV4ReleaseIfAuthorizedAdmin(
        application: Application,
        currentConfig: CloudAppUpdateConfig?
    ) {
        _showAdminV4PublishPrompt.value = false
    }

    fun openAdminV4PublishPrompt() {
        hasDismissedAdminV4PromptThisSession = false
        _adminV4PublishError.value = null
        _showAdminV4PublishPrompt.value = true
    }

    fun dismissAdminV4PublishPrompt() {
        hasDismissedAdminV4PromptThisSession = true
        _adminV4PublishError.value = null
        _showAdminV4PublishPrompt.value = false
    }

    fun publishV4ReleaseFromAdminPrompt(
        apkDownloadUrl: String,
        releaseNotes: String,
        isForceUpdate: Boolean = false,
        bypassOldCacheLocks: Boolean = true
    ) {
        val cleanUrl = apkDownloadUrl.trim()
        if (!com.example.util.AdminSecurityHelper.isSafeHttpsUrl(cleanUrl)) {
            _adminV4PublishError.value = "Please paste a valid https:// release or Play Store link for v${BuildConfig.VERSION_NAME}."
            return
        }
        val appCtx = getApplication<Application>()
        _isPublishingUpdate.value = true
        _adminV4PublishError.value = null
        _updatePublishMessage.value = "Publishing v${BuildConfig.VERSION_NAME} update to all users & Admins..."

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cloudRepo = AdminCloudDatabaseRepository(appCtx)
                val currentCode = _appUpdateConfig.value?.latestVersionCode ?: 5L
                val targetCode = if (bypassOldCacheLocks) {
                    maxOf(BuildConfig.VERSION_CODE.toLong(), currentCode + 1L)
                } else {
                    maxOf(BuildConfig.VERSION_CODE.toLong(), currentCode)
                }
                val res = cloudRepo.broadcastCurrentUpdateToAllUsers(
                    preferredVersionCode = targetCode,
                    bypassOldCacheLocks = bypassOldCacheLocks,
                    preferredVersionName = BuildConfig.VERSION_NAME,
                    preferredReleaseNotes = releaseNotes.trim().ifBlank { AdminCloudDatabaseRepository.V6_RELEASE_NOTES },
                    preferredApkUrl = cleanUrl,
                    isForceUpdate = isForceUpdate
                )
                res.onSuccess { result ->
                    val prefs = getDownloadedUpdatePrefs(appCtx)
                    prefs?.edit()?.apply {
                        putBoolean("auto_published_v6_0_to_cloud", true)
                        commit()
                    }
                    hasDismissedAdminV4PromptThisSession = true
                    _showAdminV4PublishPrompt.value = false
                    _adminV4PublishError.value = null
                    cloudRepo.getAppUpdateConfig().onSuccess { updatedCfg ->
                        if (updatedCfg != null) {
                            updateAppConfigState(updatedCfg)
                        }
                    }
                    cloudRepo.listUpdatesHistory().onSuccess { history ->
                        _updatesHistory.value = history
                    }
                    loadAppInstallationsForAdmin()
                    loadUpdateDownloadsForAdmin()
                    loadCloudUserAccountsForAdmin()
                    refreshAnnouncements()

                    val modeLabel = if (isForceUpdate) "force" else "optional"
                    _updatePublishMessage.value = "Published v${result.targetVersionName} (Build ${result.targetVersionCode}, $modeLabel update) to all ${result.totalUsers} users & Admins!"
                }.onFailure { err ->
                    val rawErr = err.localizedMessage ?: err.message ?: "Admin Google sign-in required to publish updates"
                    AppCrashlyticsManager.logUpdateError("v4_prompt_publish_failure", err, "url=$cleanUrl")
                    _adminV4PublishError.value = BrandSanitizer.sanitizeForUserDisplay(rawErr)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppCrashlyticsManager.logUpdateError("v4_prompt_publish_exception", e, "url=$cleanUrl")
                _adminV4PublishError.value = BrandSanitizer.sanitizeForUserDisplay(e.localizedMessage ?: "Failed to publish v${BuildConfig.VERSION_NAME}.")
            } finally {
                _isPublishingUpdate.value = false
            }
        }
    }

    private fun bootstrapAndObserveAnnouncements(application: Application?) {
        if (application == null) return
        announcementsJob?.cancel()
        announcementsJob = viewModelScope.launch {
            try {
                val cloudRepo = AdminCloudDatabaseRepository(application.applicationContext)
                cloudRepo.bootstrapInitialAnnouncementIfNeeded()
                cloudRepo.observeActiveAnnouncements().collect { list ->
                    processIncomingAnnouncements(application, list)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                android.util.Log.w("McxViewModel", "Announcements stream error: ${t.message}")
            }
        }
    }

    fun refreshAnnouncements() {
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            _isRefreshingAnnouncements.value = true
            try {
                val cloudRepo = AdminCloudDatabaseRepository(appCtx)
                cloudRepo.bootstrapInitialAnnouncementIfNeeded()
                cloudRepo.getActiveAnnouncementsOnce().onSuccess { list ->
                    processIncomingAnnouncements(appCtx, list)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                android.util.Log.w("McxViewModel", "Manual announcement refresh error: ${t.message}")
            } finally {
                _isRefreshingAnnouncements.value = false
            }
        }
    }

    private fun ensureAnnouncementBaselineInitialized(
        application: Application?,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (application == null) return
        synchronized(seenAnnouncementsLock) {
            val prefs = application.getSharedPreferences("krs_seen_announcements_prefs", android.content.Context.MODE_PRIVATE)
            if (!prefs.contains("v6_first_open_ms")) {
                prefs.edit().putLong("v6_first_open_ms", nowMs).apply()
            }
        }
    }

    internal fun processIncomingAnnouncements(
        application: Application?,
        list: List<CloudAnnouncement>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        _announcements.value = list
        if (application == null || list.isEmpty()) return

        synchronized(seenAnnouncementsLock) {
            val prefs = application.getSharedPreferences("krs_seen_announcements_prefs", android.content.Context.MODE_PRIVATE)
            val savedFirstOpen = prefs.getLong("v6_first_open_ms", 0L)
            val firstOpenMs = if (savedFirstOpen > 0L) savedFirstOpen else nowMs
            val baselineInitialized = prefs.getBoolean("seen_baseline_initialized_v6", false)
            val seenIds = (prefs.getStringSet("seen_announcement_ids", emptySet()) ?: emptySet()).toMutableSet()

            fun announcementTimeMs(item: CloudAnnouncement): Long {
                val updated = item.updatedAt?.toDate()?.time ?: 0L
                val created = item.createdAt?.toDate()?.time ?: 0L
                return maxOf(updated, created)
            }

            if (!baselineInitialized) {
                val futureItems = mutableListOf<CloudAnnouncement>()
                list.forEach { item ->
                    val ts = announcementTimeMs(item)
                    if (ts > firstOpenMs + 2_000L) {
                        futureItems += item
                    } else if (item.id.isNotBlank()) {
                        seenIds += item.id
                    }
                }
                futureItems.forEach { if (it.id.isNotBlank()) seenIds += it.id }
                prefs.edit()
                    .putLong("v6_first_open_ms", firstOpenMs)
                    .putBoolean("seen_baseline_initialized_v6", true)
                    .putStringSet("seen_announcement_ids", seenIds)
                    .apply()

                if (futureItems.isNotEmpty()) {
                    _launchPopupAnnouncements.value = futureItems
                    _showAnnouncementLaunchDialog.value = true
                } else {
                    _showAnnouncementLaunchDialog.value = false
                }
                return
            }

            val unseen = list.filter { it.id.isNotBlank() && it.id !in seenIds }
            if (unseen.isEmpty()) return

            val toPopup = mutableListOf<CloudAnnouncement>()
            unseen.forEach { item ->
                val ts = announcementTimeMs(item)
                // Historical announcements dated well before v6.0 baseline are silenced without popping
                val isPreV6Historical = ts in 1L until (firstOpenMs - 5_000L)
                if (!isPreV6Historical) {
                    toPopup += item
                }
                seenIds += item.id
            }
            prefs.edit()
                .putLong("v6_first_open_ms", firstOpenMs)
                .putStringSet("seen_announcement_ids", seenIds)
                .apply()

            if (toPopup.isNotEmpty()) {
                _launchPopupAnnouncements.value = toPopup
                _showAnnouncementLaunchDialog.value = true
            }
        }
    }

    fun dismissAnnouncementLaunchDialog() {
        val appCtx = runCatching { getApplication<Application>() }.getOrNull()
        if (appCtx != null) {
            viewModelScope.launch(Dispatchers.IO) {
                synchronized(seenAnnouncementsLock) {
                    val prefs = appCtx.getSharedPreferences("krs_seen_announcements_prefs", android.content.Context.MODE_PRIVATE)
                    val seenIds = (prefs.getStringSet("seen_announcement_ids", emptySet()) ?: emptySet()).toMutableSet()
                    (_launchPopupAnnouncements.value + _announcements.value).forEach {
                        if (it.id.isNotBlank()) seenIds += it.id
                    }
                    prefs.edit()
                        .putBoolean("seen_baseline_initialized_v6", true)
                        .putStringSet("seen_announcement_ids", seenIds)
                        .apply()
                }
            }
        }
        _showAnnouncementLaunchDialog.value = false
    }

    fun openAnnouncementLaunchDialog() {
        _launchPopupAnnouncements.value = _announcements.value
        _showAnnouncementLaunchDialog.value = true
    }

    fun clearAnnouncementActionMessage() {
        _announcementActionMessage.value = null
    }

    fun createAnnouncementAsAdmin(
        title: String,
        message: String,
        priority: String
    ) {
        val cleanTitle = title.trim()
        val cleanMsg = message.trim()
        if (cleanTitle.isBlank() || cleanMsg.isBlank()) {
            _announcementActionMessage.value = "Title and message are required."
            return
        }
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            _isMutatingAnnouncement.value = true
            _announcementActionMessage.value = null
            try {
                val cloudRepo = AdminCloudDatabaseRepository(appCtx)
                val res = cloudRepo.publishAnnouncementAsAdmin(
                    title = cleanTitle,
                    message = cleanMsg,
                    priority = priority.ifBlank { "normal" }
                )
                res.onSuccess {
                    refreshAnnouncements()
                    _announcementActionMessage.value = "Published notice \"$cleanTitle\"."
                }.onFailure { err ->
                    val rawErr = err.localizedMessage ?: err.message ?: "Admin Cloud Sign-In required."
                    _announcementActionMessage.value = "Publish failed: ${BrandSanitizer.sanitizeForUserDisplay(rawErr)}"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _announcementActionMessage.value = "Publish failed: ${BrandSanitizer.sanitizeForUserDisplay(e.localizedMessage ?: "Error")}"
            } finally {
                _isMutatingAnnouncement.value = false
            }
        }
    }

    fun updateAnnouncementAsAdmin(
        announcementId: String,
        title: String,
        message: String,
        priority: String,
        isActive: Boolean
    ) {
        val cleanTitle = title.trim()
        val cleanMsg = message.trim()
        if (announcementId.isBlank() || cleanTitle.isBlank() || cleanMsg.isBlank()) {
            _announcementActionMessage.value = "Title and message are required."
            return
        }
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            _isMutatingAnnouncement.value = true
            _announcementActionMessage.value = null
            try {
                val cloudRepo = AdminCloudDatabaseRepository(appCtx)
                val res = cloudRepo.updateAnnouncementAsAdmin(
                    announcementId = announcementId,
                    title = cleanTitle,
                    message = cleanMsg,
                    priority = priority.ifBlank { "normal" },
                    isActive = isActive
                )
                res.onSuccess {
                    _announcements.value = if (!isActive) {
                        _announcements.value.filterNot { it.id == announcementId }
                    } else {
                        _announcements.value.map { item ->
                            if (item.id == announcementId) {
                                item.copy(
                                    title = cleanTitle,
                                    message = cleanMsg,
                                    priority = priority.ifBlank { "normal" },
                                    isActive = true,
                                    updatedAt = Timestamp.now()
                                )
                            } else {
                                item
                            }
                        }
                    }
                    refreshAnnouncements()
                    _announcementActionMessage.value = if (isActive) {
                        "Updated notice \"$cleanTitle\"."
                    } else {
                        "Archived notice \"$cleanTitle\"."
                    }
                }.onFailure { err ->
                    val rawErr = err.localizedMessage ?: err.message ?: "Admin Cloud Sign-In required."
                    _announcementActionMessage.value = "Update failed: ${BrandSanitizer.sanitizeForUserDisplay(rawErr)}"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _announcementActionMessage.value = "Update failed: ${BrandSanitizer.sanitizeForUserDisplay(e.localizedMessage ?: "Error")}"
            } finally {
                _isMutatingAnnouncement.value = false
            }
        }
    }

    fun deleteAnnouncementAsAdmin(announcement: CloudAnnouncement) {
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            _isDeletingAnnouncement.value = true
            _announcementActionMessage.value = null
            try {
                val cloudRepo = AdminCloudDatabaseRepository(appCtx)
                val res = cloudRepo.deleteAnnouncementAsAdmin(announcement.id)
                res.onSuccess {
                    _announcements.value = _announcements.value.filterNot { it.id == announcement.id }
                    refreshAnnouncements()
                    _announcementActionMessage.value = "Deleted notice \"${announcement.title}\"."
                }.onFailure { err ->
                    val rawErr = err.localizedMessage ?: err.message ?: "Admin Cloud Sign-In required."
                    _announcementActionMessage.value = "Delete failed: ${BrandSanitizer.sanitizeForUserDisplay(rawErr)}"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _announcementActionMessage.value = "Delete failed: ${BrandSanitizer.sanitizeForUserDisplay(e.localizedMessage ?: "Error")}"
            } finally {
                _isDeletingAnnouncement.value = false
            }
        }
    }

    private fun bootstrapAndObserveAppUpdate(application: Application?) {
        if (application == null) return
        val cloudRepo = AdminCloudDatabaseRepository(application.applicationContext)
        appUpdateObserverJob?.cancel()
        appUpdateObserverJob = viewModelScope.launch {
            // Never allow transient offline bootstrap errors to block the real-time update listener
            runCatching { cloudRepo.bootstrapInitialAppUpdateConfigIfNeeded() }
            launch {
                try {
                    cloudRepo.observeUpdatesHistory().collect { history ->
                        _updatesHistory.value = history
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    android.util.Log.w("McxViewModel", "Updates history stream error: ${t.message}")
                }
            }
            try {
                cloudRepo.observeAppUpdateConfig().collect { config ->
                    // CRITICAL: Check PackageManager APK upgrade & Cloud Firestore completion BEFORE
                    // emitting `_appUpdateConfig.value`, so updated users NEVER see a flash popup or notification!
                    handleIncomingAppUpdateConfig(application, config)
                    updateAppConfigState(config)
                    if (resolveActiveIdentity().isAdmin) {
                        loadUpdateDownloadsForAdmin()
                        loadAppInstallationsForAdmin()
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                android.util.Log.w("McxViewModel", "App update stream error: ${t.message}")
            }
        }
    }

    private suspend fun handleIncomingAppUpdateConfig(application: Application, config: CloudAppUpdateConfig?) {
        if (config == null) {
            _showUpdateDialogExplicitly.value = false
            NotificationHelper.cancelAppUpdateNotification(application.applicationContext)
            return
        }
        val identity = resolveActiveIdentity()
        val currentUsername = identity.username.takeIf { it != "guest" }

        // 1. Auto-detect if Android installed an updated APK on top of the app (via PackageInfo.lastUpdateTime)
        detectApkUpgradeFromPackageManager(application, config)

        // 2. Before showing ANY popup or notification, verify against Cloud Firestore in case the user/admin
        //    already completed this release prior to reinstalling the APK.
        if (!isReleaseAlreadyCompleted(application, config, currentUsername)) {
            syncCompletedUpdateStateFromCloud(application, config)
        }

        // Ensure v4.0 release is synced to Firestore if an Admin is verified and DB is still on v3.0
        autoSyncV4ReleaseIfAuthorizedAdmin(application, config)

        val isAvailable = isRemoteUpdateAvailable(
            config = config,
            currentUsername = currentUsername,
            downloadedReleaseKey = _downloadedUpdateKey.value,
            completedVersionCode = _completedUpdateVersionCode.value,
            completedReleaseKeys = _completedReleaseKeys.value,
            completedVersionName = _completedUpdateVersionName.value
        )
        AppCrashlyticsManager.logUpdateCheck(
            currentVersionCode = effectiveInstalledVersionCode(application, currentUsername),
            currentVersionName = effectiveInstalledVersionName(application, currentUsername),
            targetVersionCode = config.latestVersionCode,
            targetVersionName = config.latestVersionName,
            isForceUpdate = config.isForceUpdate,
            isAvailable = isAvailable,
            username = currentUsername
        )

        if (!isAvailable) {
            _showUpdateDialogExplicitly.value = false
            NotificationHelper.cancelAppUpdateNotification(application.applicationContext)
            return
        }

        val key = config.releaseKey()
        if (key != lastSeenReleaseKey) {
            lastSeenReleaseKey = key
            _updateDismissedForSession.value = false
            _showUpdateDialogExplicitly.value = true
        }

        val persistedLastNotified = loadLastNotifiedReleaseKey(application)
        if (key != lastNotifiedUpdateReleaseKey && key != persistedLastNotified) {
            saveLastNotifiedReleaseKey(application, key)
            _updateDismissedForSession.value = false
            NotificationHelper.sendAppUpdateNotification(
                context = application.applicationContext,
                versionName = config.latestVersionName,
                versionCode = config.latestVersionCode,
                releaseNotes = config.releaseNotes
            )
        }
    }

    fun onAppForegrounded() {
        val now = System.currentTimeMillis()
        if (now - lastForegroundHandledMs < 8_000L) return
        lastForegroundHandledMs = now

        val app = getApplication<Application>()
        val activeIdentity = resolveActiveIdentity()
        if (activeIdentity.username != "guest") {
            if (com.example.util.UserAccountManager.isUserLocallyBlockedAsDeleted(
                    activeIdentity.username,
                    activeIdentity.email
                )
            ) {
                com.example.util.UserAccountManager.enforceDeletedUserRevocation(
                    activeIdentity.username,
                    activeIdentity.email
                )
                return
            }
            viewModelScope.launch {
                if (com.example.util.UserAccountManager.checkAccountDeletedInCloud(
                        app.applicationContext,
                        activeIdentity.username,
                        activeIdentity.email
                    )
                ) {
                    return@launch
                }
                com.example.util.UserAccountManager.syncAllAccountsToCloudNow(force = false)
                reportUserAppVersion(app, force = false)
            }
        }
        checkPackageStampAndForceReportIfUpdated(app)
        if (announcementsJob?.isActive != true) {
            bootstrapAndObserveAnnouncements(app)
        } else {
            refreshAnnouncements()
        }
        if (appUpdateObserverJob?.isActive != true) {
            bootstrapAndObserveAppUpdate(app)
        }
        startAdminCloudRealtimeSync(forceRestart = false)
        val repo = AdminCloudDatabaseRepository(app.applicationContext)
        if (activeIdentity.isAdmin || repo.hasVerifiedCloudAdminAuth()) {
            loadCloudUserAccountsForAdmin()
            loadAppInstallationsForAdmin()
            loadUpdateDownloadsForAdmin()
            loadLoginEventsForAdmin()
        }
        if (now - lastForegroundUpdateCheckMs < 15_000L) return
        lastForegroundUpdateCheckMs = now
        checkForAppUpdate(manualTrigger = false)
    }

    fun checkForAppUpdate(manualTrigger: Boolean = true) {
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            if (manualTrigger) {
                _isCheckingForUpdate.value = true
                _updateCheckMessage.value = null
            }
            try {
                val cloudRepo = AdminCloudDatabaseRepository(appCtx)
                runCatching {
                    cloudRepo.listUpdatesHistory().onSuccess { list ->
                        _updatesHistory.value = list
                    }
                }
                val res = cloudRepo.getAppUpdateConfig()
                res.onSuccess { cfg ->
                    // Resolve completion state BEFORE emitting _appUpdateConfig to avoid any popup flash
                    handleIncomingAppUpdateConfig(appCtx, cfg)
                    updateAppConfigState(cfg)
                    val identity = resolveActiveIdentity()
                    val currentUsername = identity.username.takeIf { it != "guest" }
                    val isAvailable = isRemoteUpdateAvailable(
                        config = cfg,
                        currentUsername = currentUsername,
                        downloadedReleaseKey = _downloadedUpdateKey.value,
                        completedVersionCode = _completedUpdateVersionCode.value,
                        completedReleaseKeys = _completedReleaseKeys.value,
                        completedVersionName = _completedUpdateVersionName.value
                    )
                    if (isAvailable && cfg != null) {
                        _updateCheckMessage.value = "Update v${cfg.latestVersionName} (Build ${cfg.latestVersionCode}) is available!"
                        if (manualTrigger) {
                            _updateDismissedForSession.value = false
                            _showUpdateDialogExplicitly.value = true
                        }
                    } else {
                        _showUpdateDialogExplicitly.value = false
                        if (manualTrigger) {
                            val installedName = effectiveInstalledVersionName(appCtx, currentUsername)
                            val installedCode = effectiveInstalledVersionCode(appCtx, currentUsername)
                            _updateCheckMessage.value = "You're up to date (v$installedName • Build $installedCode). No update needed until a new version is released."
                        }
                    }
                }.onFailure { err ->
                    if (manualTrigger) {
                        _updateCheckMessage.value = "Unable to check updates: ${err.localizedMessage ?: "Network unavailable"}"
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (manualTrigger) {
                    _updateCheckMessage.value = "Unable to check updates: ${e.localizedMessage ?: "Error"}"
                }
            } finally {
                if (manualTrigger) {
                    _isCheckingForUpdate.value = false
                }
            }
        }
    }

    fun openUpdateDialog(isPreview: Boolean = false) {
        _updateDismissedForSession.value = false
        _isPreviewingUpdateDialog.value = isPreview
        _showUpdateDialogExplicitly.value = true
    }

    fun dismissUpdateDialog() {
        _isPreviewingUpdateDialog.value = false
        _showUpdateDialogExplicitly.value = false
        _updateDismissedForSession.value = true
    }

    /**
     * Called when ANY person (regular user OR Admin) downloads/installs an OTA update.
     * 1. Synchronously commits releaseKey + completedVersionCode + completedVersionName locally
     *    and cancels notification 9998 so the update popup, banner, notification, and Settings
     *    buttons NEVER ask them again until Admin releases a NEW version.
     * 2. Writes BOTH `/update_downloads/{user}_v{code}` AND `/app_installations/{user}` in Cloud Firestore
     *    (including canonical Admin handle mirror for Admins) on an application-scoped IO coroutine.
     * 3. Immediately updates the in-app Admin lists so Admins who installed the update appear right away.
     */
    fun recordUserUpdateDownload(config: CloudAppUpdateConfig, downloadMethod: String) {
        val app = getApplication<Application>()
        val identity = resolveActiveIdentity()
        if (identity.username != "guest" &&
            com.example.util.UserAccountManager.isUserLocallyBlockedAsDeleted(identity.username, identity.email)
        ) {
            return
        }
        val key = config.releaseKey()
        val effectiveCode = maxOf(BuildConfig.VERSION_CODE.toLong(), config.latestVersionCode)
        val effectiveName = config.latestVersionName.ifBlank { BuildConfig.VERSION_NAME }
        val model = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim().ifBlank { "Android" }
        val canonicalAdminHandle = resolveCanonicalAdminHandle(identity)

        hasCompletedInitialCloudUpdateSync = true
        AppCrashlyticsManager.log("ForceUpdate: recordUserUpdateDownload user=${identity.username}, ver=$effectiveName, method=$downloadMethod")
        AppCrashlyticsManager.setCustomKey("last_completed_update_user", identity.username)
        AppCrashlyticsManager.setCustomKey("last_completed_update_version", effectiveName)
        AppCrashlyticsManager.setCustomKey("last_completed_update_code", effectiveCode)

        // 1. Synchronous local persistence + cancel status-bar update notification immediately
        persistCompletedUpdateLocally(
            application = app,
            username = identity.username,
            releaseKey = key,
            versionCode = effectiveCode,
            versionName = effectiveName
        )
        saveLastNotifiedReleaseKey(app, key)
        NotificationHelper.cancelAppUpdateNotification(app.applicationContext)
        com.example.util.AppUpdateInstaller.resetState()
        _isPreviewingUpdateDialog.value = false
        _showUpdateDialogExplicitly.value = false
        _updateDismissedForSession.value = true
        _updateCheckMessage.value = "Update v$effectiveName (Build $effectiveCode) completed. You won't be asked again until a new version is released."

        // 2. Optimistically reflect this user/admin in the in-app Admin lists immediately
        val normalizedMethod = when {
            downloadMethod.equals("browser", ignoreCase = true) -> "browser"
            downloadMethod.equals("manual", ignoreCase = true) -> "manual"
            else -> "in_app"
        }
        val nowTs = Timestamp.now()
        val optimisticDownload = CloudUpdateDownload(
            id = "${AdminCloudDatabaseRepository.normalizeAccountId(identity.username)}_v$effectiveCode",
            username = identity.username,
            name = identity.name,
            email = identity.email,
            isAdmin = identity.isAdmin,
            role = identity.role,
            versionCode = effectiveCode,
            versionName = effectiveName,
            releaseKey = key,
            deviceModel = model,
            downloadMethod = normalizedMethod,
            downloadedAt = nowTs
        )
        _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, listOf(optimisticDownload))
        val optimisticInstall = CloudAppInstallation(
            id = AdminCloudDatabaseRepository.normalizeAccountId(identity.username),
            username = identity.username,
            name = identity.name,
            email = identity.email,
            isAdmin = identity.isAdmin,
            role = identity.role,
            versionCode = effectiveCode,
            versionName = effectiveName,
            deviceModel = model,
            updatedAt = nowTs
        )
        _appInstallations.value = mergeAppInstallations(_appInstallations.value, listOf(optimisticInstall))

        // 3. Durable Cloud Firestore writes on application-level IO scope (survives Activity/VM destruction)
        updateTrackingScope.launch {
            if (identity.username != "guest" &&
                com.example.util.UserAccountManager.checkAccountDeletedInCloud(
                    app.applicationContext,
                    identity.username,
                    identity.email
                )
            ) {
                return@launch
            }
            val repo = AdminCloudDatabaseRepository(app.applicationContext)
            runCatching {
                repo.recordUpdateDownload(
                    username = identity.username,
                    name = identity.name,
                    email = identity.email,
                    versionCode = effectiveCode,
                    versionName = effectiveName,
                    releaseKey = key,
                    deviceModel = model,
                    downloadMethod = downloadMethod,
                    isAdmin = identity.isAdmin,
                    role = identity.role
                )
            }
            runCatching {
                repo.reportAppInstallation(
                    username = identity.username,
                    versionCode = effectiveCode,
                    versionName = effectiveName,
                    deviceModel = model,
                    name = identity.name,
                    email = identity.email,
                    isAdmin = identity.isAdmin,
                    role = identity.role
                )
            }
            val activeLocalUser = com.example.util.UserAccountManager.currentUser.value
            if (activeLocalUser != null && activeLocalUser.username.isNotBlank()) {
                runCatching {
                    repo.saveUserAccount(
                        username = activeLocalUser.username,
                        name = activeLocalUser.name,
                        city = activeLocalUser.city,
                        role = activeLocalUser.role,
                        isDarkMode = activeLocalUser.isDarkMode,
                        isAppLockEnabled = activeLocalUser.isAppLockEnabled,
                        isBiometricEnabled = activeLocalUser.isBiometricEnabled,
                        email = activeLocalUser.email,
                        phone = activeLocalUser.phone,
                        pin4Digit = activeLocalUser.pin4Digit
                    )
                }
            }
            // Mirror to canonical Admin handle (kmjashwanth01 / krsmcxofficial / ks95025) if different
            if (!canonicalAdminHandle.isNullOrBlank() &&
                AdminCloudDatabaseRepository.normalizeAccountId(identity.username) != AdminCloudDatabaseRepository.normalizeAccountId(canonicalAdminHandle)
            ) {
                runCatching {
                    repo.recordUpdateDownload(
                        username = canonicalAdminHandle,
                        name = identity.name,
                        email = identity.email,
                        versionCode = effectiveCode,
                        versionName = effectiveName,
                        releaseKey = key,
                        deviceModel = model,
                        downloadMethod = downloadMethod,
                        isAdmin = true,
                        role = "Admin"
                    )
                }
                runCatching {
                    repo.reportAppInstallation(
                        username = canonicalAdminHandle,
                        versionCode = effectiveCode,
                        versionName = effectiveName,
                        deviceModel = model,
                        name = identity.name,
                        email = identity.email,
                        isAdmin = true,
                        role = "Admin"
                    )
                }
            }
            if (identity.isAdmin) {
                val targetCode = maxOf(effectiveCode, _appUpdateConfig.value?.latestVersionCode ?: effectiveCode)
                runCatching {
                    repo.fetchKnownAdminsUpdateStatus(targetCode).onSuccess { (adminDls, adminInsts) ->
                        _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, adminDls)
                        _appInstallations.value = mergeAppInstallations(_appInstallations.value, adminInsts)
                    }
                }
                if (repo.hasVerifiedCloudAdminAuth()) {
                    runCatching {
                        repo.listUpdateDownloadsForAdmin().onSuccess { list ->
                            if (list.isNotEmpty()) _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, list)
                        }
                    }
                    runCatching {
                        repo.listAppInstallationsForAdmin().onSuccess { list ->
                            if (list.isNotEmpty()) _appInstallations.value = mergeAppInstallations(_appInstallations.value, list)
                        }
                    }
                }
            }
        }
    }

    private fun mergeUpdateDownloads(
        current: List<CloudUpdateDownload>,
        incoming: List<CloudUpdateDownload>,
        preferIncoming: Boolean = false
    ): List<CloudUpdateDownload> {
        val byKey = linkedMapOf<String, CloudUpdateDownload>()
        for (item in current) {
            if (isBlockedDeletedHandle(item.username, item.email)) continue
            val normUser = item.username.trim().removePrefix("@").lowercase()
            val k = "${normUser}_v${item.versionCode}"
            byKey[k] = item
        }
        for (item in incoming) {
            if (isBlockedDeletedHandle(item.username, item.email)) continue
            val normUser = item.username.trim().removePrefix("@").lowercase()
            val k = "${normUser}_v${item.versionCode}"
            val prev = byKey[k]
            if (prev == null) {
                byKey[k] = item
            } else {
                val prevTime = prev.downloadedAt?.toDate()?.time ?: 0L
                val newTime = item.downloadedAt?.toDate()?.time ?: 0L
                val best = if (preferIncoming && newTime > 0L) {
                    item
                } else if (newTime >= prevTime) {
                    item
                } else {
                    prev
                }
                byKey[k] = best.copy(
                    isAdmin = prev.isAdminDownload() || item.isAdminDownload(),
                    role = if (prev.isAdminDownload() || item.isAdminDownload()) "Admin" else best.role,
                    email = best.email.ifBlank { prev.email.ifBlank { item.email } },
                    name = best.name.ifBlank { prev.name.ifBlank { item.name } }
                )
            }
        }
        return byKey.values.sortedByDescending { it.downloadedAt?.toDate()?.time ?: 0L }
    }

    private fun mergeAppInstallations(
        current: List<CloudAppInstallation>,
        incoming: List<CloudAppInstallation>,
        preferIncoming: Boolean = false
    ): List<CloudAppInstallation> {
        val byUser = linkedMapOf<String, CloudAppInstallation>()
        for (item in current) {
            if (isBlockedDeletedHandle(item.username, item.email)) continue
            val k = item.username.trim().removePrefix("@").lowercase()
            byUser[k] = item
        }
        for (item in incoming) {
            if (isBlockedDeletedHandle(item.username, item.email)) continue
            val k = item.username.trim().removePrefix("@").lowercase()
            val prev = byUser[k]
            if (prev == null) {
                byUser[k] = item
            } else {
                val prevTime = prev.updatedAt?.toDate()?.time ?: 0L
                val newTime = item.updatedAt?.toDate()?.time ?: 0L
                val best = when {
                    preferIncoming && item.versionCode >= prev.versionCode && newTime > 0L -> item
                    item.versionCode > prev.versionCode -> item
                    item.versionCode == prev.versionCode && newTime >= prevTime -> item
                    else -> prev
                }
                byUser[k] = best.copy(
                    isAdmin = prev.isAdminInstallation() || item.isAdminInstallation(),
                    role = if (prev.isAdminInstallation() || item.isAdminInstallation()) "Admin" else best.role,
                    email = best.email.ifBlank { prev.email.ifBlank { item.email } },
                    name = best.name.ifBlank { prev.name.ifBlank { item.name } }
                )
            }
        }
        return byUser.values.sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
    }

    private fun mergeCloudUserAccounts(
        current: List<CloudUserAccount>,
        incoming: List<CloudUserAccount>
    ): List<CloudUserAccount> {
        val byUser = linkedMapOf<String, CloudUserAccount>()
        for (item in current) {
            if (isBlockedDeletedHandle(item.username, item.email)) continue
            val k = item.username.trim().removePrefix("@").lowercase().ifBlank { item.id.lowercase() }
            if (k.isNotBlank()) byUser[k] = item
        }
        for (item in incoming) {
            if (isBlockedDeletedHandle(item.username, item.email)) continue
            val k = item.username.trim().removePrefix("@").lowercase().ifBlank { item.id.lowercase() }
            if (k.isBlank()) continue
            val prev = byUser[k]
            if (prev == null) {
                byUser[k] = item
            } else {
                val prevTime = prev.updatedAt?.toDate()?.time ?: prev.createdAt?.toDate()?.time ?: 0L
                val newTime = item.updatedAt?.toDate()?.time ?: item.createdAt?.toDate()?.time ?: 0L
                val newer = if (newTime >= prevTime) item else prev
                val older = if (newer === item) prev else item
                byUser[k] = newer.copy(
                    name = newer.name.ifBlank { older.name },
                    email = newer.email.ifBlank { older.email },
                    phone = newer.phone.ifBlank { older.phone },
                    city = newer.city.ifBlank { older.city },
                    role = newer.role.ifBlank { older.role },
                    createdAt = newer.createdAt ?: older.createdAt,
                    updatedAt = newer.updatedAt ?: older.updatedAt
                )
            }
        }
        return byUser.values.sortedByDescending { it.updatedAt?.toDate()?.time ?: it.createdAt?.toDate()?.time ?: 0L }
    }

    private fun mergeLoginEvents(
        current: List<CloudLoginEvent>,
        incoming: List<CloudLoginEvent>
    ): List<CloudLoginEvent> {
        val byKey = linkedMapOf<String, CloudLoginEvent>()
        for (item in current) {
            if (isBlockedDeletedHandle(item.username) || isBlockedDeletedHandle(item.userId)) continue
            val k = item.id.ifBlank { "${item.username.lowercase()}_${item.createdAt?.toDate()?.time ?: 0L}" }
            byKey[k] = item
        }
        for (item in incoming) {
            if (isBlockedDeletedHandle(item.username) || isBlockedDeletedHandle(item.userId)) continue
            val k = item.id.ifBlank { "${item.username.lowercase()}_${item.createdAt?.toDate()?.time ?: 0L}" }
            byKey[k] = item
        }
        return byKey.values.sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
    }

    private fun collectKnownUsernamesForFallback(): List<String> {
        return (
            com.example.util.UserAccountManager.allAccounts.value.map { it.username } +
                _cloudUserAccounts.value.map { it.username } +
                _appInstallations.value.map { it.username } +
                _updateDownloads.value.map { it.username } +
                _loginEvents.value.map { it.username } +
                AdminCloudDatabaseRepository.ADMIN_USERNAMES
            )
            .map { it.trim().removePrefix("@") }
            .filter {
                it.isNotBlank() &&
                    !it.equals("guest", ignoreCase = true) &&
                    !isBlockedDeletedHandle(it)
            }
            .distinctBy { it.lowercase() }
    }

    fun loadAppInstallationsForAdmin() {
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            val repo = AdminCloudDatabaseRepository(appCtx)
            if (!resolveActiveIdentity().isAdmin && !repo.hasVerifiedCloudAdminAuth()) {
                clearAdminOnlyData()
                return@launch
            }
            val targetCode = maxOf(
                BuildConfig.VERSION_CODE.toLong(),
                _appUpdateConfig.value?.latestVersionCode ?: BuildConfig.VERSION_CODE.toLong()
            )
            // Always fetch the 3 authorized Admins via per-doc get (works even before Google re-verify)
            runCatching {
                repo.fetchKnownAdminsUpdateStatus(targetCode).onSuccess { (adminDls, adminInsts) ->
                    if (adminInsts.isNotEmpty()) {
                        _appInstallations.value = mergeAppInstallations(_appInstallations.value, adminInsts, preferIncoming = true)
                    }
                    if (adminDls.isNotEmpty()) {
                        _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, adminDls, preferIncoming = true)
                    }
                }
            }
            if (repo.hasVerifiedCloudAdminAuth()) {
                refreshDeletedHandlesCacheFromCloud(repo)
                startAdminCloudRealtimeSync()
                // Fetch the complete collection of all users + admins when verified Google Admin session is active
                runCatching {
                    repo.listAppInstallationsForAdmin()
                        .onSuccess { list ->
                            _appInstallations.value = mergeAppInstallations(emptyList(), list, preferIncoming = true)
                        }
                }
                runCatching {
                    repo.listUpdateDownloadsForAdmin()
                        .onSuccess { list ->
                            _updateDownloads.value = mergeUpdateDownloads(emptyList(), list, preferIncoming = true)
                        }
                }
                runCatching {
                    repo.listAllUserAccountsForAdmin().onSuccess { list ->
                        _cloudUserAccounts.value = mergeCloudUserAccounts(emptyList(), list)
                    }
                }
                runCatching {
                    repo.listLoginEventsForAdmin().onSuccess { list ->
                        _loginEvents.value = mergeLoginEvents(emptyList(), list)
                    }
                }
            } else {
                // Per-doc GET fallback (allowed by rules) until Admin signs in with Google Cloud Auth
                val knownUsernames = collectKnownUsernamesForFallback()
                runCatching {
                    repo.fetchKnownAccountsViaGet(knownUsernames).onSuccess { list ->
                        if (list.isNotEmpty()) {
                            _cloudUserAccounts.value = mergeCloudUserAccounts(_cloudUserAccounts.value, list)
                        }
                    }
                }
                runCatching {
                    val fetchedInstalls = mutableListOf<CloudAppInstallation>()
                    val fetchedDownloads = mutableListOf<CloudUpdateDownload>()
                    for (un in knownUsernames) {
                        val inst = runCatching { repo.getUserAppInstallation(un).getOrNull() }.getOrNull()
                        if (inst != null) fetchedInstalls.add(inst)
                        val dl = runCatching { repo.getUserCompletedUpdateDownload(un, targetCode).getOrNull() }.getOrNull()
                        if (dl != null) fetchedDownloads.add(dl)
                    }
                    if (fetchedInstalls.isNotEmpty()) {
                        _appInstallations.value = mergeAppInstallations(_appInstallations.value, fetchedInstalls, preferIncoming = true)
                    }
                    if (fetchedDownloads.isNotEmpty()) {
                        _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, fetchedDownloads, preferIncoming = true)
                    }
                }
            }
        }
    }

    fun loadCloudUserAccountsForAdmin() {
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            val repo = AdminCloudDatabaseRepository(appCtx)
            if (!resolveActiveIdentity().isAdmin && !repo.hasVerifiedCloudAdminAuth()) {
                clearAdminOnlyData()
                return@launch
            }
            val targetCode = maxOf(
                BuildConfig.VERSION_CODE.toLong(),
                _appUpdateConfig.value?.latestVersionCode ?: BuildConfig.VERSION_CODE.toLong()
            )
            runCatching {
                repo.fetchKnownAdminsUpdateStatus(targetCode).onSuccess { (adminDls, adminInsts) ->
                    if (adminInsts.isNotEmpty()) {
                        _appInstallations.value = mergeAppInstallations(_appInstallations.value, adminInsts, preferIncoming = true)
                    }
                    if (adminDls.isNotEmpty()) {
                        _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, adminDls, preferIncoming = true)
                    }
                }
            }
            if (repo.hasVerifiedCloudAdminAuth()) {
                refreshDeletedHandlesCacheFromCloud(repo)
                startAdminCloudRealtimeSync()
                runCatching {
                    repo.listAllUserAccountsForAdmin().onSuccess { list ->
                        _cloudUserAccounts.value = mergeCloudUserAccounts(emptyList(), list)
                    }
                }
                runCatching {
                    repo.listAppInstallationsForAdmin().onSuccess { list ->
                        _appInstallations.value = mergeAppInstallations(emptyList(), list, preferIncoming = true)
                    }
                }
                runCatching {
                    repo.listUpdateDownloadsForAdmin().onSuccess { list ->
                        _updateDownloads.value = mergeUpdateDownloads(emptyList(), list, preferIncoming = true)
                    }
                }
                runCatching {
                    repo.listLoginEventsForAdmin().onSuccess { list ->
                        _loginEvents.value = mergeLoginEvents(emptyList(), list)
                    }
                }
            } else {
                val knownUsernames = collectKnownUsernamesForFallback()
                runCatching {
                    repo.fetchKnownAccountsViaGet(knownUsernames).onSuccess { list ->
                        if (list.isNotEmpty()) {
                            _cloudUserAccounts.value = mergeCloudUserAccounts(_cloudUserAccounts.value, list)
                        }
                    }
                }
                runCatching {
                    val fetchedInstalls = mutableListOf<CloudAppInstallation>()
                    val fetchedDownloads = mutableListOf<CloudUpdateDownload>()
                    for (un in knownUsernames) {
                        val inst = runCatching { repo.getUserAppInstallation(un).getOrNull() }.getOrNull()
                        if (inst != null) fetchedInstalls.add(inst)
                        val dl = runCatching { repo.getUserCompletedUpdateDownload(un, targetCode).getOrNull() }.getOrNull()
                        if (dl != null) fetchedDownloads.add(dl)
                    }
                    if (fetchedInstalls.isNotEmpty()) {
                        _appInstallations.value = mergeAppInstallations(_appInstallations.value, fetchedInstalls, preferIncoming = true)
                    }
                    if (fetchedDownloads.isNotEmpty()) {
                        _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, fetchedDownloads, preferIncoming = true)
                    }
                }
            }
        }
    }

    fun loadLoginEventsForAdmin() {
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            val repo = AdminCloudDatabaseRepository(appCtx)
            if (!resolveActiveIdentity().isAdmin && !repo.hasVerifiedCloudAdminAuth()) {
                clearAdminOnlyData()
                return@launch
            }
            if (repo.hasVerifiedCloudAdminAuth()) {
                startAdminCloudRealtimeSync()
                runCatching {
                    repo.listLoginEventsForAdmin().onSuccess { list ->
                        _loginEvents.value = mergeLoginEvents(emptyList(), list)
                    }
                }
            }
        }
    }

    fun recordAppOpen() {
        val now = System.currentTimeMillis()
        if (now - lastAppOpenRecordedMs < 8_000L) return
        lastAppOpenRecordedMs = now
        val appCtx = getApplication<Application>()
        val identity = resolveActiveIdentity()
        if (identity.username != "guest" &&
            com.example.util.UserAccountManager.isUserLocallyBlockedAsDeleted(identity.username, identity.email)
        ) {
            com.example.util.UserAccountManager.enforceDeletedUserRevocation(identity.username, identity.email)
            return
        }
        com.example.util.UserAccountManager.recordAppOpen(appCtx)
        reportUserAppVersion(appCtx, force = false)
    }

    fun deleteUserAccountAsAdmin(
        username: String,
        pin: String,
        onResult: (Boolean, String) -> Unit
    ) {
        if (!com.example.util.AdminSecurityHelper.verifyAdminDeletionPin(pin)) {
            onResult(false, "Incorrect PIN code. Access denied.")
            return
        }
        val appCtx = getApplication<Application>()
        val repo = AdminCloudDatabaseRepository(appCtx)
        if (!repo.hasVerifiedCloudAdminAuth()) {
            onResult(false, "Verify your Admin Cloud Google account first to permanently delete users.")
            return
        }
        val cleanTarget = username.trim().removePrefix("@").lowercase()
        val normalizedTarget = AdminCloudDatabaseRepository.normalizeAccountId(username)

        fun matchesHandle(u: String?, uid: String? = null, docId: String? = null): Boolean {
            val cu = u.orEmpty().trim().removePrefix("@").lowercase()
            val nu = AdminCloudDatabaseRepository.normalizeAccountId(u.orEmpty())
            val cuid = uid.orEmpty().trim().lowercase()
            val cid = docId.orEmpty().trim().lowercase()
            return cu == cleanTarget ||
                nu == normalizedTarget ||
                (cuid.isNotBlank() && (cuid == cleanTarget || AdminCloudDatabaseRepository.normalizeAccountId(cuid) == normalizedTarget)) ||
                (cid.isNotBlank() && (cid == cleanTarget || AdminCloudDatabaseRepository.normalizeAccountId(cid) == normalizedTarget))
        }

        val collectedEmails = linkedSetOf<String>()
        val extraIds = linkedSetOf<String>()
        _cloudUserAccounts.value.filter { matchesHandle(it.username, it.userId, it.id) }.forEach {
            if (it.email.isNotBlank()) collectedEmails.add(it.email.trim().lowercase())
            if (it.id.isNotBlank()) extraIds.add(it.id)
            if (it.userId.isNotBlank()) extraIds.add(it.userId)
            if (it.username.isNotBlank()) extraIds.add(it.username)
        }
        _appInstallations.value.filter { matchesHandle(it.username, docId = it.id) }.forEach {
            if (it.email.isNotBlank()) collectedEmails.add(it.email.trim().lowercase())
            if (it.id.isNotBlank()) extraIds.add(it.id)
        }
        _updateDownloads.value.filter { matchesHandle(it.username, docId = it.id) }.forEach {
            if (it.email.isNotBlank()) collectedEmails.add(it.email.trim().lowercase())
        }
        _loginEvents.value.filter { matchesHandle(it.username, it.userId) }.forEach {
            if (it.userId.isNotBlank()) extraIds.add(it.userId)
        }
        com.example.util.UserAccountManager.allAccounts.value
            .filter { matchesHandle(it.username, docId = it.id) }
            .forEach {
                if (it.email.isNotBlank()) collectedEmails.add(it.email.trim().lowercase())
                if (it.id.isNotBlank() && it.id != "user_device_owner") extraIds.add(it.id)
            }
        val matchedEmail = collectedEmails.firstOrNull().orEmpty()
        val isProtectedTarget = AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail(username, matchedEmail) ||
            collectedEmails.any { AdminCloudDatabaseRepository.isAuthorizedAdminEmail(it) } ||
            (normalizedTarget == "jashwanth" && (matchedEmail.isBlank() || AdminCloudDatabaseRepository.isAuthorizedAdminEmail(matchedEmail)))
        if (isProtectedTarget) {
            onResult(false, "Admin account '@$username' is protected and cannot be deleted.")
            return
        }

        viewModelScope.launch {
            try {
                // 1. Delete from Cloud Firestore AND write /deleted_users tombstone FIRST so the user never returns
                val cloudRes = repo.deleteUserAccountFromDatabase(
                    targetUsername = username,
                    targetEmail = matchedEmail,
                    extraIds = extraIds
                )
                if (cloudRes.isFailure) {
                    val err = cloudRes.exceptionOrNull()
                    val msg = BrandSanitizer.sanitizeForUserDisplay(
                        err?.localizedMessage ?: err?.message ?: "Cloud database deletion failed."
                    )
                    loadCloudUserAccountsForAdmin()
                    onResult(false, "Delete failed: $msg")
                    return@launch
                }

                // 2. Cache all deleted handles + enforce local blocklist + remove local record/.txt
                if (normalizedTarget.isNotBlank()) deletedHandlesCache.add(normalizedTarget)
                if (cleanTarget.isNotBlank()) deletedHandlesCache.add(cleanTarget)
                extraIds.forEach { idVal ->
                    val raw = idVal.trim().removePrefix("@").lowercase()
                    val norm = AdminCloudDatabaseRepository.normalizeAccountId(idVal)
                    if (raw.isNotBlank() && raw != "trader") deletedHandlesCache.add(raw)
                    if (norm.isNotBlank() && norm != "trader") deletedHandlesCache.add(norm)
                }
                com.example.util.UserAccountManager.markUserLocallyDeleted(username, matchedEmail)
                collectedEmails.forEach { em ->
                    com.example.util.UserAccountManager.markUserLocallyDeleted(username, em)
                }
                extraIds.forEach { idVal ->
                    com.example.util.UserAccountManager.markUserLocallyDeleted(idVal, matchedEmail)
                }
                com.example.util.UserAccountManager.deleteUserAccountPermanently(username)

                _cloudUserAccounts.value = _cloudUserAccounts.value.filterNot {
                    isBlockedDeletedHandle(it.username, it.email) ||
                        isBlockedDeletedHandle(it.userId, it.email) ||
                        isBlockedDeletedHandle(it.id, it.email) ||
                        matchesHandle(it.username, it.userId, it.id) ||
                        (matchedEmail.isNotBlank() && it.email.equals(matchedEmail, ignoreCase = true))
                }
                _appInstallations.value = _appInstallations.value.filterNot {
                    isBlockedDeletedHandle(it.username, it.email) ||
                        isBlockedDeletedHandle(it.id, it.email) ||
                        matchesHandle(it.username, docId = it.id) ||
                        (matchedEmail.isNotBlank() && it.email.equals(matchedEmail, ignoreCase = true))
                }
                _updateDownloads.value = _updateDownloads.value.filterNot {
                    isBlockedDeletedHandle(it.username, it.email) ||
                        matchesHandle(it.username, docId = it.id) ||
                        (matchedEmail.isNotBlank() && it.email.equals(matchedEmail, ignoreCase = true))
                }
                _loginEvents.value = _loginEvents.value.filterNot {
                    isBlockedDeletedHandle(it.username) ||
                        isBlockedDeletedHandle(it.userId) ||
                        matchesHandle(it.username, it.userId)
                }

                // 3. Refresh admin lists to confirm permanent removal
                loadCloudUserAccountsForAdmin()
                loadAppInstallationsForAdmin()
                loadUpdateDownloadsForAdmin()
                loadLoginEventsForAdmin()
                onResult(true, "Account '@$username' permanently deleted from app and database.")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                loadCloudUserAccountsForAdmin()
                onResult(false, "Delete failed: ${BrandSanitizer.sanitizeForUserDisplay(e.localizedMessage ?: "Error")}")
            }
        }
    }

    fun loadUpdateDownloadsForAdmin() {
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            val repo = AdminCloudDatabaseRepository(appCtx)
            if (!resolveActiveIdentity().isAdmin && !repo.hasVerifiedCloudAdminAuth()) {
                clearAdminOnlyData()
                return@launch
            }
            val targetCode = maxOf(
                BuildConfig.VERSION_CODE.toLong(),
                _appUpdateConfig.value?.latestVersionCode ?: BuildConfig.VERSION_CODE.toLong()
            )
            // Always fetch the 3 authorized Admins via per-doc get (works even before Google re-verify)
            runCatching {
                repo.fetchKnownAdminsUpdateStatus(targetCode).onSuccess { (adminDls, adminInsts) ->
                    if (adminDls.isNotEmpty()) {
                        _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, adminDls, preferIncoming = true)
                    }
                    if (adminInsts.isNotEmpty()) {
                        _appInstallations.value = mergeAppInstallations(_appInstallations.value, adminInsts, preferIncoming = true)
                    }
                }
            }
            // Also fetch the complete collection of all users + admins ONLY when Google Admin session is active
            if (repo.hasVerifiedCloudAdminAuth()) {
                startAdminCloudRealtimeSync()
                runCatching {
                    repo.listUpdateDownloadsForAdmin()
                        .onSuccess { list ->
                            _updateDownloads.value = mergeUpdateDownloads(emptyList(), list, preferIncoming = true)
                        }
                }
            } else {
                val knownUsernames = collectKnownUsernamesForFallback()
                runCatching {
                    val fetchedDls = mutableListOf<CloudUpdateDownload>()
                    for (un in knownUsernames) {
                        val dl = runCatching { repo.getUserCompletedUpdateDownload(un, targetCode).getOrNull() }.getOrNull()
                        if (dl != null) fetchedDls.add(dl)
                    }
                    if (fetchedDls.isNotEmpty()) {
                        _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, fetchedDls, preferIncoming = true)
                    }
                }
            }
        }
    }

    fun publishAppUpdateAsAdmin(
        latestVersionCode: Long,
        latestVersionName: String,
        apkDownloadUrl: String,
        releaseNotes: String,
        isForceUpdate: Boolean,
        isUpdateEnabled: Boolean,
        targetUsername: String = "",
        alsoBroadcastAnnouncement: Boolean = true
    ) {
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            _isPublishingUpdate.value = true
            _updatePublishMessage.value = null
            try {
                val cloudRepo = AdminCloudDatabaseRepository(appCtx)
                val cleanTarget = targetUsername.trim().removePrefix("@")
                val res = cloudRepo.publishAppUpdateAsAdmin(
                    latestVersionCode = latestVersionCode,
                    latestVersionName = latestVersionName,
                    apkDownloadUrl = apkDownloadUrl,
                    releaseNotes = releaseNotes,
                    isForceUpdate = isForceUpdate,
                    isUpdateEnabled = isUpdateEnabled,
                    targetUsername = cleanTarget
                )
                res.onSuccess {
                    val prefs = getDownloadedUpdatePrefs(appCtx)
                    prefs?.edit()?.apply {
                        remove("downloaded_release_device")
                        remove("completed_version_code_device")
                        remove("completed_version_name_device")
                        remove("completed_release_keys_all")
                        commit()
                    }
                    com.example.util.AppUpdateInstaller.resetState()
                    _downloadedUpdateKey.value = null
                    _completedReleaseKeys.value = emptySet()
                    _completedUpdateVersionCode.value = BuildConfig.VERSION_CODE.toLong()
                    _completedUpdateVersionName.value = BuildConfig.VERSION_NAME
                    _updateDismissedForSession.value = false
                    _showUpdateDialogExplicitly.value = true

                    var noticeSynced = !alsoBroadcastAnnouncement || !isUpdateEnabled
                    if (alsoBroadcastAnnouncement && isUpdateEnabled) {
                        val scopeLabel = if (cleanTarget.isBlank()) "all users" else "@$cleanTarget"
                        val noticeMsg = buildString {
                            append("App update v$latestVersionName (Build $latestVersionCode) has been released for $scopeLabel. ")
                            if (releaseNotes.isNotBlank()) {
                                append(releaseNotes.trim())
                            }
                            append(" Open Settings → App Updates or tap the Update banner on Live tab to install.")
                        }
                        val noticeRes = runCatching {
                            cloudRepo.publishAnnouncementAsAdmin(
                                title = "Update v$latestVersionName Available",
                                message = noticeMsg,
                                priority = if (isForceUpdate) "urgent" else "high"
                            )
                        }.getOrElse { Result.failure(it) }
                        noticeSynced = noticeRes.isSuccess
                        noticeRes.onFailure { err ->
                            AppCrashlyticsManager.logUpdateError("publish_announcement_failure", err, "v$latestVersionName")
                        }
                        refreshAnnouncements()
                    }
                    cloudRepo.getAppUpdateConfig().onSuccess { updatedCfg ->
                        if (updatedCfg != null) {
                            updateAppConfigState(updatedCfg)
                            val identity = resolveActiveIdentity()
                            val currentUsername = identity.username.takeIf { it != "guest" }
                            val available = isRemoteUpdateAvailable(
                                config = updatedCfg,
                                currentUsername = currentUsername,
                                downloadedReleaseKey = _downloadedUpdateKey.value,
                                completedVersionCode = _completedUpdateVersionCode.value,
                                completedReleaseKeys = _completedReleaseKeys.value,
                                completedVersionName = _completedUpdateVersionName.value
                            )
                            _updateDismissedForSession.value = false
                            _showUpdateDialogExplicitly.value = available
                        }
                    }
                    cloudRepo.listUpdatesHistory().onSuccess { history ->
                        _updatesHistory.value = history
                    }
                    loadAppInstallationsForAdmin()
                    loadUpdateDownloadsForAdmin()
                    val audienceLabel = if (cleanTarget.isBlank()) "all users" else "@$cleanTarget"
                    _updatePublishMessage.value = if (isUpdateEnabled) {
                        val noticeSuffix = if (alsoBroadcastAnnouncement) {
                            if (noticeSynced) " & synced to Notices." else " (Notices sync failed)."
                        } else "."
                        "Saved in /updates database & published v$latestVersionName (Build $latestVersionCode) for $audienceLabel$noticeSuffix"
                    } else {
                        "Saved release v$latestVersionName in /updates database (prompt disabled)."
                    }
                }.onFailure { err ->
                    val rawErr = err.localizedMessage ?: err.message ?: "Sign in with Admin Cloud account first"
                    _updatePublishMessage.value = "Publish failed: ${BrandSanitizer.sanitizeForUserDisplay(rawErr)}"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _updatePublishMessage.value = "Publish failed: ${e.localizedMessage ?: "Error"}"
            } finally {
                _isPublishingUpdate.value = false
            }
        }
    }

    /**
     * Admin action: Fetches all registered users & Admins from database and broadcasts the current release
     * as an optional update (with Later button by default) to ALL users & Admins, breaking old v1/v2/v3 cache locks
     * and honoring any edited APK URL, release notes, and force-update flag from Settings.
     */
    fun broadcastCurrentUpdateToAllUsersAsAdmin(
        bypassOldCacheLocks: Boolean = true,
        isForceUpdate: Boolean = false,
        preferredApkUrl: String? = null,
        preferredReleaseNotes: String? = null
    ) {
        val appCtx = getApplication<Application>()
        _isPublishingUpdate.value = true
        _updatePublishMessage.value = "Fetching registered users from database & broadcasting update..."
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cloudRepo = AdminCloudDatabaseRepository(appCtx)
                val res = cloudRepo.broadcastCurrentUpdateToAllUsers(
                    bypassOldCacheLocks = bypassOldCacheLocks,
                    preferredApkUrl = preferredApkUrl?.trim()?.takeIf { it.isNotBlank() },
                    preferredReleaseNotes = preferredReleaseNotes?.trim()?.takeIf { it.isNotBlank() },
                    isForceUpdate = isForceUpdate
                )
                res.onSuccess { result ->
                    // Clear local device download suppressions so older devices immediately receive the release
                    val prefs = getDownloadedUpdatePrefs(appCtx)
                    prefs?.edit()?.apply {
                        remove("downloaded_release_device")
                        remove("completed_version_code_device")
                        remove("completed_version_name_device")
                        remove("completed_release_keys_all")
                        commit()
                    }
                    com.example.util.AppUpdateInstaller.resetState()
                    _downloadedUpdateKey.value = null
                    _completedReleaseKeys.value = emptySet()
                    _completedUpdateVersionCode.value = BuildConfig.VERSION_CODE.toLong()
                    _completedUpdateVersionName.value = BuildConfig.VERSION_NAME
                    _updateDismissedForSession.value = false
                    hasDismissedAdminV4PromptThisSession = true
                    _showAdminV4PublishPrompt.value = false

                    cloudRepo.getAppUpdateConfig().onSuccess { updatedCfg ->
                        if (updatedCfg != null) {
                            updateAppConfigState(updatedCfg)
                            val identity = resolveActiveIdentity()
                            val currentUsername = identity.username.takeIf { it != "guest" }
                            _showUpdateDialogExplicitly.value = isRemoteUpdateAvailable(
                                config = updatedCfg,
                                currentUsername = currentUsername,
                                downloadedReleaseKey = _downloadedUpdateKey.value,
                                completedVersionCode = _completedUpdateVersionCode.value,
                                completedReleaseKeys = _completedReleaseKeys.value,
                                completedVersionName = _completedUpdateVersionName.value
                            )
                        }
                    }
                    cloudRepo.listUpdatesHistory().onSuccess { history ->
                        _updatesHistory.value = history
                    }
                    loadAppInstallationsForAdmin()
                    loadUpdateDownloadsForAdmin()
                    loadCloudUserAccountsForAdmin()
                    refreshAnnouncements()

                    val noticeSuffix = if (result.noticeSynced) {
                        " & synced to Notices!"
                    } else {
                        " (Notices announcement sync failed — check Admin Cloud sign-in)."
                    }
                    _updatePublishMessage.value = "Successfully broadcasted v${result.targetVersionName} (Build ${result.targetVersionCode}) update to all ${result.totalUsers} users & Admins$noticeSuffix"
                }.onFailure { err ->
                    val rawErr = err.localizedMessage ?: err.message ?: "Sign in with Admin Cloud account first"
                    AppCrashlyticsManager.logUpdateError("broadcast_failure", err, "bypass=$bypassOldCacheLocks")
                    _updatePublishMessage.value = "Broadcast failed: ${BrandSanitizer.sanitizeForUserDisplay(rawErr)}"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppCrashlyticsManager.logUpdateError("broadcast_exception", e, "bypass=$bypassOldCacheLocks")
                _updatePublishMessage.value = "Broadcast failed: ${e.localizedMessage ?: "Error"}"
            } finally {
                _isPublishingUpdate.value = false
            }
        }
    }

    fun deleteAppUpdateAsAdmin(record: CloudAppUpdateRecord) {
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            _isPublishingUpdate.value = true
            _updatePublishMessage.value = null
            try {
                val cloudRepo = AdminCloudDatabaseRepository(appCtx)
                val res = cloudRepo.deleteAppUpdateAsAdmin(record)
                res.onSuccess {
                    lastNotifiedUpdateReleaseKey = ""
                    _isPreviewingUpdateDialog.value = false
                    _showUpdateDialogExplicitly.value = false
                    _updateDismissedForSession.value = true
                    _updatesHistory.value = _updatesHistory.value.filterNot { it.id == record.id }
                    cloudRepo.getAppUpdateConfig().onSuccess { updatedCfg ->
                        updateAppConfigState(updatedCfg)
                    }
                    cloudRepo.listUpdatesHistory().onSuccess { history ->
                        _updatesHistory.value = history
                    }
                    refreshAnnouncements()
                    _updatePublishMessage.value = "Deleted update v${record.versionName} (Build ${record.versionCode}) from /updates database."
                }.onFailure { err ->
                    val rawErr = err.localizedMessage ?: err.message ?: "Sign in with an authorized Admin email (kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com) first"
                    _updatePublishMessage.value = "Delete failed: ${BrandSanitizer.sanitizeForUserDisplay(rawErr)}"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _updatePublishMessage.value = "Delete failed: ${BrandSanitizer.sanitizeForUserDisplay(e.localizedMessage ?: "Error")}"
            } finally {
                _isPublishingUpdate.value = false
            }
        }
    }

    fun deleteAllReleasedUpdatesAsAdmin() {
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            _isPublishingUpdate.value = true
            _updatePublishMessage.value = null
            try {
                val cloudRepo = AdminCloudDatabaseRepository(appCtx)
                val res = cloudRepo.deleteAllReleasedUpdatesAsAdmin()
                res.onSuccess { deletedCount ->
                    lastNotifiedUpdateReleaseKey = ""
                    _isPreviewingUpdateDialog.value = false
                    _showUpdateDialogExplicitly.value = false
                    _updateDismissedForSession.value = true
                    cloudRepo.getAppUpdateConfig().onSuccess { updatedCfg ->
                        updateAppConfigState(updatedCfg)
                    }
                    cloudRepo.listUpdatesHistory().onSuccess { history ->
                        _updatesHistory.value = history
                    }
                    refreshAnnouncements()
                    _updatePublishMessage.value = if (deletedCount > 0) {
                        "Deleted $deletedCount released update(s) and reset active update popup."
                    } else {
                        "Active update popup reset (all released updates cleared from /updates)."
                    }
                }.onFailure { err ->
                    val rawErr = err.localizedMessage ?: err.message ?: "Sign in with an authorized Admin email (kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com) first"
                    _updatePublishMessage.value = "Delete failed: ${BrandSanitizer.sanitizeForUserDisplay(rawErr)}"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _updatePublishMessage.value = "Delete failed: ${BrandSanitizer.sanitizeForUserDisplay(e.localizedMessage ?: "Error")}"
            } finally {
                _isPublishingUpdate.value = false
            }
        }
    }

    fun selectContract(contractId: String) {
        _selectedContractId.value = contractId
        refreshPrediction(withAiInsight = true)
    }

    fun refreshPrediction(withAiInsight: Boolean = true) {
        val current = selectedContract.value ?: contracts.value.firstOrNull { it.id == selectedContractId.value }
        val feed = activeVijayFeed.value
        val basePred = jashxEngine.calculateLivePrediction(current, feed)
        _livePrediction.value = basePred
        if (withAiInsight) {
            viewModelScope.launch {
                val enriched = jashxEngine.enrichPredictionWithAiInsight(basePred, feed)
                if (_livePrediction.value?.contractId == enriched.contractId) {
                    _livePrediction.value = _livePrediction.value?.copy(summaryInsight = enriched.summaryInsight) ?: enriched
                }
            }
        }
    }

    fun setPriceAlert(contractId: String, targetPrice: Double, isAbove: Boolean) {
        repository.addPriceAlert(contractId, targetPrice, isAbove)
    }

    fun removePriceAlert(alertId: String) {
        repository.removePriceAlert(alertId)
    }

    private var activeAnalysisJob: kotlinx.coroutines.Job? = null
    private var activeChatJob: kotlinx.coroutines.Job? = null
    private var activeGeminiFeedsJob: kotlinx.coroutines.Job? = null

    @Volatile
    private var lastWebFeedsSyncMs: Long = 0L

    @Volatile
    private var lastGeminiFeedsSyncMs: Long = 0L

    @Volatile
    private var lastLiveRatesMirrorMs: Long = 0L

    @Volatile
    private var lastMirroredRateSignature: String = ""

    private fun startLiveRatesCloudMirror(application: Application?) {
        if (application == null) return
        if (android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return
        val appCtx = application.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            val repo = AdminCloudDatabaseRepository(appCtx)
            combine(activeVijayFeed, marketStatusMode) { feed, mode ->
                feed to mode
            }.collect { (feed, mode) ->
                val user = runCatching { Firebase.auth.currentUser }.getOrNull() ?: return@collect
                if (user.uid.isBlank() || !feed.isRealApiConnected) return@collect
                val now = System.currentTimeMillis()
                val sig = "${feed.goldBarRate10g}|${feed.silverBarRate1kg}|${feed.mcxGoldBid}|${feed.mcxSilverBid}|${feed.spotGoldBid}|${feed.spotSilverBid}|${mode.name}"
                val elapsed = now - lastLiveRatesMirrorMs
                if (elapsed < 2500L) return@collect
                if (sig == lastMirroredRateSignature && elapsed < 15_000L) return@collect
                lastLiveRatesMirrorMs = now
                lastMirroredRateSignature = sig
                runCatching {
                    repo.publishLiveRatesMirror(feed, mode.name)
                }
            }
        }
    }

    private fun startOneSecondLiveFeedAndGeminiSync() {
        viewModelScope.launch {
            while (isActive) {
                val tickStart = System.currentTimeMillis()
                val (istTime, _) = JashxKnowledgeDatabase.getIstTimeAndDate()
                JashxKnowledgeDatabase.updateOneSecondLiveFeedTick(
                    feed = activeVijayFeed.value,
                    isMarketOpen = isMarketOpen.value,
                    istTime = istTime,
                    marketStatusMode = marketStatusMode.value,
                    indicativeRates = indicativeRates.value
                )
                // Refresh free, unlimited internet RSS/HackerNews/Wikimedia feeds every 25s with zero AI quota cost
                if (tickStart - lastWebFeedsSyncMs >= 25_000L) {
                    lastWebFeedsSyncMs = tickStart
                    JashxKnowledgeDatabase.refreshLiveFeedsAsync(force = false)
                }
                // Refresh grounded AI trending synthesis conservatively (5m) unless manually triggered
                if (tickStart - lastGeminiFeedsSyncMs >= 300_000L && activeGeminiFeedsJob?.isActive != true) {
                    refreshGeminiLiveFeedsNow(force = false)
                }
                kotlinx.coroutines.delay(1000L)
            }
        }
    }

    fun refreshGeminiLiveFeedsNow(force: Boolean = true) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastGeminiFeedsSyncMs < 300_000L || activeGeminiFeedsJob?.isActive == true)) {
            return
        }
        lastWebFeedsSyncMs = now
        lastGeminiFeedsSyncMs = now
        if (force) {
            activeGeminiFeedsJob?.cancel()
        }
        // Always refresh direct multi-source internet & AI ecosystem feeds in parallel (BBC, ET, LiveMint, The Hindu, Hacker News AI, Wikimedia, Google News, DuckDuckGo)
        JashxKnowledgeDatabase.refreshLiveFeedsAsync(force = force)
        activeGeminiFeedsJob = viewModelScope.launch {
            JashxKnowledgeDatabase.setGeminiFeedSyncing(true)
            try {
                val items = jashxEngine.fetchLiveGeminiTrendingFeeds(
                    feed = activeVijayFeed.value,
                    isMarketOpen = isMarketOpen.value
                )
                if (items.isNotEmpty()) {
                    val (istTime, _) = JashxKnowledgeDatabase.getIstTimeAndDate()
                    JashxKnowledgeDatabase.updateLiveTrendingFeedsFromAi(items, istTime)
                    lastGeminiFeedsSyncMs = System.currentTimeMillis()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                JashxKnowledgeDatabase.refreshLiveFeedsAsync(force = force)
            } finally {
                JashxKnowledgeDatabase.setGeminiFeedSyncing(false)
            }
        }
    }

    fun clearAiError() {
        _aiErrorMessage.value = null
    }

    fun requestAiAnalysis() {
        activeAnalysisJob?.cancel()
        _isGeneratingAi.value = true
        _aiErrorMessage.value = null

        val feed = activeVijayFeed.value
        val open = isMarketOpen.value
        val statusText = marketStatusText.value

        activeAnalysisJob = viewModelScope.launch {
            try {
                jashxEngine.streamMarketAnalysis(
                    feed = feed,
                    isMarketOpen = open,
                    sessionText = statusText
                ).collect { chunk ->
                    _aiAnalysisText.value = chunk
                }
                refreshPrediction(withAiInsight = true)
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                android.util.Log.w("McxViewModel", "JASHX AI analysis timed out", e)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("McxViewModel", "JASHX AI analysis fallback", e)
            } finally {
                _isGeneratingAi.value = false
            }
        }
    }

    fun askAiQuestion(question: String) {
        val cleanQuestion = question.trim()
        if (cleanQuestion.isBlank()) return

        // Cancel any previous in-flight chat job so the new question is answered immediately
        activeChatJob?.cancel()
        _isGeneratingAi.value = true
        _aiErrorMessage.value = null

        val feed = activeVijayFeed.value
        val user = com.example.util.UserAccountManager.currentUser.value

        val userMsg = ChatMessage(text = cleanQuestion, isFromUser = true)
        val baseChat = _chatMessages.value
            .filterNot { !it.isFromUser && it.text == "Thinking..." }
            .toMutableList()
            .apply { add(userMsg) }

        _chatMessages.value = baseChat + ChatMessage(text = "Thinking...", isFromUser = false)

        activeChatJob = viewModelScope.launch {
            try {
                var latestAnswer = ""
                jashxEngine.chatWithJashxAi(
                    history = baseChat,
                    userMessage = cleanQuestion,
                    feed = feed,
                    isMarketOpen = isMarketOpen.value,
                    marketStatusText = marketStatusText.value,
                    marketStatusMode = marketStatusMode.value,
                    indicativeRates = indicativeRates.value
                ).collect { streamedAnswer ->
                    latestAnswer = streamedAnswer
                    val updatedList = baseChat.toMutableList().apply {
                        add(ChatMessage(text = streamedAnswer, isFromUser = false))
                    }
                    _chatMessages.value = updatedList
                }

                if (latestAnswer.isBlank()) {
                    val fallbackAnswer = JashxKnowledgeDatabase.queryKnowledgeBaseAsync(cleanQuestion, feed)
                    _chatMessages.value = baseChat + ChatMessage(text = fallbackAnswer, isFromUser = false)
                }
                if (user != null) {
                    com.example.util.UserAccountManager.saveUserChat(user.id, _chatMessages.value)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("McxViewModel", "JASHX AI falling back to live web/knowledge search: ${e.message}", e)
                val fallbackAnswer = runCatching {
                    JashxKnowledgeDatabase.queryKnowledgeBaseAsync(cleanQuestion, feed)
                }.getOrElse {
                    JashxKnowledgeDatabase.queryKnowledgeBase(cleanQuestion, feed)
                }
                val updatedList = baseChat + ChatMessage(text = fallbackAnswer, isFromUser = false)
                _chatMessages.value = updatedList
                if (user != null) {
                    com.example.util.UserAccountManager.saveUserChat(user.id, updatedList)
                }
            } finally {
                if (_chatMessages.value.any { !it.isFromUser && it.text == "Thinking..." }) {
                    _chatMessages.value = baseChat
                }
                _isGeneratingAi.value = false
            }
        }
    }

    fun startLiveVoice(openModal: Boolean = true) {
        liveVoiceManager.updateLiveTelemetry(
            feed = activeVijayFeed.value,
            isMarketOpen = isMarketOpen.value,
            marketStatusText = marketStatusText.value,
            prediction = _livePrediction.value
        )
        liveVoiceManager.startVoiceSession(openModal = openModal)
    }

    fun openVoiceModal() {
        liveVoiceManager.updateLiveTelemetry(
            feed = activeVijayFeed.value,
            isMarketOpen = isMarketOpen.value,
            marketStatusText = marketStatusText.value,
            prediction = _livePrediction.value
        )
        liveVoiceManager.openVoiceModal()
    }

    fun closeVoiceModal() {
        liveVoiceManager.closeVoiceModal()
    }

    fun stopLiveVoice() {
        liveVoiceManager.closeVoiceModal()
    }

    fun toggleVoiceMute() {
        liveVoiceManager.toggleMute()
    }

    fun interruptVoiceAndListen() {
        liveVoiceManager.interruptAndListen()
    }

    fun submitVoiceAudioNow() {
        liveVoiceManager.submitDirectAudioNow()
    }

    fun toggleVoiceCaptions() {
        liveVoiceManager.toggleCaptions()
    }

    fun toggleVoiceCaptureMode() {
        liveVoiceManager.toggleCaptureMode()
    }

    fun selectVoicePersona(persona: JashxVoicePersona) {
        liveVoiceManager.selectPersona(persona)
    }

    fun clearLiveVoiceError() {
        liveVoiceManager.clearError()
    }

    private fun appendVoiceTurnToChat(userText: String, aiText: String) {
        val cleanUser = BrandSanitizer.sanitizeForUserDisplay(userText).trim()
        val cleanAi = BrandSanitizer.sanitizeForUserDisplay(aiText).trim()
        if (cleanUser.isBlank() && cleanAi.isBlank()) return

        val additions = buildList {
            if (cleanUser.isNotBlank()) add(ChatMessage(text = "🎙️ $cleanUser", isFromUser = true))
            if (cleanAi.isNotBlank()) add(ChatMessage(text = cleanAi, isFromUser = false))
        }
        val updated = (_chatMessages.value + additions).takeLast(40)
        _chatMessages.value = updated
        if (cleanAi.isNotBlank()) {
            _aiAnalysisText.value = cleanAi
        }
        val user = com.example.util.UserAccountManager.currentUser.value
        if (user != null) {
            com.example.util.UserAccountManager.saveUserChat(user.id, updated)
        }
    }

    override fun onCleared() {
        super.onCleared()
        firebaseAuthStateListener?.let { listener ->
            runCatching { Firebase.auth.removeAuthStateListener(listener) }
        }
        firebaseAuthStateListener = null
        liveVoiceManager.release()
        repository.shutdown()
    }
}
