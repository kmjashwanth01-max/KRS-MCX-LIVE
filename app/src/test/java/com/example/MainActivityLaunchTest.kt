package com.example

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.util.UserAccountManager
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp")
class MainActivityLaunchTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivity_launchesCleanly_onColdStart() {
        composeTestRule.waitForIdle()
        val activity = composeTestRule.activity
        assertNotNull(activity)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val krsLogoOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, R.drawable.ic_krs_app_logo, krsLogoOpts)
        assertTrue("ic_krs_app_logo width=${krsLogoOpts.outWidth}", krsLogoOpts.outWidth in 1..2048)

        val jashxOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, R.drawable.ic_jashx_ai_logo, jashxOpts)
        assertTrue("ic_jashx_ai_logo width=${jashxOpts.outWidth}", jashxOpts.outWidth in 1..2048)
    }

    @Test
    fun mainActivity_rendersDashboardNoticesAndSilverWidgetAfterSignIn() {
        UserAccountManager.createAccount(
            username = "preview_tester",
            name = "Preview Tester",
            phone = "9876543210",
            city = "Coimbatore",
            role = "Bullion Trader",
            pin4Digit = "1234",
            enableLockImmediately = false,
            enableBiometric = false
        )
        UserAccountManager.completeOnboarding()
        UserAccountManager.unlockApp()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("top_all_rights_reserved_jashx_ai")
            .assertIsDisplayed()
            .assertTextContains("Shri Selva Vinayagar Thunai", substring = true)
        composeTestRule.onNodeWithTag("app_brand_header").assertIsDisplayed()
        composeTestRule.onNodeWithTag("top_market_status_label", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("top_market_clock_label", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("tn_govt_recognition_badge").assertDoesNotExist()
        val rightsTop = composeTestRule.onNodeWithTag("top_all_rights_reserved_jashx_ai").fetchSemanticsNode().boundsInRoot.top
        val brandTop = composeTestRule.onNodeWithTag("app_brand_header").fetchSemanticsNode().boundsInRoot.top
        assertTrue("Top devotional strip ($rightsTop) must sit at the top above app brand header ($brandTop)", rightsTop < brandTop)
        composeTestRule.onNodeWithTag("banner_session_detail_text", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_live_list").performScrollToNode(hasTestTag("spot_rates_cent_table_view"))
        composeTestRule.onNodeWithTag("spot_rates_cent_table_view").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_live_list").performScrollToNode(hasTestTag("btn_mcx_table_market_depth"))
        composeTestRule.onNodeWithTag("btn_mcx_table_market_depth").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("market_depth_modal").assertExists()
        composeTestRule.onNodeWithTag("market_depth_tab_gold").assertExists()
        composeTestRule.onNodeWithTag("market_depth_close_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tab_announcements").assertIsDisplayed()

        // Open Notices tab and verify Announcements view renders without in-app publish UI
        composeTestRule.onNodeWithTag("tab_announcements").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tn_govt_recognition_badge").assertDoesNotExist()
        composeTestRule.onNodeWithTag("floating_advertisement_ticker", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("announcements_tab_view").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_publish_announcement_card").assertDoesNotExist()

        // Open Charts tab and verify new 1s live charts dashboard replaced old chart views
        composeTestRule.onNodeWithTag("tab_charts").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("floating_advertisement_ticker", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("live_1s_charts_dashboard").assertIsDisplayed()
        composeTestRule.onNodeWithTag("charts_pin_gold_graph_widget").assertIsDisplayed().assertIsEnabled()
        composeTestRule.onNodeWithTag("charts_pin_silver_graph_widget").assertIsDisplayed().assertIsEnabled()
        composeTestRule.onNodeWithTag("live_1s_charts_dashboard").performScrollToNode(hasTestTag("live_chart_silver_1kg"))
        composeTestRule.onNodeWithTag("live_chart_silver_1kg").assertIsDisplayed()
        composeTestRule.onNodeWithTag("live_1s_charts_dashboard").performScrollToNode(hasTestTag("live_chart_gold_999"))
        composeTestRule.onNodeWithTag("live_chart_gold_999").assertIsDisplayed()
        composeTestRule.onNodeWithTag("live_1s_charts_dashboard").performScrollToNode(hasTestTag("live_chart_mcx_gold"))
        composeTestRule.onNodeWithTag("live_chart_mcx_gold").assertIsDisplayed()
        composeTestRule.onNodeWithTag("advanced_technical_chart_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("historical_chart_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("all_contracts_list_card").assertDoesNotExist()

        // Verify JASHX AI tab is removed while Powered By JASHX AI attribution remains visible
        composeTestRule.onNodeWithTag("tab_jashx_ai").assertDoesNotExist()
        composeTestRule.onNodeWithTag("top_powered_by_jashx_ai")
            .assertIsDisplayed()
            .assertTextContains("Powered By JASHX AI", substring = true)
        composeTestRule.onNodeWithTag("footer_attribution")
            .assertIsDisplayed()
            .assertTextContains("Powered By JASHX AI", substring = true)

        // Verify JASHX AI Logo bitmap loads cleanly at 512x512
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val logoOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(ctx.resources, R.drawable.ic_jashx_ai_logo, logoOpts)
        assertTrue("JASHX AI logo must be valid size", logoOpts.outWidth in 256..1024 && logoOpts.outHeight in 256..1024)

        // Open Tools tab and verify Silver-Only widget preview and pin button exist and Unit Converter is removed
        composeTestRule.onNodeWithTag("tab_tools").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("floating_advertisement_ticker", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("unit_converter_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("tools_subtab_2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tools_bullion_list").performScrollToNode(hasTestTag("silver_only_widget_preview"))
        composeTestRule.onNodeWithTag("silver_only_widget_preview").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("pin_silver_widget_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("tools_bullion_list").performScrollToNode(hasTestTag("gold_graph_widget_card"))
        composeTestRule.onNodeWithTag("pin_gold_graph_widget_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("tools_bullion_list").performScrollToNode(hasTestTag("silver_graph_widget_card"))
        composeTestRule.onNodeWithTag("pin_silver_graph_widget_button").performScrollTo().assertIsDisplayed()

        // Verify Tools tab and Settings modal hide Registered Users & Admin controls from regular users
        composeTestRule.onNodeWithTag("tools_subtab_0").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tools_registered_users_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("tools_account_list").performScrollToNode(hasTestTag("tools_settings_card"))
        composeTestRule.onNodeWithTag("tools_settings_card").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("all_registered_users_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_app_update_publisher_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("btn_top_delete_all_updates").assertDoesNotExist()
        composeTestRule.onNodeWithTag("btn_delete_active_update").assertDoesNotExist()
    }

    @Test
    fun settings_showsAdminReleaseAndDeleteControls_onlyForAuthorizedAdminEmails() {
        // 1. Even a local spoofed username "jashwanth" without authorized admin email must NOT see admin controls
        UserAccountManager.createAccount(
            username = "jashwanth",
            name = "Spoofed User",
            email = "notadmin@gmail.com",
            phone = "9876543210",
            city = "Coimbatore",
            role = "Bullion Administrator",
            pin4Digit = "1234",
            enableLockImmediately = false,
            enableBiometric = false
        )
        UserAccountManager.completeOnboarding()
        UserAccountManager.unlockApp()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("top_settings_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("all_registered_users_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("admin_app_update_publisher_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("btn_top_delete_all_updates").assertDoesNotExist()
        composeTestRule.onNodeWithTag("btn_delete_active_update").assertDoesNotExist()

        // 2. Authorized Admin email (kmjashwanth01@gmail.com) sees Admin Publisher & Registered Users controls
        UserAccountManager.onGoogleSignIn(
            uid = "admin_uid_1",
            email = "kmjashwanth01@gmail.com",
            displayName = "K.M. Jashwanth"
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_app_update_publisher_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_publish_app_update").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("all_registered_users_card").performScrollTo().assertIsDisplayed()

        // 3. Third authorized Admin email (ks95025@gmail.com) also sees Admin Publisher controls
        UserAccountManager.onGoogleSignIn(
            uid = "admin_uid_3",
            email = "ks95025@gmail.com",
            displayName = "KRS Admin"
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("admin_app_update_publisher_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_publish_app_update").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun priceAlertsDialog_startsEmptyAndRequiresUserEnteredValue() {
        UserAccountManager.createAccount(
            username = "alert_ui_spec_${System.currentTimeMillis()}",
            name = "Alert Tester",
            phone = "9876543210",
            city = "Salem",
            role = "Bullion Trader",
            pin4Digit = "1234",
            enableLockImmediately = false,
            enableBiometric = false
        )
        UserAccountManager.completeOnboarding()
        UserAccountManager.unlockApp()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("alert_bell_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("price_alert_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("alert_price_input").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("save_alert_button").performScrollTo().assertIsNotEnabled()

        composeTestRule.onNodeWithTag("alert_price_input").performTextInput("128500")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("save_alert_button").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("save_alert_button").performClick()
        composeTestRule.waitForIdle()

        // After saving, input clears back to empty and button disables again until next entry
        composeTestRule.onNodeWithTag("save_alert_button").assertIsNotEnabled()
    }
}
