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
import com.example.model.MarketPrediction
import com.example.data.repository.AdminCloudDatabaseRepository
import com.example.data.repository.CloudAnnouncement
import com.example.data.repository.CloudAppInstallation
import com.example.data.repository.CloudAppUpdateConfig
import com.example.data.repository.CloudAppUpdateRecord
import com.example.data.repository.CloudUpdateDownload
import com.example.model.OrderBookEntry
import com.example.model.PricePoint
import com.example.util.BrandSanitizer
import com.example.util.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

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
                text = "Vanakkam! 🙏 I am JASHX AI, your autonomous market intelligence assistant built by K.M. Jashwanth. Ask me anything from live bullion rates to current affairs, weather, or math!",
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

    private val _announcementActionMessage = MutableStateFlow<String?>(null)
    val announcementActionMessage: StateFlow<String?> = _announcementActionMessage.asStateFlow()

    private val _showAnnouncementLaunchDialog = MutableStateFlow(true)
    val showAnnouncementLaunchDialog: StateFlow<Boolean> = _showAnnouncementLaunchDialog.asStateFlow()

    // Remote OTA App Update State synced with Firestore /app_config/app_update
    private val _appUpdateConfig = MutableStateFlow<CloudAppUpdateConfig?>(null)
    val appUpdateConfig: StateFlow<CloudAppUpdateConfig?> = _appUpdateConfig.asStateFlow()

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

    private val _appInstallations = MutableStateFlow<List<CloudAppInstallation>>(emptyList())
    val appInstallations: StateFlow<List<CloudAppInstallation>> = _appInstallations.asStateFlow()

    private val _updateDownloads = MutableStateFlow<List<CloudUpdateDownload>>(emptyList())
    val updateDownloads: StateFlow<List<CloudUpdateDownload>> = _updateDownloads.asStateFlow()

    private val _downloadedUpdateKey = MutableStateFlow<String?>(null)
    val downloadedUpdateKey: StateFlow<String?> = _downloadedUpdateKey.asStateFlow()

    private val _completedUpdateVersionCode = MutableStateFlow(0L)
    val completedUpdateVersionCode: StateFlow<Long> = _completedUpdateVersionCode.asStateFlow()

    private val _completedUpdateVersionName = MutableStateFlow<String?>(null)
    val completedUpdateVersionName: StateFlow<String?> = _completedUpdateVersionName.asStateFlow()

    private val _updatesHistory = MutableStateFlow<List<CloudAppUpdateRecord>>(emptyList())
    val updatesHistory: StateFlow<List<CloudAppUpdateRecord>> = _updatesHistory.asStateFlow()

    private var lastForegroundUpdateCheckMs: Long = 0L
    private var lastNotifiedUpdateReleaseKey: String = ""
    private var lastReportedIdentityKey: String? = null
    private var lastReportedHeartbeatMs: Long = 0L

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
        val localIsAdmin = AdminCloudDatabaseRepository.isAuthorizedAdminEmail(localEmail) ||
            localUser?.role.orEmpty().contains("Admin", ignoreCase = true)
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

    private fun loadDownloadedReleaseKey(application: Application?, username: String?): String? {
        val prefs = getDownloadedUpdatePrefs(application) ?: return null
        val cleanUser = username.orEmpty().trim().removePrefix("@").lowercase()
        if (cleanUser.isNotBlank() && cleanUser != "guest") {
            val perUser = prefs.getString("downloaded_release_user_$cleanUser", null)
            if (!perUser.isNullOrBlank()) return perUser
        }
        return prefs.getString("downloaded_release_device", null)?.takeIf { it.isNotBlank() }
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

        // Use synchronous commit() so completion state is flushed to disk immediately before
        // Android PackageInstaller restarts or replaces the app process.
        prefs?.edit()?.apply {
            if (releaseKey.isNotBlank()) {
                putString("downloaded_release_device", releaseKey)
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
            lastNotifiedUpdateReleaseKey = releaseKey
        }
        _completedUpdateVersionCode.value = bestCode
        _completedUpdateVersionName.value = bestName
    }

    private fun effectiveInstalledVersionCode(application: Application?, username: String?): Long {
        return maxOf(
            BuildConfig.VERSION_CODE.toLong(),
            _completedUpdateVersionCode.value,
            loadCompletedVersionCode(application, username)
        )
    }

    private fun effectiveInstalledVersionName(application: Application?, username: String?): String {
        val effectiveCode = effectiveInstalledVersionCode(application, username)
        val completedName = _completedUpdateVersionName.value ?: loadCompletedVersionName(application, username)
        return if (effectiveCode > BuildConfig.VERSION_CODE.toLong() && !completedName.isNullOrBlank()) {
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
        val effectiveCode = effectiveInstalledVersionCode(application, username)
        if (config.latestVersionCode <= effectiveCode) return true
        val savedKey = _downloadedUpdateKey.value ?: loadDownloadedReleaseKey(application, username)
        return !savedKey.isNullOrBlank() && savedKey == config.releaseKey()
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
        getDownloadedUpdatePrefs(application)?.edit()?.putString("last_notified_release_key", key)?.commit()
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
            prefs.edit().putLong("last_seen_apk_update_time", currentUpdateTime).commit()
            // If Android reports this install was upgraded AFTER the remote release was published,
            // auto-mark it completed so the user is not nagged after updating externally.
            val releaseTimeMs = config?.updatedAt?.toDate()?.time ?: 0L
            val wasUpgradedInPlace = currentUpdateTime > firstInstallTime + 10_000L
            val upgradedAfterRelease = releaseTimeMs > 0L && currentUpdateTime > releaseTimeMs + 5_000L
            if (config != null && config.isUpdateEnabled && wasUpgradedInPlace && upgradedAfterRelease) {
                val identity = resolveActiveIdentity()
                if (!isReleaseAlreadyCompleted(application, config, identity.username)) {
                    recordUserUpdateDownload(config, "in_app")
                }
            }
            return
        }

        if (currentUpdateTime > savedUpdateTime) {
            prefs.edit().putLong("last_seen_apk_update_time", currentUpdateTime).commit()
            if (config != null && config.isUpdateEnabled) {
                val identity = resolveActiveIdentity()
                if (!isReleaseAlreadyCompleted(application, config, identity.username)) {
                    recordUserUpdateDownload(config, "in_app")
                }
            }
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
        val identity = resolveActiveIdentity()
        if (identity.username == "guest") return
        val repo = AdminCloudDatabaseRepository(application.applicationContext)
        val lookupHandles = buildList {
            add(identity.username)
            val canonicalAdmin = resolveCanonicalAdminHandle(identity)
            if (!canonicalAdmin.isNullOrBlank() &&
                !canonicalAdmin.equals(identity.username, ignoreCase = true)
            ) {
                add(canonicalAdmin)
            }
        }

        if (config != null && config.latestVersionCode > BuildConfig.VERSION_CODE.toLong()) {
            for (handle in lookupHandles) {
                val existingDl = runCatching {
                    repo.getUserCompletedUpdateDownload(handle, config.latestVersionCode).getOrNull()
                }.getOrNull()
                if (existingDl != null && (existingDl.versionCode >= config.latestVersionCode || existingDl.releaseKey == config.releaseKey())) {
                    persistCompletedUpdateLocally(
                        application = application,
                        username = identity.username,
                        releaseKey = existingDl.releaseKey.ifBlank { config.releaseKey() },
                        versionCode = maxOf(existingDl.versionCode, config.latestVersionCode),
                        versionName = existingDl.versionName.ifBlank { config.latestVersionName }
                    )
                    NotificationHelper.cancelAppUpdateNotification(application.applicationContext)
                    return
                }
            }
        }

        for (handle in lookupHandles) {
            val existingInstall = runCatching {
                repo.getUserAppInstallation(handle).getOrNull()
            }.getOrNull()
            if (existingInstall != null && existingInstall.versionCode > effectiveInstalledVersionCode(application, identity.username)) {
                val matchedKey = if (config != null && existingInstall.versionCode >= config.latestVersionCode) {
                    config.releaseKey()
                } else ""
                persistCompletedUpdateLocally(
                    application = application,
                    username = identity.username,
                    releaseKey = matchedKey,
                    versionCode = existingInstall.versionCode,
                    versionName = existingInstall.versionName
                )
                if (config != null && existingInstall.versionCode >= config.latestVersionCode) {
                    NotificationHelper.cancelAppUpdateNotification(application.applicationContext)
                }
                return
            }
        }
    }

    init {
        // Load persisted completed update state + last notified key so already-updated releases NEVER re-popup
        val initialIdentity = resolveActiveIdentity()
        refreshLocalCompletedUpdateState(application, initialIdentity.username)
        lastNotifiedUpdateReleaseKey = loadLastNotifiedReleaseKey(application)

        // Warm live news feeds & trigger initial JASHX AI commentary + prediction
        JashxKnowledgeDatabase.refreshLiveFeedsAsync(force = true)
        requestAiAnalysis()
        refreshPrediction()
        bootstrapAndObserveAnnouncements(application)
        bootstrapAndObserveAppUpdate(application)

        // Continuously update JASHX AI (text & live voice) with the latest 1-second Vijay Bullion feeds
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
                refreshLocalCompletedUpdateState(application, identity.username)
                if (user != null) {
                    val saved = com.example.util.UserAccountManager.loadUserChat(user.id)
                    if (saved.isNotEmpty()) {
                        _chatMessages.value = saved
                    } else {
                        _chatMessages.value = listOf(
                            ChatMessage(
                                text = "Vanakkam, ${user.name}! 🙏 I am JASHX AI, your personal autonomous market assistant built by K.M. Jashwanth. Ask me anything from live bullion rates to current affairs, weather, or math!",
                                isFromUser = false
                            )
                        )
                    }
                }
                if (application != null && identity.username != "guest") {
                    syncCompletedUpdateStateFromCloud(application, _appUpdateConfig.value)
                    reportUserAppVersion(application, force = false)
                    if (identity.isAdmin) {
                        loadAppInstallationsForAdmin()
                        loadUpdateDownloadsForAdmin()
                    }
                }
            }
        }
    }

    private fun reportUserAppVersion(application: Application?, force: Boolean = false) {
        if (application == null) return
        val identity = resolveActiveIdentity()
        if (identity.username == "guest") return
        val effectiveCode = effectiveInstalledVersionCode(application, identity.username)
        val effectiveName = effectiveInstalledVersionName(application, identity.username)
        val identityKey = "${identity.username.lowercase()}_${identity.isAdmin}_$effectiveCode"
        val now = System.currentTimeMillis()
        if (!force && identityKey == lastReportedIdentityKey && (now - lastReportedHeartbeatMs) < 60_000L) {
            return
        }
        lastReportedIdentityKey = identityKey
        lastReportedHeartbeatMs = now
        val canonicalAdminHandle = resolveCanonicalAdminHandle(identity)
        updateTrackingScope.launch {
            val repo = AdminCloudDatabaseRepository(application.applicationContext)
            val model = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim()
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
            // Mirror Admin's status under their canonical Admin handle (e.g. kmjashwanth01, krsmcxofficial, ks95025)
            // so even if they chose a custom local username, their Admin email status is ALWAYS updated in Firestore & App!
            if (!canonicalAdminHandle.isNullOrBlank() &&
                AdminCloudDatabaseRepository.normalizeAccountId(identity.username) != AdminCloudDatabaseRepository.normalizeAccountId(canonicalAdminHandle)
            ) {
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
        }
    }

    /**
     * Called when an Admin verifies their Google Cloud account so the Admin's own installation
     * (with isAdmin=true, role="Admin") is immediately synced to Firestore and both Admin lists refresh.
     */
    fun onAdminAuthVerified() {
        val app = getApplication<Application>()
        val identity = resolveActiveIdentity()
        refreshLocalCompletedUpdateState(app, identity.username)
        viewModelScope.launch {
            syncCompletedUpdateStateFromCloud(app, _appUpdateConfig.value)
            reportUserAppVersion(app, force = true)
            loadAppInstallationsForAdmin()
            loadUpdateDownloadsForAdmin()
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
                    _announcements.value = list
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
                    _announcements.value = list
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

    fun dismissAnnouncementLaunchDialog() {
        _showAnnouncementLaunchDialog.value = false
    }

    fun openAnnouncementLaunchDialog() {
        _showAnnouncementLaunchDialog.value = true
    }

    fun clearAnnouncementActionMessage() {
        _announcementActionMessage.value = null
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
        viewModelScope.launch {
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
                    _appUpdateConfig.value = config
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

        val effectiveCode = effectiveInstalledVersionCode(application, currentUsername)
        val alreadyCompleted = isReleaseAlreadyCompleted(application, config, currentUsername)
        val eligible = config.isUpdateEnabled &&
            config.latestVersionCode > effectiveCode &&
            config.appliesToUser(currentUsername) &&
            !alreadyCompleted

        if (!eligible) {
            // Ensure no stale update notification or modal stays active once user/admin is on the latest version
            NotificationHelper.cancelAppUpdateNotification(application.applicationContext)
            _showUpdateDialogExplicitly.value = false
            return
        }

        val key = config.releaseKey()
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
        val app = getApplication<Application>()
        reportUserAppVersion(app, force = false)
        val now = System.currentTimeMillis()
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
                    _appUpdateConfig.value = cfg
                    val identity = resolveActiveIdentity()
                    val currentUsername = identity.username.takeIf { it != "guest" }
                    val effectiveCode = effectiveInstalledVersionCode(appCtx, currentUsername)
                    val effectiveName = effectiveInstalledVersionName(appCtx, currentUsername)
                    val alreadyCompleted = cfg != null && isReleaseAlreadyCompleted(appCtx, cfg, currentUsername)
                    val eligible = cfg != null &&
                        cfg.isUpdateEnabled &&
                        cfg.latestVersionCode > effectiveCode &&
                        cfg.appliesToUser(currentUsername) &&
                        !alreadyCompleted
                    if (eligible && cfg != null) {
                        _updateCheckMessage.value = "Update v${cfg.latestVersionName} (Build ${cfg.latestVersionCode}) is available!"
                        if (manualTrigger) {
                            _updateDismissedForSession.value = false
                            _showUpdateDialogExplicitly.value = true
                        }
                    } else if (manualTrigger) {
                        _updateCheckMessage.value = "You're up to date (v$effectiveName • Build $effectiveCode). No update needed until a new version is released."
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

    fun openUpdateDialog() {
        _updateDismissedForSession.value = false
        _showUpdateDialogExplicitly.value = true
    }

    fun dismissUpdateDialog() {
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
        val key = config.releaseKey()
        val effectiveCode = maxOf(BuildConfig.VERSION_CODE.toLong(), config.latestVersionCode)
        val effectiveName = config.latestVersionName.ifBlank { BuildConfig.VERSION_NAME }
        val model = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim().ifBlank { "Android" }
        val canonicalAdminHandle = resolveCanonicalAdminHandle(identity)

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
        _showUpdateDialogExplicitly.value = false
        _updateDismissedForSession.value = true
        _updateCheckMessage.value = "Update v$effectiveName (Build $effectiveCode) completed. You won't be asked again until a new version is released."

        // 2. Optimistically reflect this user/admin in the in-app Admin lists immediately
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
            downloadMethod = if (downloadMethod.equals("browser", ignoreCase = true)) "browser" else "in_app",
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

    private fun mergeUpdateDownloads(
        current: List<CloudUpdateDownload>,
        incoming: List<CloudUpdateDownload>
    ): List<CloudUpdateDownload> {
        val byKey = linkedMapOf<String, CloudUpdateDownload>()
        for (item in current + incoming) {
            val normUser = item.username.trim().removePrefix("@").lowercase()
            val k = "${normUser}_v${item.versionCode}"
            val prev = byKey[k]
            if (prev == null) {
                byKey[k] = item
            } else {
                val prevTime = prev.downloadedAt?.toDate()?.time ?: 0L
                val newTime = item.downloadedAt?.toDate()?.time ?: 0L
                val best = if (newTime >= prevTime) item else prev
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
        incoming: List<CloudAppInstallation>
    ): List<CloudAppInstallation> {
        val byUser = linkedMapOf<String, CloudAppInstallation>()
        for (item in current + incoming) {
            val k = item.username.trim().removePrefix("@").lowercase()
            val prev = byUser[k]
            if (prev == null) {
                byUser[k] = item
            } else {
                val prevTime = prev.updatedAt?.toDate()?.time ?: 0L
                val newTime = item.updatedAt?.toDate()?.time ?: 0L
                val best = if (item.versionCode > prev.versionCode || (item.versionCode == prev.versionCode && newTime >= prevTime)) {
                    item
                } else {
                    prev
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

    fun loadAppInstallationsForAdmin() {
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            val repo = AdminCloudDatabaseRepository(appCtx)
            val targetCode = _appUpdateConfig.value?.latestVersionCode ?: BuildConfig.VERSION_CODE.toLong()
            // Always fetch the 3 authorized Admins via per-doc get (works even before Google re-verify)
            runCatching {
                repo.fetchKnownAdminsUpdateStatus(targetCode).onSuccess { (adminDls, adminInsts) ->
                    if (adminInsts.isNotEmpty()) {
                        _appInstallations.value = mergeAppInstallations(_appInstallations.value, adminInsts)
                    }
                    if (adminDls.isNotEmpty()) {
                        _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, adminDls)
                    }
                }
            }
            // Also fetch the complete collection of all users + admins when Google Admin session is active
            runCatching {
                repo.listAppInstallationsForAdmin()
                    .onSuccess { list ->
                        _appInstallations.value = mergeAppInstallations(_appInstallations.value, list)
                    }
            }
        }
    }

    fun loadUpdateDownloadsForAdmin() {
        val appCtx = getApplication<Application>()
        viewModelScope.launch {
            val repo = AdminCloudDatabaseRepository(appCtx)
            val targetCode = _appUpdateConfig.value?.latestVersionCode ?: BuildConfig.VERSION_CODE.toLong()
            // Always fetch the 3 authorized Admins via per-doc get (works even before Google re-verify)
            runCatching {
                repo.fetchKnownAdminsUpdateStatus(targetCode).onSuccess { (adminDls, adminInsts) ->
                    if (adminDls.isNotEmpty()) {
                        _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, adminDls)
                    }
                    if (adminInsts.isNotEmpty()) {
                        _appInstallations.value = mergeAppInstallations(_appInstallations.value, adminInsts)
                    }
                }
            }
            // Also fetch the complete collection of all users + admins when Google Admin session is active
            runCatching {
                repo.listUpdateDownloadsForAdmin()
                    .onSuccess { list ->
                        _updateDownloads.value = mergeUpdateDownloads(_updateDownloads.value, list)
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
                    if (alsoBroadcastAnnouncement && isUpdateEnabled) {
                        val scopeLabel = if (cleanTarget.isBlank()) "all users" else "@$cleanTarget"
                        val noticeMsg = buildString {
                            append("App update v$latestVersionName (Build $latestVersionCode) has been released for $scopeLabel. ")
                            if (releaseNotes.isNotBlank()) {
                                append(releaseNotes.trim())
                            }
                            append(" Open Settings → App Updates or tap the Update banner on Live tab to install.")
                        }
                        runCatching {
                            cloudRepo.publishAnnouncementAsAdmin(
                                title = "Update v$latestVersionName Available",
                                message = noticeMsg,
                                priority = if (isForceUpdate) "urgent" else "high"
                            )
                        }
                        refreshAnnouncements()
                    }
                    cloudRepo.getAppUpdateConfig().onSuccess { updatedCfg ->
                        if (updatedCfg != null) _appUpdateConfig.value = updatedCfg
                    }
                    cloudRepo.listUpdatesHistory().onSuccess { history ->
                        _updatesHistory.value = history
                    }
                    loadAppInstallationsForAdmin()
                    loadUpdateDownloadsForAdmin()
                    val audienceLabel = if (cleanTarget.isBlank()) "all users" else "@$cleanTarget"
                    _updatePublishMessage.value = if (isUpdateEnabled) {
                        "Saved in /updates database & published v$latestVersionName (Build $latestVersionCode) for $audienceLabel."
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
                    _showUpdateDialogExplicitly.value = false
                    _updateDismissedForSession.value = true
                    _updatesHistory.value = _updatesHistory.value.filterNot { it.id == record.id }
                    cloudRepo.getAppUpdateConfig().onSuccess { updatedCfg ->
                        _appUpdateConfig.value = updatedCfg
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
                    _showUpdateDialogExplicitly.value = false
                    _updateDismissedForSession.value = true
                    cloudRepo.getAppUpdateConfig().onSuccess { updatedCfg ->
                        _appUpdateConfig.value = updatedCfg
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

    fun requestAiAnalysis() {
        activeAnalysisJob?.cancel()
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
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("McxViewModel", "JASHX AI analysis error", e)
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
                    marketStatusText = marketStatusText.value
                ).collect { streamedAnswer ->
                    latestAnswer = streamedAnswer
                    _aiAnalysisText.value = streamedAnswer
                    val updatedList = baseChat.toMutableList().apply {
                        add(ChatMessage(text = streamedAnswer, isFromUser = false))
                    }
                    _chatMessages.value = updatedList
                }

                if (user != null && latestAnswer.isNotBlank()) {
                    com.example.util.UserAccountManager.saveUserChat(user.id, _chatMessages.value)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("McxViewModel", "JASHX AI chat error", e)
                val emergencyReply = BrandSanitizer.sanitizeForUserDisplay(
                    JashxKnowledgeDatabase.queryKnowledgeBaseAsync(cleanQuestion, feed)
                )
                _chatMessages.value = baseChat + ChatMessage(text = emergencyReply, isFromUser = false)
                _aiAnalysisText.value = emergencyReply
                _aiErrorMessage.value = null
            } finally {
                if (_chatMessages.value.any { !it.isFromUser && it.text == "Thinking..." }) {
                    val fallbackReply = BrandSanitizer.sanitizeForUserDisplay(
                        JashxKnowledgeDatabase.queryKnowledgeBase(cleanQuestion, feed)
                    )
                    _chatMessages.value = baseChat + ChatMessage(text = fallbackReply, isFromUser = false)
                    _aiAnalysisText.value = fallbackReply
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
        liveVoiceManager.stopVoiceSession()
    }
}
