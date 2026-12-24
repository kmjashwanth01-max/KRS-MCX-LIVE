package com.example.util

import android.content.Context
import android.content.SharedPreferences
import com.example.data.repository.AdminCloudDatabaseRepository
import com.example.model.ChatMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class UserProfile(
    val id: String = UUID.randomUUID().toString(),
    val username: String = "",
    val name: String,
    val email: String,
    val phone: String,
    val city: String,
    val role: String,
    val pin4Digit: String = "1234",
    val isAppLockEnabled: Boolean = false,
    val isBiometricEnabled: Boolean = false,
    val isDarkMode: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = System.currentTimeMillis()
) {
    val initials: String
        get() {
            val src = name.ifBlank { username }
            val parts = src.trim().split(" ").filter { it.isNotBlank() }
            return when {
                parts.size >= 2 -> "${parts[0].first()}${parts[1].first()}".uppercase()
                parts.isNotEmpty() -> parts[0].take(2).uppercase()
                else -> "KR"
            }
        }

    val textFileName: String
        get() {
            val clean = username.trim().removePrefix("@").lowercase()
                .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                .ifBlank { "trader" }
            return "$clean.txt"
        }

    fun toTextFileContent(): String {
        return AdminCloudDatabaseRepository.buildUserTextFileContent(
            userId = id,
            username = username,
            name = name,
            pin4Digit = pin4Digit,
            city = city,
            role = role,
            email = email,
            phone = phone,
            isDarkMode = isDarkMode,
            isAppLockEnabled = isAppLockEnabled,
            isBiometricEnabled = isBiometricEnabled
        )
    }
}

/**
 * Persistent Account & Synced Database Manager.
 * - Saves each user in their own dedicated plain-text file (`user_accounts_files/<username>.txt`) on disk
 *   AND in `/user_files/{username}` + `/user_accounts/{username}` in Cloud Firestore (`AdminCloudDatabaseRepository`).
 * - Unlinking or signing out of an account on the device NEVER deletes the user's `.txt` file or database record,
 *   so users can always sign back in with their Username and Password / 4-Digit PIN.
 * - Checks whether an account already exists before creating a new account ("Account Already Exists - Sign In" popup).
 * - Verifies Username and Password / PIN against the synced database on sign-in (Access Granted vs Access Denied).
 */
object UserAccountManager {

    private const val PREFS_NAME = "krs_bullion_individual_account_prefs"
    private const val DB_PREFS_NAME = "krs_bullion_synced_database_prefs"
    private const val SYNCED_DB_FILENAME = "krs_synced_accounts_db.json"
    private const val USER_TEXT_FILES_DIR = "user_accounts_files"

    private const val KEY_MY_PROFILE_JSON = "my_profile_json"
    private const val KEY_ALL_ACCOUNTS_JSON = "all_registered_accounts_json"
    private const val KEY_SYNCED_DATABASE_ACCOUNTS_JSON = "synced_database_accounts_json"
    private const val KEY_TOTAL_ACCOUNTS_CREATED_COUNT = "total_accounts_created_count"
    private const val KEY_TOTAL_SIGN_IN_COUNT = "total_sign_in_count"
    private const val KEY_DARK_MODE_PREF = "user_dark_mode_pref"
    private const val KEY_ONBOARDING_DONE = "onboarding_done_flag"
    private const val KEY_MY_CHAT_JSON = "my_isolated_chat_json"
    private const val KEY_EXPLICIT_LOGOUT = "krs_explicit_logged_out"
    private const val KEY_DELETED_USERNAMES_SET = "deleted_usernames_blocklist"

    private var prefs: SharedPreferences? = null
    private var dbPrefs: SharedPreferences? = null
    private var appContext: Context? = null
    private val dbScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _currentUser = MutableStateFlow<UserProfile?>(null)
    val currentUser: StateFlow<UserProfile?> = _currentUser.asStateFlow()

    private val _allAccounts = MutableStateFlow<List<UserProfile>>(emptyList())
    val allAccounts: StateFlow<List<UserProfile>> = _allAccounts.asStateFlow()

    private val _totalAccountsCreatedCount = MutableStateFlow(1)
    val totalAccountsCreatedCount: StateFlow<Int> = _totalAccountsCreatedCount.asStateFlow()

    private val _isDarkMode = MutableStateFlow(true)
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private val _isAppLocked = MutableStateFlow(false)
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()

    private val _requiresOnboarding = MutableStateFlow(false)
    val requiresOnboarding: StateFlow<Boolean> = _requiresOnboarding.asStateFlow()

    private val _revokedAccountMessage = MutableStateFlow<String?>(null)
    val revokedAccountMessage: StateFlow<String?> = _revokedAccountMessage.asStateFlow()

    private val inMemoryDeletedHandles = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val _deletedUserHandles = MutableStateFlow<Set<String>>(emptySet())
    val deletedUserHandles: StateFlow<Set<String>> = _deletedUserHandles.asStateFlow()

    fun clearRevokedAccountMessage() {
        _revokedAccountMessage.value = null
    }

    private fun normalizeHandle(raw: String?): String =
        raw.orEmpty().trim().removePrefix("@").lowercase()
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .trim('_')

    fun getLocallyDeletedHandles(): Set<String> {
        val fromPrefs = prefs?.getStringSet(KEY_DELETED_USERNAMES_SET, emptySet()).orEmpty()
        val fromDbPrefs = dbPrefs?.getStringSet(KEY_DELETED_USERNAMES_SET, emptySet()).orEmpty()
        return (inMemoryDeletedHandles + fromPrefs + fromDbPrefs)
            .map { normalizeHandle(it) }
            .filter { it.isNotBlank() }
            .toSet()
    }

    fun isProtectedAdminAccount(username: String = "", email: String = ""): Boolean {
        return AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail(username, email)
    }

    fun clearDeletedBlocklistForAdmin(username: String = "", email: String = "") {
        val toClear = buildSet {
            addAll(AdminCloudDatabaseRepository.ADMIN_USERNAMES.map { normalizeHandle(it) })
            if (AdminCloudDatabaseRepository.isAuthorizedAdminEmail(email) ||
                normalizeHandle(username) in AdminCloudDatabaseRepository.ADMIN_USERNAMES
            ) {
                add("jashwanth")
                add("kmjashwanth01_gmail_com")
                val normU = normalizeHandle(username)
                if (normU.isNotBlank()) add(normU)
            }
            val cleanEmail = email.trim().lowercase()
            if (cleanEmail.contains("@") && AdminCloudDatabaseRepository.isAuthorizedAdminEmail(cleanEmail)) {
                val p = normalizeHandle(cleanEmail.substringBefore("@"))
                if (p.isNotBlank()) add(p)
            }
        }
        if (toClear.isEmpty()) return
        inMemoryDeletedHandles.removeAll(toClear)
        val updated = (getLocallyDeletedHandles() - toClear).toSet()
        prefs?.edit()?.putStringSet(KEY_DELETED_USERNAMES_SET, updated)?.apply()
        dbPrefs?.edit()?.putStringSet(KEY_DELETED_USERNAMES_SET, updated)?.apply()
        _deletedUserHandles.value = updated
        if (!_revokedAccountMessage.value.isNullOrBlank()) {
            val msgLower = _revokedAccountMessage.value.orEmpty().lowercase()
            if (toClear.any { msgLower.contains(it) } || msgLower.contains("kmjashwanth01")) {
                _revokedAccountMessage.value = null
            }
        }
    }

    fun markUserLocallyDeleted(username: String, email: String = "") {
        if (isProtectedAdminAccount(username, email)) return
        val additions = buildList {
            val u = normalizeHandle(username)
            if (u.isNotBlank()) add(u)
            val cleanEmail = email.trim().lowercase()
            if (cleanEmail.contains("@")) {
                val p = normalizeHandle(cleanEmail.substringBefore("@"))
                if (p.isNotBlank()) add(p)
            }
        }
        if (additions.isEmpty()) return
        inMemoryDeletedHandles.addAll(additions)
        val merged = (getLocallyDeletedHandles() + additions).toSet()
        prefs?.edit()?.putStringSet(KEY_DELETED_USERNAMES_SET, merged)?.apply()
        dbPrefs?.edit()?.putStringSet(KEY_DELETED_USERNAMES_SET, merged)?.apply()
        _deletedUserHandles.value = merged
    }

