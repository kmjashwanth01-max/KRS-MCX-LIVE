package com.example

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.ui.components.SettingsView
import com.example.ui.theme.KrsBullionTheme
import com.example.util.MarketSessionAlertReceiver
import com.example.util.MarketSessionAlertScheduler
import com.example.util.MarketSessionEvent
import com.example.util.NotificationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MarketSessionAlertRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    private fun istCal(year: Int, monthZeroBased: Int, day: Int, hour: Int, minute: Int): Calendar {
        return Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        context.getSharedPreferences("krs_market_session_alerts_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        MarketSessionAlertScheduler.resetInMemoryCacheForTests()
    }

    @Test
    fun scheduleMath_computesWeekdayOpenMidnightCloseAndWeekendRolloverInIst() {
        val tueMorning = istCal(2026, Calendar.DECEMBER, 15, 8, 30)
        val tueOpen = MarketSessionAlertScheduler.computeNextMarketOpen(tueMorning)
        val tueClose = MarketSessionAlertScheduler.computeNextMarketClose(tueMorning)
        assertEquals("OPEN_2026-12-15", tueOpen.sessionKey)
        assertEquals("CLOSE_2026-12-16", tueClose.sessionKey)
        assertEquals(MarketSessionEvent.MARKET_OPEN, MarketSessionAlertScheduler.computeNextAlert(tueMorning).event)

        val friAfternoon = istCal(2026, Calendar.DECEMBER, 18, 16, 0)
        val friClose = MarketSessionAlertScheduler.computeNextMarketClose(friAfternoon)
        val monOpen = MarketSessionAlertScheduler.computeNextMarketOpen(friAfternoon)
        assertEquals("CLOSE_2026-12-19", friClose.sessionKey)
        assertEquals("OPEN_2026-12-21", monOpen.sessionKey)
        assertEquals(MarketSessionEvent.MARKET_CLOSE, MarketSessionAlertScheduler.computeNextAlert(friAfternoon).event)

        val satMidday = istCal(2026, Calendar.DECEMBER, 19, 11, 0)
        assertEquals("OPEN_2026-12-21", MarketSessionAlertScheduler.computeNextMarketOpen(satMidday).sessionKey)
        assertEquals("CLOSE_2026-12-22", MarketSessionAlertScheduler.computeNextMarketClose(satMidday).sessionKey)
    }

    @Test
    fun receiver_dispatchesWarningAlertNotificationsDeduplicatesAndArmsAlarmPlusJobScheduler() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = shadowOf(am)
        val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        val shadowJs = shadowOf(js)

        val receiver = MarketSessionAlertReceiver()

        // 1. Trigger Market Open alarm broadcast
        receiver.onReceive(
            context,
            Intent(MarketSessionAlertScheduler.ACTION_MARKET_OPEN_ALERT).apply {
                putExtra(MarketSessionAlertScheduler.EXTRA_SESSION_KEY, "OPEN_2026-12-15")
            }
        )

        val openNotif = shadowNm.getNotification(NotificationHelper.MARKET_OPEN_NOTIFICATION_ID)
        assertNotNull("Market Open alert notification must be posted", openNotif)
        val openTitle = openNotif.extras.getString(Notification.EXTRA_TITLE).orEmpty()
        val openText = openNotif.extras.getString(Notification.EXTRA_TEXT).orEmpty()
        assertTrue("Title must include ⚠️ warning symbol", openTitle.contains("⚠️"))
        assertTrue("Title must mention Market Open", openTitle.contains("Market Open"))
        assertTrue("Message must mention 09:00 AM IST", openText.contains("09:00 AM IST"))
        assertTrue("AlarmManager should have re-armed upcoming alarms", shadowAm.scheduledAlarms.size >= 2)
        assertTrue("JobScheduler should have backup Open & Close jobs armed", js.allPendingJobs.size >= 2)

        // 2. Duplicate broadcast for same session key must NOT dispatch again
        val secondAttempt = MarketSessionAlertScheduler.markAndDispatchIfNotSent(
            context = context,
            event = MarketSessionEvent.MARKET_OPEN,
            sessionKey = "OPEN_2026-12-15"
        )
        assertFalse("Duplicate Market Open alert for same day must be suppressed", secondAttempt)

        // 3. Trigger Market Close alarm broadcast
        receiver.onReceive(
            context,
            Intent(MarketSessionAlertScheduler.ACTION_MARKET_CLOSE_ALERT).apply {
                putExtra(MarketSessionAlertScheduler.EXTRA_SESSION_KEY, "CLOSE_2026-12-16")
            }
        )

        val closeNotif = shadowNm.getNotification(NotificationHelper.MARKET_CLOSE_NOTIFICATION_ID)
        assertNotNull("Market Close alert notification must be posted", closeNotif)
        val closeTitle = closeNotif.extras.getString(Notification.EXTRA_TITLE).orEmpty()
        assertTrue("Close title must include ⚠️ warning symbol", closeTitle.contains("⚠️"))
        assertTrue("Close title must mention Market Closed", closeTitle.contains("Market Closed"))

        // 4. BOOT_COMPLETED re-arms alarms cleanly
        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertTrue("BOOT_COMPLETED must re-arm Open & Close alarms", shadowAm.scheduledAlarms.isNotEmpty())

        // 5. Pausing alerts cancels and suppresses future dispatch
        MarketSessionAlertScheduler.setDailyMarketAlertsEnabled(context, false)
        assertFalse(
            MarketSessionAlertScheduler.markAndDispatchIfNotSent(
                context = context,
                event = MarketSessionEvent.MARKET_OPEN,
                sessionKey = "OPEN_2026-12-16"
            )
        )
    }

    @Test
    fun deniedNotificationPermission_doesNotBurnSessionKey_andCatchUpFiresAfterGrant() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)

        // Revoke notification permission before morning open
        shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val tue0915Ist = istCal(2026, Calendar.DECEMBER, 15, 9, 15)

        val missedWhileDenied = MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(
            context = context,
            nowIst = tue0915Ist
        )
        assertFalse("Must return false when POST_NOTIFICATIONS is denied", missedWhileDenied)
        assertNull(shadowNm.getNotification(NotificationHelper.MARKET_OPEN_NOTIFICATION_ID))

        // Grant permission at 09:20 IST -> catch-up must fire today's Market Open alert cleanly
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val tue0920Ist = istCal(2026, Calendar.DECEMBER, 15, 9, 20)
        val caughtUpAfterGrant = MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(
            context = context,
            nowIst = tue0920Ist
        )
        assertTrue("Catch-up must dispatch Open alert once permission is granted", caughtUpAfterGrant)
        assertNotNull(shadowNm.getNotification(NotificationHelper.MARKET_OPEN_NOTIFICATION_ID))

        // Calling catch-up again in same session deduplicates cleanly
        assertFalse(
            MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(
                context = context,
                nowIst = tue0920Ist
            )
        )
    }

    @Test
    fun closeWindowCatchUp_firesOnceAfterMidnightClose() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)

        val wed0025Ist = istCal(2026, Calendar.DECEMBER, 16, 0, 25)
        val sentClose = MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(
            context = context,
            nowIst = wed0025Ist
        )
        assertTrue("Midnight close catch-up should fire at 00:25 AM IST", sentClose)
        assertNotNull(shadowNm.getNotification(NotificationHelper.MARKET_CLOSE_NOTIFICATION_ID))

        assertFalse(
            MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(
                context = context,
                nowIst = wed0025Ist
            )
        )
    }

    @Test
    fun sendTestAlert_postsDedicatedTestNotificationWithoutBurningDailySessionKey() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)

        assertTrue(MarketSessionAlertScheduler.sendTestMarketAlert(context, isMarketOpen = true))
        val testNotif = shadowNm.getNotification(NotificationHelper.MARKET_TEST_NOTIFICATION_ID)
        assertNotNull("Test market alert notification must be posted", testNotif)
        assertTrue(testNotif.extras.getString(Notification.EXTRA_TITLE).orEmpty().contains("Test"))

        // Real session catch-up still works after test alert
        val tue0905Ist = istCal(2026, Calendar.DECEMBER, 15, 9, 5)
        assertTrue(
            MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(
                context = context,
                nowIst = tue0905Ist
            )
        )
    }

    @Test
    fun settingsView_displaysDailyMarketAlertsTestButtonAndToggles() {
        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                SettingsView(
                    isDarkMode = true,
                    onToggleTheme = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("market_session_alerts_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("market_alert_permission_status")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("btn_test_market_alert")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag("switch_market_session_alerts")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsOn()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("switch_market_session_alerts").assertIsOff()
        assertFalse(MarketSessionAlertScheduler.isDailyMarketAlertsEnabled(context))
    }
}
