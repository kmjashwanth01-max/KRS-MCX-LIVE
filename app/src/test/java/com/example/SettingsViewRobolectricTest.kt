package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import com.example.data.repository.CloudAppInstallation
import com.example.data.repository.CloudAppUpdateConfig
import com.example.data.repository.CloudAppUpdateRecord
import com.example.ui.components.SettingsView
import com.example.ui.theme.KrsBullionTheme
import com.example.util.UserAccountManager
import com.google.firebase.Timestamp
import java.util.Date
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsViewRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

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
            .assertTextContains("v1.1 (Build 2)", substring = true)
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

        // User & Admin App Versions MUST display BOTH Admins (with ADMIN badge) AND Users with Last used date & time
        composeRule.onNodeWithTag("admin_install_badge_kmjashwanth01")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("ADMIN", substring = true)
        composeRule.onNodeWithTag("user_last_used_alice_trader")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Last used:", substring = true)
    }
}