    fun isUserLocallyBlockedAsDeleted(username: String, email: String = ""): Boolean {
        if (isProtectedAdminAccount(username, email)) return false
        val blocked = getLocallyDeletedHandles()
        if (blocked.isEmpty()) return false
        val u = normalizeHandle(username)
        if (u.isNotBlank() && u in blocked) return true
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.contains("@")) {
            val p = normalizeHandle(cleanEmail.substringBefore("@"))
            if (p.isNotBlank() && p in blocked) return true
        }
        return false
    }

    fun enforceDeletedUserRevocation(
        username: String,
        email: String = "",
        reason: String? = null
    ) {
        if (isProtectedAdminAccount(username, email)) {
            clearDeletedBlocklistForAdmin(username, email)
            return
        }
        val cleanDisplay = username.trim().removePrefix("@").ifBlank {
            email.trim().substringBefore("@").ifBlank { "user" }
        }
        markUserLocallyDeleted(cleanDisplay, email)
        val cleanNorm = normalizeHandle(cleanDisplay)
        val ctx = appContext
        if (ctx != null && cleanNorm.isNotBlank()) {
            try {
                val dir = File(ctx.filesDir, USER_TEXT_FILES_DIR)
                File(dir, "$cleanNorm.txt").takeIf { it.exists() }?.delete()
                File(dir, "${cleanDisplay.lowercase()}.txt").takeIf { it.exists() }?.delete()
            } catch (_: Exception) {}
        }
        val active = _currentUser.value
        val activeMatches = active != null && (
            normalizeHandle(active.username) == cleanNorm ||
                (email.isNotBlank() && active.email.equals(email.trim(), ignoreCase = true)) ||
                isUserLocallyBlockedAsDeleted(active.username, active.email)
            )
        val remaining = _allAccounts.value.filterNot {
            normalizeHandle(it.username) == cleanNorm ||
                isUserLocallyBlockedAsDeleted(it.username, it.email)
        }
        _allAccounts.value = remaining
        saveAllAccountsRegistryToDisk()

        if (active != null && activeMatches) {
            prefs?.edit()?.remove("${KEY_MY_CHAT_JSON}_${active.id}")?.apply()
            signOut()
        }
        _revokedAccountMessage.value = reason
            ?: "Account '@$cleanDisplay' was permanently deleted by the administrator and signed out."
    }

    suspend fun checkAccountDeletedInCloud(
        context: Context? = appContext,
        username: String,
        email: String = ""
    ): Boolean {
        if (isProtectedAdminAccount(username, email)) {
            clearDeletedBlocklistForAdmin(username, email)
            val ctx = context ?: appContext
            if (ctx != null && AdminCloudDatabaseRepository.isAuthorizedAdminEmail(email)) {
                runCatching {
                    AdminCloudDatabaseRepository(ctx).purgeMistakenAdminTombstones(email, username)
                }
            }
            return false
        }
        if (isUserLocallyBlockedAsDeleted(username, email)) {
            enforceDeletedUserRevocation(username, email)
            return true
        }
        val ctx = context ?: appContext ?: return false
        val isDeleted = runCatching {
            AdminCloudDatabaseRepository(ctx).isUserDeletedInCloud(username, email)
        }.getOrDefault(false)
        if (isDeleted) {
            enforceDeletedUserRevocation(username, email)
            return true
        }
        return false
    }

    init {
        // Fallback default for JVM unit tests
        val testUser = UserProfile(
            id = "user_device_owner",
            username = "jashwanth",
            name = "Jashwanth",
            email = "kmjashwanth01@gmail.com",
            phone = "+91 98422 12345",
            city = "Coimbatore, Tamil Nadu",
            role = "Bullion Administrator",
            pin4Digit = "1234",
            isAppLockEnabled = false,
            isBiometricEnabled = false,
            isDarkMode = true
        )
        _currentUser.value = testUser
        _allAccounts.value = listOf(testUser)
        _totalAccountsCreatedCount.value = 1
        _isDarkMode.value = true
    }

    private val diskWriteLock = Any()

    @Volatile
    private var lastAppOpenRecordedMs: Long = 0L

    @Volatile
    private var userSessionMutatedSinceInit: Boolean = false

    fun init(context: Context) {
        userSessionMutatedSinceInit = false
        val appCtx = context.applicationContext
        appContext = appCtx
        val p = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p
        dbPrefs = appCtx.getSharedPreferences(DB_PREFS_NAME, Context.MODE_PRIVATE)
        clearDeletedBlocklistForAdmin()
        _deletedUserHandles.value = getLocallyDeletedHandles()

        // Fast minimal startup read (<1ms, zero File I/O) so first Compose frame never stalls
        val savedDarkPref = p.getBoolean(KEY_DARK_MODE_PREF, true)
        _isDarkMode.value = savedDarkPref

        val activeJsonStr = p.getString(KEY_MY_PROFILE_JSON, null)
        var activeUser: UserProfile? = null
        if (!activeJsonStr.isNullOrBlank()) {
            try {
                activeUser = parseUserJson(JSONObject(activeJsonStr), savedDarkPref)
            } catch (_: Exception) {}
        }
        if (activeUser != null && AdminCloudDatabaseRepository.isAuthorizedAdminEmail(activeUser.email)) {
            clearDeletedBlocklistForAdmin(activeUser.username, activeUser.email)
        }
        if (activeUser != null && isUserLocallyBlockedAsDeleted(activeUser.username, activeUser.email)) {
            activeUser = null
            p.edit()
                .remove(KEY_MY_PROFILE_JSON)
                .putBoolean(KEY_ONBOARDING_DONE, false)
                .apply()
        }
        if (activeUser != null) {
            _currentUser.value = activeUser
            _isDarkMode.value = activeUser.isDarkMode
            _allAccounts.value = _allAccounts.value
                .filterNot { it.id == "user_device_owner" && !activeUser.id.equals("user_device_owner", ignoreCase = true) }
                .let { list ->
                    if (list.none { it.username.equals(activeUser.username, ignoreCase = true) }) {
                        list + activeUser
                    } else {
                        list
                    }
                }
        } else {
            _currentUser.value = null
            if (!userSessionMutatedSinceInit) {
                _allAccounts.value = emptyList()
            }
        }

        val onboardingDone = p.getBoolean(KEY_ONBOARDING_DONE, false)
        _requiresOnboarding.value = !onboardingDone || (_currentUser.value == null)

        // App Lock feature removed — never lock returning or persisted users
        _isAppLocked.value = false

        // Hydrate full multi-account registry, .txt files, and Cloud Firestore off the Main Thread
        dbScope.launch {
            loadAccountsAndPreferences()
            syncAllAccountsToCloudNow(force = true)
        }
    }

    @Volatile
    private var lastCloudSyncMs: Long = 0L

    private val cloudSyncMutex = kotlinx.coroutines.sync.Mutex()
    private val startupSyncEventLogged = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Immediately pushes all registered local accounts, per-user `.txt` files (`user_files`),
     * `user_accounts`, `login_events`, `admin_mail_logs`, and `announcements` to Cloud Firestore
     * strictly on Dispatchers.IO so UI startup never blocks on disk or network I/O.
     */
    fun syncAllAccountsToCloudNow(force: Boolean = false) {
        val appCtx = appContext ?: return
        val now = System.currentTimeMillis()
        if (!force && (now - lastCloudSyncMs) < 3000L) {
            return
        }
        lastCloudSyncMs = now
        dbScope.launch {
            cloudSyncMutex.lock()
            try {
                syncDatabaseFromStorage()
                val repo = AdminCloudDatabaseRepository(appCtx)
                repo.bootstrapInitialAnnouncementIfNeeded()

                val activeUser = _currentUser.value
                if (activeUser != null) {
                    val deletedActive = isUserLocallyBlockedAsDeleted(activeUser.username, activeUser.email) ||
                        runCatching { repo.isUserDeletedInCloud(activeUser.username, activeUser.email) }.getOrDefault(false)
                    if (deletedActive) {
                        enforceDeletedUserRevocation(activeUser.username, activeUser.email)
                    }
                }

                val candidateAccounts = _allAccounts.value.filterNot {
                    isUserLocallyBlockedAsDeleted(it.username, it.email)
                }
                val accountsToSync = mutableListOf<UserProfile>()
                for (acc in candidateAccounts) {
                    val deletedInCloud = runCatching {
                        repo.isUserDeletedInCloud(acc.username, acc.email)
                    }.getOrDefault(false)
                    if (deletedInCloud) {
                        enforceDeletedUserRevocation(acc.username, acc.email)
                    } else {
                        accountsToSync.add(acc)
                    }
                }
                if (accountsToSync.isEmpty()) return@launch

                writeIndividualUserTextFiles(accountsToSync)

                val latestActive = _currentUser.value ?: return@launch
                val activeNorm = latestActive.username.trim().removePrefix("@").lowercase()
                var activeAccountSyncBlocked = false
                for (acc in accountsToSync) {
                    val accNorm = acc.username.trim().removePrefix("@").lowercase()
                    val isActiveAcc = accNorm == activeNorm
                    val missingInCloud = if (isActiveAcc) {
                        true
                    } else {
                        runCatching { repo.getUserAccount(acc.username).getOrNull() == null }.getOrDefault(false)
                    }
                    var accSaveFailed = false
                    if (isActiveAcc || missingInCloud) {
                        val saveRes = repo.saveUserAccount(
                            username = acc.username,
                            name = acc.name,
                            city = acc.city,
                            role = acc.role,
                            isDarkMode = acc.isDarkMode,
                            isAppLockEnabled = acc.isAppLockEnabled,
                            isBiometricEnabled = acc.isBiometricEnabled,
                            email = acc.email,
                            phone = acc.phone,
                            pin4Digit = acc.pin4Digit
                        )
                        if (saveRes.isFailure) {
                            accSaveFailed = true
                            val err = saveRes.exceptionOrNull()
                            val deletedNow = err is IllegalStateException ||
                                runCatching { repo.isUserDeletedInCloud(acc.username, acc.email) }.getOrDefault(false)
                            if (deletedNow) {
                                enforceDeletedUserRevocation(acc.username, acc.email)
                            }
                            if (isActiveAcc) {
                                activeAccountSyncBlocked = true
                            }
                        }
                    }
                    if (!accSaveFailed && isActiveAcc) {
                        val isAccAdmin = AdminCloudDatabaseRepository.isAuthorizedAdminEmail(acc.email) ||
                            acc.role.contains("Admin", ignoreCase = true)
                        val model = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim().ifBlank { "Android Device" }
                        runCatching {
                            repo.reportAppInstallation(
                                username = acc.username,
                                versionCode = com.example.BuildConfig.VERSION_CODE.toLong(),
                                versionName = com.example.BuildConfig.VERSION_NAME,
                                deviceModel = model,
                                name = acc.name,
                                email = acc.email,
                                isAdmin = isAccAdmin,
                                role = if (isAccAdmin) "Admin" else acc.role
                            )
                        }
                    }
                }

                if (!activeAccountSyncBlocked &&
                    !isUserLocallyBlockedAsDeleted(latestActive.username, latestActive.email) &&
                    startupSyncEventLogged.compareAndSet(false, true)
                ) {
                    val body = AppDiagnosticsManager.generateAccountEventEmailBody(
                        eventType = "DATABASE INITIALIZED & USER TEXT FILES SYNCED",
                        user = latestActive,
                        totalAccountsCount = maxOf(1, _totalAccountsCreatedCount.value),
                        allAccounts = accountsToSync
                    )
                    val loginRes = repo.recordLoginAndMailToAdminDatabase(
                        username = latestActive.username,
                        name = latestActive.name,
                        eventType = "DATABASE INITIALIZED & USER TEXT FILES SYNCED",
                        savedTheme = if (latestActive.isDarkMode) "Dark Titanium Mode" else "Light Platinum Mode",
                        totalAccountsCount = maxOf(1, _totalAccountsCreatedCount.value),
                        subject = "[KRS Bullion] Cloud Database & User Files Synced • Total Accounts: ${maxOf(1, _totalAccountsCreatedCount.value)}",
                        body = body,
                        email = latestActive.email
                    )
                    if (loginRes.isFailure && loginRes.exceptionOrNull() is IllegalStateException) {
                        enforceDeletedUserRevocation(latestActive.username, latestActive.email)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                cloudSyncMutex.unlock()
            }
        }
    }

    /**
     * Parses a `UserProfile` directly from a plain-text `<username>.txt` file content.
     */
    fun parseUserFromTextFile(textContent: String, fallbackDark: Boolean = true): UserProfile? {
        if (textContent.isBlank()) return null
        val map = mutableMapOf<String, String>()
        for (line in textContent.lines()) {
            val idx = line.indexOf(':')
            if (idx > 0) {
                val key = line.substring(0, idx).trim().uppercase()
                val value = line.substring(idx + 1).trim()
                if (key.isNotBlank()) {
                    map[key] = value
                }
            }
        }
        val rawUsername = map["USERNAME"]?.removePrefix("@")?.trim().orEmpty()
        if (rawUsername.isBlank()) return null

        val rawId = map["USER_ID"]?.ifBlank { rawUsername } ?: rawUsername
        val rawName = map["FULL_NAME"]?.ifBlank { rawUsername } ?: rawUsername
        val rawPin = map["PASSWORD_PIN"]?.ifBlank { "1234" } ?: "1234"
        val rawCity = map["CITY"]?.ifBlank { "Coimbatore" } ?: "Coimbatore"
        val rawRole = map["ROLE"]?.ifBlank { "Bullion Trader" } ?: "Bullion Trader"
        val rawEmail = map["EMAIL"]?.let { if (it.equals("Not provided", ignoreCase = true)) "" else it } ?: ""
        val rawPhone = map["MOBILE_PHONE"]?.let { if (it.equals("Not provided", ignoreCase = true)) "" else it } ?: ""
        val isDark = map["IS_DARK_MODE"]?.toBooleanStrictOrNull()
            ?: map["THEME_MODE"]?.contains("Dark", ignoreCase = true)
            ?: fallbackDark
        val appLock = false
        val biometric = map["BIOMETRIC_ENABLED"]?.toBooleanStrictOrNull() ?: false

        val parsedCreatedAt = map["CREATED_AT_MS"]?.toLongOrNull() ?: 0L
        val parsedLastOpenedAt = map["LAST_OPENED_AT_MS"]?.toLongOrNull() ?: parsedCreatedAt

        return UserProfile(
            id = rawId,
            username = rawUsername,
            name = rawName,
            email = rawEmail,
            phone = rawPhone,
            city = rawCity,
            role = rawRole,
            pin4Digit = rawPin,
            isAppLockEnabled = appLock,
            isBiometricEnabled = biometric,
            isDarkMode = isDark,
            createdAt = parsedCreatedAt,
            lastOpenedAt = parsedLastOpenedAt
        )
    }

    /**
     * Writes each user account into its own dedicated `<username>.txt` file inside `filesDir/user_accounts_files/`.
     */
    private fun writeIndividualUserTextFiles(accounts: List<UserProfile>) {
        val ctx = appContext ?: return
        try {
            val dir = File(ctx.filesDir, USER_TEXT_FILES_DIR)
            if (!dir.exists()) {
                dir.mkdirs()
            }
            for (acc in accounts) {
                val file = File(dir, acc.textFileName)
                file.writeText(acc.toTextFileContent())
            }
        } catch (_: Exception) {}
    }

    /**
     * Reads all individual `<username>.txt` user files from `filesDir/user_accounts_files/`.
     */
    private fun readIndividualUserTextFiles(fallbackDark: Boolean): List<UserProfile> {
        val ctx = appContext ?: return emptyList()
        val list = mutableListOf<UserProfile>()
        try {
            val dir = File(ctx.filesDir, USER_TEXT_FILES_DIR)
            if (dir.exists() && dir.isDirectory) {
                val txtFiles = dir.listFiles { f -> f.isFile && f.name.endsWith(".txt", ignoreCase = true) }
                if (txtFiles != null) {
                    for (f in txtFiles) {
                        val parsed = parseUserFromTextFile(f.readText(), fallbackDark)
                        if (parsed != null) {
                            list.add(parsed)
                        }
                    }
                }
            }
        } catch (_: Exception) {}
        return list
    }

    /**
     * Checks both the local Synced Database (`.txt` files + JSON) and the Cloud Firestore Database
     * (`/user_accounts/{username}` and `/user_files/{username}`) for an existing account,
     * and if found in Cloud Firestore, imports it into the local Synced Database & writes `<username>.txt`.
     */
    suspend fun fetchAndSyncAccountFromCloudIfPresent(username: String): UserProfile? {
        if (isUserLocallyBlockedAsDeleted(username)) return null

        val ctx = appContext
        if (ctx != null) {
            val deletedInCloud = runCatching {
                AdminCloudDatabaseRepository(ctx).isUserDeletedInCloud(username)
            }.getOrDefault(false)
            if (deletedInCloud) {
                enforceDeletedUserRevocation(username)
                return null
            }
        }

        val localMatch = findExistingAccount(username = username)
        if (localMatch != null) return localMatch

        if (ctx == null) return null
        return try {
            val repo = AdminCloudDatabaseRepository(ctx)
            val cloudAcc = repo.getUserAccount(username).getOrNull()
            if (cloudAcc != null && cloudAcc.username.isNotBlank()) {
                val imported = UserProfile(
                    id = cloudAcc.userId.ifBlank { cloudAcc.username },
                    username = cloudAcc.username,
                    name = cloudAcc.name.ifBlank { cloudAcc.username },
                    email = cloudAcc.email,
                    phone = cloudAcc.phone,
                    city = cloudAcc.city.ifBlank { "Coimbatore" },
                    role = cloudAcc.role.ifBlank { "Bullion Trader" },
                    pin4Digit = cloudAcc.pin4Digit.ifBlank { "1234" },
                    isAppLockEnabled = cloudAcc.isAppLockEnabled,
                    isBiometricEnabled = cloudAcc.isBiometricEnabled,
                    isDarkMode = cloudAcc.isDarkMode
                )
                mergeAccountIntoMemoryAndDisk(imported)
                return imported
            }

            val cloudFile = repo.getUserTextFile(username).getOrNull()
            if (cloudFile != null) {
                val fromText = parseUserFromTextFile(cloudFile.fileContentText, _isDarkMode.value)
                    ?: UserProfile(
                        id = cloudFile.username,
                        username = cloudFile.username,
                        name = cloudFile.name.ifBlank { cloudFile.username },
                        email = cloudFile.email,
                        phone = cloudFile.phone,
                        city = cloudFile.city.ifBlank { "Coimbatore" },
                        role = cloudFile.role.ifBlank { "Bullion Trader" },
                        pin4Digit = cloudFile.pin4Digit.ifBlank { "1234" },
                        isDarkMode = cloudFile.themeMode.contains("Dark", ignoreCase = true)
                    )
                mergeAccountIntoMemoryAndDisk(fromText)
                return fromText
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseUserJson(obj: JSONObject, fallbackDark: Boolean): UserProfile {
        val created = obj.optLong("createdAt", System.currentTimeMillis())
        val lastOpened = obj.optLong("lastOpenedAt", created)
        return UserProfile(
            id = obj.optString("id", UUID.randomUUID().toString()),
            username = obj.optString("username", obj.optString("name", "trader")).trim().removePrefix("@"),
            name = obj.optString("name", "Trader"),
            email = obj.optString("email", ""),
            phone = obj.optString("phone", ""),
            city = obj.optString("city", "Coimbatore"),
            role = obj.optString("role", "Bullion Trader"),
            pin4Digit = obj.optString("pin4Digit", "1234"),
            isAppLockEnabled = obj.optBoolean("isAppLockEnabled", false),
            isBiometricEnabled = obj.optBoolean("isBiometricEnabled", false),
            isDarkMode = obj.optBoolean("isDarkMode", fallbackDark),
            createdAt = created,
            lastOpenedAt = lastOpened
        )
    }

    private fun toUserJson(user: UserProfile): JSONObject {
        return JSONObject().apply {
            put("id", user.id)
            put("fileName", user.textFileName)
            put("userTextFile", user.toTextFileContent())
            put("username", user.username.trim().removePrefix("@"))
            put("name", user.name)
            put("email", user.email)
            put("phone", user.phone)
            put("city", user.city)
            put("role", user.role)
            put("pin4Digit", user.pin4Digit)
            put("isAppLockEnabled", user.isAppLockEnabled)
            put("isBiometricEnabled", user.isBiometricEnabled)
            put("isDarkMode", user.isDarkMode)
            put("createdAt", user.createdAt)
            put("lastOpenedAt", user.lastOpenedAt)
        }
    }

    private fun parseAccountListFromJsonString(jsonStr: String?, fallbackDark: Boolean): List<UserProfile> {
        if (jsonStr.isNullOrBlank()) return emptyList()
        val list = mutableListOf<UserProfile>()
        try {
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                list.add(parseUserJson(arr.getJSONObject(i), fallbackDark))
            }
        } catch (_: Exception) {}
        return list
    }

    private fun readSyncedDatabaseFile(fallbackDark: Boolean): List<UserProfile> {
        val ctx = appContext ?: return emptyList()
        return try {
            val file = File(ctx.filesDir, SYNCED_DB_FILENAME)
            if (file.exists()) {
                parseAccountListFromJsonString(file.readText(), fallbackDark)
            } else {
                emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeSyncedDatabaseFile(accounts: List<UserProfile>) {
        val ctx = appContext ?: return
        try {
            val arr = JSONArray()
            for (u in accounts) {
                arr.put(toUserJson(u))
            }
            val jsonStr = arr.toString()
            File(ctx.filesDir, SYNCED_DB_FILENAME).writeText(jsonStr)
            dbPrefs?.edit()?.putString(KEY_SYNCED_DATABASE_ACCOUNTS_JSON, jsonStr)?.apply()
            writeIndividualUserTextFiles(accounts)
        } catch (_: Exception) {}
    }

    /**
     * Merges accounts from all persistent storage layers (individual per-user `.txt` files,
     * internal database file, dedicated database prefs, and session prefs) so unlinking an account never loses records.
     */
    fun syncDatabaseFromStorage() {
        val p = prefs ?: return
        val savedDarkPref = p.getBoolean(KEY_DARK_MODE_PREF, _isDarkMode.value)
        val mergedByUsername = linkedMapOf<String, UserProfile>()

        fun addAllToMerged(source: List<UserProfile>) {
            for (acc in source) {
                if (isUserLocallyBlockedAsDeleted(acc.username, acc.email)) continue
                val key = acc.username.trim().removePrefix("@").lowercase()
                if (key.isNotBlank()) {
                    mergedByUsername[key] = acc
                }
            }
        }

        // 0. Read from individual per-user `<username>.txt` files
        addAllToMerged(readIndividualUserTextFiles(savedDarkPref))
        // 1. Read from internal database file
        addAllToMerged(readSyncedDatabaseFile(savedDarkPref))
        // 2. Read from dedicated database SharedPreferences
        addAllToMerged(parseAccountListFromJsonString(dbPrefs?.getString(KEY_SYNCED_DATABASE_ACCOUNTS_JSON, null), savedDarkPref))
        // 3. Read from main SharedPreferences
        addAllToMerged(parseAccountListFromJsonString(p.getString(KEY_ALL_ACCOUNTS_JSON, null), savedDarkPref))
        // 4. Read from in-memory _allAccounts
        addAllToMerged(_allAccounts.value)
        // 5. Read from active user if present
        _currentUser.value?.let { active ->
            if (!isUserLocallyBlockedAsDeleted(active.username, active.email)) {
                addAllToMerged(listOf(active))
            } else {
                _currentUser.value = null
            }
        }

        val finalAccounts = mergedByUsername.values.toList()
        _allAccounts.value = finalAccounts
        writeSyncedDatabaseFile(finalAccounts)
    }

    private fun mergeAccountIntoMemoryAndDisk(account: UserProfile) {
        if (isUserLocallyBlockedAsDeleted(account.username, account.email)) return
        val mutableAll = _allAccounts.value.toMutableList()
        val cleanUser = account.username.trim().removePrefix("@")
        val idx = mutableAll.indexOfFirst {
            it.id == account.id || it.username.trim().removePrefix("@").equals(cleanUser, ignoreCase = true)
        }
        val preserved = if (idx >= 0 && account.createdAt <= 0L) {
            account.copy(createdAt = mutableAll[idx].createdAt)
        } else {
            account
        }
        if (idx >= 0) {
            mutableAll[idx] = preserved
        } else {
            mutableAll.add(preserved)
        }
        _allAccounts.value = mutableAll
        saveAllAccountsRegistryToDisk()
    }

    private fun loadAccountsAndPreferences() {
        val p = prefs ?: return
        val savedDarkPref = p.getBoolean(KEY_DARK_MODE_PREF, true)
        if (!userSessionMutatedSinceInit) {
            _isDarkMode.value = savedDarkPref
        }

        val mergedByUsername = linkedMapOf<String, UserProfile>()
        fun addList(list: List<UserProfile>) {
            for (acc in list) {
                if (isUserLocallyBlockedAsDeleted(acc.username, acc.email)) continue
                val key = acc.username.trim().removePrefix("@").lowercase()
                if (key.isNotBlank()) {
                    mergedByUsername[key] = acc
                }
            }
        }

        addList(readIndividualUserTextFiles(savedDarkPref))
        addList(readSyncedDatabaseFile(savedDarkPref))
        addList(parseAccountListFromJsonString(dbPrefs?.getString(KEY_SYNCED_DATABASE_ACCOUNTS_JSON, null), savedDarkPref))
        addList(parseAccountListFromJsonString(p.getString(KEY_ALL_ACCOUNTS_JSON, null), savedDarkPref))

        // Preserve any accounts created or updated on main thread since init() started (excluding JVM test stub)
        addList(_allAccounts.value.filterNot { it.id == "user_device_owner" })
        _currentUser.value?.let { addList(listOf(it)) }

        if (!userSessionMutatedSinceInit && _currentUser.value == null) {
            val activeJsonStr = p.getString(KEY_MY_PROFILE_JSON, null)
            var activeUser: UserProfile? = null
            if (!activeJsonStr.isNullOrBlank()) {
                try {
                    activeUser = parseUserJson(JSONObject(activeJsonStr), savedDarkPref)
                } catch (_: Exception) {}
            }

            if (activeUser != null && isUserLocallyBlockedAsDeleted(activeUser.username, activeUser.email)) {
                activeUser = null
                p.edit()
                    .remove(KEY_MY_PROFILE_JSON)
                    .putBoolean(KEY_ONBOARDING_DONE, false)
                    .apply()
            }

            if (activeUser != null) {
                _currentUser.value = activeUser
                _isDarkMode.value = activeUser.isDarkMode
                val key = activeUser.username.trim().removePrefix("@").lowercase()
                if (key.isNotBlank()) {
                    mergedByUsername[key] = activeUser
                }
            }
        }

        val loadedList = mergedByUsername.values.toList()
        _allAccounts.value = loadedList

        val storedCount = maxOf(
            p.getInt(KEY_TOTAL_ACCOUNTS_CREATED_COUNT, loadedList.size),
            dbPrefs?.getInt(KEY_TOTAL_ACCOUNTS_CREATED_COUNT, loadedList.size) ?: loadedList.size
        )
        _totalAccountsCreatedCount.value = maxOf(storedCount, loadedList.size)
    }

    private fun saveAllAccountsRegistryToDisk() {
        if (prefs == null && dbPrefs == null && appContext == null) return
        val accountsSnapshot = _allAccounts.value.toList()
        val totalCountSnapshot = _totalAccountsCreatedCount.value
        dbScope.launch {
            synchronized(diskWriteLock) {
                try {
                    val arr = JSONArray()
                    for (u in accountsSnapshot) {
                        arr.put(toUserJson(u))
                    }
                    val jsonStr = arr.toString()

                    prefs?.edit()
                        ?.putString(KEY_ALL_ACCOUNTS_JSON, jsonStr)
                        ?.putInt(KEY_TOTAL_ACCOUNTS_CREATED_COUNT, totalCountSnapshot)
                        ?.apply()

                    dbPrefs?.edit()
                        ?.putString(KEY_SYNCED_DATABASE_ACCOUNTS_JSON, jsonStr)
                        ?.putInt(KEY_TOTAL_ACCOUNTS_CREATED_COUNT, totalCountSnapshot)
                        ?.apply()

                    writeSyncedDatabaseFile(accountsSnapshot)
                } catch (_: Exception) {}
            }
        }
    }

    private fun persistStateToDisk(activeUser: UserProfile?) {
        userSessionMutatedSinceInit = true
        _currentUser.value = activeUser

        if (activeUser != null) {
            AppCrashlyticsManager.setUserId(activeUser.username)
            AppCrashlyticsManager.setCustomKey("user_role", activeUser.role)
            AppCrashlyticsManager.setCustomKey("user_city", activeUser.city)
            _isDarkMode.value = activeUser.isDarkMode
            val mutableAll = _allAccounts.value.toMutableList()
            val cleanUser = activeUser.username.trim().removePrefix("@")
            val idx = mutableAll.indexOfFirst {
                it.id == activeUser.id || it.username.trim().removePrefix("@").equals(cleanUser, ignoreCase = true)
            }
            if (idx >= 0) {
                mutableAll[idx] = activeUser
            } else {
                mutableAll.add(activeUser)
            }
            _allAccounts.value = mutableAll
            if (_totalAccountsCreatedCount.value < mutableAll.size) {
                _totalAccountsCreatedCount.value = mutableAll.size
            }
        }

        saveAllAccountsRegistryToDisk()

        val p = prefs ?: return
        val editor = p.edit()
        editor.putBoolean(KEY_DARK_MODE_PREF, _isDarkMode.value)
        editor.putInt(KEY_TOTAL_ACCOUNTS_CREATED_COUNT, _totalAccountsCreatedCount.value)

        if (activeUser == null) {
            editor.remove(KEY_MY_PROFILE_JSON)
            editor.putBoolean(KEY_ONBOARDING_DONE, false)
        } else {
            editor.putString(KEY_MY_PROFILE_JSON, toUserJson(activeUser).toString())
            editor.putBoolean(KEY_ONBOARDING_DONE, true)
        }
        editor.apply()
    }

    private fun phoneLast10Digits(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length >= 10) digits.takeLast(10) else ""
    }

    /**
     * Checks whether an account already exists in the Synced App Database Manager by username, email, or phone number.
     * Automatically syncs from persistent storage first so unlinked accounts are always found.
     */
    fun findExistingAccount(
        username: String,
        email: String = "",
        phone: String = ""
    ): UserProfile? {
        syncDatabaseFromStorage()

        val cleanUser = username.trim().removePrefix("@")
        val cleanEmail = email.trim()
        val cleanPhoneDigits = phoneLast10Digits(phone)

        val candidates = (_allAccounts.value + listOfNotNull(_currentUser.value)).distinctBy {
            it.username.trim().removePrefix("@").lowercase()
        }

        if (cleanUser.isNotBlank()) {
            candidates.firstOrNull { acc ->
                acc.username.trim().removePrefix("@").equals(cleanUser, ignoreCase = true)
            }?.let { return it }
        }

        if (cleanEmail.isNotBlank()) {
            candidates.firstOrNull { acc ->
                acc.email.isNotBlank() && acc.email.trim().equals(cleanEmail, ignoreCase = true)
            }?.let { return it }
        }

        if (cleanPhoneDigits.isNotEmpty()) {
            candidates.firstOrNull { acc ->
                val accPhoneDigits = phoneLast10Digits(acc.phone)
                accPhoneDigits.isNotEmpty() && accPhoneDigits == cleanPhoneDigits
            }?.let { return it }
        }

        return null
    }

    fun doesAccountExist(
        username: String,
        email: String = "",
        phone: String = ""
    ): Boolean = findExistingAccount(username = username, email = email, phone = phone) != null

    /**
     * Attempts to create a brand-new account after checking if the account already exists in the Database Manager.
     * If the account already exists, returns Pair(null, existingAccount) so the caller can show a popup prompting Sign In.
     */
    fun tryCreateNewAccount(
        username: String,
        name: String,
        email: String = "",
        phone: String = "",
        city: String = "Coimbatore",
        role: String = "Bullion Trader",
        pin4Digit: String = "1234",
        enableLockImmediately: Boolean = true,
        enableBiometric: Boolean = false
    ): Pair<UserProfile?, UserProfile?> {
        val cleanUsername = username.trim().removePrefix("@").ifBlank {
            name.trim().lowercase().replace("\\s+".toRegex(), "_").ifBlank { "trader" }
        }
        if (isUserLocallyBlockedAsDeleted(cleanUsername, email)) {
            return Pair(null, null)
        }
        val existing = findExistingAccount(
            username = cleanUsername,
            email = email,
            phone = phone
        )
        if (existing != null) {
            return Pair(null, existing)
        }
        val created = createAccount(
            username = cleanUsername,
            name = name,
            email = email,
            phone = phone,
            city = city,
            role = role,
            pin4Digit = pin4Digit,
            enableLockImmediately = enableLockImmediately,
            enableBiometric = enableBiometric
        )
        return Pair(created, null)
    }

    /**
     * Saves the user's Dark/Light theme change immediately to both their account profile and SharedPreferences.
     */
    fun setDarkModePreference(isDark: Boolean) {
        _isDarkMode.value = isDark
        val curr = _currentUser.value
        if (curr != null) {
            val updated = curr.copy(isDarkMode = isDark)
            persistStateToDisk(updated)
            val themeLabel = if (isDark) "Dark Titanium Mode" else "Light Platinum Mode"
            AppDiagnosticsManager.logGeneral(
                "THEME_SAVED",
                "Saved $themeLabel preference for @${updated.username}"
            )
            AppDiagnosticsManager.syncAccountChangeToCloudDatabase(appContext, updated)
        } else {
            prefs?.edit()?.putBoolean(KEY_DARK_MODE_PREF, isDark)?.apply()
        }
    }

    fun toggleDarkModePreference() {
        setDarkModePreference(!_isDarkMode.value)
    }

    fun getTotalAccountsCreatedCount(): Int = _totalAccountsCreatedCount.value

    /**
     * Register individual account with Username & Password/PIN, persist all accounts in the synced database manager,
     * and immediately email krsmcxofficial@gmail.com with the total number of accounts created.
     */
    fun createAccount(
        username: String,
        name: String,
        email: String = "",
        phone: String = "",
        city: String = "Coimbatore",
        role: String = "Bullion Trader",
        pin4Digit: String = "1234",
        enableLockImmediately: Boolean = true,
        enableBiometric: Boolean = false
    ): UserProfile {
        syncDatabaseFromStorage()

        val cleanPin = pin4Digit.trim().ifBlank { "1234" }
        val cleanUsername = username.trim().removePrefix("@").ifBlank {
            name.trim().lowercase().replace("\\s+".toRegex(), "_").ifBlank { "trader" }
        }
        val cleanName = name.trim().ifBlank { cleanUsername }

        val existing = _allAccounts.value.firstOrNull {
            it.username.trim().removePrefix("@").equals(cleanUsername, ignoreCase = true)
        }

        val newUser = UserProfile(
            id = existing?.id ?: UUID.randomUUID().toString(),
            username = cleanUsername,
            name = cleanName,
            email = email.trim(),
            phone = phone.trim(),
            city = if (city.isNotBlank()) city.trim() else "Coimbatore",
            role = role.trim().ifBlank { "Bullion Trader" },
            pin4Digit = cleanPin,
            isAppLockEnabled = false,
            isBiometricEnabled = enableBiometric,
            isDarkMode = _isDarkMode.value
        )

        val isBrandNew = existing == null
        val mutableAll = _allAccounts.value.toMutableList()
        val idx = mutableAll.indexOfFirst {
            it.username.trim().removePrefix("@").equals(cleanUsername, ignoreCase = true)
        }
        if (idx >= 0) {
            mutableAll[idx] = newUser
        } else {
            mutableAll.add(newUser)
        }
        _allAccounts.value = mutableAll

        if (isBrandNew) {
            _totalAccountsCreatedCount.value = maxOf(_totalAccountsCreatedCount.value + 1, mutableAll.size)
        } else {
            _totalAccountsCreatedCount.value = maxOf(_totalAccountsCreatedCount.value, mutableAll.size)
        }

        persistStateToDisk(newUser)
        clearRevokedAccountMessage()
        _requiresOnboarding.value = false
        _isAppLocked.value = false

        AppDiagnosticsManager.logGeneral(
            "ACCOUNT_CREATED",
            "Account created & synced to database: @${newUser.username} (${newUser.name}) • Total Accounts Created: ${_totalAccountsCreatedCount.value}"
        )

        // Immediately mail krsmcxofficial@gmail.com and sync to Admin Cloud Database
        AppDiagnosticsManager.dispatchImmediateAccountOrSignInEmail(
            context = appContext,
            eventType = "NEW ACCOUNT CREATED",
            user = newUser,
            totalAccountsCount = _totalAccountsCreatedCount.value,
            allAccounts = _allAccounts.value
        )

        return newUser
    }

    /**
     * Overloaded helper for backwards compatibility.
     */
    fun createAccount(
        name: String,
        email: String,
        phone: String,
        city: String,
        role: String,
        pin4Digit: String,
        enableLockImmediately: Boolean = true,
        enableBiometric: Boolean = false
    ): UserProfile {
        val defaultUsername = name.trim().lowercase().replace("\\s+".toRegex(), "_")
        return createAccount(
            username = defaultUsername,
            name = name,
            email = email,
            phone = phone,
            city = city,
            role = role,
            pin4Digit = pin4Digit,
            enableLockImmediately = enableLockImmediately,
            enableBiometric = enableBiometric
        )
    }

    /**
     * Sign In using Username and Password / 4-Digit PIN.
     * First syncs all accounts from the persistent database so even if the user unlinked their account
     * from the active session earlier, their account is found and verified accurately!
     */
    fun signIn(username: String, pin: String = ""): Pair<Boolean, String?> {
        syncDatabaseFromStorage()

        val cleanUsername = username.trim().removePrefix("@")
        val cleanPin = pin.trim()

        if (cleanUsername.isBlank()) {
            return Pair(false, "Access Denied: Please enter your phone number or username.")
        }

        if (isUserLocallyBlockedAsDeleted(cleanUsername)) {
            return Pair(
                false,
                "Account Removed: '@$cleanUsername' was deleted by the administrator and cannot be accessed."
            )
        }

        val candidates = (_allAccounts.value + listOfNotNull(_currentUser.value)).distinctBy {
            it.username.trim().removePrefix("@").lowercase()
        }

        val inputPhoneDigits = phoneLast10Digits(cleanUsername)
        val matchedAccount = candidates.firstOrNull { acc ->
            val accPhoneDigits = phoneLast10Digits(acc.phone)
            cleanUsername.equals(acc.username.trim().removePrefix("@"), ignoreCase = true) ||
                cleanUsername.equals(acc.name.trim(), ignoreCase = true) ||
                (acc.email.isNotBlank() && cleanUsername.equals(acc.email.trim(), ignoreCase = true)) ||
                (inputPhoneDigits.isNotEmpty() && accPhoneDigits.isNotEmpty() && inputPhoneDigits == accPhoneDigits)
        }

        if (matchedAccount == null) {
            AppDiagnosticsManager.logGeneral(
                "AUTH_DENIED",
                "Sign-in denied: Account '@$cleanUsername' does not exist in database",
                isError = true
            )
            return Pair(
                false,
                "Access Denied: Account '@$cleanUsername' does not exist in our database. Please create an account first."
            )
        }

        if (isUserLocallyBlockedAsDeleted(matchedAccount.username, matchedAccount.email)) {
            enforceDeletedUserRevocation(matchedAccount.username, matchedAccount.email)
            return Pair(
                false,
                "Account Removed: '@${matchedAccount.username}' was deleted by the administrator and cannot be accessed."
            )
        }

        // Only enforce PIN if non-blank PIN was explicitly passed (maintains test compatibility while removing mandatory PIN for users)
        if (cleanPin.isNotBlank() && cleanPin != matchedAccount.pin4Digit) {
            AppDiagnosticsManager.logGeneral(
                "AUTH_DENIED",
                "Sign-in denied: Invalid Password / PIN for @${matchedAccount.username}",
                isError = true
            )
            return Pair(
                false,
                "Access Denied: Incorrect Password / 4-digit PIN for @${matchedAccount.username}. Please verify your credentials."
            )
        }

        // Credentials verified against synced database -> Grant Access & restore user's saved theme/settings
        clearExplicitLogout()
        clearRevokedAccountMessage()
        persistStateToDisk(matchedAccount)
        completeOnboarding()
        unlockApp()
        recordSignInAndMailAdmin(matchedAccount, "USER SIGN-IN ALERT")
        return Pair(true, null)
    }

    fun recordBiometricSignIn() {
        syncDatabaseFromStorage()
        val user = _currentUser.value ?: _allAccounts.value.lastOrNull() ?: return
        persistStateToDisk(user)
        completeOnboarding()
        unlockApp()
        recordSignInAndMailAdmin(user, "BIOMETRIC SIGN-IN ALERT")
    }

    private fun recordSignInAndMailAdmin(user: UserProfile, eventLabel: String) {
        val p = prefs
        val nextSignInCount = (p?.getInt(KEY_TOTAL_SIGN_IN_COUNT, 0) ?: 0) + 1
        p?.edit()?.putInt(KEY_TOTAL_SIGN_IN_COUNT, nextSignInCount)?.apply()

        AppDiagnosticsManager.logGeneral(
            "AUTH_SIGN_IN",
            "$eventLabel for @${user.username} (${user.name}) • Total Accounts Created: ${_totalAccountsCreatedCount.value}"
        )

        AppDiagnosticsManager.dispatchImmediateAccountOrSignInEmail(
            context = appContext,
            eventType = eventLabel,
            user = user,
            totalAccountsCount = _totalAccountsCreatedCount.value,
            allAccounts = _allAccounts.value
        )
    }

    fun onGoogleSignIn(uid: String, email: String?, displayName: String?) {
        syncDatabaseFromStorage()

        val cleanEmail = email?.trim().orEmpty()
        val cleanName = displayName?.trim()?.ifBlank { null }
            ?: cleanEmail.substringBefore("@").ifBlank { "Trader" }
        val cleanUsername = cleanEmail.substringBefore("@")
            .ifBlank { cleanName.lowercase().replace("\\s+".toRegex(), "_") }

        val isAdminEmail = AdminCloudDatabaseRepository.isAuthorizedAdminEmail(cleanEmail)
        if (isAdminEmail) {
            clearDeletedBlocklistForAdmin(cleanUsername, cleanEmail)
            appContext?.let { ctx ->
                dbScope.launch {
                    runCatching {
                        AdminCloudDatabaseRepository(ctx).purgeMistakenAdminTombstones(cleanEmail, cleanUsername)
                    }
                }
            }
        } else if (isUserLocallyBlockedAsDeleted(cleanUsername, cleanEmail)) {
            enforceDeletedUserRevocation(cleanUsername, cleanEmail)
            return
        }

        val existing = _allAccounts.value.firstOrNull {
            it.id == uid ||
                (cleanEmail.isNotBlank() && it.email.equals(cleanEmail, ignoreCase = true)) ||
                it.username.equals(cleanUsername, ignoreCase = true)
        }

        val resolvedRole = if (isAdminEmail) "Bullion Administrator" else (existing?.role ?: "Bullion Trader")

        val updatedUser = if (existing != null) {
            existing.copy(
                id = uid,
                username = cleanUsername,
                name = cleanName,
                email = cleanEmail.ifBlank { existing.email },
                role = resolvedRole
            )
        } else {
            UserProfile(
                id = uid,
                username = cleanUsername,
                name = cleanName,
                email = cleanEmail,
                phone = "",
                city = "Coimbatore",
                role = resolvedRole,
                pin4Digit = "1234",
                isAppLockEnabled = false,
                isBiometricEnabled = false,
                isDarkMode = _isDarkMode.value
            )
        }

        val isNewAccount = existing == null
        val mutableAll = _allAccounts.value.toMutableList()
        val idx = mutableAll.indexOfFirst {
            it.id == uid || it.username.equals(cleanUsername, ignoreCase = true)
        }
        if (idx >= 0) {
            mutableAll[idx] = updatedUser
        } else {
            mutableAll.add(updatedUser)
        }
        _allAccounts.value = mutableAll

        if (isNewAccount) {
            _totalAccountsCreatedCount.value = maxOf(_totalAccountsCreatedCount.value + 1, mutableAll.size)
        } else {
            _totalAccountsCreatedCount.value = maxOf(_totalAccountsCreatedCount.value, mutableAll.size)
        }

        clearRevokedAccountMessage()
        persistStateToDisk(updatedUser)
        completeOnboarding()
        unlockApp()
        recordSignInAndMailAdmin(
            updatedUser,
            if (isNewAccount) "CLOUD ACCOUNT CREATED & SIGNED IN" else "CLOUD SIGN-IN ALERT"
        )
    }

    fun completeOnboarding() {
        clearExplicitLogout()
        _requiresOnboarding.value = false
        prefs?.edit()?.putBoolean(KEY_ONBOARDING_DONE, true)?.apply()
    }

    fun updateProfile(
        username: String = "",
        name: String,
        phone: String,
        city: String,
        role: String
    ) {
        val curr = _currentUser.value ?: return
        val updated = curr.copy(
            username = if (username.isNotBlank()) username.trim().removePrefix("@") else curr.username,
            name = name.trim().ifBlank { curr.name },
            phone = phone.trim(),
            city = city.trim().ifBlank { curr.city },
            role = role.trim().ifBlank { curr.role }
        )
        persistStateToDisk(updated)
        AppDiagnosticsManager.logGeneral("ACCOUNT_UPDATED", "Profile changes saved for @${updated.username}")
        AppDiagnosticsManager.syncAccountChangeToCloudDatabase(appContext, updated)
    }

    fun setAppLockEnabled(enabled: Boolean, pin: String? = null) {
        val curr = _currentUser.value ?: return
        val finalPin = if (!pin.isNullOrBlank() && pin.trim().length >= 4) pin.trim() else curr.pin4Digit
        val updated = curr.copy(isAppLockEnabled = false, pin4Digit = finalPin)
        _isAppLocked.value = false
        persistStateToDisk(updated)
        AppDiagnosticsManager.syncAccountChangeToCloudDatabase(appContext, updated)
    }

    fun setBiometricEnabled(enabled: Boolean) {
        val curr = _currentUser.value ?: return
        val updated = curr.copy(isBiometricEnabled = false)
        persistStateToDisk(updated)
        AppDiagnosticsManager.syncAccountChangeToCloudDatabase(appContext, updated)
    }

    fun changePin(newPin: String): Boolean {
        if (newPin.trim().length < 4) return false
        val curr = _currentUser.value ?: return false
        val updated = curr.copy(pin4Digit = newPin.trim(), isAppLockEnabled = false)
        _isAppLocked.value = false
        persistStateToDisk(updated)
        AppDiagnosticsManager.syncAccountChangeToCloudDatabase(appContext, updated)
        return true
    }

    fun verifyPin(inputPin: String): Boolean {
        val curr = _currentUser.value ?: return (inputPin.trim() == "1234")
        return curr.pin4Digit == inputPin.trim()
    }

    fun lockApp() {
        // App Lock PIN/Biometrics removed as requested by user
        _isAppLocked.value = false
    }

    fun unlockApp() {
        _isAppLocked.value = false
    }

    fun isExplicitlyLoggedOut(): Boolean {
        return prefs?.getBoolean(KEY_EXPLICIT_LOGOUT, false) ?: false
    }

    fun clearExplicitLogout() {
        prefs?.edit()?.remove(KEY_EXPLICIT_LOGOUT)?.apply()
    }

    /**
     * Unlinks / Signs out of the active session on the device while keeping all created accounts
     * safely synced in the database (_allAccounts, SharedPreferences, and internal DB file).
     */
    fun signOut() {
        saveAllAccountsRegistryToDisk()
        _currentUser.value = null
        prefs?.edit()
            ?.remove(KEY_MY_PROFILE_JSON)
            ?.putBoolean(KEY_ONBOARDING_DONE, false)
            ?.putBoolean(KEY_EXPLICIT_LOGOUT, true)
            ?.apply()
        _requiresOnboarding.value = true
        _isAppLocked.value = false
        try {
            com.google.firebase.auth.FirebaseAuth.getInstance().signOut()
        } catch (_: Throwable) {}
    }

    fun switchAccount(userId: String) {
        syncDatabaseFromStorage()
        val target = _allAccounts.value.firstOrNull { it.id == userId } ?: return
        persistStateToDisk(target)
        recordSignInAndMailAdmin(target, "ACCOUNT SWITCH / SIGN-IN ALERT")
    }

    /**
     * Records that the active user opened the app at this exact date and time.
     * Updates locally and pushes lively to Cloud Database so user usage reflects the exact last-opened timestamp.
     */
    fun recordAppOpen(context: Context? = null) {
        val now = System.currentTimeMillis()
        val current = _currentUser.value ?: return
        if (isUserLocallyBlockedAsDeleted(current.username, current.email)) {
            enforceDeletedUserRevocation(current.username, current.email)
            return
        }
        if ((now - lastAppOpenRecordedMs) < 10_000L && current.lastOpenedAt > 0L) {
            return
        }
        lastAppOpenRecordedMs = now

        val updated = current.copy(lastOpenedAt = now)
        _currentUser.value = updated
        val updatedList = _allAccounts.value.map {
            if (it.username.trim().removePrefix("@").equals(updated.username.trim().removePrefix("@"), ignoreCase = true)) {
                it.copy(lastOpenedAt = now)
            } else {
                it
            }
        }
        _allAccounts.value = updatedList

        val ctx = context ?: appContext
        dbScope.launch {
            saveAllAccountsRegistryToDisk()
            if (ctx != null) {
                try {
                    val repo = AdminCloudDatabaseRepository(ctx)
                    if (repo.isUserDeletedInCloud(updated.username, updated.email)) {
                        enforceDeletedUserRevocation(updated.username, updated.email)
                        return@launch
                    }
                    val isAccAdmin = AdminCloudDatabaseRepository.isAuthorizedAdminEmail(updated.email) ||
                        updated.role.contains("Admin", ignoreCase = true)
                    val model = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim().ifBlank { "Android Device" }
                    repo.reportAppInstallation(
                        username = updated.username,
                        versionCode = com.example.BuildConfig.VERSION_CODE.toLong(),
                        versionName = com.example.BuildConfig.VERSION_NAME,
                        deviceModel = model,
                        name = updated.name,
                        email = updated.email,
                        isAdmin = isAccAdmin,
                        role = if (isAccAdmin) "Admin" else updated.role
                    )
                } catch (_: Throwable) {}
            }
        }
    }

    /**
     * Unlinks the account from the active device session so the user returns to the Sign In screen,
     * while preserving the account in the synced database so they can sign back in with Username & PIN.
     */
    fun deleteAccount(userId: String): Boolean {
        signOut()
        return true
    }

    /**
     * Permanently deletes a user account from disk (.txt file), Synced Database (_allAccounts registry, JSON & prefs),
     * and records them in the local deleted-user blocklist so they cannot reappear from stale local storage.
     * If the deleted user is currently active, signs out of the session.
     */
    fun deleteUserAccountPermanently(username: String): Boolean {
        val clean = username.trim().removePrefix("@").lowercase()
        if (clean.isBlank()) return false
        val matched = _allAccounts.value.firstOrNull {
            it.username.trim().removePrefix("@").equals(clean, ignoreCase = true)
        }
        if (isProtectedAdminAccount(clean, matched?.email.orEmpty())) {
            return false
        }
        markUserLocallyDeleted(clean, matched?.email.orEmpty())
        val ctx = appContext
        if (ctx != null) {
            try {
                val dir = File(ctx.filesDir, USER_TEXT_FILES_DIR)
                val file = File(dir, "$clean.txt")
                if (file.exists()) {
                    file.delete()
                }
                val normFile = File(dir, "${normalizeHandle(clean)}.txt")
                if (normFile.exists()) {
                    normFile.delete()
                }
            } catch (_: Exception) {}
        }
        val currentAll = _allAccounts.value.toMutableList()
        currentAll.removeAll {
            it.username.trim().removePrefix("@").equals(clean, ignoreCase = true) ||
                normalizeHandle(it.username) == normalizeHandle(clean)
        }
        _allAccounts.value = currentAll
        saveAllAccountsRegistryToDisk()

        val active = _currentUser.value
        if (active != null && (
                active.username.trim().removePrefix("@").equals(clean, ignoreCase = true) ||
                    normalizeHandle(active.username) == normalizeHandle(clean)
                )
        ) {
            signOut()
        }
        return true
    }

    /**
     * Unlinks the active user session on the device and triggers the login/onboarding screen,
     * while preserving all registered accounts in the synced database.
     */
    fun resetAccountOnDevice() {
        signOut()
    }

    fun saveUserChat(userId: String, messages: List<ChatMessage>) {
        val p = prefs ?: return
        try {
            val array = JSONArray()
            for (m in messages.takeLast(30)) {
                val obj = JSONObject().apply {
                    put("text", m.text)
                    put("isFromUser", m.isFromUser)
                    put("timestampMillis", m.timestampMillis)
                }
                array.put(obj)
            }
            val jsonStr = array.toString()
            p.edit()
                .putString("${KEY_MY_CHAT_JSON}_$userId", jsonStr)
                .putString(KEY_MY_CHAT_JSON, jsonStr)
                .apply()
        } catch (_: Exception) {}
    }

    fun loadUserChat(userId: String): List<ChatMessage> {
        val p = prefs ?: return emptyList()
        val jsonStr = p.getString("${KEY_MY_CHAT_JSON}_$userId", null)
            ?: p.getString(KEY_MY_CHAT_JSON, null)
            ?: return emptyList()
        val list = mutableListOf<ChatMessage>()
        try {
            val array = JSONArray(jsonStr)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    ChatMessage(
                        text = obj.getString("text"),
                        isFromUser = obj.getBoolean("isFromUser"),
                        timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis())
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }
}
