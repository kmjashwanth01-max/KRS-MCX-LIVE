package com.example.data.repository

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.R
import com.example.data.VijayBullionFeed
import com.example.util.AppCrashlyticsManager
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val auth = try {
        FirebaseAuth.getInstance()
    } catch (_: Exception) {
        null
    }
    val currentUser = auth?.currentUser

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

@IgnoreExtraProperties
data class CloudUserAccount(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fileName: String = "",
    val userTextFile: String = "",
    val username: String = "",
    val name: String = "",
    val email: String = "",
    val phone: String = "",
    val city: String = "Coimbatore",
    val role: String = "Bullion Trader",
    val pin4Digit: String = "1234",
    @get:PropertyName("isDarkMode") val isDarkMode: Boolean = true,
    @get:PropertyName("isAppLockEnabled") val isAppLockEnabled: Boolean = false,
    @get:PropertyName("isBiometricEnabled") val isBiometricEnabled: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class CloudUserFile(
    @DocumentId val id: String = "",
    val fileName: String = "",
    val userInfoText: String = "",
    val fileContentText: String = "",
    val username: String = "",
    val name: String = "",
    val pin4Digit: String = "1234",
    val city: String = "Coimbatore",
    val role: String = "Bullion Trader",
    val email: String = "",
    val phone: String = "",
    val themeMode: String = "Dark Titanium Mode",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class CloudLoginEvent(
    @DocumentId val id: String = "",
    val userId: String = "",
    val username: String = "",
    val name: String = "",
    val eventType: String = "",
    val savedTheme: String = "Dark",
    val totalAccountsCount: Long = 1L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@IgnoreExtraProperties
data class CloudAdminMailLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val recipientEmail: String = "krsmcxofficial@gmail.com",
    val subject: String = "",
    val body: String = "",
    val eventType: String = "",
    val totalAccountsCount: Long = 1L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@IgnoreExtraProperties
data class CloudAnnouncement(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val title: String = "",
    val message: String = "",
    val priority: String = "normal",
    @get:PropertyName("isActive") val isActive: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class CloudDeletedUser(
    @DocumentId val id: String = "",
    val accountId: String = "",
    val username: String = "",
    val deletedBy: String = "",
    val reason: String = "",
    @ServerTimestamp val deletedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class CloudAppUpdateConfig(
    @DocumentId val id: String = "",
    val latestVersionCode: Long = 1L,
    val latestVersionName: String = "1.0",
    val apkDownloadUrl: String = "",
    val releaseNotes: String = "",
    @get:PropertyName("isForceUpdate") val isForceUpdate: Boolean = false,
    @get:PropertyName("isUpdateEnabled") val isUpdateEnabled: Boolean = false,
    val updatedBy: String = "",
    val targetUsername: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun appliesToUser(username: String?): Boolean {
        val target = targetUsername.trim().removePrefix("@").lowercase()
        if (target.isBlank() || target == "all" || target == "*") return true
        val current = username.orEmpty().trim().removePrefix("@").lowercase()
        return current.isNotBlank() && current == target
    }

    /**
     * Deterministic release fingerprint used to suppress duplicate update popups once a user
     * has downloaded this release, and automatically re-notify as soon as Admin publishes a new one.
     */
    fun releaseKey(): String {
        val normName = latestVersionName.trim().lowercase()
        val normUrlHash = apkDownloadUrl.trim().hashCode()
        val normTarget = targetUsername.trim().removePrefix("@").lowercase()
        return "v${latestVersionCode}_${normName}_${normUrlHash}_${normTarget}"
    }
}

@IgnoreExtraProperties
data class CloudAppInstallation(
    @DocumentId val id: String = "",
    val username: String = "",
    val name: String = "",
    val email: String = "",
    @get:PropertyName("isAdmin") val isAdmin: Boolean = false,
    val role: String = "User",
    val versionCode: Long = 1L,
    val versionName: String = "1.0",
    val deviceModel: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun isAdminInstallation(): Boolean =
        isAdmin ||
            AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail(username, email) ||
            role.contains("Admin", ignoreCase = true)
}

@IgnoreExtraProperties
data class CloudUpdateDownload(
    @DocumentId val id: String = "",
    val username: String = "",
    val name: String = "",
    val email: String = "",
    @get:PropertyName("isAdmin") val isAdmin: Boolean = false,
    val role: String = "User",
    val versionCode: Long = 1L,
    val versionName: String = "1.0",
    val releaseKey: String = "",
    val deviceModel: String = "",
    val downloadMethod: String = "in_app",
    @ServerTimestamp val downloadedAt: Timestamp? = null
) {
    fun isAdminDownload(): Boolean =
        isAdmin ||
            AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail(username, email) ||
            role.contains("Admin", ignoreCase = true)
}

@IgnoreExtraProperties
data class CloudAppUpdateRecord(
    @DocumentId val id: String = "",
    val versionCode: Long = 1L,
    val versionName: String = "1.0",
    val apkDownloadUrl: String = "",
    val releaseNotes: String = "",
    @get:PropertyName("isForceUpdate") val isForceUpdate: Boolean = false,
    @get:PropertyName("isUpdateEnabled") val isUpdateEnabled: Boolean = false,
    val targetUsername: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toConfig(): CloudAppUpdateConfig = CloudAppUpdateConfig(
        id = id,
        latestVersionCode = versionCode,
        latestVersionName = versionName,
        apkDownloadUrl = apkDownloadUrl,
        releaseNotes = releaseNotes,
        isForceUpdate = isForceUpdate,
        isUpdateEnabled = isUpdateEnabled,
        updatedBy = updatedBy,
        targetUsername = targetUsername,
        updatedAt = updatedAt ?: createdAt
    )
}

/**
 * Separate Google Cloud Firestore Repository for Admin-controlled accounts, individual user text files,
 * login events, mail logs, and real-time official announcements.
 *
 * Security invariants:
 * - Always initialized with context.getString(R.string.firestore_database_id).
 * - Syncs each user into both `/user_files/{accountId}` (`<username>.txt`) and `/user_accounts/{accountId}`
 *   with all details (username, PIN, city, role, email, phone, theme, etc.) formatted in plain text.
 * - Also performs a direct parallel HTTPS REST write to Cloud Firestore when initialized with an Android Context
 *   so updates appear in the Firebase Console immediately even if the local gRPC queue had stale cached entries.
 */
class AdminCloudDatabaseRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
    private val appContext: Context? = null
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        auth = Firebase.auth,
        appContext = context.applicationContext
    )

    companion object {
        private const val CLOUD_PROJECT_ID = "gen-lang-client-0250894533"

        const val CURRENT_RELEASE_VERSION_CODE = 6L
        const val CURRENT_RELEASE_VERSION_NAME = "6.0"
        const val V6_RELEASE_NOTES =
            "• 1-Second Live Feeds & Spot Cent Sync: Continuous 1-second live price updates across all bullion tables and Spot Cent ($), powered by KRS Live Feed.\n" +
            "• Clean KRS Terminal UI & Smooth Transitions: Crisp opaque Material 3 surfaces, pinned top header & market status banner, solid bottom navigation bar, and smooth 60–120fps scrolling across every screen.\n" +
            "• Smart One-Time Announcements: Historical notices stay silent on launch; only newly released Admin announcements pop up once."
        const val V4_RELEASE_NOTES = V6_RELEASE_NOTES

        val ADMIN_EMAILS = setOf(
            "kmjashwanth01@gmail.com",
            "krsmcxofficial@gmail.com",
            "ks95025@gmail.com"
        )

        val ADMIN_USERNAMES = ADMIN_EMAILS.map { it.substringBefore("@") }.toSet()

        fun isAuthorizedAdminEmail(email: String?): Boolean {
            val normalized = email?.trim()?.lowercase().orEmpty()
            return normalized.isNotBlank() && normalized in ADMIN_EMAILS
        }

        fun isAuthorizedAdminUsernameOrEmail(username: String?, email: String?): Boolean {
            if (isAuthorizedAdminEmail(email)) return true
            val cleanUser = username?.trim()?.removePrefix("@")?.lowercase().orEmpty()
            return cleanUser.isNotBlank() && (cleanUser in ADMIN_USERNAMES || cleanUser in ADMIN_EMAILS)
        }

        private val restHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(6000, TimeUnit.MILLISECONDS)
                .readTimeout(6000, TimeUnit.MILLISECONDS)
                .build()
        }

        fun normalizeAccountId(rawUsernameOrId: String): String {
            val cleaned = rawUsernameOrId.trim().removePrefix("@").lowercase()
                .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                .take(128)
            return cleaned.ifBlank { "trader" }
        }

        /**
         * Single-line readable summary of all user information so it is immediately visible
         * without expanding multi-line text in the Firebase Console.
         */
        fun buildUserSingleLineSummary(
            username: String,
            name: String,
            pin4Digit: String,
            city: String,
            role: String,
            email: String,
            phone: String,
            isDarkMode: Boolean,
            isAppLockEnabled: Boolean,
            isBiometricEnabled: Boolean
        ): String {
            val cleanUser = username.trim().removePrefix("@").ifBlank { "trader" }
            val themeLabel = if (isDarkMode) "Dark Titanium Mode" else "Light Platinum Mode"
            return "FILE: ${normalizeAccountId(cleanUser)}.txt | USERNAME: @$cleanUser | PIN: $pin4Digit | CITY: ${city.ifBlank { "Coimbatore" }} | FULL NAME: ${name.ifBlank { cleanUser }} | ROLE: ${role.ifBlank { "Bullion Trader" }} | PHONE: ${phone.ifBlank { "Not provided" }} | EMAIL: ${email.ifBlank { "Not provided" }} | THEME: $themeLabel | APP LOCK: ${if (isAppLockEnabled) "ON" else "OFF"} | BIOMETRIC: ${if (isBiometricEnabled) "ON" else "OFF"}"
        }

        /**
         * Builds the formatted plain-text file content (`<username>.txt`) for an individual user.
         * Includes Username, Password / 4-Digit PIN, City, Full Name, Role, Email, Mobile Phone,
         * Theme Mode, App Lock, and Biometric settings in human-readable text form.
         */
        fun buildUserTextFileContent(
            userId: String,
            username: String,
            name: String,
            pin4Digit: String,
            city: String,
            role: String,
            email: String,
            phone: String,
            isDarkMode: Boolean,
            isAppLockEnabled: Boolean,
            isBiometricEnabled: Boolean
        ): String {
            val cleanUser = username.trim().removePrefix("@").ifBlank { "trader" }
            val fileName = "${normalizeAccountId(cleanUser)}.txt"
            val themeLabel = if (isDarkMode) "Dark Titanium Mode" else "Light Platinum Mode"
            return buildString {
                appendLine("==================================================")
                appendLine("KRS GOLD & SILVER — USER ACCOUNT FILE ($fileName)")
                appendLine("==================================================")
                appendLine("FILE_NAME          : $fileName")
                appendLine("USER_ID            : ${userId.ifBlank { cleanUser }}")
                appendLine("USERNAME           : $cleanUser")
                appendLine("FULL_NAME          : ${name.ifBlank { cleanUser }}")
                appendLine("PASSWORD_PIN       : $pin4Digit")
                appendLine("CITY               : ${city.ifBlank { "Coimbatore" }}")
                appendLine("ROLE               : ${role.ifBlank { "Bullion Trader" }}")
                appendLine("EMAIL              : ${email.ifBlank { "Not provided" }}")
                appendLine("MOBILE_PHONE       : ${phone.ifBlank { "Not provided" }}")
                appendLine("THEME_MODE         : $themeLabel")
                appendLine("IS_DARK_MODE       : $isDarkMode")
                appendLine("APP_LOCK_ENABLED   : $isAppLockEnabled")
                appendLine("BIOMETRIC_ENABLED  : $isBiometricEnabled")
                appendLine("==================================================")
            }.trim()
        }
    }

    private fun resolveDatabaseId(): String? {
        val ctx = appContext ?: return null
        return try {
            ctx.getString(R.string.firestore_database_id).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private val isoUtcMillisFormatTL = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
    }

    private val isoUtcSecondsFormatTL = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
    }

    private fun isoUtcNow(): String {
        val sdf = isoUtcMillisFormatTL.get() ?: SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date())
    }

    /**
     * Converts a map of Kotlin primitives into Firestore REST API v1 `{"fields": ...}` JSON format.
     */
    private fun toFirestoreRestFieldsJson(fieldsMap: Map<String, Any>): String {
        val fieldsObj = JSONObject()
        val nowIso = isoUtcNow()
        for ((k, v) in fieldsMap) {
            val valObj = JSONObject()
            when (v) {
                is Boolean -> valObj.put("booleanValue", v)
                is Int -> valObj.put("integerValue", v.toString())
                is Long -> valObj.put("integerValue", v.toString())
                is Double -> valObj.put("doubleValue", if (v.isFinite()) v else 0.0)
                is Float -> valObj.put("doubleValue", if (v.isFinite()) v.toDouble() else 0.0)
                is Timestamp -> {
                    val sdf = isoUtcMillisFormatTL.get() ?: SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }
                    valObj.put("timestampValue", sdf.format(v.toDate()))
                }
                is String -> {
                    if (v == "__SERVER_TIMESTAMP__") {
                        valObj.put("timestampValue", nowIso)
                    } else {
                        valObj.put("stringValue", v)
                    }
                }
                is FieldValue -> valObj.put("timestampValue", nowIso)
                else -> valObj.put("stringValue", v.toString())
            }
            fieldsObj.put(k, valObj)
        }
        return JSONObject().put("fields", fieldsObj).toString()
    }

    private fun isRunningUnderRobolectric(): Boolean {
        return Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    }

    private suspend fun Request.Builder.withFirebaseAuthHeader(): Request.Builder {
        val idToken = try {
            auth.currentUser?.getIdToken(false)?.await()?.token
        } catch (_: Throwable) {
            null
        }
        if (!idToken.isNullOrBlank()) {
            header("Authorization", "Bearer $idToken")
        }
        return this
    }

    private suspend fun DocumentReference.getServerFirstOrCache(): DocumentSnapshot {
        return try {
            get(Source.SERVER).await()
        } catch (serverErr: Exception) {
            if (serverErr is CancellationException || isPermissionDeniedError(serverErr)) throw serverErr
            get().await()
        }
    }

    private suspend fun Query.getServerFirstOrCache(): QuerySnapshot {
        return try {
            get(Source.SERVER).await()
        } catch (serverErr: Exception) {
            if (serverErr is CancellationException || isPermissionDeniedError(serverErr)) throw serverErr
            get().await()
        }
    }

    /**
     * Direct HTTPS REST PATCH/POST to Cloud Firestore so documents update in the Firebase Console immediately,
     * bypassing any stuck offline mutation queue in the emulator's local SQLite cache.
     */
    private suspend fun syncViaFirestoreRestApi(
        collection: String,
        documentId: String?,
        fieldsMap: Map<String, Any>
    ): Boolean {
        if (isRunningUnderRobolectric()) return false
        val dbId = resolveDatabaseId() ?: return false
        return withContext(Dispatchers.IO) {
            try {
                val baseUrl = "https://firestore.googleapis.com/v1/projects/$CLOUD_PROJECT_ID/databases/$dbId/documents/$collection"
                val jsonBody = toFirestoreRestFieldsJson(fieldsMap)
                val mediaType = "application/json; charset=utf-8".toMediaType()
                val reqBuilder = Request.Builder()
                    .header("Accept", "application/json")
                    .withFirebaseAuthHeader()
                if (!documentId.isNullOrBlank()) {
                    reqBuilder.url("$baseUrl/$documentId")
                        .patch(jsonBody.toRequestBody(mediaType))
                } else {
                    reqBuilder.url(baseUrl)
                        .post(jsonBody.toRequestBody(mediaType))
                }
                restHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    resp.isSuccessful
                }
            } catch (_: Throwable) {
                false
            }
        }
    }

    /**
     * Direct HTTPS REST GET for a single Firestore document so reinstall completion lookups
     * succeed even when the local Firestore SDK cache is empty or offline-queued.
     */
    private suspend fun fetchDocumentFieldsViaFirestoreRestApi(
        collection: String,
        documentId: String
    ): JSONObject? {
        if (isRunningUnderRobolectric()) return null
        val dbId = resolveDatabaseId() ?: return null
        if (documentId.isBlank()) return null
        return withContext(Dispatchers.IO) {
            try {
                val url = "https://firestore.googleapis.com/v1/projects/$CLOUD_PROJECT_ID/databases/$dbId/documents/$collection/$documentId"
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .header("Accept", "application/json")
                    .withFirebaseAuthHeader()
                    .build()
                restHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) return@withContext null
                    JSONObject(body).optJSONObject("fields")
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    private suspend fun deleteDocumentViaFirestoreRestApi(
        collection: String,
        documentId: String
    ): Boolean {
        if (isRunningUnderRobolectric()) return false
        val dbId = resolveDatabaseId() ?: return false
        if (documentId.isBlank()) return false
        return withContext(Dispatchers.IO) {
            try {
                val url = "https://firestore.googleapis.com/v1/projects/$CLOUD_PROJECT_ID/databases/$dbId/documents/$collection/$documentId"
                val req = Request.Builder()
                    .url(url)
                    .delete()
                    .header("Accept", "application/json")
                    .withFirebaseAuthHeader()
                    .build()
                restHttpClient.newCall(req).execute().use { resp ->
                    resp.isSuccessful || resp.code == 404
                }
            } catch (_: Throwable) {
                false
            }
        }
    }

    private suspend fun patchDocumentFieldsViaFirestoreRestApi(
        collection: String,
        documentId: String,
        fieldsMap: Map<String, Any>,
        updateMaskKeys: List<String>
    ): Boolean {
        if (isRunningUnderRobolectric()) return false
        val dbId = resolveDatabaseId() ?: return false
        if (documentId.isBlank() || updateMaskKeys.isEmpty()) return false
        return withContext(Dispatchers.IO) {
            try {
                val maskParams = updateMaskKeys.joinToString("&") { "updateMask.fieldPaths=$it" }
                val url = "https://firestore.googleapis.com/v1/projects/$CLOUD_PROJECT_ID/databases/$dbId/documents/$collection/$documentId?$maskParams"
                val jsonBody = toFirestoreRestFieldsJson(fieldsMap)
                val req = Request.Builder()
                    .url(url)
                    .patch(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("Accept", "application/json")
                    .withFirebaseAuthHeader()
                    .build()
                restHttpClient.newCall(req).execute().use { resp ->
                    resp.isSuccessful
                }
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun isPermissionDeniedError(t: Throwable): Boolean {
        val firestoreEx = generateSequence(t) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        return firestoreEx?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }

    private fun resolveAccountId(username: String): String {
        val cleanUser = normalizeAccountId(username)
        if (cleanUser.isNotBlank() && cleanUser != "trader") return cleanUser
        return auth.currentUser?.uid?.let { normalizeAccountId(it) } ?: cleanUser
    }

    fun isCurrentUserAdmin(): Boolean {
        val email = auth.currentUser?.email?.lowercase()?.trim() ?: return false
        return email in ADMIN_EMAILS
    }

    /**
     * Checks `/deleted_users/{accountId}` in Cloud Firestore (server-first + REST fallback)
     * to determine whether this account has been permanently deleted by an Admin.
     */
    suspend fun isUserDeletedInCloud(username: String, email: String = ""): Boolean {
        if (isRunningUnderRobolectric()) return false
        val normalizedHandle = normalizeAccountId(username)
        val isProtectedHandle = normalizedHandle in setOf("kmjashwanth01", "krsmcxofficial", "ks95025")
        if (hasVerifiedCloudAdminAuth() || isProtectedHandle) return false
        val validDocIdRegex = Regex("^[a-zA-Z0-9_\\-\\.]+$")
        val candidates = buildList {
            val cleanUser = username.trim().removePrefix("@")
            if (cleanUser.isNotBlank() && cleanUser != "." && cleanUser != ".." && !cleanUser.equals("guest", ignoreCase = true)) {
                add(normalizeAccountId(cleanUser))
                val lowerRaw = cleanUser.lowercase()
                if (lowerRaw.matches(validDocIdRegex) && lowerRaw !in this) {
                    add(lowerRaw)
                }
            }
            val cleanEmail = email.trim().lowercase()
            if (cleanEmail.contains("@")) {
                val rawPrefix = cleanEmail.substringBefore("@")
                val normPrefix = normalizeAccountId(rawPrefix)
                if (normPrefix.isNotBlank() && normPrefix != "trader" && normPrefix !in this) {
                    add(normPrefix)
                }
                if (rawPrefix.isNotBlank() && rawPrefix != "trader" && rawPrefix.matches(validDocIdRegex) && rawPrefix !in this) {
                    add(rawPrefix)
                }
            }
        }
        if (candidates.isEmpty()) return false

        for (docId in candidates) {
            val docRef = db.collection("deleted_users").document(docId)
            val sdkExists = runCatching {
                val snap = if (isRunningUnderRobolectric()) {
                    docRef.get().await()
                } else {
                    docRef.get(Source.SERVER).await()
                }
                snap.exists()
            }.getOrNull()
            if (sdkExists == true) return true
            if (sdkExists == null && !isRunningUnderRobolectric()) {
                val restFields = fetchDocumentFieldsViaFirestoreRestApi("deleted_users", docId)
                if (restFields != null) return true
                val cachedExists = runCatching {
                    docRef.get(Source.CACHE).await().exists()
                }.getOrDefault(false)
                if (cachedExists) return true
            }
        }
        return false
    }

    /**
     * Lists all deleted account tombstone IDs in `/deleted_users` (Admin-only).
     */
    suspend fun listDeletedAccountIdsForAdmin(): Set<String> {
        if (!hasVerifiedCloudAdminAuth()) return emptySet()
        ensureAdminDocIfEligible()
        val ids = linkedSetOf<String>()
        runCatching {
            val snap = db.collection("deleted_users").get(Source.SERVER).await()
            for (doc in snap.documents) {
                ids.add(normalizeAccountId(doc.id))
                doc.getString("username")?.takeIf { it.isNotBlank() }?.let { ids.add(normalizeAccountId(it)) }
            }
        }
        if (!isRunningUnderRobolectric()) {
            val restDocs = runCollectionQueryViaRestApi("deleted_users", limit = 400)
            for (d in restDocs) {
                ids.add(normalizeAccountId(d.docId))
                extractRestFieldString(d.fields, "username")?.takeIf { it.isNotBlank() }?.let {
                    ids.add(normalizeAccountId(it))
                }
            }
        }
        return ids
    }

    /**
     * Creates or updates the user's dedicated text file document in `/user_files/{accountId}` (`<username>.txt`)
     * AND their account document in `/user_accounts/{accountId}`.
     * Uses direct atomic `.set()` without a prior `.get()` so cached local snapshots can never block writes.
     */
    suspend fun saveUserAccount(
        username: String,
        name: String,
        city: String,
        role: String,
        isDarkMode: Boolean,
        isAppLockEnabled: Boolean,
        isBiometricEnabled: Boolean,
        email: String = "",
        phone: String = "",
        pin4Digit: String = "1234",
        explicitAccountId: String? = null
    ): Result<Unit> = runCatching {
        if (isUserDeletedInCloud(username, email)) {
            throw IllegalStateException("Account '@${username.trim().removePrefix("@")}' was deleted by the administrator.")
        }
        val docId = explicitAccountId?.let { normalizeAccountId(it) } ?: resolveAccountId(username)
        val cleanUsername = username.trim().removePrefix("@").ifBlank { docId }.take(60)
        val cleanName = name.trim().ifBlank { cleanUsername }.take(100)
        val cleanCity = city.ifBlank { "Coimbatore" }.take(80)
        val cleanRole = role.ifBlank { "Bullion Trader" }.take(60)
        val cleanEmail = email.trim().take(120)
        val cleanPhone = phone.trim().take(40)
        val safePin = pin4Digit.trim().let { if (it.length in 4..32) it else "1234" }
        val fileName = "${docId}.txt".take(140)
        val themeLabel = if (isDarkMode) "Dark Titanium Mode" else "Light Platinum Mode"

        val singleLineInfo = buildUserSingleLineSummary(
            username = cleanUsername,
            name = cleanName,
            pin4Digit = safePin,
            city = cleanCity,
            role = cleanRole,
            email = cleanEmail,
            phone = cleanPhone,
            isDarkMode = isDarkMode,
            isAppLockEnabled = isAppLockEnabled,
            isBiometricEnabled = isBiometricEnabled
        ).take(2000)

        val textFileContent = buildUserTextFileContent(
            userId = docId,
            username = cleanUsername,
            name = cleanName,
            pin4Digit = safePin,
            city = cleanCity,
            role = cleanRole,
            email = cleanEmail,
            phone = cleanPhone,
            isDarkMode = isDarkMode,
            isAppLockEnabled = isAppLockEnabled,
            isBiometricEnabled = isBiometricEnabled
        ).take(5000)

        val fileRef = db.collection("user_files").document(docId)
        val docRef = db.collection("user_accounts").document(docId)

        val existingCreatedAt: Timestamp? = runCatching {
            val accSnap = runCatching { docRef.getServerFirstOrCache() }.getOrNull()
            if (accSnap != null && accSnap.exists()) {
                accSnap.getTimestamp("createdAt")
            } else if (accSnap == null) {
                fetchDocumentFieldsViaFirestoreRestApi("user_accounts", docId)?.let { fields ->
                    parseRestTimestampField(fields, "createdAt")
                }
            } else {
                null
            }
        }.getOrNull()
        val createdAtSdkValue: Any = existingCreatedAt ?: FieldValue.serverTimestamp()
        val createdAtRestValue: Any = existingCreatedAt ?: "__SERVER_TIMESTAMP__"

        // 1. Write dedicated per-user text file document in `/user_files/{docId}` via Firestore SDK
        try {
            val filePayload = mapOf(
                "fileName" to fileName,
                "userInfoText" to singleLineInfo,
                "fileContentText" to textFileContent,
                "username" to cleanUsername,
                "name" to cleanName,
                "pin4Digit" to safePin,
                "city" to cleanCity,
                "role" to cleanRole,
                "email" to cleanEmail,
                "phone" to cleanPhone,
                "themeMode" to themeLabel,
                "createdAt" to createdAtSdkValue,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            fileRef.set(filePayload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isPermissionDeniedError(e) && runCatching { isUserDeletedInCloud(cleanUsername, cleanEmail) }.getOrDefault(false)) {
                throw IllegalStateException("Account '@$cleanUsername' was deleted by the administrator.")
            }
            val restOk = !isPermissionDeniedError(e) && syncViaFirestoreRestApi(
                collection = "user_files",
                documentId = docId,
                fieldsMap = mapOf(
                    "fileName" to fileName,
                    "userInfoText" to singleLineInfo,
                    "fileContentText" to textFileContent,
                    "username" to cleanUsername,
                    "name" to cleanName,
                    "pin4Digit" to safePin,
                    "city" to cleanCity,
                    "role" to cleanRole,
                    "email" to cleanEmail,
                    "phone" to cleanPhone,
                    "themeMode" to themeLabel,
                    "createdAt" to createdAtRestValue,
                    "updatedAt" to "__SERVER_TIMESTAMP__"
                )
            )
            if (!restOk) {
                handleFirestoreError(e, OperationType.WRITE, fileRef.path)
                throw e
            }
        }

        // 2. Write user account document in `/user_accounts/{docId}` via Firestore SDK
        try {
            val accountPayload = mapOf(
                "userId" to docId,
                "fileName" to fileName,
                "userTextFile" to textFileContent,
                "username" to cleanUsername,
                "name" to cleanName,
                "email" to cleanEmail,
                "phone" to cleanPhone,
                "city" to cleanCity,
                "role" to cleanRole,
                "pin4Digit" to safePin,
                "isDarkMode" to isDarkMode,
                "isAppLockEnabled" to isAppLockEnabled,
                "isBiometricEnabled" to isBiometricEnabled,
                "createdAt" to createdAtSdkValue,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(accountPayload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val restOk = !isPermissionDeniedError(e) && syncViaFirestoreRestApi(
                collection = "user_accounts",
                documentId = docId,
                fieldsMap = mapOf(
                    "userId" to docId,
                    "fileName" to fileName,
                    "userTextFile" to textFileContent,
                    "username" to cleanUsername,
                    "name" to cleanName,
                    "email" to cleanEmail,
                    "phone" to cleanPhone,
                    "city" to cleanCity,
                    "role" to cleanRole,
                    "pin4Digit" to safePin,
                    "isDarkMode" to isDarkMode,
                    "isAppLockEnabled" to isAppLockEnabled,
                    "isBiometricEnabled" to isBiometricEnabled,
                    "createdAt" to createdAtRestValue,
                    "updatedAt" to "__SERVER_TIMESTAMP__"
                )
            )
            if (!restOk) {
                handleFirestoreError(e, OperationType.WRITE, docRef.path)
                throw e
            }
        }
    }

    /**
     * Fetches a specific account document (`/user_accounts/{targetUsernameOrId}`) by username or ID.
     */
    suspend fun getUserAccount(targetUsernameOrId: String? = null): Result<CloudUserAccount?> = runCatching {
        val rawId = targetUsernameOrId ?: auth.currentUser?.uid ?: return@runCatching null
        val docId = normalizeAccountId(rawId)
        val docRef = db.collection("user_accounts").document(docId)
        try {
            val snap = try {
                docRef.get(Source.SERVER).await()
            } catch (serverErr: Exception) {
                if (serverErr is CancellationException || isPermissionDeniedError(serverErr)) throw serverErr
                docRef.get().await()
            }
            if (!snap.exists()) {
                return@runCatching null
            } else {
                val base = snap.toObject(CloudUserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                return@runCatching base?.copy(
                    fileName = snap.getString("fileName") ?: base.fileName,
                    userTextFile = snap.getString("userTextFile") ?: base.userTextFile,
                    pin4Digit = snap.getString("pin4Digit") ?: base.pin4Digit,
                    email = snap.getString("email") ?: base.email,
                    phone = snap.getString("phone") ?: base.phone,
                    isDarkMode = snap.getBoolean("isDarkMode") ?: base.isDarkMode,
                    isAppLockEnabled = snap.getBoolean("isAppLockEnabled") ?: base.isAppLockEnabled,
                    isBiometricEnabled = snap.getBoolean("isBiometricEnabled") ?: base.isBiometricEnabled
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isPermissionDeniedError(e)) {
                val fields = fetchDocumentFieldsViaFirestoreRestApi("user_accounts", docId)
                if (fields != null) {
                    return@runCatching CloudUserAccount(
                        id = docId,
                        userId = fields.optJSONObject("userId")?.optString("stringValue").orEmpty().ifBlank { docId },
                        fileName = fields.optJSONObject("fileName")?.optString("stringValue").orEmpty(),
                        userTextFile = fields.optJSONObject("userTextFile")?.optString("stringValue").orEmpty(),
                        username = fields.optJSONObject("username")?.optString("stringValue").orEmpty().ifBlank { docId },
                        name = fields.optJSONObject("name")?.optString("stringValue").orEmpty(),
                        email = fields.optJSONObject("email")?.optString("stringValue").orEmpty(),
                        phone = fields.optJSONObject("phone")?.optString("stringValue").orEmpty(),
                        city = fields.optJSONObject("city")?.optString("stringValue").orEmpty().ifBlank { "Coimbatore" },
                        role = fields.optJSONObject("role")?.optString("stringValue").orEmpty().ifBlank { "Bullion Trader" },
                        pin4Digit = fields.optJSONObject("pin4Digit")?.optString("stringValue").orEmpty().ifBlank { "1234" },
                        isDarkMode = fields.optJSONObject("isDarkMode")?.optBoolean("booleanValue", true) ?: true,
                        isAppLockEnabled = fields.optJSONObject("isAppLockEnabled")?.optBoolean("booleanValue", false) ?: false,
                        isBiometricEnabled = fields.optJSONObject("isBiometricEnabled")?.optBoolean("booleanValue", false) ?: false,
                        createdAt = parseRestTimestampField(fields, "createdAt"),
                        updatedAt = parseRestTimestampField(fields, "updatedAt")
                    )
                }
            }
            handleFirestoreError(e, OperationType.GET, docRef.path)
            throw e
        }
    }

    /**
     * Fetches a user's dedicated text file document (`/user_files/{targetUsernameOrId}`).
     */
    suspend fun getUserTextFile(targetUsernameOrId: String): Result<CloudUserFile?> = runCatching {
        val docId = normalizeAccountId(targetUsernameOrId)
        val docRef = db.collection("user_files").document(docId)
        try {
            val snap = docRef.getServerFirstOrCache()
            if (!snap.exists()) {
                null
            } else {
                snap.toObject(CloudUserFile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
            throw e
        }
    }

    /**
     * Appends a login / account creation record and an admin mail log to the external Firestore database.
     * Regular users can only write events; ONLY the Admin can read or list these collections.
     */
    suspend fun recordLoginAndMailToAdminDatabase(
        username: String,
        name: String,
        eventType: String,
        savedTheme: String,
        totalAccountsCount: Int,
        subject: String,
        body: String,
        email: String = ""
    ): Result<String> = runCatching {
        val safeUserId = (auth.currentUser?.uid ?: resolveAccountId(username))
            .trim()
            .ifBlank { "trader" }
            .take(128)
        val cleanUser = username.trim().removePrefix("@").let {
            if (it.isBlank() || it == "." || it == "..") "trader" else it
        }.take(60)
        if (isUserDeletedInCloud(cleanUser, email) || isUserDeletedInCloud(safeUserId, "")) {
            throw IllegalStateException("Account '@$cleanUser' was deleted by the administrator.")
        }
        val loginRef = db.collection("login_events").document()
        val mailRef = db.collection("admin_mail_logs").document()

        val safeCount = totalAccountsCount.coerceIn(1, 10_000_000)
        val cleanName = name.trim().ifBlank { "Trader" }.take(100)
        val cleanEvent = eventType.trim().ifBlank { "USER_SIGN_IN" }.take(80)
        val cleanTheme = savedTheme.trim().ifBlank { "Dark" }.take(40)
        val cleanSubject = subject.trim().ifBlank { "[KRS Bullion] Account Alert" }.take(250)
        val cleanBody = body.trim().ifBlank { "Account Alert" }.take(10000)

        val loginPayload = mapOf(
            "userId" to safeUserId,
            "username" to cleanUser,
            "name" to cleanName,
            "eventType" to cleanEvent,
            "savedTheme" to cleanTheme,
            "totalAccountsCount" to safeCount,
            "createdAt" to FieldValue.serverTimestamp()
        )

        val mailPayload = mapOf(
            "userId" to safeUserId,
            "recipientEmail" to "krsmcxofficial@gmail.com",
            "subject" to cleanSubject,
            "body" to cleanBody,
            "eventType" to cleanEvent,
            "totalAccountsCount" to safeCount,
            "createdAt" to FieldValue.serverTimestamp()
        )

        try {
            loginRef.set(loginPayload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isPermissionDeniedError(e) && runCatching {
                    isUserDeletedInCloud(cleanUser, email) || isUserDeletedInCloud(safeUserId, email)
                }.getOrDefault(false)
            ) {
                throw IllegalStateException("Account '@$cleanUser' was deleted by the administrator.")
            }
            val restOk = !isPermissionDeniedError(e) && syncViaFirestoreRestApi(
                collection = "login_events",
                documentId = loginRef.id,
                fieldsMap = mapOf(
                    "userId" to safeUserId,
                    "username" to cleanUser,
                    "name" to cleanName,
                    "eventType" to cleanEvent,
                    "savedTheme" to cleanTheme,
                    "totalAccountsCount" to safeCount,
                    "createdAt" to "__SERVER_TIMESTAMP__"
                )
            )
            if (!restOk) {
                handleFirestoreError(e, OperationType.CREATE, loginRef.path)
                throw e
            }
        }

        try {
            mailRef.set(mailPayload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val restOk = !isPermissionDeniedError(e) && syncViaFirestoreRestApi(
                collection = "admin_mail_logs",
                documentId = mailRef.id,
                fieldsMap = mapOf(
                    "userId" to safeUserId,
                    "recipientEmail" to "krsmcxofficial@gmail.com",
                    "subject" to cleanSubject,
                    "body" to cleanBody,
                    "eventType" to cleanEvent,
                    "totalAccountsCount" to safeCount,
                    "createdAt" to "__SERVER_TIMESTAMP__"
                )
            )
            if (!restOk) {
                handleFirestoreError(e, OperationType.CREATE, mailRef.path)
                throw e
            }
        }

        mailRef.id
    }

    /**
     * Initializes the `announcements` collection with a default welcome document (`welcome_krs_bullion`)
     * if it does not exist yet so the Admin can immediately view and edit `/announcements` in Firebase Console.
     */
    suspend fun bootstrapInitialAnnouncementIfNeeded(): Result<Unit> = runCatching {
        val docRef = db.collection("announcements").document("welcome_krs_bullion")
        val snap = runCatching { docRef.getServerFirstOrCache() }.getOrNull()
        if (snap == null || !snap.exists()) {
            val payload = mapOf(
                "authorId" to "admin_km_jashwanth",
                "title" to "KRS Gold & Silver Official Live Desk",
                "message" to "Live 1-second MCX Bullion broadcast active. Official announcements are controlled by Jashwanth.",
                "priority" to "high",
                "isActive" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val sdkResult = runCatching { docRef.set(payload).await() }
            if (sdkResult.isFailure) {
                val err = sdkResult.exceptionOrNull()
                if (err != null && !isPermissionDeniedError(err)) {
                    syncViaFirestoreRestApi(
                        collection = "announcements",
                        documentId = "welcome_krs_bullion",
                        fieldsMap = mapOf(
                            "authorId" to "admin_km_jashwanth",
                            "title" to "KRS Gold & Silver Official Live Desk",
                            "message" to "Live 1-second MCX Bullion broadcast active. Official announcements are controlled by Jashwanth.",
                            "priority" to "high",
                            "isActive" to true,
                            "createdAt" to "__SERVER_TIMESTAMP__",
                            "updatedAt" to "__SERVER_TIMESTAMP__"
                        )
                    )
                }
            }
        }
    }

    /**
     * Real-time stream of active official announcements published by the Admin in the database,
     * sorted with the newest / most recently updated announcement first.
     */
    fun observeActiveAnnouncements(): Flow<List<CloudAnnouncement>> = flow {
        val path = "announcements"
        emitAll(
            db.collection(path)
                .whereEqualTo("isActive", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudAnnouncement::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { item ->
                        val updatedMs = item.updatedAt?.toDate()?.time ?: 0L
                        val createdMs = item.createdAt?.toDate()?.time ?: 0L
                        maxOf(updatedMs, createdMs)
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    /**
     * One-shot fetch of active official announcements sorted newest/latest first.
     */
    suspend fun getActiveAnnouncementsOnce(): Result<List<CloudAnnouncement>> = runCatching {
        val path = "announcements"
        try {
            val snap = db.collection(path)
                .whereEqualTo("isActive", true)
                .getServerFirstOrCache()
            snap.toObjects(
                CloudAnnouncement::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).sortedByDescending { item ->
                val updatedMs = item.updatedAt?.toDate()?.time ?: 0L
                val createdMs = item.createdAt?.toDate()?.time ?: 0L
                maxOf(updatedMs, createdMs)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            throw e
        }
    }

    private fun parseFlexibleLong(raw: Any?): Long? = when (raw) {
        is Long -> raw
        is Int -> raw.toLong()
        is Double -> raw.toLong()
        is Float -> raw.toLong()
        is Number -> raw.toLong()
        is String -> raw.trim().toLongOrNull() ?: raw.trim().toDoubleOrNull()?.toLong()
        else -> null
    }

    private fun parseFlexibleBool(raw: Any?): Boolean? = when (raw) {
        is Boolean -> raw
        is Number -> raw.toLong() != 0L
        is String -> when (raw.trim().lowercase()) {
            "true", "1", "yes", "on", "enabled" -> true
            "false", "0", "no", "off", "disabled" -> false
            else -> null
        }
        else -> null
    }

    private fun parseUpdateRecordSnapshot(snap: DocumentSnapshot): CloudAppUpdateRecord? {
        if (!snap.exists()) return null
        val data = snap.data ?: return null
        val versionCode = parseFlexibleLong(data["versionCode"])
            ?: parseFlexibleLong(data["latestVersionCode"])
            ?: 1L
        val versionName = (data["versionName"] as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: (data["latestVersionName"] as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: "1.0"
        val url = (data["apkDownloadUrl"] as? String)?.trim()
            ?: (data["downloadUrl"] as? String)?.trim()
            ?: (data["apkUrl"] as? String)?.trim()
            ?: ""
        val notes = (data["releaseNotes"] as? String)?.trim()
            ?: (data["notes"] as? String)?.trim()
            ?: ""
        val force = parseFlexibleBool(data["isForceUpdate"]) ?: false
        val enabled = if (data.containsKey("isUpdateEnabled")) {
            parseFlexibleBool(data["isUpdateEnabled"]) ?: false
        } else {
            versionCode > 1L && url.isNotBlank()
        }
        val updatedBy = (data["updatedBy"] as? String)?.trim() ?: ""
        val targetUser = (data["targetUsername"] as? String)?.trim() ?: ""
        val createdAt = data["createdAt"] as? Timestamp
        val updatedAt = data["updatedAt"] as? Timestamp

        return CloudAppUpdateRecord(
            id = snap.id,
            versionCode = versionCode,
            versionName = versionName,
            apkDownloadUrl = url,
            releaseNotes = notes,
            isForceUpdate = force,
            isUpdateEnabled = enabled,
            targetUsername = targetUser,
            updatedBy = updatedBy,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }

    private fun parseAppUpdateSnapshot(snap: DocumentSnapshot): CloudAppUpdateConfig? {
        if (!snap.exists()) return null
        val data = snap.data ?: return null
        val versionCode = parseFlexibleLong(data["latestVersionCode"])
            ?: parseFlexibleLong(data["versionCode"])
            ?: 1L
        val versionName = (data["latestVersionName"] as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: (data["versionName"] as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: "1.0"
        val url = (data["apkDownloadUrl"] as? String)?.trim()
            ?: (data["downloadUrl"] as? String)?.trim()
            ?: (data["apkUrl"] as? String)?.trim()
            ?: ""
        val notes = (data["releaseNotes"] as? String)?.trim()
            ?: (data["notes"] as? String)?.trim()
            ?: ""
        val force = parseFlexibleBool(data["isForceUpdate"]) ?: false
        val enabled = parseFlexibleBool(data["isUpdateEnabled"]) ?: false
        val updatedBy = (data["updatedBy"] as? String)?.trim() ?: ""
        val targetUser = (data["targetUsername"] as? String)?.trim() ?: ""
        val updatedAt = data["updatedAt"] as? Timestamp

        return CloudAppUpdateConfig(
            id = snap.id,
            latestVersionCode = versionCode,
            latestVersionName = versionName,
            apkDownloadUrl = url,
            releaseNotes = notes,
            isForceUpdate = force,
            isUpdateEnabled = enabled,
            updatedBy = updatedBy,
            targetUsername = targetUser,
            updatedAt = updatedAt
        )
    }

    private fun extractRestFieldString(fields: JSONObject, key: String): String? {
        val obj = fields.optJSONObject(key) ?: return null
        return if (obj.has("stringValue")) obj.optString("stringValue") else null
    }

    private fun extractRestFieldLong(fields: JSONObject, key: String): Long? {
        val obj = fields.optJSONObject(key) ?: return null
        return when {
            obj.has("integerValue") -> obj.optString("integerValue").toLongOrNull()
            obj.has("doubleValue") -> obj.optDouble("doubleValue").toLong()
            obj.has("stringValue") -> obj.optString("stringValue").trim().toLongOrNull()
            else -> null
        }
    }

    private fun extractRestFieldBool(fields: JSONObject, key: String): Boolean? {
        val obj = fields.optJSONObject(key) ?: return null
        return when {
            obj.has("booleanValue") -> obj.optBoolean("booleanValue")
            obj.has("stringValue") -> parseFlexibleBool(obj.optString("stringValue"))
            obj.has("integerValue") -> obj.optString("integerValue").toLongOrNull()?.let { it != 0L }
            else -> null
        }
    }

    private fun parseRestUpdateFields(
        docId: String,
        fields: JSONObject,
        docUpdateTimeIso: String? = null,
        docCreateTimeIso: String? = null
    ): CloudAppUpdateRecord {
        val versionCode = extractRestFieldLong(fields, "versionCode")
            ?: extractRestFieldLong(fields, "latestVersionCode")
            ?: 1L
        val versionName = extractRestFieldString(fields, "versionName")?.takeIf { it.isNotBlank() }
            ?: extractRestFieldString(fields, "latestVersionName")?.takeIf { it.isNotBlank() }
            ?: "1.0"
        val url = extractRestFieldString(fields, "apkDownloadUrl")?.trim()
            ?: extractRestFieldString(fields, "downloadUrl")?.trim()
            ?: extractRestFieldString(fields, "apkUrl")?.trim()
            ?: ""
        val notes = extractRestFieldString(fields, "releaseNotes")?.trim()
            ?: extractRestFieldString(fields, "notes")?.trim()
            ?: ""
        val force = extractRestFieldBool(fields, "isForceUpdate") ?: false
        val enabled = extractRestFieldBool(fields, "isUpdateEnabled")
            ?: (versionCode > 1L && url.isNotBlank())
        val updatedBy = extractRestFieldString(fields, "updatedBy")?.trim() ?: ""
        val targetUser = extractRestFieldString(fields, "targetUsername")?.trim() ?: ""
        val createdAt = parseRestTimestampField(fields, "createdAt")
            ?: docCreateTimeIso?.let { parseIsoTimestampString(it) }
        val updatedAt = parseRestTimestampField(fields, "updatedAt")
            ?: docUpdateTimeIso?.let { parseIsoTimestampString(it) }

        return CloudAppUpdateRecord(
            id = docId,
            versionCode = versionCode,
            versionName = versionName,
            apkDownloadUrl = url,
            releaseNotes = notes,
            isForceUpdate = force,
            isUpdateEnabled = enabled,
            targetUsername = targetUser,
            updatedBy = updatedBy,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }

    /**
     * Direct HTTPS REST GET fallback for `/app_config/app_update` so every user receives database
     * updates even on devices where Firestore gRPC snapshots or offline cache are stale.
     */
    suspend fun fetchAppUpdateConfigViaRestApi(): CloudAppUpdateConfig? {
        val dbId = resolveDatabaseId() ?: return null
        return withContext(Dispatchers.IO) {
            try {
                val url = "https://firestore.googleapis.com/v1/projects/$CLOUD_PROJECT_ID/databases/$dbId/documents/app_config/app_update"
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .header("Accept", "application/json")
                    .withFirebaseAuthHeader()
                    .build()
                restHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val bodyStr = resp.body?.string().orEmpty()
                    if (bodyStr.isBlank()) return@withContext null
                    val root = JSONObject(bodyStr)
                    val fields = root.optJSONObject("fields") ?: return@withContext null
                    val updatedAt = parseRestTimestampField(fields, "updatedAt")
                        ?: parseIsoTimestampString(root.optString("updateTime", ""))

                    CloudAppUpdateConfig(
                        id = "app_update",
                        latestVersionCode = extractRestFieldLong(fields, "latestVersionCode")
                            ?: extractRestFieldLong(fields, "versionCode")
                            ?: 1L,
                        latestVersionName = extractRestFieldString(fields, "latestVersionName")?.takeIf { it.isNotBlank() }
                            ?: extractRestFieldString(fields, "versionName")?.takeIf { it.isNotBlank() }
                            ?: "1.0",
                        apkDownloadUrl = extractRestFieldString(fields, "apkDownloadUrl")?.trim()
                            ?: extractRestFieldString(fields, "downloadUrl")?.trim()
                            ?: extractRestFieldString(fields, "apkUrl")?.trim()
                            ?: "",
                        releaseNotes = extractRestFieldString(fields, "releaseNotes")?.trim()
                            ?: extractRestFieldString(fields, "notes")?.trim()
                            ?: "",
                        isForceUpdate = extractRestFieldBool(fields, "isForceUpdate") ?: false,
                        isUpdateEnabled = extractRestFieldBool(fields, "isUpdateEnabled") ?: false,
                        updatedBy = extractRestFieldString(fields, "updatedBy")?.trim() ?: "",
                        targetUsername = extractRestFieldString(fields, "targetUsername")?.trim() ?: "",
                        updatedAt = updatedAt
                    )
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    /**
     * Direct HTTPS REST GET fallback for the `/updates` collection so every update stored in
     * Cloud Firestore `/updates` is guaranteed to reach every user.
     */
    suspend fun fetchUpdatesCollectionViaRestApi(): List<CloudAppUpdateRecord> {
        val dbId = resolveDatabaseId() ?: return emptyList()
        return withContext(Dispatchers.IO) {
            try {
                val url = "https://firestore.googleapis.com/v1/projects/$CLOUD_PROJECT_ID/databases/$dbId/documents:runQuery"
                val queryJson = JSONObject().apply {
                    put("structuredQuery", JSONObject().apply {
                        put("from", JSONArray().apply {
                            put(JSONObject().apply { put("collectionId", "updates") })
                        })
                        put("limit", 50)
                    })
                }.toString()
                val req = Request.Builder()
                    .url(url)
                    .post(queryJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("Accept", "application/json")
                    .withFirebaseAuthHeader()
                    .build()
                restHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext emptyList()
                    val bodyStr = resp.body?.string().orEmpty()
                    if (bodyStr.isBlank()) return@withContext emptyList()
                    val results = JSONArray(bodyStr)
                    val list = mutableListOf<CloudAppUpdateRecord>()
                    for (i in 0 until results.length()) {
                        val rowObj = results.optJSONObject(i) ?: continue
                        val docObj = rowObj.optJSONObject("document") ?: continue
                        val fullName = docObj.optString("name", "")
                        val docId = fullName.substringAfterLast('/').ifBlank { "update_$i" }
                        val fields = docObj.optJSONObject("fields") ?: continue
                        val updateTimeIso = docObj.optString("updateTime", "").takeIf { it.isNotBlank() }
                        val createTimeIso = docObj.optString("createTime", "").takeIf { it.isNotBlank() }
                        list.add(parseRestUpdateFields(docId, fields, updateTimeIso, createTimeIso))
                    }
                    list.sortedWith(
                        compareByDescending<CloudAppUpdateRecord> { it.versionCode }
                            .thenByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                    )
                }
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }

    private fun selectBestUpdateConfig(candidates: List<CloudAppUpdateConfig?>): CloudAppUpdateConfig? {
        val nonNull = candidates.filterNotNull()
        if (nonNull.isEmpty()) return null
        val enabledCandidates = nonNull.filter { it.isUpdateEnabled }
        val pool = enabledCandidates.ifEmpty { nonNull }
        return pool.maxWithOrNull(
            compareBy<CloudAppUpdateConfig> { it.latestVersionCode }
                .thenBy { it.updatedAt?.toDate()?.time ?: 0L }
                .thenBy { if (it.apkDownloadUrl.isNotBlank()) 1 else 0 }
        )
    }

    /**
     * Initializes both `/app_config/app_update` and the dedicated `/updates` collection (`v1_0_initial`)
     * with safe disabled defaults if missing so the Admin immediately sees the `updates` option in Firebase Console.
     */
    suspend fun bootstrapInitialAppUpdateConfigIfNeeded(): Result<Unit> = runCatching {
        val docRef = db.collection("app_config").document("app_update")
        val snap = runCatching { docRef.getServerFirstOrCache() }.getOrNull()
        if (snap == null || !snap.exists()) {
            val defaultNotes = "KRS Gold & Silver Live MCX v1.0 is up to date. Add new releases here or via Admin settings to push OTA updates to all users."
            val payload = mapOf(
                "latestVersionCode" to 1L,
                "latestVersionName" to "1.0",
                "apkDownloadUrl" to "",
                "releaseNotes" to defaultNotes,
                "isForceUpdate" to false,
                "isUpdateEnabled" to false,
                "updatedBy" to "admin_km_jashwanth",
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val sdkResult = runCatching { docRef.set(payload).await() }
            if (sdkResult.isFailure) {
                val err = sdkResult.exceptionOrNull()
                if (err != null && !isPermissionDeniedError(err)) {
                    syncViaFirestoreRestApi(
                        collection = "app_config",
                        documentId = "app_update",
                        fieldsMap = mapOf(
                            "latestVersionCode" to 1,
                            "latestVersionName" to "1.0",
                            "apkDownloadUrl" to "",
                            "releaseNotes" to defaultNotes,
                            "isForceUpdate" to false,
                            "isUpdateEnabled" to false,
                            "updatedBy" to "admin_km_jashwanth",
                            "updatedAt" to "__SERVER_TIMESTAMP__"
                        )
                    )
                }
            }
        }

        val initialUpdateRef = db.collection("updates").document("v1_0_initial")
        val initialUpdateSnap = runCatching { initialUpdateRef.getServerFirstOrCache() }.getOrNull()
        if (initialUpdateSnap == null || !initialUpdateSnap.exists()) {
            val initialNotes = "Initial KRS Gold & Silver Live MCX v1.0 release baseline in the /updates database collection."
            val entryPayload = mapOf(
                "versionCode" to 1L,
                "versionName" to "1.0",
                "apkDownloadUrl" to "",
                "releaseNotes" to initialNotes,
                "isForceUpdate" to false,
                "isUpdateEnabled" to false,
                "targetUsername" to "",
                "updatedBy" to "admin_km_jashwanth",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val sdkResult = runCatching { initialUpdateRef.set(entryPayload).await() }
            if (sdkResult.isFailure) {
                val err = sdkResult.exceptionOrNull()
                if (err != null && !isPermissionDeniedError(err)) {
                    syncViaFirestoreRestApi(
                        collection = "updates",
                        documentId = "v1_0_initial",
                        fieldsMap = mapOf(
                            "versionCode" to 1,
                            "versionName" to "1.0",
                            "apkDownloadUrl" to "",
                            "releaseNotes" to initialNotes,
                            "isForceUpdate" to false,
                            "isUpdateEnabled" to false,
                            "targetUsername" to "",
                            "updatedBy" to "admin_km_jashwanth",
                            "createdAt" to "__SERVER_TIMESTAMP__",
                            "updatedAt" to "__SERVER_TIMESTAMP__"
                        )
                    )
                }
            }
        }
    }

    /**
     * Fetches all release entries stored in `/updates` sorted newest-first.
     */
    suspend fun listUpdatesHistory(): Result<List<CloudAppUpdateRecord>> = runCatching {
        val path = "updates"
        var lastError: Exception? = null
        var sdkSucceeded = false
        val sdkList = try {
            val snap = db.collection(path).getServerFirstOrCache()
            sdkSucceeded = true
            snap.documents.mapNotNull { parseUpdateRecordSnapshot(it) }
                .sortedWith(
                    compareByDescending<CloudAppUpdateRecord> { it.versionCode }
                        .thenByDescending { it.updatedAt?.toDate()?.time ?: it.createdAt?.toDate()?.time ?: 0L }
                )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e
            emptyList()
        }

        if (sdkSucceeded) {
            sdkList
        } else {
            val restList = fetchUpdatesCollectionViaRestApi()
            if (restList.isNotEmpty()) {
                restList
            } else if (lastError != null) {
                handleFirestoreError(lastError, OperationType.LIST, path)
                throw lastError
            } else {
                emptyList()
            }
        }
    }

    /**
     * Real-time stream of all update releases stored in `/updates`.
     */
    fun observeUpdatesHistory(): Flow<List<CloudAppUpdateRecord>> = flow {
        val path = "updates"
        val initialRest = fetchUpdatesCollectionViaRestApi()
        if (initialRest.isNotEmpty()) {
            emit(initialRest)
        }

        var attempt = 0
        while (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive != false) {
            try {
                emitAll(
                    db.collection(path)
                        .snapshots()
                        .map { snap ->
                            snap.documents.mapNotNull { parseUpdateRecordSnapshot(it) }
                                .sortedWith(
                                    compareByDescending<CloudAppUpdateRecord> { it.versionCode }
                                        .thenByDescending { it.updatedAt?.toDate()?.time ?: it.createdAt?.toDate()?.time ?: 0L }
                                )
                        }
                )
                break
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                }
                val restFallback = fetchUpdatesCollectionViaRestApi()
                if (restFallback.isNotEmpty()) {
                    emit(restFallback)
                }
                attempt++
                val backoffMs = minOf(30_000L, 4_000L * attempt)
                kotlinx.coroutines.delay(backoffMs)
            }
        }
    }

    /**
     * Fetches the active remote app update config across BOTH `/updates` and `/app_config/app_update`
     * (via Firestore SDK + REST API fallback), selecting the newest enabled version.
     */
    suspend fun getAppUpdateConfig(): Result<CloudAppUpdateConfig?> = runCatching {
        val docRef = db.collection("app_config").document("app_update")
        var lastError: Exception? = null
        var legacyReadOk = false
        val sdkLegacy = try {
            val snap = docRef.getServerFirstOrCache()
            legacyReadOk = true
            parseAppUpdateSnapshot(snap)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e
            null
        }

        var updatesReadOk = false
        val sdkUpdates = try {
            val snap = db.collection("updates").getServerFirstOrCache()
            updatesReadOk = true
            snap.documents.mapNotNull { parseUpdateRecordSnapshot(it)?.toConfig() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (lastError == null) lastError = e
            emptyList()
        }

        val sdkBest = selectBestUpdateConfig(listOf(sdkLegacy) + sdkUpdates)
        if (legacyReadOk || updatesReadOk) {
            sdkBest
        } else {
            val restLegacy = fetchAppUpdateConfigViaRestApi()
            val restUpdates = fetchUpdatesCollectionViaRestApi().map { it.toConfig() }
            val restBest = selectBestUpdateConfig(listOf(restLegacy) + restUpdates)
            if (restBest != null) {
                restBest
            } else if (lastError != null) {
                handleFirestoreError(lastError, OperationType.GET, docRef.path)
                throw lastError
            } else {
                null
            }
        }
    }

    /**
     * Real-time stream combining `/updates` collection AND `/app_config/app_update` with immediate
     * REST fallback and automatic retry so all users receive new updates stored in the database.
     */
    fun observeAppUpdateConfig(): Flow<CloudAppUpdateConfig?> = flow {
        val path = "updates"
        val initialRestUpdates = fetchUpdatesCollectionViaRestApi().map { it.toConfig() }
        val initialRestLegacy = fetchAppUpdateConfigViaRestApi()
        val initialBest = selectBestUpdateConfig(initialRestUpdates + listOf(initialRestLegacy))
        if (initialBest != null) {
            emit(initialBest)
        }

        var attempt = 0
        while (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive != false) {
            try {
                val updatesFlow = db.collection("updates")
                    .snapshots()
                    .map { snap -> snap.documents.mapNotNull { parseUpdateRecordSnapshot(it)?.toConfig() } }
                val legacyFlow = db.collection("app_config")
                    .document("app_update")
                    .snapshots()
                    .map { snap -> parseAppUpdateSnapshot(snap) }

                emitAll(
                    combine(updatesFlow, legacyFlow) { updatesList, legacyCfg ->
                        selectBestUpdateConfig(updatesList + listOf(legacyCfg))
                    }
                )
                break
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null) {
                    handleFirestoreError(exceptionToLog, OperationType.GET, path)
                }
                val restUpdates = fetchUpdatesCollectionViaRestApi().map { it.toConfig() }
                val restLegacy = fetchAppUpdateConfigViaRestApi()
                val restBest = selectBestUpdateConfig(restUpdates + listOf(restLegacy))
                if (restBest != null) {
                    emit(restBest)
                }
                attempt++
                val backoffMs = minOf(30_000L, 4_000L * attempt)
                kotlinx.coroutines.delay(backoffMs)
            }
        }
    }

    /**
     * Records the current user's installed app build into `/app_installations/{accountId}` so
     * Admin can verify update adoption across all individual users in Cloud Firestore.
     */
    suspend fun reportAppInstallation(
        username: String,
        versionCode: Long,
        versionName: String,
        deviceModel: String,
        name: String = "",
        email: String = "",
        isAdmin: Boolean = false,
        role: String = if (isAdmin) "Admin" else "User"
    ): Result<Unit> = runCatching {
        if (isUserDeletedInCloud(username, email)) {
            throw IllegalStateException("Account '@${username.trim().removePrefix("@")}' was deleted by the administrator.")
        }
        val docId = resolveAccountId(username)
        val cleanUser = username.trim().removePrefix("@").ifBlank { docId }.take(60)
        val cleanName = name.trim().ifBlank { cleanUser }.take(100)
        val cleanEmail = email.trim().take(150)
        val resolvedIsAdmin = isAdmin || isAuthorizedAdminEmail(cleanEmail) || role.contains("Admin", ignoreCase = true)
        val cleanRole = role.trim().ifBlank { if (resolvedIsAdmin) "Admin" else "User" }.take(60)
        val cleanVersionName = versionName.trim().ifBlank { "1.0" }.take(40)
        val cleanModel = deviceModel.trim().ifBlank { "Android Device" }.take(100)
        val cleanCode = versionCode.coerceIn(1L, 1_000_000L)

        val payload = mapOf(
            "username" to cleanUser,
            "name" to cleanName,
            "email" to cleanEmail,
            "isAdmin" to resolvedIsAdmin,
            "role" to cleanRole,
            "versionCode" to cleanCode,
            "versionName" to cleanVersionName,
            "deviceModel" to cleanModel,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            db.collection("app_installations").document(docId).set(payload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val restOk = !isPermissionDeniedError(e) && syncViaFirestoreRestApi(
                collection = "app_installations",
                documentId = docId,
                fieldsMap = mapOf(
                    "username" to cleanUser,
                    "name" to cleanName,
                    "email" to cleanEmail,
                    "isAdmin" to resolvedIsAdmin,
                    "role" to cleanRole,
                    "versionCode" to cleanCode,
                    "versionName" to cleanVersionName,
                    "deviceModel" to cleanModel,
                    "updatedAt" to "__SERVER_TIMESTAMP__"
                )
            )
            if (!restOk) {
                throw e
            }
        }
    }

    /**
     * Fetches a single user's or admin's installation record from `/app_installations/{docId}`
     * so reinstalling the app restores their highest completed/installed version from Cloud Firestore.
     */
    suspend fun getUserAppInstallation(username: String): Result<CloudAppInstallation?> = runCatching {
        val docId = resolveAccountId(username)
        if (docId.isBlank()) return@runCatching null
        try {
            val docRef = db.collection("app_installations").document(docId)
            val snap = try {
                docRef.get(Source.SERVER).await()
            } catch (serverErr: Exception) {
                if (serverErr is CancellationException || isPermissionDeniedError(serverErr)) throw serverErr
                docRef.get().await()
            }
            if (snap.exists()) {
                return@runCatching snap.toObject(
                    CloudAppInstallation::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Fall through to REST lookup
        }

        val fields = fetchDocumentFieldsViaFirestoreRestApi("app_installations", docId) ?: return@runCatching null
        CloudAppInstallation(
            id = docId,
            username = fields.optJSONObject("username")?.optString("stringValue").orEmpty().ifBlank { docId },
            name = fields.optJSONObject("name")?.optString("stringValue").orEmpty(),
            email = fields.optJSONObject("email")?.optString("stringValue").orEmpty(),
            isAdmin = fields.optJSONObject("isAdmin")?.optBoolean("booleanValue", false) ?: false,
            role = fields.optJSONObject("role")?.optString("stringValue").orEmpty().ifBlank { "User" },
            versionCode = fields.optJSONObject("versionCode")?.optString("integerValue")?.toLongOrNull() ?: 1L,
            versionName = fields.optJSONObject("versionName")?.optString("stringValue").orEmpty().ifBlank { "1.0" },
            deviceModel = fields.optJSONObject("deviceModel")?.optString("stringValue").orEmpty(),
            updatedAt = parseRestTimestampField(fields, "updatedAt")
        )
    }

    private fun parseIsoTimestampString(rawValue: String): Timestamp? {
        val raw = rawValue.trim()
        if (raw.isBlank()) return null
        val normalized = raw.replace(Regex("(\\.\\d{3})\\d+Z$"), "$1Z")
        val formatters = listOfNotNull(isoUtcMillisFormatTL.get(), isoUtcSecondsFormatTL.get())
        for (sdf in formatters) {
            try {
                val parsed = sdf.parse(normalized)
                if (parsed != null) return Timestamp(parsed)
            } catch (_: Throwable) {}
        }
        return null
    }

    private fun parseRestTimestampField(fields: JSONObject, key: String): Timestamp? {
        val raw = fields.optJSONObject(key)?.optString("timestampValue").orEmpty().trim()
        return parseIsoTimestampString(raw)
    }

    // ==================== ADMIN-ONLY DATABASE OPERATIONS ====================

    fun hasVerifiedCloudAdminAuth(): Boolean {
        val user = try { auth.currentUser } catch (_: Throwable) { null } ?: return false
        return isAuthorizedAdminEmail(user.email)
    }

    suspend fun fetchKnownAccountsViaGet(usernames: List<String>): Result<List<CloudUserAccount>> = runCatching {
        val candidates = (usernames + ADMIN_USERNAMES)
            .map { normalizeAccountId(it) }
            .filter { it.isNotBlank() }
            .distinct()
        val fetched = mutableListOf<CloudUserAccount>()
        for (handle in candidates) {
            val acc = runCatching { getUserAccount(handle).getOrNull() }.getOrNull()
            if (acc != null && acc.username.isNotBlank()) {
                fetched.add(acc)
            }
        }
        fetched.sortedByDescending { it.updatedAt?.toDate()?.time ?: it.createdAt?.toDate()?.time ?: 0L }
    }

    private suspend fun ensureAdminDocIfEligible() {
        val user = auth.currentUser ?: return
        val email = user.email?.trim()?.lowercase().orEmpty()
        if (email !in ADMIN_EMAILS) return
        try {
            val adminRef = db.collection("admins").document(user.uid)
            val snap = adminRef.getServerFirstOrCache()
            if (!snap.exists()) {
                adminRef.set(
                    mapOf(
                        "adminId" to user.uid,
                        "email" to email,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        } catch (_: Throwable) {}
    }

    /**
     * Publishes a new official announcement into `/announcements` (Strictly restricted to Admin in firestore.rules).
     */
    suspend fun publishAnnouncementAsAdmin(
        title: String,
        message: String,
        priority: String = "high"
    ): Result<String> = runCatching {
        val adminUid = auth.currentUser?.uid
            ?: throw IllegalStateException("Admin must be signed in before publishing announcements.")
        ensureAdminDocIfEligible()
        val docRef = db.collection("announcements").document()
        val validPriority = if (priority in listOf("normal", "high", "urgent")) priority else "high"
        val payload = mapOf(
            "authorId" to adminUid,
            "title" to title.trim().take(160),
            "message" to message.trim().take(2000),
            "priority" to validPriority,
            "isActive" to true,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            docRef.set(payload).await()
            docRef.id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val restOk = !isPermissionDeniedError(e) &&
                syncViaFirestoreRestApi("announcements", docRef.id, payload)
            if (restOk) {
                docRef.id
            } else {
                handleFirestoreError(e, OperationType.CREATE, docRef.path)
                throw e
            }
        }
    }

    /**
     * Updates an existing official announcement in `/announcements/{announcementId}`
     * updating strictly the 5 keys allowed by firestore.rules: `title`, `message`, `priority`, `isActive`, `updatedAt`.
     */
    suspend fun updateAnnouncementAsAdmin(
        announcementId: String,
        title: String,
        message: String,
        priority: String,
        isActive: Boolean
    ): Result<Unit> = runCatching {
        val adminUid = auth.currentUser?.uid
            ?: throw IllegalStateException("Admin must sign in with an authorized Admin email first.")
        if (adminUid.isBlank()) {
            throw IllegalStateException("Admin authentication required.")
        }
        ensureAdminDocIfEligible()
        val cleanId = announcementId.trim()
        require(cleanId.isNotBlank()) { "Announcement ID cannot be blank." }
        val cleanTitle = title.trim().take(160)
        val cleanMessage = message.trim().take(2000)
        require(cleanTitle.isNotBlank()) { "Announcement title cannot be blank." }
        require(cleanMessage.isNotBlank()) { "Announcement message cannot be blank." }
        val validPriority = if (priority in listOf("normal", "high", "urgent")) priority else "high"
        val docRef = db.collection("announcements").document(cleanId)
        val updates = mapOf(
            "title" to cleanTitle,
            "message" to cleanMessage,
            "priority" to validPriority,
            "isActive" to isActive,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            docRef.update(updates).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val restOk = !isPermissionDeniedError(e) && patchDocumentFieldsViaFirestoreRestApi(
                collection = "announcements",
                documentId = cleanId,
                fieldsMap = updates,
                updateMaskKeys = listOf("title", "message", "priority", "isActive", "updatedAt")
            )
            if (!restOk) {
                handleFirestoreError(e, OperationType.UPDATE, docRef.path)
                throw e
            }
        }
    }

    /**
     * Publishes a new app update into BOTH the dedicated `/updates/{updateId}` collection (so all updates
     * and changelogs are permanently stored under `updates` in Cloud Firestore) AND `/app_config/app_update`
     * (Strictly restricted to Admin in firestore.rules).
     */
    suspend fun publishAppUpdateAsAdmin(
        latestVersionCode: Long,
        latestVersionName: String,
        apkDownloadUrl: String,
        releaseNotes: String,
        isForceUpdate: Boolean,
        isUpdateEnabled: Boolean,
        targetUsername: String = ""
    ): Result<Unit> = runCatching {
        val adminUid = auth.currentUser?.uid
            ?: throw IllegalStateException("Admin must be signed in with a Cloud Account before publishing app updates.")
        ensureAdminDocIfEligible()
        val configDocRef = db.collection("app_config").document("app_update")
        val cleanVersionCode = latestVersionCode.coerceIn(1L, 1_000_000L)
        val cleanVersionName = latestVersionName.trim().ifBlank { "1.0" }.take(40)
        val cleanUrl = apkDownloadUrl.trim().take(1000)
        val cleanNotes = releaseNotes.trim().ifBlank { "Performance improvements and live bullion updates." }.take(2000)
        val cleanTarget = targetUsername.trim().removePrefix("@").take(60)
        val safeVerSlug = cleanVersionName.lowercase().replace(Regex("[^a-z0-9_\\-]"), "_").ifBlank { "rel" }
        val updateDocId = "v${safeVerSlug}_b${cleanVersionCode}".take(80)
        val updatesDocRef = db.collection("updates").document(updateDocId)

        val updateRecordPayload = mapOf(
            "versionCode" to cleanVersionCode,
            "versionName" to cleanVersionName,
            "apkDownloadUrl" to cleanUrl,
            "releaseNotes" to cleanNotes,
            "isForceUpdate" to isForceUpdate,
            "isUpdateEnabled" to isUpdateEnabled,
            "targetUsername" to cleanTarget,
            "updatedBy" to adminUid.take(128),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        val configPayload = mapOf(
            "latestVersionCode" to cleanVersionCode,
            "latestVersionName" to cleanVersionName,
            "apkDownloadUrl" to cleanUrl,
            "releaseNotes" to cleanNotes,
            "isForceUpdate" to isForceUpdate,
            "isUpdateEnabled" to isUpdateEnabled,
            "updatedBy" to adminUid.take(128),
            "targetUsername" to cleanTarget,
            "updatedAt" to FieldValue.serverTimestamp()
        )

        try {
            updatesDocRef.set(updateRecordPayload).await()
            configDocRef.set(configPayload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, updatesDocRef.path)
            throw e
        }
    }

    data class BroadcastUpdateResult(
        val totalUsers: Int,
        val targetVersionName: String,
        val targetVersionCode: Long,
        val noticeSynced: Boolean = true
    )

    /**
     * Reads all registered users and all authorized Admins from Cloud Database and broadcasts the
     * v4.0 release (or active release) to ALL users including Admins with optional update (isForceUpdate = false
     * by default so users get a Later button), targetUsername = "", detailed v4.0 changelog, and an announcement.
     * When bypassOldCacheLocks is true and Cloud DB is still below the current app build, advances targetVerCode
     * to break old v1.0/v2.0/v3.0 cache locks while keeping live v4.0 Build 4 at Build 4 once already >= 4.
     */
    suspend fun broadcastCurrentUpdateToAllUsers(
        preferredVersionCode: Long? = null,
        bypassOldCacheLocks: Boolean = true,
        preferredVersionName: String? = null,
        preferredReleaseNotes: String? = null,
        preferredApkUrl: String? = null,
        isForceUpdate: Boolean = false
    ): Result<BroadcastUpdateResult> = runCatching {
        val adminUid = auth.currentUser?.uid
            ?: throw IllegalStateException("Admin must be signed in with an authorized Admin email before broadcasting updates.")
        ensureAdminDocIfEligible()

        // 1. Fetch current active release from /app_config/app_update or /updates
        val currentCfg = getAppUpdateConfig().getOrNull()
        val appVerCode = com.example.BuildConfig.VERSION_CODE.toLong().coerceAtLeast(CURRENT_RELEASE_VERSION_CODE)
        val appVerName = com.example.BuildConfig.VERSION_NAME.ifBlank { CURRENT_RELEASE_VERSION_NAME }
        val existingVerName = currentCfg?.latestVersionName.orEmpty().trim()
        val isUpgradingToCurrentRelease = existingVerName.isBlank() ||
            com.example.ui.components.compareSemanticVersions(appVerName, existingVerName) > 0

        val targetVerName = preferredVersionName?.takeIf { it.isNotBlank() }
            ?: if (isUpgradingToCurrentRelease) appVerName else existingVerName
        val existingCode = currentCfg?.latestVersionCode ?: 3L
        val targetVerCode = preferredVersionCode ?: when {
            isUpgradingToCurrentRelease -> maxOf(existingCode + 1L, appVerCode)
            bypassOldCacheLocks && existingCode < appVerCode -> maxOf(existingCode + 1L, appVerCode)
            else -> maxOf(existingCode, appVerCode)
        }
        val targetUrl = preferredApkUrl?.trim()?.takeIf { it.isNotBlank() }
            ?: currentCfg?.apkDownloadUrl?.ifBlank {
                "https://drive.google.com/file/d/1_mUOUpnr9esxs9QD-M1YAROpnmZTch9b/view?usp=drivesdk"
            }
            ?: "https://drive.google.com/file/d/1_mUOUpnr9esxs9QD-M1YAROpnmZTch9b/view?usp=drivesdk"
        val targetNotes = preferredReleaseNotes?.takeIf { it.isNotBlank() }
            ?: if (isUpgradingToCurrentRelease || currentCfg?.releaseNotes.isNullOrBlank() ||
                currentCfg?.releaseNotes?.contains("v3.0 is up to date", ignoreCase = true) == true
            ) {
                V6_RELEASE_NOTES
            } else {
                currentCfg?.releaseNotes ?: V6_RELEASE_NOTES
            }

        // 2. Fetch all registered users + all Admins from database so everyone is covered
        val users = listAllUserAccountsForAdmin().getOrElse { emptyList() }
        val installations = listAppInstallationsForAdmin().getOrElse { emptyList() }
        val allUserHandles = (
            users.map { it.username } +
                installations.map { it.username } +
                ADMIN_USERNAMES
            ).map { normalizeAccountId(it) }.filter { it.isNotBlank() }.distinct()
        val totalUserCount = maxOf(allUserHandles.size, ADMIN_USERNAMES.size)

        val adminEmail = auth.currentUser?.email.orEmpty().ifBlank { adminUid }
        AppCrashlyticsManager.logUpdateBroadcast(
            adminEmail = adminEmail,
            targetVersionName = targetVerName,
            targetVersionCode = targetVerCode,
            totalUsers = totalUserCount,
            bypassCache = bypassOldCacheLocks
        )

        val safeVerSlug = targetVerName.lowercase().replace(Regex("[^a-z0-9_\\-]"), "_").ifBlank { "rel" }
        val updateDocId = "v${safeVerSlug}_b${targetVerCode}".take(80)
        val updatesDocRef = db.collection("updates").document(updateDocId)
        val configDocRef = db.collection("app_config").document("app_update")

        val updateRecordPayload = mapOf(
            "versionCode" to targetVerCode,
            "versionName" to targetVerName,
            "apkDownloadUrl" to targetUrl,
            "releaseNotes" to targetNotes,
            "isForceUpdate" to isForceUpdate,
            "isUpdateEnabled" to true,
            "targetUsername" to "", // Empty string applies to ALL users AND ALL Admins
            "updatedBy" to adminUid.take(128),
            "createdAt" to (if (isUpgradingToCurrentRelease) FieldValue.serverTimestamp() else (currentCfg?.updatedAt ?: FieldValue.serverTimestamp())),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        val configPayload = mapOf(
            "latestVersionCode" to targetVerCode,
            "latestVersionName" to targetVerName,
            "apkDownloadUrl" to targetUrl,
            "releaseNotes" to targetNotes,
            "isForceUpdate" to isForceUpdate,
            "isUpdateEnabled" to true,
            "updatedBy" to adminUid.take(128),
            "targetUsername" to "", // Empty string applies to ALL users AND ALL Admins
            "updatedAt" to FieldValue.serverTimestamp()
        )

        try {
            updatesDocRef.set(updateRecordPayload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val restOk = !isPermissionDeniedError(e) &&
                syncViaFirestoreRestApi("updates", updateDocId, updateRecordPayload)
            if (!restOk) {
                handleFirestoreError(e, OperationType.WRITE, updatesDocRef.path)
                throw e
            }
        }

        try {
            configDocRef.set(configPayload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val restOk = !isPermissionDeniedError(e) &&
                syncViaFirestoreRestApi("app_config", "app_update", configPayload)
            if (!restOk) {
                handleFirestoreError(e, OperationType.WRITE, configDocRef.path)
                throw e
            }
        }

        // 3. Post announcement so all user & Admin phones immediately see v4.0 changes in Notices tab
        val announcementResult = publishAnnouncementAsAdmin(
            title = "Update v$targetVerName Available",
            message = "KRS Gold & Silver Live MCX v$targetVerName (Build $targetVerCode) update is live for all $totalUserCount users & Admins!\n\nWhat's Changed in v$targetVerName:\n$targetNotes\n\nOpen Settings → App Updates or tap Update Now to upgrade.",
            priority = if (isForceUpdate) "urgent" else "high"
        )
        announcementResult.onFailure { err ->
            AppCrashlyticsManager.logUpdateError("broadcast_announcement_failure", err, "v$targetVerName")
        }

        AppCrashlyticsManager.log("ForceUpdate: broadcast published successfully (v$targetVerName build $targetVerCode to $totalUserCount users & admins, noticeSynced=${announcementResult.isSuccess})")

        BroadcastUpdateResult(
            totalUsers = totalUserCount,
            targetVersionName = targetVerName,
            targetVersionCode = targetVerCode,
            noticeSynced = announcementResult.isSuccess
        )
    }

    /**
     * Deletes a specific announcement from `/announcements/{announcementId}`.
     * Strictly restricted to Admin (kmjashwanth01@gmail.com / krsmcxofficial@gmail.com) in firestore.rules.
     */
    suspend fun deleteAnnouncementAsAdmin(announcementId: String): Result<Unit> = runCatching {
        val adminUid = auth.currentUser?.uid
            ?: throw IllegalStateException("Admin must sign in with an authorized Admin email (kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com) first.")
        if (adminUid.isBlank()) {
            throw IllegalStateException("Admin authentication required.")
        }
        ensureAdminDocIfEligible()
        val cleanId = announcementId.trim()
        require(cleanId.isNotBlank()) { "Announcement ID cannot be blank." }
        val docRef = db.collection("announcements").document(cleanId)
        try {
            docRef.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            throw e
        }
    }

    /**
     * Deletes a specific released update from `/updates/{updateId}` (plus its auto-posted
     * "Update v... Available" announcement), and either promotes the next remaining enabled
     * update or resets `/app_config/app_update` to the disabled v1.0 baseline.
     * Strictly restricted to Admin in firestore.rules.
     */
    suspend fun deleteAppUpdateAsAdmin(updateRecord: CloudAppUpdateRecord): Result<Unit> = runCatching {
        val adminUid = auth.currentUser?.uid
            ?: throw IllegalStateException("Admin must sign in with an authorized Admin email (kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com) before deleting updates.")
        ensureAdminDocIfEligible()

        val updatesCollection = db.collection("updates")
        val targetDocId = updateRecord.id.ifBlank {
            val safeVerSlug = updateRecord.versionName.trim().lowercase().replace(Regex("[^a-z0-9_\\-]"), "_").ifBlank { "rel" }
            "v${safeVerSlug}_b${updateRecord.versionCode}".take(80)
        }
        val updateDocRef = updatesCollection.document(targetDocId)
        val configDocRef = db.collection("app_config").document("app_update")

        try {
            updateDocRef.delete().await()

            // Remove auto-posted release announcements for this version
            runCatching {
                val expectedTitle = "Update v${updateRecord.versionName.trim()} Available"
                val annSnap = runCatching { db.collection("announcements").get(Source.SERVER).await() }
                    .getOrElse { db.collection("announcements").get().await() }
                for (doc in annSnap.documents) {
                    val title = doc.getString("title").orEmpty().trim()
                    val msg = doc.getString("message").orEmpty()
                    if (title.equals(expectedTitle, ignoreCase = true) ||
                        msg.contains("App update v${updateRecord.versionName.trim()} ", ignoreCase = true)
                    ) {
                        doc.reference.delete().await()
                    }
                }
            }

            // Recompute /app_config/app_update from fresh server state of remaining releases
            val remainingSnap = runCatching { updatesCollection.get(Source.SERVER).await() }
                .getOrElse { updatesCollection.get().await() }
            val remainingEnabled = remainingSnap.documents
                .mapNotNull { parseUpdateRecordSnapshot(it) }
                .filter { it.id != targetDocId && it.isUpdateEnabled && it.versionCode > 1L }
                .sortedWith(
                    compareByDescending<CloudAppUpdateRecord> { it.versionCode }
                        .thenByDescending { it.updatedAt?.toDate()?.time ?: it.createdAt?.toDate()?.time ?: 0L }
                )

            val nextRelease = remainingEnabled.firstOrNull()
            val newConfigPayload = if (nextRelease != null) {
                val safeName = nextRelease.versionName.trim().ifBlank { "1.0" }.take(40)
                val safeNotes = nextRelease.releaseNotes.trim()
                    .ifBlank { "KRS Gold & Silver Live MCX v$safeName update." }
                    .take(2000)
                mapOf(
                    "latestVersionCode" to nextRelease.versionCode.coerceIn(1L, 1_000_000L),
                    "latestVersionName" to safeName,
                    "apkDownloadUrl" to nextRelease.apkDownloadUrl.trim().take(1000),
                    "releaseNotes" to safeNotes,
                    "isForceUpdate" to nextRelease.isForceUpdate,
                    "isUpdateEnabled" to nextRelease.isUpdateEnabled,
                    "updatedBy" to adminUid.take(128),
                    "targetUsername" to nextRelease.targetUsername.trim().take(60),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            } else {
                mapOf(
                    "latestVersionCode" to 1L,
                    "latestVersionName" to "1.0",
                    "apkDownloadUrl" to "",
                    "releaseNotes" to "KRS Gold & Silver Live MCX v1.0 is up to date.",
                    "isForceUpdate" to false,
                    "isUpdateEnabled" to false,
                    "updatedBy" to adminUid.take(128),
                    "targetUsername" to "",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            }
            configDocRef.set(newConfigPayload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, updateDocRef.path)
            throw e
        }
    }

    /**
     * Deletes ALL released updates in `/updates` (safe against custom field types or Console-edited docs),
     * clears auto-posted "Update v... Available" announcements, and resets `/app_config/app_update`
     * to disabled v1.0 baseline. Strictly restricted to Admin (kmjashwanth01@gmail.com / krsmcxofficial@gmail.com).
     */
    suspend fun deleteAllReleasedUpdatesAsAdmin(): Result<Int> = runCatching {
        val adminUid = auth.currentUser?.uid
            ?: throw IllegalStateException("Admin must sign in with an authorized Admin email (kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com) before deleting updates.")
        ensureAdminDocIfEligible()

        val updatesCollection = db.collection("updates")
        val configDocRef = db.collection("app_config").document("app_update")

        try {
            val allSnap = runCatching { updatesCollection.get(Source.SERVER).await() }
                .getOrElse { updatesCollection.get().await() }
            var deletedCount = 0
            for (doc in allSnap.documents) {
                val parsed = parseUpdateRecordSnapshot(doc)
                val isUntouchedBaseline = doc.id == "v1_0_initial" &&
                    parsed != null &&
                    parsed.versionCode <= 1L &&
                    !parsed.isUpdateEnabled &&
                    parsed.apkDownloadUrl.isBlank()
                if (!isUntouchedBaseline) {
                    doc.reference.delete().await()
                    deletedCount++
                }
            }

            // Clean any auto-posted update announcements
            runCatching {
                val annSnap = runCatching { db.collection("announcements").get(Source.SERVER).await() }
                    .getOrElse { db.collection("announcements").get().await() }
                for (doc in annSnap.documents) {
                    val title = doc.getString("title").orEmpty().trim()
                    val msg = doc.getString("message").orEmpty()
                    if (title.contains("Update v", ignoreCase = true) ||
                        msg.contains("App update v", ignoreCase = true)
                    ) {
                        doc.reference.delete().await()
                    }
                }
            }

            configDocRef.set(
                mapOf(
                    "latestVersionCode" to 1L,
                    "latestVersionName" to "1.0",
                    "apkDownloadUrl" to "",
                    "releaseNotes" to "KRS Gold & Silver Live MCX v1.0 is up to date.",
                    "isForceUpdate" to false,
                    "isUpdateEnabled" to false,
                    "updatedBy" to adminUid.take(128),
                    "targetUsername" to "",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            deletedCount
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "updates")
            throw e
        }
    }

    private data class RestFirestoreDoc(
        val docId: String,
        val fields: JSONObject,
        val createTimeIso: String?,
        val updateTimeIso: String?
    )

    private suspend fun runCollectionQueryViaRestApi(
        collectionId: String,
        limit: Int = 300
    ): List<RestFirestoreDoc> {
        if (isRunningUnderRobolectric()) return emptyList()
        val dbId = resolveDatabaseId() ?: return emptyList()
        return withContext(Dispatchers.IO) {
            try {
                val url = "https://firestore.googleapis.com/v1/projects/$CLOUD_PROJECT_ID/databases/$dbId/documents:runQuery"
                val queryJson = JSONObject().apply {
                    put("structuredQuery", JSONObject().apply {
                        put("from", JSONArray().apply {
                            put(JSONObject().apply { put("collectionId", collectionId) })
                        })
                        put("limit", limit)
                    })
                }.toString()
                val req = Request.Builder()
                    .url(url)
                    .post(queryJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("Accept", "application/json")
                    .withFirebaseAuthHeader()
                    .build()
                restHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext emptyList()
                    val bodyStr = resp.body?.string().orEmpty()
                    if (bodyStr.isBlank()) return@withContext emptyList()
                    val results = JSONArray(bodyStr)
                    val docs = mutableListOf<RestFirestoreDoc>()
                    for (i in 0 until results.length()) {
                        val rowObj = results.optJSONObject(i) ?: continue
                        val docObj = rowObj.optJSONObject("document") ?: continue
                        val fullName = docObj.optString("name", "")
                        val docId = fullName.substringAfterLast('/').ifBlank { "${collectionId}_$i" }
                        val fields = docObj.optJSONObject("fields") ?: continue
                        val createTimeIso = docObj.optString("createTime", "").takeIf { it.isNotBlank() }
                        val updateTimeIso = docObj.optString("updateTime", "").takeIf { it.isNotBlank() }
                        docs.add(RestFirestoreDoc(docId, fields, createTimeIso, updateTimeIso))
                    }
                    docs
                }
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }

    private suspend fun fetchAllUserAccountsViaRestApi(): List<CloudUserAccount> {
        val docs = runCollectionQueryViaRestApi("user_accounts", limit = 400)
        return docs.map { d ->
            val fields = d.fields
            CloudUserAccount(
                id = d.docId,
                userId = extractRestFieldString(fields, "userId").orEmpty().ifBlank { d.docId },
                fileName = extractRestFieldString(fields, "fileName").orEmpty(),
                userTextFile = extractRestFieldString(fields, "userTextFile").orEmpty(),
                username = extractRestFieldString(fields, "username").orEmpty().ifBlank { d.docId },
                name = extractRestFieldString(fields, "name").orEmpty(),
                email = extractRestFieldString(fields, "email").orEmpty(),
                phone = extractRestFieldString(fields, "phone").orEmpty(),
                city = extractRestFieldString(fields, "city").orEmpty().ifBlank { "Coimbatore" },
                role = extractRestFieldString(fields, "role").orEmpty().ifBlank { "Bullion Trader" },
                pin4Digit = extractRestFieldString(fields, "pin4Digit").orEmpty().ifBlank { "1234" },
                isDarkMode = extractRestFieldBool(fields, "isDarkMode") ?: true,
                isAppLockEnabled = extractRestFieldBool(fields, "isAppLockEnabled") ?: false,
                isBiometricEnabled = extractRestFieldBool(fields, "isBiometricEnabled") ?: false,
                createdAt = parseRestTimestampField(fields, "createdAt")
                    ?: d.createTimeIso?.let { parseIsoTimestampString(it) },
                updatedAt = parseRestTimestampField(fields, "updatedAt")
                    ?: d.updateTimeIso?.let { parseIsoTimestampString(it) }
            )
        }.sortedByDescending { it.updatedAt?.toDate()?.time ?: it.createdAt?.toDate()?.time ?: 0L }
    }

    private suspend fun fetchAppInstallationsViaRestApi(): List<CloudAppInstallation> {
        val docs = runCollectionQueryViaRestApi("app_installations", limit = 400)
        return docs.map { d ->
            val fields = d.fields
            CloudAppInstallation(
                id = d.docId,
                username = extractRestFieldString(fields, "username").orEmpty().ifBlank { d.docId },
                name = extractRestFieldString(fields, "name").orEmpty(),
                email = extractRestFieldString(fields, "email").orEmpty(),
                isAdmin = extractRestFieldBool(fields, "isAdmin") ?: false,
                role = extractRestFieldString(fields, "role").orEmpty().ifBlank { "User" },
                versionCode = extractRestFieldLong(fields, "versionCode") ?: 1L,
                versionName = extractRestFieldString(fields, "versionName").orEmpty().ifBlank { "1.0" },
                deviceModel = extractRestFieldString(fields, "deviceModel").orEmpty(),
                updatedAt = parseRestTimestampField(fields, "updatedAt")
                    ?: d.updateTimeIso?.let { parseIsoTimestampString(it) }
            )
        }.sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
    }

    private suspend fun fetchUpdateDownloadsViaRestApi(): List<CloudUpdateDownload> {
        val docs = runCollectionQueryViaRestApi("update_downloads", limit = 400)
        return docs.map { d ->
            val fields = d.fields
            CloudUpdateDownload(
                id = d.docId,
                username = extractRestFieldString(fields, "username").orEmpty().ifBlank { d.docId },
                name = extractRestFieldString(fields, "name").orEmpty(),
                email = extractRestFieldString(fields, "email").orEmpty(),
                isAdmin = extractRestFieldBool(fields, "isAdmin") ?: false,
                role = extractRestFieldString(fields, "role").orEmpty().ifBlank { "User" },
                versionCode = extractRestFieldLong(fields, "versionCode") ?: 1L,
                versionName = extractRestFieldString(fields, "versionName").orEmpty().ifBlank { "1.0" },
                releaseKey = extractRestFieldString(fields, "releaseKey").orEmpty(),
                deviceModel = extractRestFieldString(fields, "deviceModel").orEmpty(),
                downloadMethod = extractRestFieldString(fields, "downloadMethod").orEmpty().ifBlank { "in_app" },
                downloadedAt = parseRestTimestampField(fields, "downloadedAt")
                    ?: d.updateTimeIso?.let { parseIsoTimestampString(it) }
            )
        }.sortedByDescending { it.downloadedAt?.toDate()?.time ?: 0L }
    }

    private suspend fun fetchLoginEventsViaRestApi(): List<CloudLoginEvent> {
        val docs = runCollectionQueryViaRestApi("login_events", limit = 400)
        return docs.map { d ->
            val fields = d.fields
            CloudLoginEvent(
                id = d.docId,
                userId = extractRestFieldString(fields, "userId").orEmpty(),
                username = extractRestFieldString(fields, "username").orEmpty(),
                name = extractRestFieldString(fields, "name").orEmpty(),
                eventType = extractRestFieldString(fields, "eventType").orEmpty(),
                savedTheme = extractRestFieldString(fields, "savedTheme").orEmpty().ifBlank { "Dark" },
                totalAccountsCount = extractRestFieldLong(fields, "totalAccountsCount") ?: 1L,
                createdAt = parseRestTimestampField(fields, "createdAt")
                    ?: d.createTimeIso?.let { parseIsoTimestampString(it) }
            )
        }.sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
    }

    /**
     * Lists all login events in `/login_events` (Strictly restricted to Admin in firestore.rules).
     */
    suspend fun listLoginEventsForAdmin(): Result<List<CloudLoginEvent>> = runCatching {
        val path = "login_events"
        ensureAdminDocIfEligible()
        try {
            val snap = try {
                db.collection(path).limit(400).get(Source.SERVER).await()
            } catch (serverErr: Exception) {
                if (serverErr is CancellationException) throw serverErr
                if (hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                    if (isPermissionDeniedError(serverErr)) {
                        runCatching { auth.currentUser?.getIdToken(true)?.await() }
                        ensureAdminDocIfEligible()
                    }
                    val restList = fetchLoginEventsViaRestApi()
                    if (restList.isNotEmpty()) return@runCatching restList
                }
                if (isPermissionDeniedError(serverErr)) throw serverErr
                db.collection(path).limit(400).get().await()
            }
            val parsed = withContext(Dispatchers.Default) {
                snap.toObjects(CloudLoginEvent::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
            }
            if (parsed.isEmpty() && hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                val restList = fetchLoginEventsViaRestApi()
                if (restList.isNotEmpty()) return@runCatching restList
            }
            parsed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                val restList = fetchLoginEventsViaRestApi()
                if (restList.isNotEmpty()) return@runCatching restList
            }
            handleFirestoreError(e, OperationType.LIST, path)
            throw e
        }
    }

    /**
     * Lists all admin mail logs in `/admin_mail_logs` (Strictly restricted to Admin in firestore.rules).
     */
    suspend fun listMailLogsForAdmin(): Result<List<CloudAdminMailLog>> = runCatching {
        val path = "admin_mail_logs"
        ensureAdminDocIfEligible()
        try {
            val snap = db.collection(path).getServerFirstOrCache()
            snap.toObjects(CloudAdminMailLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            throw e
        }
    }

    /**
     * Lists all created user accounts in `/user_accounts` (Strictly restricted to Admin in firestore.rules).
     */
    suspend fun listAllUserAccountsForAdmin(): Result<List<CloudUserAccount>> = runCatching {
        val path = "user_accounts"
        ensureAdminDocIfEligible()
        try {
            val snap = try {
                db.collection(path).limit(400).get(Source.SERVER).await()
            } catch (serverErr: Exception) {
                if (serverErr is CancellationException) throw serverErr
                if (hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                    if (isPermissionDeniedError(serverErr)) {
                        runCatching { auth.currentUser?.getIdToken(true)?.await() }
                        ensureAdminDocIfEligible()
                    }
                    val restList = fetchAllUserAccountsViaRestApi()
                    if (restList.isNotEmpty()) return@runCatching restList
                }
                if (isPermissionDeniedError(serverErr)) throw serverErr
                db.collection(path).limit(400).get().await()
            }
            val parsed = withContext(Dispatchers.Default) {
                snap.toObjects(CloudUserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.updatedAt?.toDate()?.time ?: it.createdAt?.toDate()?.time ?: 0L }
            }
            if (parsed.isEmpty() && hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                val restList = fetchAllUserAccountsViaRestApi()
                if (restList.isNotEmpty()) return@runCatching restList
            }
            parsed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                val restList = fetchAllUserAccountsViaRestApi()
                if (restList.isNotEmpty()) return@runCatching restList
            }
            handleFirestoreError(e, OperationType.LIST, path)
            throw e
        }
    }

    /**
     * Lists all per-user app installations & versions (Strictly restricted to Admin in firestore.rules).
     */
    suspend fun listAppInstallationsForAdmin(): Result<List<CloudAppInstallation>> = runCatching {
        val path = "app_installations"
        ensureAdminDocIfEligible()
        try {
            val snap = try {
                db.collection(path).limit(400).get(Source.SERVER).await()
            } catch (serverErr: Exception) {
                if (serverErr is CancellationException) throw serverErr
                if (hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                    if (isPermissionDeniedError(serverErr)) {
                        runCatching { auth.currentUser?.getIdToken(true)?.await() }
                        ensureAdminDocIfEligible()
                    }
                    val restList = fetchAppInstallationsViaRestApi()
                    if (restList.isNotEmpty()) return@runCatching restList
                }
                if (isPermissionDeniedError(serverErr)) throw serverErr
                db.collection(path).limit(400).get().await()
            }
            val parsed = withContext(Dispatchers.Default) {
                snap.toObjects(CloudAppInstallation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
            }
            if (parsed.isEmpty() && hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                val restList = fetchAppInstallationsViaRestApi()
                if (restList.isNotEmpty()) return@runCatching restList
            }
            parsed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                val restList = fetchAppInstallationsViaRestApi()
                if (restList.isNotEmpty()) return@runCatching restList
            }
            handleFirestoreError(e, OperationType.LIST, path)
            throw e
        }
    }

    /**
     * Records that a user OR Admin downloaded/installed an OTA app update in `/update_downloads/{docId}`
     * so the Admin can audit everyone (both Users and Admins) who updated, when, and on which device.
     * Uses Firestore SDK `.set()` with automatic direct HTTPS REST fallback so writes are never lost.
     */
    suspend fun recordUpdateDownload(
        username: String,
        name: String,
        email: String,
        versionCode: Long,
        versionName: String,
        releaseKey: String,
        deviceModel: String,
        downloadMethod: String,
        isAdmin: Boolean = false,
        role: String = if (isAdmin) "Admin" else "User"
    ): Result<Unit> = runCatching {
        if (isUserDeletedInCloud(username, email)) {
            throw IllegalStateException("Account '@${username.trim().removePrefix("@")}' was deleted by the administrator.")
        }
        val safeUsername = username.trim().removePrefix("@").ifBlank { "guest" }.take(60)
        val safeName = name.trim().ifBlank { safeUsername }.take(100)
        val safeEmail = email.trim().take(150)
        val resolvedIsAdmin = isAdmin || isAuthorizedAdminEmail(safeEmail) || role.contains("Admin", ignoreCase = true)
        val safeRole = role.trim().ifBlank { if (resolvedIsAdmin) "Admin" else "User" }.take(60)
        val safeVersionCode = versionCode.coerceIn(1L, 1_000_000L)
        val safeVersionName = versionName.trim().ifBlank { "1.0" }.take(40)
        val safeReleaseKey = releaseKey.trim().ifBlank { "v$safeVersionCode" }.take(160)
        val safeDevice = deviceModel.trim().ifBlank { "Android" }.take(100)
        val safeMethod = if (downloadMethod.equals("browser", ignoreCase = true)) "browser" else "in_app"
        val docId = "${normalizeAccountId(safeUsername)}_v$safeVersionCode".take(128)
        val path = "update_downloads/$docId"

        val sdkPayload = mapOf(
            "username" to safeUsername,
            "name" to safeName,
            "email" to safeEmail,
            "isAdmin" to resolvedIsAdmin,
            "role" to safeRole,
            "versionCode" to safeVersionCode,
            "versionName" to safeVersionName,
            "releaseKey" to safeReleaseKey,
            "deviceModel" to safeDevice,
            "downloadMethod" to safeMethod,
            "downloadedAt" to FieldValue.serverTimestamp()
        )
        try {
            db.collection("update_downloads").document(docId).set(sdkPayload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val restOk = !isPermissionDeniedError(e) && syncViaFirestoreRestApi(
                collection = "update_downloads",
                documentId = docId,
                fieldsMap = mapOf(
                    "username" to safeUsername,
                    "name" to safeName,
                    "email" to safeEmail,
                    "isAdmin" to resolvedIsAdmin,
                    "role" to safeRole,
                    "versionCode" to safeVersionCode,
                    "versionName" to safeVersionName,
                    "releaseKey" to safeReleaseKey,
                    "deviceModel" to safeDevice,
                    "downloadMethod" to safeMethod,
                    "downloadedAt" to "__SERVER_TIMESTAMP__"
                )
            )
            if (!restOk) {
                handleFirestoreError(e, OperationType.WRITE, path)
                throw e
            }
        }
    }

    /**
     * Checks `/update_downloads/{username}_v{versionCode}` in Cloud Firestore so if a user or admin
     * already completed that update (even after reinstalling the APK), they are NOT prompted again
     * until a NEW version is released.
     */
    suspend fun getUserCompletedUpdateDownload(
        username: String,
        versionCode: Long
    ): Result<CloudUpdateDownload?> = runCatching {
        val safeUsername = username.trim().removePrefix("@")
        if (safeUsername.isBlank()) return@runCatching null
        val safeVersionCode = versionCode.coerceIn(1L, 1_000_000L)
        val docId = "${normalizeAccountId(safeUsername)}_v$safeVersionCode".take(128)

        try {
            val docRef = db.collection("update_downloads").document(docId)
            val snap = try {
                docRef.get(Source.SERVER).await()
            } catch (serverErr: Exception) {
                if (serverErr is CancellationException || isPermissionDeniedError(serverErr)) throw serverErr
                docRef.get().await()
            }
            if (snap.exists()) {
                return@runCatching snap.toObject(
                    CloudUpdateDownload::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Fall through to REST lookup
        }

        val fields = fetchDocumentFieldsViaFirestoreRestApi("update_downloads", docId) ?: return@runCatching null
        CloudUpdateDownload(
            id = docId,
            username = fields.optJSONObject("username")?.optString("stringValue").orEmpty().ifBlank { safeUsername },
            name = fields.optJSONObject("name")?.optString("stringValue").orEmpty(),
            email = fields.optJSONObject("email")?.optString("stringValue").orEmpty(),
            isAdmin = fields.optJSONObject("isAdmin")?.optBoolean("booleanValue", false) ?: false,
            role = fields.optJSONObject("role")?.optString("stringValue").orEmpty().ifBlank { "User" },
            versionCode = fields.optJSONObject("versionCode")?.optString("integerValue")?.toLongOrNull() ?: safeVersionCode,
            versionName = fields.optJSONObject("versionName")?.optString("stringValue").orEmpty().ifBlank { "1.0" },
            releaseKey = fields.optJSONObject("releaseKey")?.optString("stringValue").orEmpty(),
            deviceModel = fields.optJSONObject("deviceModel")?.optString("stringValue").orEmpty(),
            downloadMethod = fields.optJSONObject("downloadMethod")?.optString("stringValue").orEmpty().ifBlank { "in_app" },
            downloadedAt = parseRestTimestampField(fields, "downloadedAt")
        )
    }

    /**
     * Fetches the live Firestore update/installation status for all authorized Admins
     * (`kmjashwanth01@gmail.com`, `krsmcxofficial@gmail.com`, `ks95025@gmail.com`) via per-document
     * `get` (with REST fallback), so Admins ALWAYS see whether every Admin has updated the latest
     * release or not even before Google Cloud re-verification.
     */
    suspend fun fetchKnownAdminsUpdateStatus(
        targetVersionCode: Long
    ): Result<Pair<List<CloudUpdateDownload>, List<CloudAppInstallation>>> = runCatching {
        val downloads = mutableListOf<CloudUpdateDownload>()
        val installations = mutableListOf<CloudAppInstallation>()
        val versionsToCheck = buildList {
            if (targetVersionCode > 1L) add(targetVersionCode)
            if (CURRENT_RELEASE_VERSION_CODE > 1L && CURRENT_RELEASE_VERSION_CODE != targetVersionCode) {
                add(CURRENT_RELEASE_VERSION_CODE)
            }
        }

        for (adminEmail in ADMIN_EMAILS) {
            val handle = adminEmail.substringBefore("@")
            val inst = runCatching { getUserAppInstallation(handle).getOrNull() }.getOrNull()
            if (inst != null) {
                installations.add(
                    inst.copy(
                        email = inst.email.ifBlank { adminEmail },
                        isAdmin = true,
                        role = "Admin"
                    )
                )
            }
            for (ver in versionsToCheck) {
                val dl = runCatching { getUserCompletedUpdateDownload(handle, ver).getOrNull() }.getOrNull()
                if (dl != null) {
                    downloads.add(
                        dl.copy(
                            email = dl.email.ifBlank { adminEmail },
                            isAdmin = true,
                            role = "Admin"
                        )
                    )
                }
            }
        }

        Pair(downloads, installations)
    }

    /**
     * Lists all per-user and admin update download audit records in `/update_downloads`
     * (Strictly restricted to Admin in firestore.rules).
     */
    suspend fun listUpdateDownloadsForAdmin(): Result<List<CloudUpdateDownload>> = runCatching {
        val path = "update_downloads"
        ensureAdminDocIfEligible()
        try {
            val snap = try {
                db.collection(path).limit(400).get(Source.SERVER).await()
            } catch (serverErr: Exception) {
                if (serverErr is CancellationException) throw serverErr
                if (hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                    if (isPermissionDeniedError(serverErr)) {
                        runCatching { auth.currentUser?.getIdToken(true)?.await() }
                        ensureAdminDocIfEligible()
                    }
                    val restList = fetchUpdateDownloadsViaRestApi()
                    if (restList.isNotEmpty()) return@runCatching restList
                }
                if (isPermissionDeniedError(serverErr)) throw serverErr
                db.collection(path).limit(400).get().await()
            }
            val parsed = withContext(Dispatchers.Default) {
                snap.toObjects(CloudUpdateDownload::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.downloadedAt?.toDate()?.time ?: 0L }
            }
            if (parsed.isEmpty() && hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                val restList = fetchUpdateDownloadsViaRestApi()
                if (restList.isNotEmpty()) return@runCatching restList
            }
            parsed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                val restList = fetchUpdateDownloadsViaRestApi()
                if (restList.isNotEmpty()) return@runCatching restList
            }
            handleFirestoreError(e, OperationType.LIST, path)
            throw e
        }
    }

    /**
     * Real-time Firestore snapshot listener for `/user_accounts` (Admin-only)
     * with automatic exponential backoff retry and REST fallback on transient errors.
     */
    fun observeAllUserAccountsForAdmin(): Flow<List<CloudUserAccount>> = flow {
        val path = "user_accounts"
        ensureAdminDocIfEligible()

        var attempt = 0
        while (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive != false) {
            try {
                emitAll(
                    db.collection(path)
                        .limit(400)
                        .snapshots()
                        .map { snapshot ->
                            snapshot.toObjects(
                                CloudUserAccount::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            ).sortedByDescending { it.updatedAt?.toDate()?.time ?: it.createdAt?.toDate()?.time ?: 0L }
                        }
                        .flowOn(Dispatchers.Default)
                )
                break
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                }
                val isPermDenied = firestoreError != null && isPermissionDeniedError(firestoreError)
                if (isPermDenied && (!hasVerifiedCloudAdminAuth() || attempt >= 4)) {
                    throw error
                }
                if (isPermDenied && hasVerifiedCloudAdminAuth()) {
                    runCatching { auth.currentUser?.getIdToken(true)?.await() }
                    ensureAdminDocIfEligible()
                }
                if (hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                    val restFallback = fetchAllUserAccountsViaRestApi()
                    if (restFallback.isNotEmpty()) emit(restFallback)
                }
                attempt++
                kotlinx.coroutines.delay(minOf(30_000L, 4_000L * attempt))
            }
        }
    }.flowOn(Dispatchers.Default)

    /**
     * Real-time Firestore snapshot listener for `/app_installations` (Admin-only)
     * with automatic exponential backoff retry and REST fallback on transient errors.
     */
    fun observeAppInstallationsForAdmin(): Flow<List<CloudAppInstallation>> = flow {
        val path = "app_installations"
        ensureAdminDocIfEligible()

        var attempt = 0
        while (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive != false) {
            try {
                emitAll(
                    db.collection(path)
                        .limit(400)
                        .snapshots()
                        .map { snapshot ->
                            snapshot.toObjects(
                                CloudAppInstallation::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            ).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                        }
                        .flowOn(Dispatchers.Default)
                )
                break
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                }
                val isPermDenied = firestoreError != null && isPermissionDeniedError(firestoreError)
                if (isPermDenied && (!hasVerifiedCloudAdminAuth() || attempt >= 4)) {
                    throw error
                }
                if (isPermDenied && hasVerifiedCloudAdminAuth()) {
                    runCatching { auth.currentUser?.getIdToken(true)?.await() }
                    ensureAdminDocIfEligible()
                }
                if (hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                    val restFallback = fetchAppInstallationsViaRestApi()
                    if (restFallback.isNotEmpty()) emit(restFallback)
                }
                attempt++
                kotlinx.coroutines.delay(minOf(30_000L, 4_000L * attempt))
            }
        }
    }.flowOn(Dispatchers.Default)

    /**
     * Real-time Firestore snapshot listener for `/update_downloads` (Admin-only)
     * with automatic exponential backoff retry and REST fallback on transient errors.
     */
    fun observeUpdateDownloadsForAdmin(): Flow<List<CloudUpdateDownload>> = flow {
        val path = "update_downloads"
        ensureAdminDocIfEligible()

        var attempt = 0
        while (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive != false) {
            try {
                emitAll(
                    db.collection(path)
                        .limit(400)
                        .snapshots()
                        .map { snapshot ->
                            snapshot.toObjects(
                                CloudUpdateDownload::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            ).sortedByDescending { it.downloadedAt?.toDate()?.time ?: 0L }
                        }
                        .flowOn(Dispatchers.Default)
                )
                break
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                }
                val isPermDenied = firestoreError != null && isPermissionDeniedError(firestoreError)
                if (isPermDenied && (!hasVerifiedCloudAdminAuth() || attempt >= 4)) {
                    throw error
                }
                if (isPermDenied && hasVerifiedCloudAdminAuth()) {
                    runCatching { auth.currentUser?.getIdToken(true)?.await() }
                    ensureAdminDocIfEligible()
                }
                if (hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                    val restFallback = fetchUpdateDownloadsViaRestApi()
                    if (restFallback.isNotEmpty()) emit(restFallback)
                }
                attempt++
                kotlinx.coroutines.delay(minOf(30_000L, 4_000L * attempt))
            }
        }
    }.flowOn(Dispatchers.Default)

    /**
     * Real-time Firestore snapshot listener for `/login_events` (Admin-only)
     * so every user who ever opened/signed into the app is discovered automatically.
     */
    fun observeLoginEventsForAdmin(): Flow<List<CloudLoginEvent>> = flow {
        val path = "login_events"
        ensureAdminDocIfEligible()

        var attempt = 0
        while (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive != false) {
            try {
                emitAll(
                    db.collection(path)
                        .limit(400)
                        .snapshots()
                        .map { snapshot ->
                            snapshot.toObjects(
                                CloudLoginEvent::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            ).sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                        }
                        .flowOn(Dispatchers.Default)
                )
                break
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                }
                val isPermDenied = firestoreError != null && isPermissionDeniedError(firestoreError)
                if (isPermDenied && (!hasVerifiedCloudAdminAuth() || attempt >= 4)) {
                    throw error
                }
                if (isPermDenied && hasVerifiedCloudAdminAuth()) {
                    runCatching { auth.currentUser?.getIdToken(true)?.await() }
                    ensureAdminDocIfEligible()
                }
                if (hasVerifiedCloudAdminAuth() && !isRunningUnderRobolectric()) {
                    val restFallback = fetchLoginEventsViaRestApi()
                    if (restFallback.isNotEmpty()) emit(restFallback)
                }
                attempt++
                kotlinx.coroutines.delay(minOf(30_000L, 4_000L * attempt))
            }
        }
    }.flowOn(Dispatchers.Default)

    /**
     * Permanently deletes a user account from Cloud Database and writes a persistent tombstone
     * in `/deleted_users/{accountId}` so deleted devices are signed out and blocked from recreating records:
     * - `/deleted_users/{accountId}` (created FIRST)
     * - `/user_accounts/{accountId}`
     * - `/user_files/{accountId}`
     * - `/app_installations/{accountId}`
     * - `/update_downloads` for that username
     * - `/login_events` for that username / userId
     */
    suspend fun purgeMistakenAdminTombstones(
        adminEmail: String = auth.currentUser?.email.orEmpty(),
        localUsername: String = ""
    ) {
        if (isRunningUnderRobolectric() || !hasVerifiedCloudAdminAuth()) return
        runCatching { auth.currentUser?.getIdToken(true)?.await() }
        ensureAdminDocIfEligible()

        val handlesToRestore = linkedSetOf<String>().apply {
            addAll(ADMIN_USERNAMES)
            add("jashwanth")
            add("kmjashwanth01_gmail_com")
            val normEmailPrefix = normalizeAccountId(adminEmail.substringBefore("@"))
            if (normEmailPrefix.isNotBlank() && normEmailPrefix != "trader") {
                add(normEmailPrefix)
            }
            val normLocal = normalizeAccountId(localUsername)
            if (normLocal.isNotBlank() && normLocal != "trader" && isAuthorizedAdminEmail(adminEmail)) {
                add(normLocal)
            }
        }

        // Scan /deleted_users so any variant docId (mixed case, suffix, etc.) for an admin is removed too
        runCatching {
            val snap = db.collection("deleted_users").get(Source.SERVER).await()
            for (doc in snap.documents) {
                val docId = doc.id
                val normId = normalizeAccountId(docId)
                val fUser = doc.getString("username").orEmpty()
                val fAcc = doc.getString("accountId").orEmpty()
                val matchesAdmin = isAuthorizedAdminUsernameOrEmail(docId, "") ||
                    isAuthorizedAdminUsernameOrEmail(fUser, "") ||
                    isAuthorizedAdminUsernameOrEmail(fAcc, "") ||
                    normId in handlesToRestore ||
                    normalizeAccountId(fUser) in handlesToRestore ||
                    normalizeAccountId(fAcc) in handlesToRestore
                if (matchesAdmin) {
                    handlesToRestore.add(docId)
                }
            }
        }

        for (docId in handlesToRestore) {
            if (docId.isBlank()) continue
            runCatching { db.collection("deleted_users").document(docId).delete().await() }
            runCatching { deleteDocumentViaFirestoreRestApi("deleted_users", docId) }
        }

        // Restore kmjashwanth01@gmail.com account record in Cloud Firestore if missing after accidental deletion
        val jashAccMissing = runCatching {
            val snap = db.collection("user_accounts").document("kmjashwanth01").get(Source.SERVER).await()
            !snap.exists()
        }.getOrDefault(false)
        if (jashAccMissing) {
            runCatching {
                saveUserAccount(
                    username = "kmjashwanth01",
                    name = "K.M. Jashwanth",
                    city = "Coimbatore",
                    role = "Bullion Administrator",
                    isDarkMode = true,
                    isAppLockEnabled = false,
                    isBiometricEnabled = false,
                    email = "kmjashwanth01@gmail.com",
                    phone = "",
                    pin4Digit = "1234",
                    explicitAccountId = "kmjashwanth01"
                )
            }
        }
    }

    suspend fun deleteUserAccountFromDatabase(
        targetUsername: String,
        targetEmail: String = "",
        extraIds: Collection<String> = emptyList()
    ): Result<Unit> = runCatching {
        val adminUid = auth.currentUser?.uid
            ?: throw IllegalStateException("Verified Admin Google Sign-In required to delete users from Cloud Database.")
        if (!hasVerifiedCloudAdminAuth()) {
            throw IllegalStateException("Sign in with an authorized Admin email (kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com) first.")
        }
        val cleanUsername = normalizeAccountId(targetUsername)
        if (cleanUsername.isBlank()) throw IllegalArgumentException("Username cannot be blank.")
        val isProtectedOwnerHandle = cleanUsername == "jashwanth" &&
            (targetEmail.isBlank() || isAuthorizedAdminEmail(targetEmail))
        if (isAuthorizedAdminUsernameOrEmail(targetUsername, targetEmail) ||
            isProtectedOwnerHandle ||
            extraIds.any { isAuthorizedAdminUsernameOrEmail(it, targetEmail) }
        ) {
            throw IllegalStateException("Authorized Admin accounts cannot be deleted.")
        }

        runCatching { auth.currentUser?.getIdToken(true)?.await() }
        ensureAdminDocIfEligible()

        val validDocIdRegex = Regex("^[a-zA-Z0-9_\\-\\.]+$")
        val rawLowerUser = targetUsername.trim().removePrefix("@").lowercase()
        val cleanEmail = targetEmail.trim().lowercase()
        val rawEmailPrefix = cleanEmail.substringBefore("@").takeIf { cleanEmail.contains("@") }.orEmpty()

        val normalizedHandles = linkedSetOf<String>().apply {
            add(cleanUsername)
            if (rawEmailPrefix.isNotBlank() && rawEmailPrefix != "trader") {
                add(normalizeAccountId(rawEmailPrefix))
            }
            for (extra in extraIds) {
                val n = normalizeAccountId(extra)
                if (n.isNotBlank() && n != "trader") add(n)
            }
        }
        val candidateDocIds = linkedSetOf<String>().apply {
            addAll(normalizedHandles)
            if (rawLowerUser.matches(validDocIdRegex)) add(rawLowerUser)
            if (rawEmailPrefix.isNotBlank() && rawEmailPrefix != "trader" && rawEmailPrefix.matches(validDocIdRegex)) {
                add(rawEmailPrefix)
            }
            for (extra in extraIds) {
                val raw = extra.trim().removePrefix("@")
                if (raw.matches(validDocIdRegex)) {
                    add(raw)
                    add(raw.lowercase())
                }
            }
        }

        val deletedByValue = (auth.currentUser?.email?.trim()?.takeIf { it.isNotBlank() } ?: adminUid).take(128)

        suspend fun writeTombstone(handleId: String, displayUser: String = handleId) {
            val safeId = handleId.trim().take(128)
            if (!safeId.matches(validDocIdRegex)) return
            val tombstonePayload = mapOf(
                "accountId" to safeId,
                "username" to displayUser.trim().removePrefix("@").ifBlank { safeId }.take(60),
                "deletedBy" to deletedByValue,
                "reason" to "Deleted by Admin",
                "deletedAt" to FieldValue.serverTimestamp()
            )
            val tombstoneRef = db.collection("deleted_users").document(safeId)
            try {
                tombstoneRef.set(tombstonePayload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isPermissionDeniedError(e)) {
                    runCatching { auth.currentUser?.getIdToken(true)?.await() }
                    ensureAdminDocIfEligible()
                    val retryOk = runCatching { tombstoneRef.set(tombstonePayload).await() }.isSuccess
                    if (retryOk) return
                }
                val restOk = !isPermissionDeniedError(e) &&
                    syncViaFirestoreRestApi("deleted_users", safeId, tombstonePayload)
                if (!restOk && safeId == cleanUsername) {
                    handleFirestoreError(e, OperationType.WRITE, tombstoneRef.path)
                    throw e
                }
            }
        }

        suspend fun deleteDocById(collection: String, docId: String, failOnError: Boolean = false) {
            val ref = db.collection(collection).document(docId)
            try {
                ref.delete().await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isPermissionDeniedError(e)) {
                    runCatching { auth.currentUser?.getIdToken(true)?.await() }
                    ensureAdminDocIfEligible()
                    if (runCatching { ref.delete().await() }.isSuccess) return
                }
                val restOk = !isPermissionDeniedError(e) && deleteDocumentViaFirestoreRestApi(collection, docId)
                if (!restOk && failOnError) {
                    handleFirestoreError(e, OperationType.DELETE, ref.path)
                    throw e
                }
            }
        }

        fun matchesTarget(
            docId: String,
            usernameField: String?,
            userIdField: String?,
            emailField: String?,
            isDownloadsCollection: Boolean = false
        ): Boolean {
            val rawIdLower = docId.trim().lowercase()
            if (docId in candidateDocIds || rawIdLower in candidateDocIds) return true
            if (normalizeAccountId(docId) in normalizedHandles) return true

            val uClean = usernameField?.trim()?.removePrefix("@").orEmpty()
            if (uClean.isNotBlank()) {
                if (uClean.lowercase() in candidateDocIds || normalizeAccountId(uClean) in normalizedHandles) return true
            }
            val uidClean = userIdField?.trim().orEmpty()
            if (uidClean.isNotBlank()) {
                if (uidClean in candidateDocIds || uidClean.lowercase() in candidateDocIds || normalizeAccountId(uidClean) in normalizedHandles) {
                    return true
                }
            }
            val eClean = emailField?.trim()?.lowercase().orEmpty()
            if (cleanEmail.isNotBlank() && eClean.isNotBlank() && eClean == cleanEmail) {
                return true
            }
            if (isDownloadsCollection && candidateDocIds.any { rawIdLower.startsWith("${it.lowercase()}_v") }) {
                return true
            }
            return false
        }

        // 1. Write primary tombstones FIRST so concurrent app syncs are immediately blocked
        for (handle in candidateDocIds) {
            writeTombstone(handle, rawLowerUser.ifBlank { cleanUsername })
        }

        // 2. Scan and purge matching docs across ALL 5 user-related collections (handles UIDs, mixed-case, email matches)
        val collectionsToPurge = listOf(
            "user_accounts",
            "user_files",
            "app_installations",
            "update_downloads",
            "login_events"
        )
        for (col in collectionsToPurge) {
            val isDownloads = col == "update_downloads"
            val matchedDocIds = linkedSetOf<String>()
            val sdkSnap = runCatching {
                if (isRunningUnderRobolectric()) {
                    db.collection(col).get().await()
                } else {
                    db.collection(col).get(Source.SERVER).await()
                }
            }.getOrNull()
            if (sdkSnap != null) {
                for (doc in sdkSnap.documents) {
                    val fUser = doc.getString("username")
                    val fUid = doc.getString("userId")
                    val fEmail = doc.getString("email")
                    if (matchesTarget(doc.id, fUser, fUid, fEmail, isDownloads)) {
                        matchedDocIds.add(doc.id)
                        if (!fUser.isNullOrBlank()) {
                            val normU = normalizeAccountId(fUser)
                            if (normU !in candidateDocIds) {
                                candidateDocIds.add(normU)
                                writeTombstone(normU, fUser)
                            }
                        }
                        if (!fUid.isNullOrBlank() && fUid != "trader") {
                            val normUid = normalizeAccountId(fUid)
                            if (normUid !in candidateDocIds) {
                                candidateDocIds.add(normUid)
                                writeTombstone(normUid, fUser ?: fUid)
                            }
                        }
                    }
                }
            } else if (!isRunningUnderRobolectric()) {
                val restDocs = runCollectionQueryViaRestApi(col, limit = 500)
                for (d in restDocs) {
                    val fUser = extractRestFieldString(d.fields, "username")
                    val fUid = extractRestFieldString(d.fields, "userId")
                    val fEmail = extractRestFieldString(d.fields, "email")
                    if (matchesTarget(d.docId, fUser, fUid, fEmail, isDownloads)) {
                        matchedDocIds.add(d.docId)
                    }
                }
            }

            for (docId in matchedDocIds) {
                deleteDocById(col, docId, failOnError = (col == "user_accounts" || col == "user_files"))
            }
        }

        // 3. Always ensure direct primary document IDs are deleted even if collection list was skipped/cached
        for (handle in candidateDocIds) {
            deleteDocById("user_accounts", handle, failOnError = (handle == cleanUsername))
            deleteDocById("user_files", handle, failOnError = (handle == cleanUsername))
            deleteDocById("app_installations", handle, failOnError = (handle == cleanUsername))
        }
    }

    /**
     * Mirrors the active 1-second Vijay Bullion / Ravindran Jewellers feed to `/live_rates/current`
     * over HTTPS whenever a Firebase user is signed in, providing an HTTPS-native fallback stream for
     * the standalone iPhone and iPad Safari Web App.
     */
    suspend fun publishLiveRatesMirror(
        feed: VijayBullionFeed,
        statusModeLabel: String
    ): Result<Unit> {
        val currentUser = runCatching { auth.currentUser }.getOrNull()
            ?: return Result.success(Unit)
        if (currentUser.uid.isBlank()) return Result.success(Unit)
        if (!feed.isRealApiConnected) return Result.success(Unit)

        fun bound(v: Double, max: Double): Double =
            if (v.isFinite()) v.coerceIn(0.0, max) else 0.0

        val safeSource = com.example.data.VijayBullionApiClient.sanitizeSourceLabel(feed.priceSource).take(100)
        val safeMode = statusModeLabel.trim().ifBlank { "LIVE_MARKET" }.take(40)
        val safeServerTime = feed.serverTime.trim().ifBlank { "Live" }.take(40)

        val payload = hashMapOf<String, Any>(
            "goldBarRate10g" to bound(feed.goldBarRate10g, 5_000_000.0),
            "goldBarBuy10g" to bound(feed.goldBarBuy10g, 5_000_000.0),
            "silverBarRate1kg" to bound(feed.silverBarRate1kg, 10_000_000.0),
            "silverBarBuy1kg" to bound(feed.silverBarBuy1kg, 10_000_000.0),
            "mcxGoldBid" to bound(feed.mcxGoldBid, 5_000_000.0),
            "mcxGoldAsk" to bound(feed.mcxGoldAsk, 5_000_000.0),
            "mcxGoldLtp" to bound(feed.mcxGoldLtp, 5_000_000.0),
            "mcxGoldHigh" to bound(feed.mcxGoldHigh, 5_000_000.0),
            "mcxGoldLow" to bound(feed.mcxGoldLow, 5_000_000.0),
            "mcxSilverBid" to bound(feed.mcxSilverBid, 10_000_000.0),
            "mcxSilverAsk" to bound(feed.mcxSilverAsk, 10_000_000.0),
            "mcxSilverLtp" to bound(feed.mcxSilverLtp, 10_000_000.0),
            "mcxSilverHigh" to bound(feed.mcxSilverHigh, 10_000_000.0),
            "mcxSilverLow" to bound(feed.mcxSilverLow, 10_000_000.0),
            "spotGoldBid" to bound(feed.spotGoldBid, 200_000.0),
            "spotGoldAsk" to bound(feed.spotGoldAsk, 200_000.0),
            "spotSilverBid" to bound(feed.spotSilverBid, 25_000.0),
            "spotSilverAsk" to bound(feed.spotSilverAsk, 25_000.0),
            "spotInrBid" to bound(feed.spotInrBid, 1_000.0),
            "spotInrAsk" to bound(feed.spotInrAsk, 1_000.0),
            "priceSource" to safeSource,
            "statusMode" to safeMode,
            "serverTime" to safeServerTime,
            "isBroadcastOpen" to feed.isBroadcastOpen,
            "isOfflineFeedActive" to false,
            "updatedAt" to FieldValue.serverTimestamp()
        )

        val path = "live_rates/current"
        return try {
            db.collection("live_rates").document("current").set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private fun parseSharedDailySessionDoc(
        sessionDateKey: String,
        snapshot: DocumentSnapshot
    ): com.example.widget.SharedDailySession? {
        if (!snapshot.exists()) return null
        val data = snapshot.data ?: return null
        fun num(key: String): Double {
            val raw = data[key]
            val v = when (raw) {
                is Number -> raw.toDouble()
                else -> 0.0
            }
            return if (v.isFinite() && v >= 0.0) v else 0.0
        }
        val recordedAtMs = (data["openRecordedAtMs"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
        val docDateKey = (data["sessionDateKey"] as? String)?.trim().orEmpty().ifBlank { sessionDateKey }
        if (docDateKey != sessionDateKey) return null
        val updatedTsMs = (data["updatedAt"] as? Timestamp)?.toDate()?.time ?: 0L
        return com.example.widget.SharedDailySession(
            sessionDateKey = docDateKey,
            openRecordedAtMs = recordedAtMs,
            opens = com.example.widget.SessionOpenPrices(
                sessionDateKey = docDateKey,
                gold999 = num("gold999Open"),
                silver1kg = num("silver1kgOpen"),
                mcxGold = num("mcxGoldOpen"),
                mcxSilver = num("mcxSilverOpen"),
                spotGoldCent = num("spotGoldOpen"),
                spotSilverCent = num("spotSilverOpen"),
                spotInr = num("spotInrOpen"),
                openRecordedAtMs = recordedAtMs
            ),
            prevCloses = com.example.widget.MarketOpenBaselines(
                sessionDateKey = docDateKey,
                gold999 = num("gold999PrevClose"),
                silver1kg = num("silver1kgPrevClose"),
                mcxGold = num("mcxGoldPrevClose"),
                mcxSilver = num("mcxSilverPrevClose"),
                spotGoldCent = num("spotGoldPrevClose"),
                spotSilverCent = num("spotSilverPrevClose"),
                spotInr = num("spotInrPrevClose")
            ),
            highLow = com.example.widget.DailyCommodityHighLow(
                sessionDateKey = docDateKey,
                gold999High = num("gold999High"),
                gold999Low = num("gold999Low"),
                silver1kgHigh = num("silver1kgHigh"),
                silver1kgLow = num("silver1kgLow"),
                mcxGoldHigh = num("mcxGoldHigh"),
                mcxGoldLow = num("mcxGoldLow"),
                mcxSilverHigh = num("mcxSilverHigh"),
                mcxSilverLow = num("mcxSilverLow"),
                spotGoldHigh = num("spotGoldHigh"),
                spotGoldLow = num("spotGoldLow"),
                spotSilverHigh = num("spotSilverHigh"),
                spotSilverLow = num("spotSilverLow"),
                spotInrHigh = num("spotInrHigh"),
                spotInrLow = num("spotInrLow")
            ),
            updatedAtMs = updatedTsMs
        )
    }

    suspend fun fetchDailySession(
        sessionDateKey: String
    ): Result<com.example.widget.SharedDailySession?> {
        if (sessionDateKey.isBlank()) return Result.success(null)
        val path = "daily_sessions/$sessionDateKey"
        return try {
            val snap = db.collection("daily_sessions").document(sessionDateKey).get().await()
            Result.success(parseSharedDailySessionDoc(sessionDateKey, snap))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    fun observeDailySession(
        sessionDateKey: String
    ): Flow<com.example.widget.SharedDailySession?> {
        if (sessionDateKey.isBlank()) return flow { emit(null) }
        val path = "daily_sessions/$sessionDateKey"
        return db.collection("daily_sessions").document(sessionDateKey)
            .snapshots()
            .map { snap -> parseSharedDailySessionDoc(sessionDateKey, snap) }
            .catch { e ->
                if (e is CancellationException) throw e
                handleFirestoreError(e, OperationType.GET, path)
                emit(null)
            }
    }

    /**
     * Merges this device's daily session snapshot into `/daily_sessions/{sessionDateKey}` using a
     * Firestore transaction so the earliest recorded Open/PrevClose wins and intraday High/Low
     * values across all 7 contracts only widen (never shrink).
     */
    suspend fun syncDailySession(
        session: com.example.widget.SharedDailySession,
        forceAdminOverride: Boolean = false
    ): Result<Unit> {
        val currentUser = runCatching { auth.currentUser }.getOrNull()
            ?: return Result.success(Unit)
        if (currentUser.uid.isBlank()) return Result.success(Unit)
        val isAdminOverride = forceAdminOverride && hasVerifiedCloudAdminAuth()
        val dateKey = session.sessionDateKey.trim()
        if (!dateKey.matches(Regex("^20[0-9]{2}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])$"))) {
            return Result.success(Unit)
        }
        if (session.opens.gold999 <= 10000.0 || session.opens.silver1kg <= 10000.0) {
            return Result.success(Unit)
        }

        fun bound(v: Double, max: Double): Double =
            if (v.isFinite()) v.coerceIn(0.0, max) else 0.0

        fun inBand(v: Double, ref: Double): Boolean {
            if (!v.isFinite() || v <= 0.0) return false
            if (!ref.isFinite() || ref <= 0.0) return true
            return v in (ref * 0.90)..(ref * 1.10)
        }

        val path = "daily_sessions/$dateKey"
        val docRef = db.collection("daily_sessions").document(dateKey)
        return try {
            db.runTransaction { tx ->
                val snap = tx.get(docRef)
                val existing = parseSharedDailySessionDoc(dateKey, snap)
                val localTs = if (isAdminOverride) 1L else session.openRecordedAtMs.coerceIn(0L, 9_999_999_999_999L)
                val useExistingOpen = !isAdminOverride && existing != null &&
                    existing.openRecordedAtMs > 0L &&
                    (localTs == 0L || existing.openRecordedAtMs <= localTs + 1000L)

                fun pickOpen(existingVal: Double, localVal: Double, max: Double): Double {
                    val e = bound(existingVal, max)
                    val l = bound(localVal, max)
                    return when {
                        isAdminOverride && l > 0.0 -> l
                        useExistingOpen && e > 0.0 -> e
                        l > 0.0 -> l
                        else -> e
                    }
                }

                fun pickHigh(existingVal: Double, localVal: Double, ref: Double, max: Double): Double {
                    val e = bound(existingVal, max).takeIf { inBand(it, ref) } ?: 0.0
                    val l = bound(localVal, max).takeIf { inBand(it, ref) } ?: 0.0
                    return maxOf(e, l)
                }

                fun pickLow(existingVal: Double, localVal: Double, ref: Double, max: Double): Double {
                    val e = bound(existingVal, max).takeIf { inBand(it, ref) } ?: 0.0
                    val l = bound(localVal, max).takeIf { inBand(it, ref) } ?: 0.0
                    return when {
                        e > 0.0 && l > 0.0 -> minOf(e, l)
                        e > 0.0 -> e
                        else -> l
                    }
                }

                val mergedOpenTs = when {
                    isAdminOverride -> 1L
                    existing != null && existing.openRecordedAtMs > 0L && localTs > 0L -> minOf(existing.openRecordedAtMs, localTs)
                    existing != null && existing.openRecordedAtMs > 0L -> existing.openRecordedAtMs
                    else -> localTs
                }

                val gOpen = pickOpen(existing?.opens?.gold999 ?: 0.0, session.opens.gold999, 5_000_000.0)
                val sOpen = pickOpen(existing?.opens?.silver1kg ?: 0.0, session.opens.silver1kg, 10_000_000.0)
                val mgOpen = pickOpen(existing?.opens?.mcxGold ?: 0.0, session.opens.mcxGold, 5_000_000.0)
                val msOpen = pickOpen(existing?.opens?.mcxSilver ?: 0.0, session.opens.mcxSilver, 10_000_000.0)
                val sgOpen = pickOpen(existing?.opens?.spotGoldCent ?: 0.0, session.opens.spotGoldCent, 200_000.0)
                val ssOpen = pickOpen(existing?.opens?.spotSilverCent ?: 0.0, session.opens.spotSilverCent, 25_000.0)
                val siOpen = pickOpen(existing?.opens?.spotInr ?: 0.0, session.opens.spotInr, 1_000.0)

                val gPrev = pickOpen(existing?.prevCloses?.gold999 ?: 0.0, session.prevCloses.gold999, 5_000_000.0)
                val sPrev = pickOpen(existing?.prevCloses?.silver1kg ?: 0.0, session.prevCloses.silver1kg, 10_000_000.0)
                val mgPrev = pickOpen(existing?.prevCloses?.mcxGold ?: 0.0, session.prevCloses.mcxGold, 5_000_000.0)
                val msPrev = pickOpen(existing?.prevCloses?.mcxSilver ?: 0.0, session.prevCloses.mcxSilver, 10_000_000.0)
                val sgPrev = pickOpen(existing?.prevCloses?.spotGoldCent ?: 0.0, session.prevCloses.spotGoldCent, 200_000.0)
                val ssPrev = pickOpen(existing?.prevCloses?.spotSilverCent ?: 0.0, session.prevCloses.spotSilverCent, 25_000.0)
                val siPrev = pickOpen(existing?.prevCloses?.spotInr ?: 0.0, session.prevCloses.spotInr, 1_000.0)

                val payload = hashMapOf<String, Any>(
                    "sessionDateKey" to dateKey,
                    "openRecordedAtMs" to mergedOpenTs,
                    "gold999Open" to gOpen,
                    "silver1kgOpen" to sOpen,
                    "mcxGoldOpen" to mgOpen,
                    "mcxSilverOpen" to msOpen,
                    "spotGoldOpen" to sgOpen,
                    "spotSilverOpen" to ssOpen,
                    "spotInrOpen" to siOpen,
                    "gold999PrevClose" to gPrev,
                    "silver1kgPrevClose" to sPrev,
                    "mcxGoldPrevClose" to mgPrev,
                    "mcxSilverPrevClose" to msPrev,
                    "spotGoldPrevClose" to sgPrev,
                    "spotSilverPrevClose" to ssPrev,
                    "spotInrPrevClose" to siPrev,
                    "gold999High" to pickHigh(existing?.highLow?.gold999High ?: 0.0, session.highLow.gold999High, gOpen, 5_000_000.0),
                    "gold999Low" to pickLow(existing?.highLow?.gold999Low ?: 0.0, session.highLow.gold999Low, gOpen, 5_000_000.0),
                    "silver1kgHigh" to pickHigh(existing?.highLow?.silver1kgHigh ?: 0.0, session.highLow.silver1kgHigh, sOpen, 10_000_000.0),
                    "silver1kgLow" to pickLow(existing?.highLow?.silver1kgLow ?: 0.0, session.highLow.silver1kgLow, sOpen, 10_000_000.0),
                    "mcxGoldHigh" to pickHigh(existing?.highLow?.mcxGoldHigh ?: 0.0, session.highLow.mcxGoldHigh, mgOpen, 5_000_000.0),
                    "mcxGoldLow" to pickLow(existing?.highLow?.mcxGoldLow ?: 0.0, session.highLow.mcxGoldLow, mgOpen, 5_000_000.0),
                    "mcxSilverHigh" to pickHigh(existing?.highLow?.mcxSilverHigh ?: 0.0, session.highLow.mcxSilverHigh, msOpen, 10_000_000.0),
                    "mcxSilverLow" to pickLow(existing?.highLow?.mcxSilverLow ?: 0.0, session.highLow.mcxSilverLow, msOpen, 10_000_000.0),
                    "spotGoldHigh" to pickHigh(existing?.highLow?.spotGoldHigh ?: 0.0, session.highLow.spotGoldHigh, sgOpen, 200_000.0),
                    "spotGoldLow" to pickLow(existing?.highLow?.spotGoldLow ?: 0.0, session.highLow.spotGoldLow, sgOpen, 200_000.0),
                    "spotSilverHigh" to pickHigh(existing?.highLow?.spotSilverHigh ?: 0.0, session.highLow.spotSilverHigh, ssOpen, 25_000.0),
                    "spotSilverLow" to pickLow(existing?.highLow?.spotSilverLow ?: 0.0, session.highLow.spotSilverLow, ssOpen, 25_000.0),
                    "spotInrHigh" to pickHigh(existing?.highLow?.spotInrHigh ?: 0.0, session.highLow.spotInrHigh, siOpen, 1_000.0),
                    "spotInrLow" to pickLow(existing?.highLow?.spotInrLow ?: 0.0, session.highLow.spotInrLow, siOpen, 1_000.0),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val unchanged = existing != null &&
                    existing.openRecordedAtMs == mergedOpenTs &&
                    existing.opens.gold999 == gOpen &&
                    existing.opens.silver1kg == sOpen &&
                    existing.opens.mcxGold == mgOpen &&
                    existing.opens.mcxSilver == msOpen &&
                    existing.opens.spotGoldCent == sgOpen &&
                    existing.opens.spotSilverCent == ssOpen &&
                    existing.opens.spotInr == siOpen &&
                    existing.prevCloses.gold999 == gPrev &&
                    existing.prevCloses.silver1kg == sPrev &&
                    existing.prevCloses.mcxGold == mgPrev &&
                    existing.prevCloses.mcxSilver == msPrev &&
                    existing.prevCloses.spotGoldCent == sgPrev &&
                    existing.prevCloses.spotSilverCent == ssPrev &&
                    existing.prevCloses.spotInr == siPrev &&
                    existing.highLow.gold999High == payload["gold999High"] &&
                    existing.highLow.gold999Low == payload["gold999Low"] &&
                    existing.highLow.silver1kgHigh == payload["silver1kgHigh"] &&
                    existing.highLow.silver1kgLow == payload["silver1kgLow"] &&
                    existing.highLow.mcxGoldHigh == payload["mcxGoldHigh"] &&
                    existing.highLow.mcxGoldLow == payload["mcxGoldLow"] &&
                    existing.highLow.mcxSilverHigh == payload["mcxSilverHigh"] &&
                    existing.highLow.mcxSilverLow == payload["mcxSilverLow"] &&
                    existing.highLow.spotGoldHigh == payload["spotGoldHigh"] &&
                    existing.highLow.spotGoldLow == payload["spotGoldLow"] &&
                    existing.highLow.spotSilverHigh == payload["spotSilverHigh"] &&
                    existing.highLow.spotSilverLow == payload["spotSilverLow"] &&
                    existing.highLow.spotInrHigh == payload["spotInrHigh"] &&
                    existing.highLow.spotInrLow == payload["spotInrLow"]
                if (!unchanged) {
                    tx.set(docRef, payload)
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }
}
