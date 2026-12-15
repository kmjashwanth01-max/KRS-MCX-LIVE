package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.data.repository.CloudAnnouncement
import com.example.data.repository.CloudAppInstallation
import com.example.data.repository.CloudAppUpdateConfig
import com.example.data.repository.CloudAppUpdateRecord
import com.example.ui.components.AdminV4PublishPromptDialog
import com.example.ui.components.AnnouncementsTabView
import com.example.ui.components.AppUpdateDialog
import com.example.ui.components.SettingsView
import com.example.ui.theme.KrsBullionTheme
import com.example.util.UserAccountManager
import com.google.firebase.Timestamp
import java.util.Date
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsViewRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @org.junit.Before
    fun setUp() {
    }

    @org.junit.After
    fun tearDown() {
    }

    @Test
    fun settingsView_hidesDeleteUpdatesWhenNoneReleased_andDisplaysWhenUpdateExistsWithUserLastUsedTime() {
        UserAccountManager.onGoogleSignIn(
            uid = "admin_ks",
            email = "ks95025@gmail.com",
            displayName = "KRS Admin"
        )

        val sampleLastUsedMillis = 1795041960000L // Nov 2026 timestamp
        val sampleInst = CloudAppInstallation(
            id = "alice_trader",
            username = "alice_trader",
            versionCode = 2L,
            versionName = "1.1",
            deviceModel = "Samsung S24",
            updatedAt = Timestamp(Date(sampleLastUsedMillis))
        )
        val releasedRecord = CloudAppUpdateRecord(
            id = "v1_1_b2",
            versionCode = 2L,
            versionName = "1.1",
            apkDownloadUrl = "https://example.com/krs.apk",
            releaseNotes = "Bug fixes",
            isUpdateEnabled = true
        )
        val releasedConfig = CloudAppUpdateConfig(
            id = "app_update",
            latestVersionCode = 2L,
            latestVersionName = "1.1",
            apkDownloadUrl = "https://example.com/krs.apk",
            releaseNotes = "Bug fixes",
            isUpdateEnabled = true
        )

        val sampleDownload = com.example.data.repository.CloudUpdateDownload(
            id = "alice_trader_v2",
            username = "alice_trader",
            name = "Alice Trader",
            email = "alice@example.com",
            versionCode = 2L,
            versionName = "1.1",
            releaseKey = releasedConfig.releaseKey(),
            deviceModel = "Samsung S24",
            downloadMethod = "in_app",
            downloadedAt = Timestamp(Date(sampleLastUsedMillis))
        )

        val adminInst = CloudAppInstallation(
            id = "kmjashwanth01",
            username = "kmjashwanth01",
            name = "K.M. Jashwanth",
            email = "kmjashwanth01@gmail.com",
            isAdmin = true,
            role = "Admin",
            versionCode = 2L,
            versionName = "1.1",
            deviceModel = "Pixel 9 Pro",
            updatedAt = Timestamp(Date(sampleLastUsedMillis))
        )
        val adminDownload = com.example.data.repository.CloudUpdateDownload(
            id = "kmjashwanth01_v2",
            username = "kmjashwanth01",
            name = "K.M. Jashwanth",
            email = "kmjashwanth01@gmail.com",
            isAdmin = true,
            role = "Admin",
            versionCode = 2L,
            versionName = "1.1",
            releaseKey = releasedConfig.releaseKey(),
            deviceModel = "Pixel 9 Pro",
            downloadMethod = "in_app",
            downloadedAt = Timestamp(Date(sampleLastUsedMillis))
        )

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                SettingsView(
                    isDarkMode = true,
                    onToggleTheme = {},
                    appUpdateConfig = releasedConfig,
                    updatesHistory = listOf(releasedRecord),
                    appInstallations = listOf(adminInst, sampleInst),
                    updateDownloads = listOf(adminDownload, sampleDownload),
                    cloudUserAccounts = listOf(
                        com.example.data.repository.CloudUserAccount(
                            id = "alice_trader",
                            userId = "alice_trader",
                            username = "alice_trader",
                            name = "Alice Trader",
                            email = "alice@example.com",
                            role = "Bullion Trader"
                        )
                    ),
                    downloadedUpdateKey = releasedConfig.releaseKey(),
                    completedUpdateVersionCode = 2L,
                    completedUpdateVersionName = "1.1"
                )
            }
        }
        composeRule.waitForIdle()

        // Once the person already completed v1.1 (Build 2), Settings must NOT show Update Now and must show INSTALLED
        composeRule.onNodeWithTag("btn_settings_update_now").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_installed_version_text")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})", substring = true)
        composeRule.onNodeWithTag("release_status_badge_v1_1_b2")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("INSTALLED", substring = true)

        // Admin Update Status card MUST explicitly show which Admins updated the latest release vs NOT UPDATED
        composeRule.onNodeWithTag("admin_update_status_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("admin_status_summary_text")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("1/3 Admins Updated", substring = true)
        composeRule.onNodeWithTag("admin_status_pill_kmjashwanth01")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("UPDATED", substring = true)
        composeRule.onNodeWithTag("admin_status_pill_krsmcxofficial")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("NOT UPDATED", substring = true)
        composeRule.onNodeWithTag("admin_status_pill_ks95025")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("NOT UPDATED", substring = true)

        // Delete buttons MUST appear when an update is released
        composeRule.onNodeWithTag("btn_top_delete_all_updates").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_delete_update_v1_1_b2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_delete_active_update").performScrollTo().assertIsDisplayed()

        // Admin Update Downloads tracker MUST display BOTH Admins (with ADMIN badge) AND Users who installed the update
        composeRule.onNodeWithTag("admin_update_downloads_header")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Update Downloads (2)", substring = true)
        composeRule.onNodeWithTag("admin_update_downloads_summary")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Admins Updated: 1", substring = true)
        composeRule.onNodeWithTag("update_download_item_kmjashwanth01_v2")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("admin_download_badge_kmjashwanth01")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("ADMIN", substring = true)
        composeRule.onNodeWithTag("update_download_item_alice_trader_v2")
            .performScrollTo()
            .assertIsDisplayed()

        // User & Admin App Versions section is REMOVED as requested by user
        composeRule.onNodeWithTag("admin_app_versions_header").assertDoesNotExist()

        // Registered Users Directory displays users with last opened time
        composeRule.onNodeWithTag("user_directory_item_alice_trader")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun formatLastUsedDateTime_andUserDirectory_matchCloudFirestoreIstAcrossDeviceTimezones() {
        val prevTz = java.util.TimeZone.getDefault()
        try {
            // Simulate emulator running in US-Pacific timezone while database timestamps are viewed in IST
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Los_Angeles"))

            val ist = java.util.TimeZone.getTimeZone("Asia/Kolkata")
            val cal = java.util.Calendar.getInstance(ist).apply {
                set(2026, java.util.Calendar.NOVEMBER, 26, 17, 30, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            val expectedIst = "26 Nov 2026, 05:30 PM IST"
            val formatted = com.example.ui.components.formatLastUsedDateTime(cal.timeInMillis)
            org.junit.Assert.assertEquals(expectedIst, formatted)

            UserAccountManager.onGoogleSignIn(
                uid = "admin_ks",
                email = "ks95025@gmail.com",
                displayName = "KRS Admin"
            )
            val cloudUser = com.example.data.repository.CloudUserAccount(
                id = "alice_trader",
                userId = "alice_trader",
                username = "alice_trader",
                name = "Alice Trader",
                email = "alice@example.com",
                role = "Bullion Trader",
                createdAt = Timestamp(Date(cal.timeInMillis - 86_400_000L)),
                updatedAt = Timestamp(Date(cal.timeInMillis))
            )
            val cloudInst = CloudAppInstallation(
                id = "alice_trader",
                username = "alice_trader",
                name = "Alice Trader",
                email = "alice@example.com",
                versionCode = 2L,
                versionName = "1.1",
                deviceModel = "Samsung S24",
                updatedAt = Timestamp(Date(cal.timeInMillis))
            )

            composeRule.setContent {
                KrsBullionTheme(darkTheme = true) {
                    SettingsView(
                        isDarkMode = true,
                        onToggleTheme = {},
                        cloudUserAccounts = listOf(cloudUser),
                        appInstallations = listOf(cloudInst)
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("user_directory_last_used_alice_trader")
                .performScrollTo()
                .assertIsDisplayed()
                .assertTextContains(expectedIst, substring = true)
        } finally {
            java.util.TimeZone.setDefault(prevTz)
        }
    }

    @Test
    fun settingsView_aggregatesUpdateDownloadLastUsedTimestampAndKs95025Admin() {
        val prevTz = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Kolkata"))
            UserAccountManager.onGoogleSignIn(
                uid = "admin_ks",
                email = "ks95025@gmail.com",
                displayName = "KS Admin"
            )
            val ist = java.util.TimeZone.getTimeZone("Asia/Kolkata")
            val oldRegisteredCal = java.util.Calendar.getInstance(ist).apply {
                set(2026, java.util.Calendar.NOVEMBER, 10, 9, 0, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            val recentDownloadCal = java.util.Calendar.getInstance(ist).apply {
                set(2026, java.util.Calendar.NOVEMBER, 26, 20, 45, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            val expectedLatestIst = "26 Nov 2026, 08:45 PM IST"

            val cloudTrader = com.example.data.repository.CloudUserAccount(
                id = "ravi_trader",
                userId = "ravi_trader",
                username = "ravi_trader",
                name = "Ravi Bullion",
                email = "ravi@example.com",
                role = "Bullion Trader",
                createdAt = Timestamp(Date(oldRegisteredCal.timeInMillis)),
                updatedAt = Timestamp(Date(oldRegisteredCal.timeInMillis))
            )
            val recentDl = com.example.data.repository.CloudUpdateDownload(
                id = "ravi_trader_v2",
                username = "ravi_trader",
                name = "Ravi Bullion",
                email = "ravi@example.com",
                versionCode = 2L,
                versionName = "1.1",
                deviceModel = "OnePlus 13",
                downloadMethod = "in_app",
                downloadedAt = Timestamp(Date(recentDownloadCal.timeInMillis))
            )
            val ksCloudUser = com.example.data.repository.CloudUserAccount(
                id = "ks95025",
                userId = "ks95025",
                username = "ks95025",
                name = "KS Admin",
                email = "",
                role = "User",
                createdAt = Timestamp(Date(oldRegisteredCal.timeInMillis)),
                updatedAt = Timestamp(Date(recentDownloadCal.timeInMillis))
            )

            composeRule.setContent {
                KrsBullionTheme(darkTheme = true) {
                    SettingsView(
                        isDarkMode = true,
                        onToggleTheme = {},
                        cloudUserAccounts = listOf(cloudTrader, ksCloudUser),
                        updateDownloads = listOf(recentDl)
                    )
                }
            }
            composeRule.waitForIdle()

            // ks95025 must show the admin publisher card & directory row
            composeRule.onNodeWithTag("admin_app_update_publisher_card").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("user_directory_item_ks95025").performScrollTo().assertIsDisplayed()

            // ravi_trader's Last Used timestamp in directory must pick up the newer updateDownload timestamp
            composeRule.onNodeWithTag("user_directory_last_used_ravi_trader")
                .performScrollTo()
                .assertIsDisplayed()
                .assertTextContains(expectedLatestIst, substring = true)
        } finally {
            java.util.TimeZone.setDefault(prevTz)
        }
    }

    @Test
    fun settingsView_adminDeleteUserWithPin0103_triggersDeletion() {
        var deletedUsername = ""
        var deletedPin = ""

        UserAccountManager.onGoogleSignIn(
            uid = "admin_ks",
            email = "ks95025@gmail.com",
            displayName = "KRS Admin"
        )

        val targetUser = com.example.data.repository.CloudUserAccount(
            id = "bob_trader",
            userId = "bob_trader",
            username = "bob_trader",
            name = "Bob Trader",
            email = "bob@example.com",
            role = "Bullion Trader"
        )

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                SettingsView(
                    isDarkMode = true,
                    onToggleTheme = {},
                    cloudUserAccounts = listOf(targetUser),
                    onDeleteUserAccountAsAdmin = { user, pin ->
                        deletedUsername = user
                        deletedPin = pin
                    }
                )
            }
        }
        composeRule.waitForIdle()

        // Admin sees delete button for user
        composeRule.onNodeWithTag("btn_delete_user_bob_trader")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        // PIN input dialog is displayed
        composeRule.onNodeWithTag("admin_delete_pin_input")
            .assertIsDisplayed()
            .performTextInput("0103")

        composeRule.onNodeWithTag("btn_confirm_delete_user_pin")
            .assertIsDisplayed()
            .performClick()

        org.junit.Assert.assertEquals("bob_trader", deletedUsername)
        org.junit.Assert.assertEquals("0103", deletedPin)
    }

    @Test
    fun settingsView_hidesRegisteredUsersDirectoryForNonAdmins() {
        // Even with a local username matching an admin handle but without an authorized admin email,
        // non-admins must NOT have authority to view the Registered Users directory.
        UserAccountManager.createAccount(
            username = "jashwanth",
            name = "Regular Trader",
            email = "",
            phone = "9876543210",
            city = "Salem",
            role = "Bullion Administrator",
            pin4Digit = "1234",
            enableLockImmediately = false,
            enableBiometric = false
        )

        val targetUser = com.example.data.repository.CloudUserAccount(
            id = "alice_trader",
            userId = "alice_trader",
            username = "alice_trader",
            name = "Alice Trader",
            email = "alice@example.com",
            role = "Bullion Trader"
        )

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                SettingsView(
                    isDarkMode = true,
                    onToggleTheme = {},
                    cloudUserAccounts = listOf(targetUser)
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("all_registered_users_card").assertDoesNotExist()
        composeRule.onNodeWithTag("registered_users_header").assertDoesNotExist()
        composeRule.onNodeWithTag("user_directory_item_alice_trader").assertDoesNotExist()
        composeRule.onNodeWithTag("admin_update_status_card").assertDoesNotExist()
        composeRule.onNodeWithTag("admin_app_update_publisher_card").assertDoesNotExist()
    }

    @Test
    fun settingsView_adminBroadcastUpdateWithCacheBypassToggle_invokesCallbackWithTrue() {
        UserAccountManager.onGoogleSignIn(
            uid = "admin_jash",
            email = "kmjashwanth01@gmail.com",
            displayName = "K.M. Jashwanth"
        )

        var broadcastInvokedWith: Boolean? = null

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                SettingsView(
                    isDarkMode = true,
                    onToggleTheme = {},
                    onBroadcastCurrentUpdateToAllUsers = { bypass ->
                        broadcastInvokedWith = bypass
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("admin_app_update_publisher_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("switch_bypass_cache_locks").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("btn_broadcast_current_update_to_all").performScrollTo().performClick()
        composeRule.waitForIdle()

        org.junit.Assert.assertEquals(true, broadcastInvokedWith)
    }

    @Test
    fun adminV4PublishPromptDialog_requiresNewUrlAndDefaultsToOptionalUpdateWithLater() {
        var publishedUrl = ""
        var publishedForce: Boolean? = null
        var publishedBypass: Boolean? = null

        val v3CloudConfig = CloudAppUpdateConfig(
            id = "app_update",
            latestVersionCode = 3L,
            latestVersionName = "3.0",
            apkDownloadUrl = "https://drive.google.com/file/d/old_v3/view",
            isForceUpdate = false,
            isUpdateEnabled = true
        )

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                AdminV4PublishPromptDialog(
                    currentCloudConfig = v3CloudConfig,
                    onDismiss = {},
                    onPublish = { url, _, isForce, bypass ->
                        publishedUrl = url
                        publishedForce = isForce
                        publishedBypass = bypass
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("admin_v4_publish_prompt_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_publish_v4_prompt").performScrollTo().assertIsNotEnabled()

        composeRule.onNodeWithTag("input_admin_v4_apk_url").performTextInput("https://example.com/krs_v4.apk")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_publish_v4_prompt").performScrollTo().assertIsEnabled().performClick()
        composeRule.waitForIdle()

        org.junit.Assert.assertEquals("https://example.com/krs_v4.apk", publishedUrl)
        org.junit.Assert.assertEquals(false, publishedForce)
        org.junit.Assert.assertEquals(true, publishedBypass)
    }

    @Test
    fun appUpdateDialog_showsLaterButtonWhenV6IsOptionalUpdate() {
        val optionalV6 = CloudAppUpdateConfig(
            id = "app_update",
            latestVersionCode = 6L,
            latestVersionName = "6.0",
            apkDownloadUrl = "https://example.com/krs_v6.apk",
            releaseNotes = com.example.data.repository.AdminCloudDatabaseRepository.V6_RELEASE_NOTES,
            isForceUpdate = false,
            isUpdateEnabled = true
        )

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                AppUpdateDialog(
                    config = optionalV6,
                    onDismiss = {},
                    onUpdateDownloaded = { _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("app_update_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_update_later").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_already_updated").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsView_showsLiveCloudDatabaseBadgeAndForwardsEditedBroadcastDetails() {
        UserAccountManager.onGoogleSignIn(
            uid = "admin_jash",
            email = "kmjashwanth01@gmail.com",
            displayName = "Jashwanth"
        )

        val liveV6Config = CloudAppUpdateConfig(
            id = "app_update",
            latestVersionCode = 6L,
            latestVersionName = "6.0",
            apkDownloadUrl = "https://drive.google.com/file/d/v6_drive_link/view",
            releaseNotes = com.example.data.repository.AdminCloudDatabaseRepository.V6_RELEASE_NOTES,
            isForceUpdate = false,
            isUpdateEnabled = true
        )

        var capturedBypass: Boolean? = null
        var capturedUrl = ""
        var capturedNotes = ""
        var capturedForce: Boolean? = null

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                SettingsView(
                    isDarkMode = true,
                    onToggleTheme = {},
                    appUpdateConfig = liveV6Config,
                    updatesHistory = listOf(
                        CloudAppUpdateRecord(
                            id = "v6_0_b6",
                            versionCode = 6L,
                            versionName = "6.0",
                            apkDownloadUrl = liveV6Config.apkDownloadUrl,
                            releaseNotes = liveV6Config.releaseNotes,
                            isUpdateEnabled = true
                        )
                    ),
                    onBroadcastCurrentUpdateWithDetails = { bypass, url, notes, isForce ->
                        capturedBypass = bypass
                        capturedUrl = url
                        capturedNotes = notes
                        capturedForce = isForce
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_cloud_live_status_badge")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Cloud Live: v6.0 (Build 6)", substring = true)

        composeRule.onNodeWithTag("admin_publisher_cloud_status_text")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Cloud Live: v6.0 (Build 6)", substring = true)

        composeRule.onNodeWithTag("btn_broadcast_current_update_to_all")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()

        org.junit.Assert.assertEquals(true, capturedBypass)
        org.junit.Assert.assertEquals("https://drive.google.com/file/d/v6_drive_link/view", capturedUrl)
        org.junit.Assert.assertTrue(capturedNotes.isNotBlank())
        org.junit.Assert.assertEquals(false, capturedForce)
    }

    @Test
    fun appUpdateDialog_inPreviewMode_showsAdminPreviewBadgeAndClosePreview() {
        val v6Config = CloudAppUpdateConfig(
            id = "app_update",
            latestVersionCode = 6L,
            latestVersionName = "6.0",
            apkDownloadUrl = "https://example.com/krs_v6.apk",
            releaseNotes = com.example.data.repository.AdminCloudDatabaseRepository.V6_RELEASE_NOTES,
            isForceUpdate = false,
            isUpdateEnabled = true
        )
        var dismissed = false

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                AppUpdateDialog(
                    config = v6Config,
                    onDismiss = { dismissed = true },
                    isAdmin = true,
                    isPreviewMode = true,
                    onUpdateDownloaded = { _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("app_update_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("app_update_badge_pill")
            .assertIsDisplayed()
            .assertTextContains("ADMIN LIVE PREVIEW", substring = true)
        composeRule.onNodeWithTag("btn_already_updated").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_update_later")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Close Preview", substring = true)
            .performClick()

        org.junit.Assert.assertTrue(dismissed)
    }

    @Test
    fun settingsView_mergesPersonnelFromInstallationsDownloadsAndLoginEvents_andShowsUpdatedUsers() {
        UserAccountManager.onGoogleSignIn(
            uid = "admin_jash",
            email = "kmjashwanth01@gmail.com",
            displayName = "Jashwanth"
        )

        val nowMs = System.currentTimeMillis()
        val installOnlyUser = CloudAppInstallation(
            id = "suresh_install_only",
            username = "suresh_install_only",
            name = "Suresh Bullion",
            email = "suresh@example.com",
            versionCode = BuildConfig.VERSION_CODE.toLong(),
            versionName = BuildConfig.VERSION_NAME,
            deviceModel = "Vivo X100",
            updatedAt = Timestamp(Date(nowMs))
        )
        val downloadOnlyUser = com.example.data.repository.CloudUpdateDownload(
            id = "meena_dl_only_v4",
            username = "meena_dl_only",
            name = "Meena Jewellers",
            email = "meena@example.com",
            versionCode = BuildConfig.VERSION_CODE.toLong(),
            versionName = BuildConfig.VERSION_NAME,
            deviceModel = "Samsung A55",
            downloadMethod = "in_app",
            downloadedAt = Timestamp(Date(nowMs - 60_000L))
        )
        val loginOnlyUser = com.example.data.repository.CloudLoginEvent(
            id = "evt_karthik",
            userId = "karthik_login_only",
            username = "karthik_login_only",
            name = "Karthik Trader",
            eventType = "USER_SIGN_IN",
            savedTheme = "Dark",
            createdAt = Timestamp(Date(nowMs - 120_000L))
        )
        val oldInstallUser = CloudAppInstallation(
            id = "vikram_old",
            username = "vikram_old",
            name = "Vikram Gold",
            versionCode = 2L,
            versionName = "2.0",
            deviceModel = "Redmi Note 12",
            updatedAt = Timestamp(Date(nowMs - 180_000L))
        )

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                SettingsView(
                    isDarkMode = true,
                    onToggleTheme = {},
                    appInstallations = listOf(installOnlyUser, oldInstallUser),
                    updateDownloads = listOf(downloadOnlyUser),
                    loginEvents = listOf(loginOnlyUser)
                )
            }
        }
        composeRule.waitForIdle()

        // All personnel across appInstallations, updateDownloads, and loginEvents must be listed
        composeRule.onNodeWithTag("user_directory_item_suresh_install_only").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("user_directory_item_meena_dl_only").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("user_directory_item_karthik_login_only").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("user_directory_item_vikram_old").performScrollTo().assertIsDisplayed()

        // Updated users show UPDATED badge; older builds show OLDER BUILD
        composeRule.onNodeWithTag("user_directory_update_badge_suresh_install_only")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("UPDATED", substring = true)
        composeRule.onNodeWithTag("user_directory_update_badge_meena_dl_only")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("UPDATED", substring = true)
        composeRule.onNodeWithTag("user_directory_update_badge_vikram_old")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("OLDER BUILD", substring = true)

        // Update Downloads section also merges suresh_install_only who installed latest build
        composeRule.onNodeWithTag("admin_update_downloads_header")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Update Downloads (2)", substring = true)
        composeRule.onNodeWithTag("registered_users_updated_count_badge")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Updated: 2/", substring = true)
    }

    @Test
    fun settingsView_displaysUptodownCompatibilityAndAppleSafariWebAppControls() {
        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                SettingsView(
                    isDarkMode = true,
                    onToggleTheme = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_save_apk_to_downloads").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_github_release_guide").assertDoesNotExist()
        composeRule.onNodeWithTag("apk_export_settings_card").assertDoesNotExist()
        composeRule.onNodeWithTag("share_app_settings_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("btn_share_app")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
        composeRule.onNodeWithTag("uptodown_compatibility_summary")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("com.aistudio.mcxgoldsilver.krtz", substring = true)

        composeRule.onNodeWithTag("ios_webapp_settings_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("(Developed by Jashwanth • 1s Live rates over HTTPS", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("btn_share_ios_link")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
        composeRule.onNodeWithTag("btn_copy_ios_link")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
        composeRule.onNodeWithTag("btn_share_ios_html")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
        composeRule.onNodeWithTag("btn_open_ios_webapp")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("ios_webapp_preview_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("ios_webapp_native_preview").assertIsDisplayed()
        composeRule.onNodeWithText("Apple Liquid Glass • Developed by Jashwanth", substring = true).assertIsDisplayed()
        org.junit.Assert.assertTrue(
            "Preview dialog must contain no Vijay Bullion or Ravindran branding",
            composeRule.onAllNodes(
                hasAnyAncestor(hasTestTag("ios_webapp_preview_dialog")) and
                    (hasText("Vijay", substring = true, ignoreCase = true) or hasText("Ravindran", substring = true, ignoreCase = true))
            ).fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithTag("btn_close_ios_preview").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ios_webapp_preview_dialog").assertDoesNotExist()

        val appCtx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val preparedHtml = com.example.util.AppleWebAppHelper.prepareShareableIosHtml(appCtx)
        org.junit.Assert.assertNotNull("Safari HTML FileProvider URI must resolve cleanly", preparedHtml)
        org.junit.Assert.assertTrue("Exported Safari HTML file must exist and be non-empty", preparedHtml!!.first.length() > 1000L)
        org.junit.Assert.assertTrue("Content URI must use FileProvider", preparedHtml.second.toString().startsWith("content://"))

        val htmlText = preparedHtml.first.readText()
        org.junit.Assert.assertTrue("Safari HTML must embed apple-touch-icon PNG", htmlText.contains("rel=\"apple-touch-icon\""))
        org.junit.Assert.assertTrue("Safari HTML must embed inline PNG base64 assets", htmlText.contains("data:image/png;base64,"))
        org.junit.Assert.assertTrue("Safari HTML must include Firestore HTTPS live mirror", htmlText.contains("firestore.googleapis.com"))
        org.junit.Assert.assertFalse("Standalone HTML must never depend on external ./tn-emblem.png", htmlText.contains("./tn-emblem.png"))
        org.junit.Assert.assertTrue("Safari HTML must credit Developed by Jashwanth", htmlText.contains("Developed by Jashwanth"))
        val htmlLower = htmlText.lowercase()
        org.junit.Assert.assertFalse("iPhone Safari HTML must not mention vijay", htmlLower.contains("vijay"))
        org.junit.Assert.assertFalse("iPhone Safari HTML must not mention ravindran", htmlLower.contains("ravindran"))

        com.example.util.AppleWebAppHelper.copyIosWebAppLink(appCtx, "")
        val cm = appCtx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val copied = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        org.junit.Assert.assertFalse("Clipboard must never contain raw data:text/html URI", copied.startsWith("data:text/html"))
        org.junit.Assert.assertTrue("Clipboard must contain Safari Add to Home Screen instructions", copied.contains("Add to Home Screen"))
        org.junit.Assert.assertTrue("Clipboard share guide must include Developed by Jashwanth", copied.contains("Developed by Jashwanth"))
    }

    @Test
    fun announcementsTab_adminCreateEditDeleteAndNonAdminHidden() {
        val existingNotice = CloudAnnouncement(
            id = "notice_1",
            authorId = "admin_1",
            title = "Initial Holiday Notice",
            message = "Market hours regular tomorrow.",
            priority = "high",
            isActive = true,
            createdAt = Timestamp.now(),
            updatedAt = Timestamp.now()
        )
        var createdTitle: String? = null
        var createdMessage: String? = null
        var createdPriority: String? = null
        var updatedTitle: String? = null
        var updatedMessage: String? = null
        var deletedId: String? = null
        var adminMode = true

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                AnnouncementsTabView(
                    announcements = listOf(existingNotice),
                    isDarkMode = true,
                    isRefreshing = false,
                    onRefresh = {},
                    isAdmin = adminMode,
                    onCreateAnnouncement = { t, m, p ->
                        createdTitle = t
                        createdMessage = m
                        createdPriority = p
                    },
                    onUpdateAnnouncement = { item, t, m, _, _ ->
                        if (item.id == existingNotice.id) {
                            updatedTitle = t
                            updatedMessage = m
                        }
                    },
                    onDeleteAnnouncement = { item ->
                        deletedId = item.id
                    }
                )
            }
        }
        composeRule.waitForIdle()

        // Admin sees New, Edit, and Delete controls directly inside Notices tab
        composeRule.onNodeWithTag("btn_new_announcement").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("announcement_editor_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("announcement_title_input").performTextInput("Urgent Bullion Update")
        composeRule.onNodeWithTag("announcement_message_input").performTextInput("Desk rates synced at 1s interval.")
        composeRule.onNodeWithTag("announcement_priority_urgent").performClick()
        composeRule.onNodeWithTag("btn_save_announcement").performClick()
        composeRule.waitForIdle()

        org.junit.Assert.assertEquals("Urgent Bullion Update", createdTitle)
        org.junit.Assert.assertEquals("Desk rates synced at 1s interval.", createdMessage)
        org.junit.Assert.assertEquals("urgent", createdPriority)

        // Admin Edit existing notice
        composeRule.onNodeWithTag("btn_edit_announcement_notice_1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("announcement_editor_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("announcement_title_input").performTextReplacement("Edited Holiday Notice")
        composeRule.onNodeWithTag("announcement_message_input").performTextReplacement("Updated hours for MCX session.")
        composeRule.onNodeWithTag("btn_save_announcement").performClick()
        composeRule.waitForIdle()

        org.junit.Assert.assertEquals("Edited Holiday Notice", updatedTitle)
        org.junit.Assert.assertEquals("Updated hours for MCX session.", updatedMessage)

        // Admin Delete existing notice via confirmation dialog
        composeRule.onNodeWithTag("btn_delete_announcement_notice_1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_confirm_delete_announcement").performClick()
        composeRule.waitForIdle()
        org.junit.Assert.assertEquals("notice_1", deletedId)

        // Never present legacy Settings announcement publish card
        composeRule.onNodeWithTag("admin_publish_announcement_card").assertDoesNotExist()
    }

    @Test
    fun announcementsTab_hidesAdminControlsForRegularUsers() {
        val notice = CloudAnnouncement(
            id = "notice_user_view",
            authorId = "admin_1",
            title = "Public Notice",
            message = "Standard bullion hours apply.",
            priority = "normal",
            isActive = true
        )
        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                AnnouncementsTabView(
                    announcements = listOf(notice),
                    isDarkMode = true,
                    isRefreshing = false,
                    onRefresh = {},
                    isAdmin = false,
                    onCreateAnnouncement = { _, _, _ -> },
                    onUpdateAnnouncement = { _, _, _, _, _ -> },
                    onDeleteAnnouncement = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_new_announcement").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_edit_announcement_notice_user_view").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_delete_announcement_notice_user_view").assertDoesNotExist()
        composeRule.onNodeWithTag("admin_publish_announcement_card").assertDoesNotExist()
    }

    @Test
    fun buildUnifiedUsersList_excludesDeletedUsersAcrossAllSources() {
        val context = RuntimeEnvironment.getApplication()
        com.example.util.UserAccountManager.init(context)
        val deletedUsername = "deleted_trader_${System.currentTimeMillis()}"
        val deletedEmail = "$deletedUsername@example.com"
        val activeUsername = "active_trader_${System.currentTimeMillis()}"

        com.example.util.UserAccountManager.markUserLocallyDeleted(deletedUsername, deletedEmail)

        val entries = com.example.ui.components.buildUnifiedUsersList(
            isAdminAccess = true,
            cloudUserAccounts = listOf(
                com.example.data.repository.CloudUserAccount(
                    id = deletedUsername,
                    userId = "uid_$deletedUsername",
                    username = deletedUsername,
                    name = "Deleted User",
                    email = deletedEmail
                ),
                com.example.data.repository.CloudUserAccount(
                    id = activeUsername,
                    userId = "uid_$activeUsername",
                    username = activeUsername,
                    name = "Active User",
                    email = "$activeUsername@example.com"
                )
            ),
            appInstallations = listOf(
                com.example.data.repository.CloudAppInstallation(
                    id = deletedUsername,
                    username = deletedUsername,
                    name = "Deleted User",
                    email = deletedEmail,
                    versionCode = 7L
                )
            ),
            updateDownloads = listOf(
                com.example.data.repository.CloudUpdateDownload(
                    id = "${deletedUsername}_v7",
                    username = deletedUsername,
                    name = "Deleted User",
                    email = deletedEmail,
                    versionCode = 7L
                )
            ),
            loginEvents = listOf(
                com.example.data.repository.CloudLoginEvent(
                    id = "evt_del",
                    userId = "uid_$deletedUsername",
                    username = deletedUsername,
                    name = "Deleted User"
                )
            ),
            allAccounts = listOf(
                com.example.util.UserProfile(
                    id = "local_$deletedUsername",
                    username = deletedUsername,
                    name = "Deleted User",
                    email = deletedEmail,
                    phone = "9000000000",
                    city = "Coimbatore",
                    role = "Bullion Trader"
                )
            ),
            latestTargetVersionCode = 7L
        )

        org.junit.Assert.assertFalse(entries.any { it.username == deletedUsername })
        org.junit.Assert.assertTrue(entries.any { it.username == activeUsername })
    }

    @Test
    fun userAccountManager_protectsAndRestoresKmjashwanth01AdminAccount() {
        val context = RuntimeEnvironment.getApplication()
        UserAccountManager.init(context)

        UserAccountManager.markUserLocallyDeleted("kmjashwanth01", "kmjashwanth01@gmail.com")
        UserAccountManager.markUserLocallyDeleted("jashwanth", "kmjashwanth01@gmail.com")
        UserAccountManager.clearDeletedBlocklistForAdmin("jashwanth", "kmjashwanth01@gmail.com")

        org.junit.Assert.assertFalse(
            UserAccountManager.isUserLocallyBlockedAsDeleted("kmjashwanth01", "kmjashwanth01@gmail.com")
        )
        org.junit.Assert.assertFalse(
            UserAccountManager.isUserLocallyBlockedAsDeleted("jashwanth", "kmjashwanth01@gmail.com")
        )
        org.junit.Assert.assertTrue(
            com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail("kmjashwanth01@gmail.com")
        )
        org.junit.Assert.assertFalse(
            UserAccountManager.deleteUserAccountPermanently("kmjashwanth01")
        )
    }

    @Test
    fun settingsView_protectsAdminFromDeletion_andAllowsDeletingRegularUsers() {
        val context = RuntimeEnvironment.getApplication()
        UserAccountManager.init(context)
        UserAccountManager.onGoogleSignIn(
            uid = "admin_ks",
            email = "ks95025@gmail.com",
            displayName = "KRS Admin"
        )

        val adminAccount = com.example.data.repository.CloudUserAccount(
            id = "kmjashwanth01",
            userId = "uid_kmjashwanth01",
            username = "kmjashwanth01",
            name = "K.M. Jashwanth",
            email = "kmjashwanth01@gmail.com",
            role = "Admin"
        )
        val regularAccount = com.example.data.repository.CloudUserAccount(
            id = "bob_trader",
            userId = "uid_bob_trader",
            username = "bob_trader",
            name = "Bob Trader",
            email = "bob@example.com",
            role = "Bullion Trader"
        )

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                SettingsView(
                    isDarkMode = true,
                    onToggleTheme = {},
                    cloudUserAccounts = listOf(adminAccount, regularAccount)
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("user_directory_item_kmjashwanth01")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("btn_delete_user_kmjashwanth01").assertDoesNotExist()

        composeRule.onNodeWithTag("user_directory_item_bob_trader")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("btn_delete_user_bob_trader")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
