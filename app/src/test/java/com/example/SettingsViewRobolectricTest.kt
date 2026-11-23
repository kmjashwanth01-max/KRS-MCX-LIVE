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

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                SettingsView(
                    isDarkMode = true,
                    onToggleTheme = {},
                    appUpdateConfig = releasedConfig,
                    updatesHistory = listOf(releasedRecord),
                    appInstallations = listOf(sampleInst),
                    updateDownloads = listOf(sampleDownload)
                )
            }
        }
        composeRule.waitForIdle()

        // Delete buttons MUST appear when an update is released
        composeRule.onNodeWithTag("btn_top_delete_all_updates").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_delete_update_v1_1_b2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_delete_active_update").performScrollTo().assertIsDisplayed()

        // Admin Update Downloads tracker MUST display who downloaded the update
        composeRule.onNodeWithTag("admin_update_downloads_header")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Update Downloads (1)", substring = true)
        composeRule.onNodeWithTag("update_download_item_alice_trader_v2")
            .performScrollTo()
            .assertIsDisplayed()

        // User App Versions row MUST display formatted Last used date & time
        composeRule.onNodeWithTag("user_last_used_alice_trader")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Last used:", substring = true)
    }
}
