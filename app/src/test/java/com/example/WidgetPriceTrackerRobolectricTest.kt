package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.VijayBullionApiClient
import com.example.data.VijayBullionFeed
import com.example.widget.SharedDailySession
import com.example.data.repository.CloudAppUpdateConfig
import com.example.model.CommodityContract
import com.example.model.CommodityType
import com.example.model.ContractUnit
import com.example.model.IndicativeInrRates
import com.example.model.MarketStatusMode
import com.example.model.PricePoint
import com.example.model.PriceTickDirection
import com.example.ui.components.AiPriceMonitorBanner
import com.example.ui.components.HomeScreenWidgetPromoCard
import com.example.ui.components.LiveChartsDashboardView
import com.example.ui.components.LiveTickChart
import com.example.ui.components.McxFuturesTableView
import com.example.ui.components.isRemoteUpdateAvailable
import com.example.ui.theme.KrsBullionTheme
import com.example.util.UserAccountManager
import com.example.viewmodel.McxViewModel
import com.example.widget.BullionAppWidgetProvider
import com.example.widget.DailyCommodityHighLow
import com.example.widget.GoldGraphAppWidgetProvider
import com.example.widget.MarketOpenBaselines
import com.example.widget.SessionOpenPrices
import com.example.widget.SilverAppWidgetProvider
import com.example.widget.SilverGraphAppWidgetProvider
import com.example.widget.WidgetGraphBitmapRenderer
import com.example.widget.WidgetPriceTracker
import com.example.widget.WidgetTickDirections
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WidgetPriceTrackerRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun silverWidget_formatsOpenAndClosedStatesProperly() {
        val sampleFeed = VijayBullionFeed(
            silverBarRate1kg = 189440.0,
            mcxSilverBid = 185085.0,
            mcxSilverAsk = 185139.0,
            mcxSilverLtp = 185100.0,
            spotSilverBid = 52.01
        )
        val sampleDirections = WidgetTickDirections(
            silver1kg = PriceTickDirection.UP,
            mcxSilver = PriceTickDirection.DOWN,
            spotSilverCent = PriceTickDirection.UP
        )

        val openDisplay = SilverAppWidgetProvider.formatSilverRatesForWidget(
            feed = sampleFeed,
            marketOpen = true,
            physicalOpen = true,
            directions = sampleDirections
        )
        assertTrue(openDisplay.mcxSilverPrice.contains("1,85,100") || openDisplay.mcxSilverPrice.contains("185,100"))
        assertTrue(openDisplay.physicalSilver1kgPrice.contains("1,89,440") || openDisplay.physicalSilver1kgPrice.contains("189,440"))
        assertEquals("$52.01", openDisplay.silverCentPrice)
        assertEquals("Spot Cent/Oz • Live", openDisplay.silverCentSub)
        assertEquals(PriceTickDirection.DOWN, openDisplay.mcxDirection)
        assertEquals(PriceTickDirection.UP, openDisplay.physicalDirection)
        assertEquals(PriceTickDirection.UP, openDisplay.centDirection)

        val closedDisplay = SilverAppWidgetProvider.formatSilverRatesForWidget(
            feed = sampleFeed,
            marketOpen = false,
            physicalOpen = false,
            directions = sampleDirections,
            scheduleNote = "Opens 9:00 AM (8h 55m)"
        )
        assertTrue(closedDisplay.mcxSilverPrice.contains("1,85,100") || closedDisplay.mcxSilverPrice.contains("185,100"))
        assertTrue(closedDisplay.physicalSilver1kgPrice.contains("1,89,440") || closedDisplay.physicalSilver1kgPrice.contains("189,440"))
        assertEquals("$52.01", closedDisplay.silverCentPrice)
        assertEquals("● MARKET CLOSED", closedDisplay.marketBadgeText)
        assertEquals("Opens 9:00 AM (8h 55m)", closedDisplay.scheduleText)
        assertEquals("Last Session Close", closedDisplay.physicalSilver1kgSub)
        assertTrue(closedDisplay.summaryText.contains("Opens 9:00 AM"))
    }

    @Test
    fun bullionAndSilverWidgets_displayOpenCloseAndRealPriceMovement() {
        // Day 1 Close (baselines) vs Day 2 Open (sessionOpens) -> must remain strictly independent!
        val previousCloseBaselines = MarketOpenBaselines(
            sessionDateKey = "2026-11-30",
            gold999 = 132240.0,
            silver1kg = 165900.0,
            mcxGold = 131000.0,
            mcxSilver = 164500.0,
            spotGoldCent = 4050.00,
            spotSilverCent = 52.00
        )
        val todaySessionOpens = SessionOpenPrices(
            sessionDateKey = "2026-11-30",
            gold999 = 133000.0,
            silver1kg = 165850.0,
            mcxGold = 131200.0,
            mcxSilver = 164500.0,
            spotGoldCent = 4060.00,
            spotSilverCent = 52.00
        )
        val feed = VijayBullionFeed(
            goldBarRate10g = 134150.0,
            silverBarRate1kg = 165800.0,
            mcxSilverLtp = 164500.0,
            spotGoldBid = 4072.10,
            spotSilverBid = 52.00,
            spotInrBid = 84.50
        )

        listOf(
            MarketStatusMode.LIVE_MARKET to true,
            MarketStatusMode.MARKET_CLOSED to false,
            MarketStatusMode.DATA_DELAYED to false
        ).forEach { (mode, marketOpen) ->
            val indicative: IndicativeInrRates? = null

            val bullionDisplay = BullionAppWidgetProvider.formatBullionRatesForWidget(
                feed = feed,
                marketOpen = marketOpen,
                baselines = previousCloseBaselines,
                sessionOpens = todaySessionOpens,
                statusMode = mode,
                indicativeRates = indicative,
                lastValidSyncMs = 1796000000000L
            )

            // All widgets display Live Price + Session Open + movement strictly vs Open (Current - Open)
            assertEquals("Open: ₹133,000", bullionDisplay.goldChgText)
            assertEquals("", bullionDisplay.goldSubText)
            assertEquals("▲ +₹1,150 (+0.86%)", WidgetPriceTracker.formatMovementLine(bullionDisplay.goldMetrics, twoDecimals = false, currencySymbol = "₹"))
            assertEquals("Open: ₹165,850", bullionDisplay.silverChgText)
            assertEquals("", bullionDisplay.silverSubText)
            assertEquals("▼ -₹50.00 (-0.03%)", WidgetPriceTracker.formatMovementLine(bullionDisplay.silverMetrics, twoDecimals = false, currencySymbol = "₹"))
            assertEquals("Open: $4,060.00", bullionDisplay.goldCentChgText)
            assertEquals("", bullionDisplay.goldCentSubText)
            assertEquals("▲ +$12.10 (+0.30%)", WidgetPriceTracker.formatMovementLine(bullionDisplay.goldCentMetrics, twoDecimals = true, currencySymbol = "$"))
            assertEquals("Open: $52.00", bullionDisplay.silverCentChgText)
            assertEquals("", bullionDisplay.silverCentSubText)
            assertEquals("• $0.00 (0.00%)", WidgetPriceTracker.formatMovementLine(bullionDisplay.silverCentMetrics, twoDecimals = true, currencySymbol = "$"))
            assertTrue(bullionDisplay.footerSpotText.contains("Open:"))
            assertFalse(bullionDisplay.footerSpotText.contains("Close:"))

            if (mode == MarketStatusMode.DATA_DELAYED) {
                assertTrue("Expected last valid timestamp in '${bullionDisplay.statusText}'", bullionDisplay.statusText.contains("Last valid"))
            }

            val silverDisplay = SilverAppWidgetProvider.formatSilverRatesForWidget(
                feed = feed,
                marketOpen = marketOpen,
                physicalOpen = marketOpen,
                baselines = previousCloseBaselines,
                sessionOpens = todaySessionOpens,
                statusMode = mode,
                indicativeRates = indicative
            )
            assertEquals("Open: ₹164,500", silverDisplay.mcxSilverChg)
            assertEquals("", silverDisplay.mcxSilverOpenClose)
            assertEquals("• ₹0 (0.00%)", WidgetPriceTracker.formatMovementLine(silverDisplay.mcxChangeMetrics, twoDecimals = false, currencySymbol = "₹"))
            assertEquals("Open: ₹165,850", silverDisplay.physicalSilver1kgChg)
            assertEquals("", silverDisplay.physicalSilverOpen)
            assertEquals("▼ -₹50.00 (-0.03%)", WidgetPriceTracker.formatMovementLine(silverDisplay.physicalChangeMetrics, twoDecimals = false, currencySymbol = "₹"))
            assertEquals("Open: $52.00", silverDisplay.silverCentOpenClose)
            assertEquals("", silverDisplay.silverCentChg)
            assertEquals("• $0.00 (0.00%)", WidgetPriceTracker.formatMovementLine(silverDisplay.centChangeMetrics, twoDecimals = true, currencySymbol = "$"))
            assertEquals("● ${mode.label}", silverDisplay.marketBadgeText)
        }
    }

    @Test
    fun homeScreenWidgetPromoCard_displaysOpenCloseAndRealMovement() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        fun contract(
            id: String,
            symbol: String,
            name: String,
            prevClose: Double,
            open: Double,
            ltp: Double,
            unit: ContractUnit
        ): CommodityContract {
            return CommodityContract(
                id = id,
                symbol = symbol,
                name = name,
                expiry = "Spot",
                type = CommodityType.GOLD,
                unit = unit,
                ltp = ltp,
                previousClose = prevClose,
                high = maxOf(open, ltp),
                low = minOf(open, ltp),
                open = open,
                volume = 100L,
                openInterest = 100L,
                bidPrice = ltp,
                bidQty = 1,
                askPrice = ltp,
                askQty = 1
            )
        }

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    HomeScreenWidgetPromoCard(
                        goldContract = contract("gold_999", "GOLD 999", "Gold 999", 132240.0, 132900.0, 134150.0, ContractUnit.TEN_GRAMS),
                        silverContract = contract("silver_1kg", "SILVER 1KG", "Silver 1kg", 166000.0, 165900.0, 165800.0, ContractUnit.KILOGRAM),
                        mcxSilverContract = contract("mcx_silver", "SILVER MCX", "Silver MCX", 164500.0, 164600.0, 164500.0, ContractUnit.KILOGRAM),
                        spotGoldContract = contract("spot_gold", "GOLD CENT", "Gold Cent", 4050.00, 4055.00, 4072.10, ContractUnit.TROY_OUNCE),
                        spotSilverContract = contract("spot_silver", "SILVER CENT", "Silver Cent", 52.00, 52.00, 52.00, ContractUnit.TROY_OUNCE),
                        isMarketOpen = false,
                        isPhysicalBullionOpen = false,
                        marketStatusMode = MarketStatusMode.MARKET_CLOSED,
                        indicativeRates = null
                    )
                }
            }
        }

        fun collectSemanticsText(node: androidx.compose.ui.semantics.SemanticsNode): String {
            val own = node.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }
                .joinToString("") { it.text }
            val kids = node.children.joinToString(" ") { collectSemanticsText(it) }
            return listOf(own, kids).filter { it.isNotBlank() }.joinToString(" ")
        }

        fun readText(tag: String): String {
            val node = composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            return collectSemanticsText(node)
        }

        assertEquals("● MARKET CLOSED", readText("promo_market_status_badge"))
        composeRule.onNodeWithTag("promo_weekend_indicative_banner").assertDoesNotExist()

        assertEquals("Open: ₹132,900", readText("promo_gold_open"))
        assertEquals("▲ +₹1,250 (+0.94%)", readText("promo_gold_move"))
        composeRule.onNodeWithTag("promo_gold_close", useUnmergedTree = true).assertDoesNotExist()

        assertEquals("Open: ₹165,900", readText("promo_silver_open"))
        assertEquals("▼ -₹100 (-0.06%)", readText("promo_silver_move"))
        composeRule.onNodeWithTag("promo_silver_close", useUnmergedTree = true).assertDoesNotExist()

        assertEquals("Open: $4,055.00", readText("promo_gold_cent_open"))
        assertEquals("▲ +$17.10 (+0.42%)", readText("promo_gold_cent_move"))
        composeRule.onNodeWithTag("promo_gold_cent_close", useUnmergedTree = true).assertDoesNotExist()

        assertEquals("Open: $52.00", readText("promo_silver_cent_open"))
        assertEquals("• $0.00 (0.00%)", readText("promo_silver_cent_move"))
        composeRule.onNodeWithTag("promo_silver_cent_close", useUnmergedTree = true).assertDoesNotExist()

        assertEquals("Open: ₹164,600", readText("promo_mcx_silver_open"))
        assertEquals("▼ -₹100 (-0.06%)", readText("promo_mcx_silver_move"))
        composeRule.onNodeWithTag("promo_mcx_silver_close", useUnmergedTree = true).assertDoesNotExist()
        assertEquals("Open: ₹165,900", readText("promo_phys_silver_open"))
        assertEquals("▼ -₹100 (-0.06%)", readText("promo_phys_silver_move"))
        composeRule.onNodeWithTag("promo_phys_silver_close", useUnmergedTree = true).assertDoesNotExist()
        assertEquals("Open: $52.00", readText("promo_cent_silver_open"))
        assertEquals("• $0.00 (0.00%)", readText("promo_cent_silver_move"))
        composeRule.onNodeWithTag("promo_cent_silver_close", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("home_share_apk_btn", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("home_save_apk_btn", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun tickDeltaAndLiveGraphOneSecondUpdate_tracksIncreaseDecreaseAndColors() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        com.example.widget.WidgetLiveTickerService.stopSharedTickerForTesting()
        WidgetPriceTracker.resetForTesting(ctx)

        val dateKey = "2026-12-17"
        val feed0 = VijayBullionFeed(
            goldBarRate10g = 146000.0,
            silverBarRate1kg = 189000.0,
            mcxGoldLtp = 142000.0,
            mcxSilverLtp = 185000.0,
            spotGoldBid = 4070.00,
            spotSilverBid = 52.00,
            spotInrBid = 93.90
        )
        WidgetPriceTracker.updateWithFeed(ctx, feed0, markRealApi = true, sessionDateKey = dateKey)
        val initialDeltas = WidgetPriceTracker.getCachedTickDeltas(ctx)
        assertEquals(0.0, initialDeltas.gold999, 0.001)
        assertEquals(WidgetPriceTracker.COLOR_NEUTRAL, WidgetPriceTracker.colorForTickDelta(initialDeltas.gold999))
        assertEquals("• ₹0", WidgetPriceTracker.formatTickDeltaLine(initialDeltas.gold999, twoDecimals = false, currencySymbol = "₹"))

        // 1-second tick update: Gold & Spot Gold UP (+₹85, +$1.25), Silver & MCX Silver & Spot Silver DOWN (-₹120, -₹95, -$0.35)
        val feed1 = feed0.copy(
            goldBarRate10g = 146085.0,
            silverBarRate1kg = 188880.0,
            mcxGoldLtp = 142040.0,
            mcxSilverLtp = 184905.0,
            spotGoldBid = 4071.25,
            spotSilverBid = 51.65,
            spotInrBid = 93.94
        )
        val dirs1 = WidgetPriceTracker.updateWithFeed(ctx, feed1, markRealApi = true, sessionDateKey = dateKey)
        val deltas1 = WidgetPriceTracker.getCachedTickDeltas(ctx)

        assertEquals(85.0, deltas1.gold999, 0.01)
        assertEquals(-120.0, deltas1.silver1kg, 0.01)
        assertEquals(40.0, deltas1.mcxGold, 0.01)
        assertEquals(-95.0, deltas1.mcxSilver, 0.01)
        assertEquals(1.25, deltas1.spotGoldCent, 0.001)
        assertEquals(-0.35, deltas1.spotSilverCent, 0.001)

        assertEquals(WidgetPriceTracker.COLOR_UP, WidgetPriceTracker.colorForTickDelta(deltas1.gold999))
        assertEquals(WidgetPriceTracker.COLOR_DOWN, WidgetPriceTracker.colorForTickDelta(deltas1.silver1kg))
        assertEquals(WidgetPriceTracker.COLOR_UP, WidgetPriceTracker.colorForTickDelta(deltas1.spotGoldCent))
        assertEquals(WidgetPriceTracker.COLOR_DOWN, WidgetPriceTracker.colorForTickDelta(deltas1.spotSilverCent))

        // Flat poll on next second retains last non-zero tick delta
        val dirsFlat = WidgetPriceTracker.updateWithFeed(ctx, feed1, markRealApi = true, sessionDateKey = dateKey)
        val deltasFlat = WidgetPriceTracker.getCachedTickDeltas(ctx)
        assertEquals(85.0, deltasFlat.gold999, 0.01)
        assertEquals(-120.0, deltasFlat.silver1kg, 0.01)

        val baselines = MarketOpenBaselines(
            sessionDateKey = dateKey,
            gold999 = feed0.goldBarRate10g,
            silver1kg = feed0.silverBarRate1kg,
            mcxGold = feed0.mcxGoldLtp,
            mcxSilver = feed0.mcxSilverLtp,
            spotGoldCent = feed0.spotGoldBid,
            spotSilverCent = feed0.spotSilverBid,
            spotInr = feed0.spotInrBid
        )

        val bullionDisplay = BullionAppWidgetProvider.formatBullionRatesForWidget(
            feed = feed1,
            marketOpen = true,
            directions = dirsFlat,
            baselines = baselines,
            tickDeltas = deltasFlat
        )
        assertEquals("▲ +₹85.00 (+0.06%)", bullionDisplay.goldTickMoveText)
        assertEquals("▼ -₹120 (-0.06%)", bullionDisplay.silverTickMoveText)
        assertEquals("▲ +$1.25 (+0.03%)", bullionDisplay.goldCentTickMoveText)
        assertEquals("▼ -$0.35 (-0.67%)", bullionDisplay.silverCentTickMoveText)

        val silverDisplay = SilverAppWidgetProvider.formatSilverRatesForWidget(
            feed = feed1,
            marketOpen = true,
            physicalOpen = true,
            directions = dirsFlat,
            baselines = baselines,
            tickDeltas = deltasFlat
        )
        assertEquals("▼ -₹95.00 (-0.05%)", silverDisplay.mcxTickMoveText)
        assertEquals("▼ -₹120 (-0.06%)", silverDisplay.physicalTickMoveText)
        assertEquals("▼ -$0.35 (-0.67%)", silverDisplay.centTickMoveText)

        // Verify 1-second graph history updates cleanly at 1000ms intervals
        val goldPtsBefore = WidgetPriceTracker.loadGraphHistory(ctx, "gold_999").size
        val silverPtsBefore = WidgetPriceTracker.loadGraphHistory(ctx, "silver_1kg").size
        val t0 = System.currentTimeMillis() + 2_000L
        WidgetPriceTracker.recordGraphPoints(ctx, 146095.0, 188860.0, t0)
        WidgetPriceTracker.recordGraphPoints(ctx, 146102.0, 188850.0, t0 + 1000L)
        WidgetPriceTracker.recordGraphPoints(ctx, 146110.0, 188840.0, t0 + 2000L)

        val goldPts = WidgetPriceTracker.loadGraphHistory(ctx, "gold_999")
        val silverPts = WidgetPriceTracker.loadGraphHistory(ctx, "silver_1kg")
        assertEquals(goldPtsBefore + 3, goldPts.size)
        assertEquals(silverPtsBefore + 3, silverPts.size)
        assertEquals(146110.0, goldPts.last().price, 0.01)
        assertEquals(188840.0, silverPts.last().price, 0.01)

        val goldGraphDisplay = GoldGraphAppWidgetProvider.formatGoldGraphDisplay(
            feed = feed1,
            directions = dirs1,
            baselines = baselines,
            points = goldPts,
            tickDeltas = deltas1
        )
        assertEquals("▲ +₹85.00 (+0.06%)", goldGraphDisplay.tickMoveText)
        assertEquals(85.0, goldGraphDisplay.tickDelta, 0.01)

        val silverGraphDisplay = SilverGraphAppWidgetProvider.formatSilverGraphDisplay(
            feed = feed1,
            directions = dirs1,
            baselines = baselines,
            points = silverPts,
            tickDeltas = deltas1
        )
        assertEquals("▼ -₹120 (-0.06%)", silverGraphDisplay.tickMoveText)
        assertEquals(-120.0, silverGraphDisplay.tickDelta, 0.01)

        val goldBitmap = WidgetGraphBitmapRenderer.renderGraphBitmap(
            points = goldPts,
            currentPrice = feed1.goldBarRate10g,
            prevClose = feed0.goldBarRate10g,
            openPrice = feed0.goldBarRate10g,
            direction = dirs1.gold999
        )
        assertTrue(goldBitmap.width > 200 && goldBitmap.height > 80)
    }

    @Test
    fun completedUpdate_persistsAcrossRestartAndStopsRepeatPopupUntilNewRelease() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        com.example.util.configureAppCheck(app, null)
        app.getSharedPreferences("krs_downloaded_updates_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        UserAccountManager.onGoogleSignIn(
            uid = "client_user_1",
            email = "client_user_1@example.com",
            displayName = "Client User"
        )

        assertEquals(6, BuildConfig.VERSION_CODE)
        assertEquals("6.0", BuildConfig.VERSION_NAME)

        val v7Config = CloudAppUpdateConfig(
            id = "app_update",
            latestVersionCode = 7L,
            latestVersionName = "6.1",
            apkDownloadUrl = "https://example.com/krs_v6_1.apk",
            isForceUpdate = true,
            isUpdateEnabled = true,
            targetUsername = ""
        )

        val vmStore = androidx.lifecycle.ViewModelStore()
        try {
            val initialVm = McxViewModel(app).also { vmStore.put("initial", it) }
            initialVm.recordUserUpdateDownload(v7Config, "in_app")
            assertEquals(7L, initialVm.completedUpdateVersionCode.value)
            assertEquals(v7Config.releaseKey(), initialVm.downloadedUpdateKey.value)
            assertFalse(initialVm.showUpdateDialogExplicitly.value)

            // Simulate cold restart where BuildConfig.VERSION_CODE (6) < completedUpdateVersionCode (7)
            val restartedVm = McxViewModel(app).also { vmStore.put("restarted", it) }
            assertEquals(7L, restartedVm.completedUpdateVersionCode.value)
            assertEquals(v7Config.releaseKey(), restartedVm.downloadedUpdateKey.value)
            assertTrue(v7Config.releaseKey() in restartedVm.completedReleaseKeys.value)
            assertFalse(restartedVm.showUpdateDialogExplicitly.value)
            assertFalse(
                isRemoteUpdateAvailable(
                    config = v7Config,
                    currentUsername = "client_user_1",
                    downloadedReleaseKey = restartedVm.downloadedUpdateKey.value,
                    completedVersionCode = restartedVm.completedUpdateVersionCode.value,
                    completedReleaseKeys = restartedVm.completedReleaseKeys.value,
                    installedVersionCode = 6L,
                    installedVersionName = "6.0"
                )
            )

            // Only when Admin releases an even newer version (v6.2 / Build 8) should update prompt appear again
            val v8Config = v7Config.copy(
                latestVersionCode = 8L,
                latestVersionName = "6.2",
                apkDownloadUrl = "https://example.com/krs_v6_2.apk"
            )
            assertTrue(
                isRemoteUpdateAvailable(
                    config = v8Config,
                    currentUsername = "client_user_1",
                    downloadedReleaseKey = restartedVm.downloadedUpdateKey.value,
                    completedVersionCode = restartedVm.completedUpdateVersionCode.value,
                    completedReleaseKeys = restartedVm.completedReleaseKeys.value,
                    installedVersionCode = 6L,
                    installedVersionName = "6.0"
                )
            )
        } finally {
            vmStore.clear()
        }
    }

    @Test
    fun processIncomingAnnouncements_silencesBaselineAndPopsUpOnceForFutureAdminNotice() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        com.example.util.configureAppCheck(app, null)
        app.getSharedPreferences("krs_seen_announcements_prefs", Context.MODE_PRIVATE).edit().clear().commit()

        val vmStore = androidx.lifecycle.ViewModelStore()
        try {
            val vm = McxViewModel(app).also { vmStore.put("vm1", it) }
            val baseTimeMs = app.getSharedPreferences("krs_seen_announcements_prefs", Context.MODE_PRIVATE)
                .getLong("v6_first_open_ms", System.currentTimeMillis())

            val baselineAnnouncement = com.example.data.repository.CloudAnnouncement(
                id = "baseline_old_notice",
                title = "Earlier Notice",
                message = "Should be suppressed at first open",
                createdAt = com.google.firebase.Timestamp(java.util.Date(baseTimeMs - 60_000L)),
                updatedAt = com.google.firebase.Timestamp(java.util.Date(baseTimeMs - 60_000L)),
                isActive = true
            )

            // First open baseline sync: existing announcements never pop up
            vm.processIncomingAnnouncements(app, listOf(baselineAnnouncement), nowMs = baseTimeMs)
            assertFalse(vm.showAnnouncementLaunchDialog.value)

            // Admin publishes a brand-new future announcement -> pops up exactly 1 time
            val futureNotice = com.example.data.repository.CloudAnnouncement(
                id = "future_admin_notice_1",
                title = "New Market Hours",
                message = "24h Spot Cent feed is now live.",
                createdAt = com.google.firebase.Timestamp(java.util.Date(baseTimeMs + 10_000L)),
                updatedAt = com.google.firebase.Timestamp(java.util.Date(baseTimeMs + 10_000L)),
                isActive = true
            )
            vm.processIncomingAnnouncements(app, listOf(futureNotice, baselineAnnouncement), nowMs = baseTimeMs + 11_000L)
            assertTrue(vm.showAnnouncementLaunchDialog.value)
            assertEquals(listOf("future_admin_notice_1"), vm.launchPopupAnnouncements.value.map { it.id })

            // Dismiss and simulate cold restart -> same future announcement must NEVER pop up again
            vm.dismissAnnouncementLaunchDialog()
            assertFalse(vm.showAnnouncementLaunchDialog.value)

            val restartedVm = McxViewModel(app).also { vmStore.put("vm2", it) }
            restartedVm.processIncomingAnnouncements(app, listOf(futureNotice, baselineAnnouncement), nowMs = baseTimeMs + 50_000L)
            assertFalse(restartedVm.showAnnouncementLaunchDialog.value)
        } finally {
            vmStore.clear()
        }
    }

    @Test
    fun marketOpenBaseline_rollsOverPriorClosingRatesOnNewSession() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        val day1Open = VijayBullionFeed(
            goldBarRate10g = 125000.0,
            silverBarRate1kg = 150000.0,
            mcxGoldLtp = 122000.0,
            mcxSilverLtp = 148000.0,
            spotGoldBid = 3500.00,
            spotSilverBid = 42.00,
            spotInrBid = 92.50
        )
        WidgetPriceTracker.updateWithFeed(
            context = ctx,
            newFeed = day1Open,
            markRealApi = true,
            sessionDateKey = "2026-11-24"
        )

        // Day 1 closing price rises on Silver 1kg to 152,000 and Spot Silver to 43.00
        val day1Close = day1Open.copy(
            silverBarRate1kg = 152000.0,
            spotSilverBid = 43.00
        )
        WidgetPriceTracker.updateWithFeed(
            context = ctx,
            newFeed = day1Close,
            markRealApi = true,
            sessionDateKey = "2026-11-24"
        )
        val day1Baselines = WidgetPriceTracker.loadSessionBaselines(ctx)
        assertEquals("2026-11-24", day1Baselines.sessionDateKey)
        assertEquals(150000.0, day1Baselines.silver1kg, 0.01)

        // Day 2 09:00 AM IST market open arrives with Silver 1kg = 151,000 & Spot Silver = 42.15
        // Both Physical Silver (152,000) and Spot Silver (43.00) roll over Day-1 close into PrevClose baselines,
        // while Day-2 Open (151,000 / 42.15) is stored separately in SessionOpenPrices.
        val day2Open = day1Close.copy(
            silverBarRate1kg = 151000.0,
            spotSilverBid = 42.15
        )
        WidgetPriceTracker.updateWithFeed(
            context = ctx,
            newFeed = day2Open,
            markRealApi = true,
            sessionDateKey = "2026-11-25"
        )
        val day2Baselines = WidgetPriceTracker.loadSessionBaselines(ctx)
        val day2Opens = WidgetPriceTracker.loadSessionOpenPrices(ctx)
        assertEquals("2026-11-25", day2Baselines.sessionDateKey)
        assertEquals(152000.0, day2Baselines.silver1kg, 0.01)
        assertEquals(43.00, day2Baselines.spotSilverCent, 0.01)
        assertEquals(42.15, day2Opens.spotSilverCent, 0.01)

        val day2SilverChg = WidgetPriceTracker.computePriceChange(day2Open.silverBarRate1kg, day2Baselines.silver1kg)
        assertEquals(-1000.0, day2SilverChg.change, 0.01)
        assertTrue(day2SilverChg.isNegative)
    }

    @Test
    fun dailyCommodityHighLow_persistsCurrentPricesAbove135kAnd175k() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        val dateKey = "2026-12-01"
        WidgetPriceTracker.saveDailyCommodityHighLow(
            context = ctx,
            data = DailyCommodityHighLow(
                sessionDateKey = dateKey,
                gold999High = 146350.0,
                gold999Low = 145100.0,
                silver1kgHigh = 189440.0,
                silver1kgLow = 187900.0
            )
        )

        val loaded = WidgetPriceTracker.loadDailyCommodityHighLow(ctx, dateKey)
        assertEquals(146350.0, loaded.gold999High, 0.01)
        assertEquals(145100.0, loaded.gold999Low, 0.01)
        assertEquals(189440.0, loaded.silver1kgHigh, 0.01)
        assertEquals(187900.0, loaded.silver1kgLow, 0.01)
    }

    @Test
    fun vijayAndRavindranSpotParsing_computesWeekendIndicativeInr() {
        val ravindranPayload = "5816\tGOLD $\t2650.50\t2651.10\t2655.00\t2640.00\n" +
            "5817\tSILVER $\t31.25\t31.30\t31.60\t31.10\n" +
            "5818\tINR\t84.50\t84.54\t84.60\t84.40"
        val feed = com.example.data.VijayBullionApiClient.parseRavindranBroadcast(ravindranPayload)
        val indicative = com.example.data.VijayBullionApiClient.buildIndicativeRatesFromFeed(feed)
        org.junit.Assert.assertNotNull(indicative)
        assertEquals(2650.50, indicative!!.xauUsd, 0.001)
        assertEquals(31.25, indicative.xagUsd, 0.001)
        assertEquals(84.50, indicative.usdInr, 0.001)

        val gold10gInr = com.example.data.VijayBullionApiClient.computeIndicativeGold10gInr(2650.50, 84.50)
        val silver1kgInr = com.example.data.VijayBullionApiClient.computeIndicativeSilver1kgInr(31.25, 84.50)
        assertEquals(kotlin.math.round((2650.50 / 31.1034768) * 10.0 * 84.50), gold10gInr, 0.01)
        assertEquals(kotlin.math.round((31.25 / 31.1034768) * 1000.0 * 84.50), silver1kgInr, 0.01)
        assertEquals(gold10gInr, indicative.indicativeGold10gInr, 0.01)
        assertEquals(silver1kgInr, indicative.indicativeSilver1kgInr, 0.01)
    }

    @Test
    fun jashxAiMultiSourceInternetAndAiAppFeeds_parsesAndDeduplicates() {
        val sampleRss = """
            <rss version="2.0">
              <channel>
                <item>
                  <title>Gold holds gains ahead of central bank rate decision - Reuters</title>
                  <source>Reuters</source>
                  <pubDate>Sat, 05 Dec 2026 08:00:00 GMT</pubDate>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val parsedRss = com.example.data.JashxKnowledgeDatabase.parseRssOrAtomXml(
            xml = sampleRss,
            categoryLabel = "BULLION",
            defaultSource = "Live News",
            limit = 3
        )
        assertEquals(1, parsedRss.size)
        assertEquals("Gold holds gains ahead of central bank rate decision", parsedRss[0].title)
        assertEquals("Reuters", parsedRss[0].source)

        val hnAi = com.example.data.JashxKnowledgeDatabase.parseHackerNewsItemJson(
            """{"id":101,"title":"Anthropic and Perplexity expand autonomous reasoning tools","score":412}"""
        )
        org.junit.Assert.assertNotNull(hnAi)
        assertEquals("AI & TECH", hnAi?.category)
        assertEquals("Hacker News", hnAi?.source)
        assertEquals("412 pts", hnAi?.pubDate)

        val wikiNews = com.example.data.JashxKnowledgeDatabase.parseWikimediaFeaturedNewsJson(
            """{"news":[{"story":"<b>Global Markets</b> rally as sovereign yields ease across Asia and Europe."}]}""",
            limit = 2
        )
        assertEquals(1, wikiNews.size)
        assertEquals("WORLD EVENTS", wikiNews[0].category)
        assertTrue(wikiNews[0].title.contains("Global Markets"))

        val bullionHead = com.example.data.LiveNewsFeedItem(
            category = "BULLION LIVE 1s",
            title = "Gold ₹134,150 | Silver ₹165,800",
            source = "KRS LIVE 1s",
            pubDate = "LIVE MARKET"
        )
        val merged = com.example.data.JashxKnowledgeDatabase.mergeAndDeduplicateFeeds(
            bullionHead = bullionHead,
            aiItems = listOf(parsedRss[0]),
            webItems = listOf(parsedRss[0], hnAi!!, wikiNews[0])
        )
        assertEquals("BULLION LIVE 1s", merged.first().category)
        assertEquals(4, merged.size)
    }

    @Test
    fun v3SchemaMigration_purgesLegacyExternalBaselinesAndResetsSession() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        // Seed legacy pre-v3 baselines & opens WITHOUT vijay_ravindran_only_baselines_v3 flag
        ctx.getSharedPreferences("krs_widget_tick_prefs", Context.MODE_PRIVATE).edit()
            .remove("vijay_ravindran_only_baselines_v3")
            .putString("baseline_session_date", "2026-12-10")
            .putLong("d_baseline_gold_999", java.lang.Double.doubleToRawLongBits(145000.0))
            .putLong("d_baseline_spot_silver", java.lang.Double.doubleToRawLongBits(32.50))
            .putString("open_session_date", "2026-12-10")
            .putLong("d_open_spot_silver", java.lang.Double.doubleToRawLongBits(30.40))
            .commit()

        val baselines = WidgetPriceTracker.loadSessionBaselines(ctx)
        val opens = WidgetPriceTracker.loadSessionOpenPrices(ctx)
        assertEquals("Legacy pre-v3 physical baseline must be purged", 0.0, baselines.gold999, 0.01)
        assertEquals("Legacy pre-v3 spot baseline must be purged", 0.0, baselines.spotSilverCent, 0.001)
        assertEquals("Legacy pre-v3 spot open must be purged", 0.0, opens.spotSilverCent, 0.001)
    }

    @Test
    fun sevenContractRollover_tracksDayOpenSeparatelyFromPrevCloseAndFormatsWidgets() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        val day1Key = "2026-12-10"
        val day1CloseFeed = VijayBullionFeed(
            goldBarRate10g = 146800.0,
            silverBarRate1kg = 190100.0,
            mcxGoldLtp = 128367.0,
            mcxSilverLtp = 156183.0,
            spotGoldBid = 2648.00,
            spotSilverBid = 31.10,
            spotInrBid = 84.58
        )
        // First real quote on Day 1 must initialize cold-start ticks cleanly as UNCHANGED (not vs default fixture)
        val firstDirs = WidgetPriceTracker.updateWithFeed(ctx, day1CloseFeed, markRealApi = true, sessionDateKey = day1Key)
        assertEquals(com.example.model.PriceTickDirection.UNCHANGED, firstDirs.gold999)
        assertEquals(com.example.model.PriceTickDirection.UNCHANGED, firstDirs.spotSilverCent)

        // Roll over to Day 2 at 09:00 AM IST -> Day-1 closes become Day-2 PrevClose baselines across ALL 7 contracts!
        val day2Key = "2026-12-11"
        val day2OpenFeed = VijayBullionFeed(
            goldBarRate10g = 147100.0,
            silverBarRate1kg = 189400.0,
            mcxGoldLtp = 128500.0,
            mcxSilverLtp = 155800.0,
            spotGoldBid = 2652.00,
            spotSilverBid = 30.80,
            spotInrBid = 84.55
        )
        val day2Dirs = WidgetPriceTracker.updateWithFeed(ctx, day2OpenFeed, markRealApi = true, sessionDateKey = day2Key)
        assertEquals(com.example.model.PriceTickDirection.UP, day2Dirs.gold999)
        assertEquals(com.example.model.PriceTickDirection.DOWN, day2Dirs.spotSilverCent)

        // Intraday movement later on Day 2: Spot Silver ticks slightly up to $30.90 (still down -$0.20 vs Day-1 close $31.10)
        val day2LiveFeed = day2OpenFeed.copy(spotSilverBid = 30.90)
        val intradayDirs = WidgetPriceTracker.updateWithFeed(ctx, day2LiveFeed, markRealApi = true, sessionDateKey = day2Key)
        assertEquals(com.example.model.PriceTickDirection.UP, intradayDirs.spotSilverCent)

        val baselines = WidgetPriceTracker.loadSessionBaselines(ctx)
        val opens = WidgetPriceTracker.loadSessionOpenPrices(ctx)
        assertEquals(146800.0, baselines.gold999, 0.01)
        assertEquals(147100.0, opens.gold999, 0.01)
        assertEquals(31.10, baselines.spotSilverCent, 0.001)
        assertEquals(30.80, opens.spotSilverCent, 0.001)

        val metrics = WidgetPriceTracker.computePriceChange(30.90, baselines.spotSilverCent)
        assertTrue("Spot Silver must compare against Prev Close ($31.10), not Open ($30.80)", metrics.isNegative)
        assertEquals(-0.20, metrics.change, 0.001)

        val bullionDisplay = BullionAppWidgetProvider.formatBullionRatesForWidget(
            feed = day2LiveFeed,
            marketOpen = true,
            baselines = baselines,
            sessionOpens = opens
        )
        assertEquals("Open: $30.80", bullionDisplay.silverCentChgText)
        assertEquals("", bullionDisplay.silverCentSubText)

        val silverDisplay = SilverAppWidgetProvider.formatSilverRatesForWidget(
            feed = day2LiveFeed,
            marketOpen = true,
            physicalOpen = true,
            baselines = baselines,
            sessionOpens = opens
        )
        assertEquals("Open: $30.80", silverDisplay.silverCentOpenClose)
        assertEquals("", silverDisplay.silverCentChg)
    }

    @Test
    fun graphWidgets_persistHistoryRenderBitmapAndFormatGoldAndSilverDisplays() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        val t0 = 1_770_000_000_000L
        WidgetPriceTracker.recordGraphPoints(ctx, 146100.0, 188900.0, t0)
        WidgetPriceTracker.recordGraphPoints(ctx, 146280.0, 189150.0, t0 + 1000L)
        WidgetPriceTracker.recordGraphPoints(ctx, 146450.0, 189350.0, t0 + 2000L)

        val goldHist = WidgetPriceTracker.loadGraphHistory(ctx, "gold_999")
        val silverHist = WidgetPriceTracker.loadGraphHistory(ctx, "silver_1kg")
        assertEquals(3, goldHist.size)
        assertEquals(3, silverHist.size)
        assertEquals(146450.0, goldHist.last().price, 0.01)
        assertEquals(189350.0, silverHist.last().price, 0.01)

        val goldBitmap = WidgetGraphBitmapRenderer.renderGraphBitmap(
            points = goldHist,
            currentPrice = 146450.0,
            prevClose = 146000.0,
            openPrice = 146100.0,
            direction = PriceTickDirection.UP
        )
        assertTrue(goldBitmap.width > 200 && goldBitmap.height > 80)

        // Even with empty points, cold-start graph bitmap still renders fallback trend cleanly
        val coldSilverBitmap = WidgetGraphBitmapRenderer.renderGraphBitmap(
            points = emptyList(),
            currentPrice = 188500.0,
            prevClose = 189000.0,
            openPrice = 188900.0,
            direction = PriceTickDirection.DOWN
        )
        assertTrue(coldSilverBitmap.width > 200 && coldSilverBitmap.height > 80)

        val feed = VijayBullionFeed(goldBarRate10g = 146450.0, silverBarRate1kg = 189350.0)
        val baselines = MarketOpenBaselines("2026-12-12", gold999 = 146000.0, silver1kg = 189800.0)
        val opens = SessionOpenPrices("2026-12-12", gold999 = 146100.0, silver1kg = 189500.0)
        val dirs = WidgetTickDirections(gold999 = PriceTickDirection.UP, silver1kg = PriceTickDirection.DOWN)

        val goldDisplay = GoldGraphAppWidgetProvider.formatGoldGraphDisplay(
            feed = feed,
            directions = dirs,
            baselines = baselines,
            sessionOpens = opens,
            points = goldHist,
            statusMode = MarketStatusMode.MARKET_CLOSED
        )
        assertEquals("₹146,450", goldDisplay.priceText)
        assertEquals("", goldDisplay.changeText)
        assertEquals("Open: ₹146,100", goldDisplay.openText)
        assertEquals(PriceTickDirection.UP, goldDisplay.displayDirection)
        assertTrue(goldDisplay.footerText.contains("3 pts"))

        val silverDisplay = SilverGraphAppWidgetProvider.formatSilverGraphDisplay(
            feed = feed,
            directions = dirs,
            baselines = baselines,
            sessionOpens = opens,
            points = silverHist,
            statusMode = MarketStatusMode.LIVE_MARKET
        )
        assertEquals("₹189,350", silverDisplay.priceText)
        assertEquals("", silverDisplay.changeText)
        assertEquals("Open: ₹189,500", silverDisplay.openText)
        assertEquals(PriceTickDirection.DOWN, silverDisplay.displayDirection)
        assertTrue(silverDisplay.footerText.contains("1s Live Stream"))
    }

    @Test
    fun closedMarketCharts_stayOpenAndGraphWidgetPromoCardsRender() {
        val gold999 = CommodityContract(
            id = "gold_999",
            symbol = "GOLD 999",
            name = "GOLD 999 (10g)",
            expiry = "SPOT",
            type = CommodityType.GOLD,
            unit = ContractUnit.TEN_GRAMS,
            ltp = 146450.0,
            previousClose = 146000.0,
            high = 146800.0,
            low = 145900.0,
            open = 146100.0,
            volume = 0L,
            openInterest = 0L,
            bidPrice = 146120.0,
            bidQty = 1,
            askPrice = 146450.0,
            askQty = 1,
            bidTickDirection = PriceTickDirection.UP,
            askTickDirection = PriceTickDirection.UP
        )
        val silver1kg = CommodityContract(
            id = "silver_1kg",
            symbol = "SILVER 1KG",
            name = "SILVER 1KG",
            expiry = "SPOT",
            type = CommodityType.SILVER,
            unit = ContractUnit.KILOGRAM,
            ltp = 189350.0,
            previousClose = 189800.0,
            high = 190100.0,
            low = 188200.0,
            open = 189500.0,
            volume = 0L,
            openInterest = 0L,
            bidPrice = 188900.0,
            bidQty = 1,
            askPrice = 189350.0,
            askQty = 1,
            bidTickDirection = PriceTickDirection.DOWN,
            askTickDirection = PriceTickDirection.DOWN
        )
        val mcxGold = CommodityContract(
            id = "mcx_gold",
            symbol = "GOLDMCX",
            name = "GOLD MCX",
            expiry = "05 FEB 2027",
            type = CommodityType.GOLD,
            unit = ContractUnit.TEN_GRAMS,
            ltp = 142150.0,
            previousClose = 141900.0,
            high = 142400.0,
            low = 141900.0,
            open = 141950.0,
            volume = 1200L,
            openInterest = 8500L,
            bidPrice = 142100.0,
            bidQty = 5,
            askPrice = 142180.0,
            askQty = 5,
            bidTickDirection = PriceTickDirection.UP,
            askTickDirection = PriceTickDirection.DOWN
        )
        val sampleHistory = listOf(
            PricePoint(1_770_000_000_000L, 146100.0),
            PricePoint(1_770_000_001_000L, 146280.0),
            PricePoint(1_770_000_002_000L, 146450.0)
        )

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    McxFuturesTableView(
                        mcxGold = mcxGold,
                        mcxSilver = silver1kg,
                        isMarketOpen = false
                    )
                    LiveTickChart(
                        contract = gold999,
                        selectedRange = "1s LIVE",
                        onSelectRange = {},
                        isMarketOpen = false,
                        historyPoints = sampleHistory
                    )
                    LiveChartsDashboardView(
                        contracts = listOf(gold999, silver1kg, mcxGold),
                        historyMap = mapOf(
                            "gold_999" to sampleHistory,
                            "silver_1kg" to sampleHistory,
                            "mcx_gold" to sampleHistory
                        ),
                        isMarketOpen = false,
                        isPhysicalBullionOpen = false,
                        liveIstClock = "08:00:00 PM IST",
                        isActiveTab = false,
                        modifier = Modifier.height(650.dp)
                    )
                    HomeScreenWidgetPromoCard(
                        goldContract = gold999,
                        silverContract = silver1kg,
                        isMarketOpen = false,
                        goldHistory = sampleHistory,
                        silverHistory = sampleHistory
                    )
                }
            }
        }

        composeRule.onNodeWithTag("live_tick_chart_canvas").assertExists()
        composeRule.onNodeWithTag("mcx_buy_mcx_gold").assertExists()
        composeRule.onNodeWithTag("mcx_sell_mcx_gold").assertExists()
        composeRule.onNodeWithTag("charts_separate_graph_widgets_row").assertExists()
        composeRule.onNodeWithTag("charts_pin_gold_graph_widget").assertExists()
        composeRule.onNodeWithTag("charts_pin_silver_graph_widget").assertExists()
        composeRule.onNodeWithTag("gold_graph_widget_card").assertExists()
        composeRule.onNodeWithTag("silver_graph_widget_card").assertExists()
        composeRule.onNodeWithTag("gold_graph_widget_preview").assertExists()
        composeRule.onNodeWithTag("silver_graph_widget_preview").assertExists()
        composeRule.onNodeWithTag("pin_gold_graph_widget_button").assertExists()
        composeRule.onNodeWithTag("pin_silver_graph_widget_button").assertExists()
        composeRule.onNodeWithText("CHART HIDDEN", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Live Intraday Chart Paused", substring = true).assertDoesNotExist()
    }

    @Test
    fun performanceOptimizations_widgetCacheInvalidatesCleanlyAndGraphMemoryHistoryStaysImmediate() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        // With no pinned widgets in Robolectric, cached check returns false immediately and survives invalidation
        assertFalse(WidgetPriceTracker.hasActiveWidgetsCached(ctx, forceRefresh = true))
        assertFalse(WidgetPriceTracker.hasActiveWidgetsCached(ctx, forceRefresh = false))
        WidgetPriceTracker.invalidateActiveWidgetsCache()
        assertFalse(WidgetPriceTracker.hasActiveWidgetsCached(ctx, forceRefresh = false))

        // Rapid 1-second graph ticks inside the 3-second SharedPreferences write throttle must still be immediately available in memory
        val baseMs = 1_770_000_000_000L
        WidgetPriceTracker.recordGraphPoints(ctx, 147000.0, 190000.0, baseMs)
        WidgetPriceTracker.recordGraphPoints(ctx, 147050.0, 190080.0, baseMs + 500L)
        WidgetPriceTracker.recordGraphPoints(ctx, 147120.0, 190150.0, baseMs + 1000L)

        val goldPts = WidgetPriceTracker.loadGraphHistory(ctx, "gold_999")
        val silverPts = WidgetPriceTracker.loadGraphHistory(ctx, "silver_1kg")
        assertEquals(3, goldPts.size)
        assertEquals(3, silverPts.size)
        assertEquals(147120.0, goldPts.last().price, 0.01)
        assertEquals(190150.0, silverPts.last().price, 0.01)
    }

    @Test
    fun widgetLiveTickerService_blocksBackgroundFgsAndUsesMonochromeNotificationIcon() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        val mgr = android.appwidget.AppWidgetManager.getInstance(ctx)
        org.robolectric.Shadows.shadowOf(mgr).createWidget(
            BullionAppWidgetProvider::class.java,
            R.layout.widget_bullion_rates
        )
        WidgetPriceTracker.invalidateActiveWidgetsCache()
        assertTrue(WidgetPriceTracker.hasActiveWidgetsCached(ctx, forceRefresh = true))

        val startedFromBg = com.example.widget.WidgetLiveTickerService.ensureRunning(
            context = ctx,
            fromForeground = false
        )
        assertFalse(startedFromBg)
        assertTrue(com.example.widget.WidgetLiveTickerService.lastFgsStartAttemptRejected)

        val service = org.robolectric.Robolectric.buildService(com.example.widget.WidgetLiveTickerService::class.java).get()
        val notification = service.buildForegroundNotification()
        assertEquals(R.drawable.ic_bullion_notification, notification.smallIcon.resId)
        com.example.widget.WidgetLiveTickerService.stopSharedTickerForTesting()
    }

    @Test
    fun widgetPriceTracker_concurrentDateFormattingIsThreadSafe() {
        val threadCount = 8
        val iterationsPerThread = 50
        val latch = java.util.concurrent.CountDownLatch(threadCount)
        val errors = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
        val baseTimeMs = 1_770_000_000_000L

        for (t in 0 until threadCount) {
            Thread {
                try {
                    for (i in 0 until iterationsPerThread) {
                        val ts = baseTimeMs + (t * 1000L) + (i * 123L)
                        val full = WidgetPriceTracker.formatIstTimestamp(ts)
                        val compact = WidgetPriceTracker.formatCompactIstTime(ts)
                        val key = WidgetPriceTracker.getTradingSessionDateKey()
                        assertTrue(full.isNotBlank())
                        assertTrue(compact.isNotBlank())
                        assertEquals(10, key.length)
                    }
                } catch (err: Throwable) {
                    errors.add(err)
                } finally {
                    latch.countDown()
                }
            }.start()
        }

        assertTrue(latch.await(15, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue("Unexpected thread-safety errors: $errors", errors.isEmpty())
    }

    @Test
    fun coldDefaultRates_doNotLatchSessionOpensOnceRealApiArrives() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        val dateKey = "2026-12-15"
        // Simulate cold-start default fixture arriving before real API connects
        WidgetPriceTracker.updateWithFeed(ctx, VijayBullionFeed(), markRealApi = false, sessionDateKey = dateKey)
        // First real API quote arrives with true live prices
        val realFeed = VijayBullionFeed(
            goldBarRate10g = 148250.0,
            goldBarBuy10g = 147900.0,
            silverBarRate1kg = 191800.0,
            silverBarBuy1kg = 191200.0,
            mcxGoldLtp = 143500.0,
            mcxSilverLtp = 187400.0,
            spotGoldBid = 4120.50,
            spotSilverBid = 54.15,
            spotInrBid = 85.10
        )
        WidgetPriceTracker.updateWithFeed(ctx, realFeed, markRealApi = true, sessionDateKey = dateKey)

        val opens = WidgetPriceTracker.loadSessionOpenPrices(ctx)
        val restoredFeed = WidgetPriceTracker.loadLastFeed(ctx)
        assertEquals(148250.0, opens.gold999, 0.01)
        assertEquals(191800.0, opens.silver1kg, 0.01)
        assertEquals(143500.0, opens.mcxGold, 0.01)
        assertEquals(187400.0, opens.mcxSilver, 0.01)
        assertEquals(147900.0, restoredFeed.goldBarBuy10g, 0.01)
        assertEquals(191200.0, restoredFeed.silverBarBuy1kg, 0.01)
    }

    @Test
    fun marketDepthModal_builds5LevelsAndSwitchesBetweenGoldAndSilver() {
        val mcxGold = CommodityContract(
            id = "mcx_gold",
            symbol = "GOLDMCX",
            name = "MCX Gold Futures (10g)",
            expiry = "05 FEB 2027",
            type = CommodityType.GOLD,
            unit = ContractUnit.TEN_GRAMS,
            ltp = 143500.0,
            previousClose = 143100.0,
            high = 143900.0,
            low = 142950.0,
            open = 143200.0,
            volume = 42100L,
            openInterest = 31200L,
            bidPrice = 143480.0,
            bidQty = 42,
            askPrice = 143510.0,
            askQty = 38,
            bidTickDirection = PriceTickDirection.UP,
            askTickDirection = PriceTickDirection.DOWN
        )
        val mcxSilver = CommodityContract(
            id = "mcx_silver",
            symbol = "SILVERMCX",
            name = "MCX Silver Futures (1kg)",
            expiry = "05 MAR 2027",
            type = CommodityType.SILVER,
            unit = ContractUnit.KILOGRAM,
            ltp = 187400.0,
            previousClose = 186900.0,
            high = 188000.0,
            low = 186500.0,
            open = 187050.0,
            volume = 38410L,
            openInterest = 22100L,
            bidPrice = 187360.0,
            bidQty = 35,
            askPrice = 187420.0,
            askQty = 30
        )

        val goldSnapshot = com.example.ui.components.buildMcxMarketDepthSnapshot(mcxGold)
        assertEquals(5, goldSnapshot.levels.size)
        assertTrue(goldSnapshot.totalBidQty > 0 && goldSnapshot.totalAskQty > 0)
        assertTrue(goldSnapshot.buyPressurePercent in 0.05f..0.95f)
        for (i in 1 until goldSnapshot.levels.size) {
            assertTrue(goldSnapshot.levels[i].bidPrice < goldSnapshot.levels[i - 1].bidPrice)
            assertTrue(goldSnapshot.levels[i].askPrice > goldSnapshot.levels[i - 1].askPrice)
        }

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                com.example.ui.components.MarketDepthModal(
                    mcxGold = mcxGold,
                    mcxSilver = mcxSilver,
                    initialContractId = "mcx_gold",
                    isMarketOpen = true,
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("market_depth_modal").assertIsDisplayed()
        composeRule.onNodeWithTag("market_depth_row_0").assertExists()
        composeRule.onNodeWithTag("market_depth_row_4").assertExists()
        composeRule.onNodeWithTag("market_depth_total_bid_qty").assertExists()
        composeRule.onNodeWithTag("market_depth_total_ask_qty").assertExists()
        composeRule.onNodeWithTag("market_depth_tab_silver").assertIsDisplayed()
    }

    @Test
    fun androidOemCompatibility_classifiesAllMajorAndroidOemOsFamilies() {
        assertEquals(
            com.example.util.AndroidOemOsFamily.MIUI_HYPER_OS,
            com.example.util.AndroidOemCompatibility.classifyOemOsFamily("Xiaomi", "Redmi", "hyperos.2.0", "miui")
        )
        assertEquals(
            com.example.util.AndroidOemOsFamily.PIXEL_OS,
            com.example.util.AndroidOemCompatibility.classifyOemOsFamily("Google", "google", "BP2A.250605", "google/tokay")
        )
        assertEquals(
            com.example.util.AndroidOemOsFamily.ONE_UI,
            com.example.util.AndroidOemCompatibility.classifyOemOsFamily("samsung", "samsung", "UP1A", "samsung/dm3q")
        )
        assertEquals(
            com.example.util.AndroidOemOsFamily.ORIGIN_OS,
            com.example.util.AndroidOemCompatibility.classifyOemOsFamily("vivo", "iQOO", "PD2405_OriginOS_5", "vivo")
        )
        assertEquals(
            com.example.util.AndroidOemOsFamily.FUNTOUCH_OS,
            com.example.util.AndroidOemCompatibility.classifyOemOsFamily("vivo", "vivo", "PD2324F_EX", "vivo")
        )
        assertEquals(
            com.example.util.AndroidOemOsFamily.OXYGEN_OS,
            com.example.util.AndroidOemCompatibility.classifyOemOsFamily("OnePlus", "OnePlus", "CPH2581_14", "OnePlus")
        )
        assertEquals(
            com.example.util.AndroidOemOsFamily.COLOR_OS,
            com.example.util.AndroidOemCompatibility.classifyOemOsFamily("OPPO", "realme", "RMX3890", "realme")
        )
        assertEquals(
            com.example.util.AndroidOemOsFamily.NOTHING_OS,
            com.example.util.AndroidOemCompatibility.classifyOemOsFamily("Nothing", "Nothing", "Pacman-U2.6", "Nothing")
        )
        assertEquals(
            com.example.util.AndroidOemOsFamily.ANDROID_AOSP,
            com.example.util.AndroidOemCompatibility.classifyOemOsFamily("motorola", "motorola", "U1TRS34", "motorola")
        )
    }

    @Test
    fun sharedDailySession_lateOpeningDeviceAdoptsEarlierOpenPrevCloseAndWidestHighLow() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        val dateKey = "2026-12-23"
        val morningMs = 1_766_460_600_000L // 09:00 AM IST
        val afternoonMs = morningMs + 5 * 3_600_000L // 02:00 PM IST

        // Simulate grandpa opening app late at 2:00 PM IST — latches midday rates
        val lateFeed = VijayBullionFeed(
            goldBarRate10g = 130000.0,
            goldBarBuy10g = 129900.0,
            goldBarHigh10g = 130100.0,
            goldBarLow10g = 129800.0,
            silverBarRate1kg = 156000.0,
            silverBarBuy1kg = 155800.0,
            silverBarHigh1kg = 156100.0,
            silverBarLow1kg = 155700.0,
            mcxGoldLtp = 126500.0,
            mcxGoldBid = 126450.0,
            mcxGoldAsk = 126550.0,
            mcxGoldHigh = 126600.0,
            mcxGoldLow = 126300.0,
            mcxSilverLtp = 152200.0,
            mcxSilverBid = 152150.0,
            mcxSilverAsk = 152250.0,
            mcxSilverHigh = 152300.0,
            mcxSilverLow = 152000.0,
            spotGoldBid = 3655.0,
            spotGoldAsk = 3656.0,
            spotGoldHigh = 3657.0,
            spotGoldLow = 3650.0,
            spotSilverBid = 43.20,
            spotSilverAsk = 43.25,
            spotSilverHigh = 43.30,
            spotSilverLow = 43.10,
            spotInrBid = 92.60,
            spotInrAsk = 92.65,
            spotInrHigh = 92.68,
            spotInrLow = 92.55
        )
        WidgetPriceTracker.updateWithFeed(ctx, lateFeed, markRealApi = true, sessionDateKey = dateKey)
        val localBefore = WidgetPriceTracker.loadSessionOpenPrices(ctx)
        WidgetPriceTracker.saveSessionOpenPrices(ctx, localBefore.copy(openRecordedAtMs = afternoonMs))

        // Cloud session recorded at 9:00 AM IST with earlier Open, PrevClose, and wider High/Low
        val sharedMorning = SharedDailySession(
            sessionDateKey = dateKey,
            openRecordedAtMs = morningMs,
            opens = SessionOpenPrices(
                sessionDateKey = dateKey,
                gold999 = 128620.0,
                silver1kg = 152140.0,
                mcxGold = 125070.0,
                mcxSilver = 150118.0,
                spotGoldCent = 3637.58,
                spotSilverCent = 42.66,
                spotInr = 92.41,
                openRecordedAtMs = morningMs
            ),
            prevCloses = MarketOpenBaselines(
                sessionDateKey = dateKey,
                gold999 = 128200.0,
                silver1kg = 151800.0,
                mcxGold = 124900.0,
                mcxSilver = 149900.0,
                spotGoldCent = 3628.0,
                spotSilverCent = 42.40,
                spotInr = 92.35
            ),
            highLow = DailyCommodityHighLow(
                sessionDateKey = dateKey,
                gold999High = 130450.0,
                gold999Low = 128100.0,
                silver1kgHigh = 156900.0,
                silver1kgLow = 151500.0,
                mcxGoldHigh = 126900.0,
                mcxGoldLow = 124800.0,
                mcxSilverHigh = 152800.0,
                mcxSilverLow = 149700.0,
                spotGoldHigh = 3662.0,
                spotGoldLow = 3625.0,
                spotSilverHigh = 43.50,
                spotSilverLow = 42.20,
                spotInrHigh = 92.80,
                spotInrLow = 92.25
            )
        )

        val changed = WidgetPriceTracker.applySharedDailySession(ctx, sharedMorning, lateFeed)
        assertTrue(changed)

        val syncedOpens = WidgetPriceTracker.loadSessionOpenPrices(ctx)
        val syncedBaselines = WidgetPriceTracker.loadSessionBaselines(ctx)
        val syncedHl = WidgetPriceTracker.loadDailyCommodityHighLow(ctx, dateKey)

        assertEquals(128620.0, syncedOpens.gold999, 0.01)
        assertEquals(152140.0, syncedOpens.silver1kg, 0.01)
        assertEquals(125070.0, syncedOpens.mcxGold, 0.01)
        assertEquals(150118.0, syncedOpens.mcxSilver, 0.01)
        assertEquals(morningMs, syncedOpens.openRecordedAtMs)
        assertEquals(128200.0, syncedBaselines.gold999, 0.01)
        assertEquals(151800.0, syncedBaselines.silver1kg, 0.01)
        assertEquals(130450.0, syncedHl.gold999High, 0.01)
        assertEquals(128100.0, syncedHl.gold999Low, 0.01)
        assertEquals(156900.0, syncedHl.silver1kgHigh, 0.01)
        assertEquals(151500.0, syncedHl.silver1kgLow, 0.01)
        assertEquals(126900.0, syncedHl.mcxGoldHigh, 0.01)
        assertEquals(152800.0, syncedHl.mcxSilverHigh, 0.01)
        assertEquals(3662.0, syncedHl.spotGoldHigh, 0.01)
        assertEquals(43.50, syncedHl.spotSilverHigh, 0.01)
        assertEquals(92.80, syncedHl.spotInrHigh, 0.01)

        // Graph widgets must reflect exact synced Open and High/Low
        val goldGraph = GoldGraphAppWidgetProvider.formatGoldGraphDisplay(
            feed = lateFeed,
            baselines = syncedBaselines,
            sessionOpens = syncedOpens,
            dailyHighLow = syncedHl
        )
        val silverGraph = SilverGraphAppWidgetProvider.formatSilverGraphDisplay(
            feed = lateFeed,
            baselines = syncedBaselines,
            sessionOpens = syncedOpens,
            dailyHighLow = syncedHl
        )
        assertEquals("Open: ₹128,620", goldGraph.openText)
        assertTrue(goldGraph.highLowText.contains("H: ₹130,450"))
        assertTrue(goldGraph.highLowText.contains("L: ₹128,100"))
        assertEquals("Open: ₹152,140", silverGraph.openText)
        assertTrue(silverGraph.highLowText.contains("H: ₹156,900"))
        assertTrue(silverGraph.highLowText.contains("L: ₹151,500"))
    }

    @Test
    fun coldDefaultFeed_doesNotPolluteDailyHighLowOnFreshInstall() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        val dateKey = "2026-12-23"
        val coldFeed = VijayBullionFeed()
        assertTrue(VijayBullionApiClient.isColdDefaultFeed(coldFeed))

        WidgetPriceTracker.updateWithFeed(ctx, coldFeed, markRealApi = false, sessionDateKey = dateKey)
        val hlAfterCold = WidgetPriceTracker.loadDailyCommodityHighLow(ctx, dateKey)
        assertEquals(0.0, hlAfterCold.gold999High, 0.01)
        assertEquals(0.0, hlAfterCold.silver1kgHigh, 0.01)

        val realFeed = VijayBullionFeed(
            goldBarRate10g = 148250.0,
            goldBarBuy10g = 147900.0,
            goldBarHigh10g = 148900.0,
            goldBarLow10g = 147500.0,
            silverBarRate1kg = 191800.0,
            silverBarBuy1kg = 191200.0,
            silverBarHigh1kg = 192400.0,
            silverBarLow1kg = 190900.0,
            mcxGoldLtp = 143500.0,
            mcxGoldBid = 143450.0,
            mcxGoldAsk = 143550.0,
            mcxGoldHigh = 144100.0,
            mcxGoldLow = 143100.0,
            mcxSilverLtp = 187400.0,
            mcxSilverBid = 187300.0,
            mcxSilverAsk = 187500.0,
            mcxSilverHigh = 188000.0,
            mcxSilverLow = 186900.0,
            spotGoldBid = 4120.50,
            spotGoldAsk = 4121.50,
            spotGoldHigh = 4140.00,
            spotGoldLow = 4105.00,
            spotSilverBid = 54.15,
            spotSilverAsk = 54.20,
            spotSilverHigh = 54.80,
            spotSilverLow = 53.70,
            spotInrBid = 85.10,
            spotInrAsk = 85.15,
            spotInrHigh = 85.30,
            spotInrLow = 84.95
        )
        WidgetPriceTracker.updateWithFeed(ctx, realFeed, markRealApi = true, sessionDateKey = dateKey)
        val hlAfterReal = WidgetPriceTracker.loadDailyCommodityHighLow(ctx, dateKey)
        assertEquals(148900.0, hlAfterReal.gold999High, 0.01)
        assertEquals(147500.0, hlAfterReal.gold999Low, 0.01)
        assertEquals(192400.0, hlAfterReal.silver1kgHigh, 0.01)
        assertEquals(190900.0, hlAfterReal.silver1kgLow, 0.01)
        assertEquals(144100.0, hlAfterReal.mcxGoldHigh, 0.01)
        assertEquals(188000.0, hlAfterReal.mcxSilverHigh, 0.01)
        assertEquals(4140.00, hlAfterReal.spotGoldHigh, 0.01)
        assertEquals(54.80, hlAfterReal.spotSilverHigh, 0.01)
        assertEquals(85.30, hlAfterReal.spotInrHigh, 0.01)
    }

    @Test
    fun parseVotsBroadcast_capturesAndScalesPhysicalHighLowWithSingleTenRupeeMarkup() {
        val raw = """
            5824	GOLD 999	12860	12861	12910	12790
            6093	SILVER 1KG	152100	152130	153200	151400
        """.trimIndent()

        val parsed = VijayBullionApiClient.parseVotsBroadcast(
            raw = raw,
            sourceLabel = "KRS Live Feed",
            useRavindranCodes = true,
            includeOfflineRates = false
        )

        // Gold 1g -> 10g scaling (x10) plus single +₹10 markup
        assertEquals(128610.0, parsed.goldBarBuy10g, 0.01)
        assertEquals(128620.0, parsed.goldBarRate10g, 0.01)
        assertEquals(129110.0, parsed.goldBarHigh10g, 0.01)
        assertEquals(127910.0, parsed.goldBarLow10g, 0.01)

        // Silver 1kg plus single +₹10 markup
        assertEquals(152110.0, parsed.silverBarBuy1kg, 0.01)
        assertEquals(152140.0, parsed.silverBarRate1kg, 0.01)
        assertEquals(153210.0, parsed.silverBarHigh1kg, 0.01)
        assertEquals(151410.0, parsed.silverBarLow1kg, 0.01)
    }

    @Test
    fun staleFeedWithoutRealApi_doesNotLatchNewSessionOpeningPrices() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        val day1 = "2026-12-23"
        val day2 = "2026-12-24"
        val day1Feed = VijayBullionFeed(
            goldBarRate10g = 128620.0,
            silverBarRate1kg = 152000.0,
            mcxGoldLtp = 126500.0,
            mcxSilverLtp = 150200.0
        )
        WidgetPriceTracker.updateWithFeed(ctx, day1Feed, markRealApi = true, sessionDateKey = day1)

        // Cold start on day2 with stale persisted feed (markRealApi = false) must NOT latch day2 open at 152000
        WidgetPriceTracker.updateWithFeed(ctx, day1Feed, markRealApi = false, sessionDateKey = day2)
        val opensBeforeReal = WidgetPriceTracker.loadSessionOpenPrices(ctx)
        assertEquals(day1, opensBeforeReal.sessionDateKey)
        assertEquals(152000.0, opensBeforeReal.silver1kg, 0.01)

        // First real HTTP tick on day2 latches the true opening price 149500
        val day2Real = day1Feed.copy(silverBarRate1kg = 149500.0)
        WidgetPriceTracker.updateWithFeed(ctx, day2Real, markRealApi = true, sessionDateKey = day2)
        val opensAfterReal = WidgetPriceTracker.loadSessionOpenPrices(ctx)
        assertEquals(day2, opensAfterReal.sessionDateKey)
        assertEquals(149500.0, opensAfterReal.silver1kg, 0.01)
    }

    @Test
    fun adminOverrideOpeningPrices_pinsSilverOpenAt149500AndOverridesLateDeviceOpen() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        val day = "2026-12-25"
        val lateFeed = VijayBullionFeed(
            goldBarRate10g = 128620.0,
            silverBarRate1kg = 152000.0,
            mcxGoldLtp = 126500.0,
            mcxSilverLtp = 150500.0
        )
        // Simulate Grandpa's device latching the wrong 152000 open first
        WidgetPriceTracker.updateWithFeed(ctx, lateFeed, markRealApi = true, sessionDateKey = day)
        assertEquals(152000.0, WidgetPriceTracker.loadSessionOpenPrices(ctx).silver1kg, 0.01)

        // Admin pins official opening Silver 1kg = 149500
        val adminPinnedSession = WidgetPriceTracker.overrideSessionOpenPrices(
            context = ctx,
            gold999Open = 128500.0,
            silver1kgOpen = 149500.0,
            sessionDateKey = day
        )
        assertEquals(1L, adminPinnedSession.openRecordedAtMs)
        assertEquals(149500.0, adminPinnedSession.opens.silver1kg, 0.01)
        assertEquals(149500.0, adminPinnedSession.highLow.silver1kgLow, 0.01)

        // Subsequent live tick at 152000 must NOT overwrite the pinned 149500 open
        WidgetPriceTracker.updateWithFeed(ctx, lateFeed, markRealApi = true, sessionDateKey = day)
        assertEquals(149500.0, WidgetPriceTracker.loadSessionOpenPrices(ctx).silver1kg, 0.01)

        // Simulate a separate device with late 152000 open receiving the Admin-pinned cloud session
        WidgetPriceTracker.resetForTesting(ctx)
        WidgetPriceTracker.updateWithFeed(ctx, lateFeed, markRealApi = true, sessionDateKey = day)
        assertEquals(152000.0, WidgetPriceTracker.loadSessionOpenPrices(ctx).silver1kg, 0.01)

        val changed = WidgetPriceTracker.applySharedDailySession(ctx, adminPinnedSession, lateFeed)
        assertTrue(changed)
        assertEquals(149500.0, WidgetPriceTracker.loadSessionOpenPrices(ctx).silver1kg, 0.01)
        assertEquals(1L, WidgetPriceTracker.loadSessionOpenPrices(ctx).openRecordedAtMs)
        assertEquals(149500.0, WidgetPriceTracker.loadDailyCommodityHighLow(ctx, day).silver1kgLow, 0.01)
    }

    @Test
    fun userAccountManager_phoneCreateDuplicateDetectionAndSignIn() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        com.example.util.UserAccountManager.init(ctx)

        val created = com.example.util.UserAccountManager.createAccount(
            username = "u9842212345",
            name = "Trader 2345",
            email = "",
            phone = "+91 9842212345",
            city = "Salem",
            role = "Bullion Trader",
            pin4Digit = "1234",
            enableLockImmediately = false,
            enableBiometric = false
        )
        assertEquals("u9842212345", created.username)

        // Duplicate detection must match by last 10 digits regardless of +91 / spaces
        val dup = com.example.util.UserAccountManager.findExistingAccount(
            username = "",
            email = "",
            phone = "98422 12345"
        )
        org.junit.Assert.assertNotNull(dup)
        assertEquals("u9842212345", dup?.username)

        // Phone sign-in must work with 10 digits, formatted +91, or username
        val (okDigits, errDigits) = com.example.util.UserAccountManager.signIn("9842212345")
        assertTrue("Expected phone sign-in to succeed: $errDigits", okDigits)

        val (okFormatted, errFormatted) = com.example.util.UserAccountManager.signIn("+91 98422 12345")
        assertTrue("Expected formatted phone sign-in to succeed: $errFormatted", okFormatted)
    }

    @Test
    fun dailySilverOpen_upgradesFromExtendedToPrimaryLiveFeed_andRollsOverNextDay() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        val day1 = "2026-12-25"
        val day2 = "2026-12-26"
        val extendedFirst = VijayBullionFeed(
            goldBarRate10g = 128800.0,
            silverBarRate1kg = 152000.0,
            mcxGoldLtp = 126500.0,
            mcxSilverLtp = 150200.0,
            priceSource = VijayBullionApiClient.EXTENDED_FEED_LABEL,
            isOfflineFeedActive = false,
            hasPrimaryLiveGold = false,
            hasPrimaryLiveSilver = false
        )
        // Extended backup arrives first on day1
        WidgetPriceTracker.updateWithFeed(ctx, extendedFirst, markRealApi = true, sessionDateKey = day1)
        assertEquals(152000.0, WidgetPriceTracker.loadSessionOpenPrices(ctx).silver1kg, 0.01)

        // Primary live feed arrives next with true opening price 149500 -> upgrades opening price
        val primaryLiveDay1 = VijayBullionFeed(
            goldBarRate10g = 128620.0,
            silverBarRate1kg = 149500.0,
            mcxGoldLtp = 126500.0,
            mcxSilverLtp = 149400.0,
            priceSource = VijayBullionApiClient.PRIMARY_FEED_LABEL,
            isOfflineFeedActive = false,
            hasPrimaryLiveGold = true,
            hasPrimaryLiveSilver = true
        )
        WidgetPriceTracker.updateWithFeed(ctx, primaryLiveDay1, markRealApi = true, sessionDateKey = day1)
        assertEquals(149500.0, WidgetPriceTracker.loadSessionOpenPrices(ctx).silver1kg, 0.01)
        assertEquals(128620.0, WidgetPriceTracker.loadSessionOpenPrices(ctx).gold999, 0.01)

        // Later intraday tick on day1 must NOT overwrite day1 primary opening price
        WidgetPriceTracker.updateWithFeed(
            ctx,
            primaryLiveDay1.copy(silverBarRate1kg = 151100.0, goldBarRate10g = 129100.0),
            markRealApi = true,
            sessionDateKey = day1
        )
        assertEquals(149500.0, WidgetPriceTracker.loadSessionOpenPrices(ctx).silver1kg, 0.01)

        // Even if day1 was Admin-pinned (openRecordedAtMs = 1L), day2 MUST roll over to day2's primary live silver price
        WidgetPriceTracker.overrideSessionOpenPrices(ctx, silver1kgOpen = 149500.0, sessionDateKey = day1)
        WidgetPriceTracker.updateWithFeed(
            ctx,
            primaryLiveDay1.copy(silverBarRate1kg = 153400.0, goldBarRate10g = 130200.0),
            markRealApi = true,
            sessionDateKey = day2
        )
        assertEquals(day2, WidgetPriceTracker.loadSessionOpenPrices(ctx).sessionDateKey)
        assertEquals(153400.0, WidgetPriceTracker.loadSessionOpenPrices(ctx).silver1kg, 0.01)
        assertEquals(130200.0, WidgetPriceTracker.loadSessionOpenPrices(ctx).gold999, 0.01)
    }

    @Test
    fun offlineBullionFeed_parsesOfflineRatesWithMarkup_andBrandSanitizerRemovesDealerNames() {
        val rawOffline = """
            5821	GOLD OFFLINE	12860	12861	12900	12800
            5874	SILVER OFFLINE	149480	149490	150100	149000
        """.trimIndent()
        val parsed = VijayBullionApiClient.parseVotsBroadcast(
            raw = rawOffline,
            sourceLabel = VijayBullionApiClient.EXTENDED_FEED_LABEL,
            useRavindranCodes = true,
            includeOfflineRates = true
        )
        assertTrue(parsed.isOfflineFeedActive)
        assertTrue(parsed.hasPhysicalBullionQuotes)
        assertEquals(128620.0, parsed.goldBarRate10g, 0.01)
        assertEquals(149500.0, parsed.silverBarRate1kg, 0.01)
        assertEquals(VijayBullionApiClient.EXTENDED_FEED_LABEL, parsed.priceSource)

        val cleaned = com.example.util.BrandSanitizer.sanitizeForUserDisplay(
            "Rates from Vijay Bullion and Ravindran Jewelry (bijay bullion / ravindranjewellers.in)"
        )
        assertFalse(cleaned.contains("vijay", ignoreCase = true))
        assertFalse(cleaned.contains("bijay", ignoreCase = true))
        assertFalse(cleaned.contains("ravindran", ignoreCase = true))
    }

    @Test
    fun staleSessionOpens_doNotPolluteNextDayHighLow_inUpdateWithFeed() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val yesterday = "2026-12-24"
        val today = "2026-12-25"

        // Save yesterday's extreme opening prices (within 10% band of today's price)
        WidgetPriceTracker.saveSessionOpenPrices(
            ctx,
            SessionOpenPrices(
                sessionDateKey = yesterday,
                gold999 = 132000.0,
                silver1kg = 158000.0,
                mcxGold = 131800.0,
                mcxSilver = 157500.0,
                spotGoldCent = 4200.0,
                spotSilverCent = 52.0,
                spotInr = 86.0
            )
        )

        // Feed on new day while server is explicitly closed (so rollover does not overwrite yesterday's opens yet)
        val todayFeed = VijayBullionFeed(
            goldBarRate10g = 128620.0,
            goldBarBuy10g = 128580.0,
            goldBarHigh10g = 128900.0,
            goldBarLow10g = 128400.0,
            silverBarRate1kg = 149500.0,
            silverBarBuy1kg = 149400.0,
            silverBarHigh1kg = 150200.0,
            silverBarLow1kg = 149100.0,
            mcxGoldLtp = 128500.0,
            mcxGoldBid = 128480.0,
            mcxGoldAsk = 128520.0,
            mcxGoldHigh = 128700.0,
            mcxGoldLow = 128300.0,
            mcxSilverLtp = 149300.0,
            mcxSilverBid = 149250.0,
            mcxSilverAsk = 149350.0,
            mcxSilverHigh = 149900.0,
            mcxSilverLow = 148900.0,
            spotGoldBid = 4050.0,
            spotGoldAsk = 4051.0,
            spotGoldHigh = 4065.0,
            spotGoldLow = 4040.0,
            spotSilverBid = 49.50,
            spotSilverAsk = 49.55,
            spotSilverHigh = 50.10,
            spotSilverLow = 49.20,
            spotInrBid = 84.50,
            spotInrAsk = 84.55,
            spotInrHigh = 84.80,
            spotInrLow = 84.30,
            hasPhysicalBullionQuotes = true,
            isServerExplicitlyClosed = true,
            isBroadcastOpen = false,
            isOfflineFeedActive = true,
            priceSource = VijayBullionApiClient.EXTENDED_FEED_LABEL
        )

        WidgetPriceTracker.updateWithFeed(
            context = ctx,
            newFeed = todayFeed,
            markRealApi = true,
            sessionDateKey = today
        )

        val hl = WidgetPriceTracker.loadDailyCommodityHighLow(ctx, today)
        assertEquals(128900.0, hl.gold999High, 0.01)
        assertEquals(150200.0, hl.silver1kgHigh, 0.01)
        assertEquals(128700.0, hl.mcxGoldHigh, 0.01)
        assertEquals(149900.0, hl.mcxSilverHigh, 0.01)
        assertEquals(4065.0, hl.spotGoldHigh, 0.01)
        assertEquals(50.10, hl.spotSilverHigh, 0.01)
        assertEquals(84.80, hl.spotInrHigh, 0.01)
    }

    @Test
    fun appLockRemoval_neverLocksPersistedUser_andSetAppLockEnabledIsNoOp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("krs_bullion_individual_account_prefs", Context.MODE_PRIVATE)
        val persistedJson = """
            {
              "id": "u_legacy_lock",
              "username": "grandpa_user",
              "name": "Legacy User",
              "email": "",
              "phone": "9876543210",
              "city": "Salem",
              "role": "Bullion Trader",
              "pin4Digit": "4321",
              "isAppLockEnabled": true,
              "isBiometricEnabled": true,
              "isDarkMode": true
            }
        """.trimIndent()
        prefs.edit()
            .putString("my_profile_json", persistedJson)
            .putBoolean("onboarding_done_flag", true)
            .apply()

        UserAccountManager.init(ctx)
        assertFalse(UserAccountManager.isAppLocked.value)

        UserAccountManager.setAppLockEnabled(true, pin = "5678")
        assertFalse(UserAccountManager.isAppLocked.value)
        assertFalse(UserAccountManager.currentUser.value?.isAppLockEnabled ?: true)

        UserAccountManager.changePin("9999")
        assertFalse(UserAccountManager.isAppLocked.value)
        assertFalse(UserAccountManager.currentUser.value?.isAppLockEnabled ?: true)

        UserAccountManager.lockApp()
        assertFalse(UserAccountManager.isAppLocked.value)
    }

    @Test
    fun liveTickChart_displaysOpenCloseHighAndLowReadouts() {
        val contract = CommodityContract(
            id = "silver_1kg",
            symbol = "SILVER 1KG",
            name = "Silver 1kg",
            expiry = "SPOT",
            type = CommodityType.SILVER,
            unit = ContractUnit.KILOGRAM,
            ltp = 150000.0,
            previousClose = 149000.0,
            high = 151200.0,
            low = 148800.0,
            open = 149500.0,
            volume = 1000,
            openInterest = 500,
            bidPrice = 149950.0,
            bidQty = 10,
            askPrice = 150000.0,
            askQty = 10,
            lastTickDirection = PriceTickDirection.UP
        )
        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                LiveTickChart(
                    contract = contract,
                    selectedRange = "1s LIVE",
                    onSelectRange = {},
                    historyPoints = listOf(PricePoint(1L, 149500.0))
                )
            }
        }
        composeRule.onNodeWithTag("live_tick_chart_open_close").assertIsDisplayed()
        composeRule.onNodeWithTag("live_tick_chart_high_low").assertIsDisplayed()
        composeRule.onNodeWithText("Open: ₹149,500 • Close: ₹149,000").assertIsDisplayed()
        composeRule.onNodeWithText("H: ₹151,200 • L: ₹148,800").assertIsDisplayed()
    }

    @Test
    fun offlineExtendedFeed_staysClosedAndDoesNotLatchSessionOpen() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dayPrev = "2026-12-24"
        val dayNext = "2026-12-28"

        // Offline extended feed containing MCX bid + offline physical rows
        val rawOfflineWithMcx = """
            5819	GOLDMCX	128500	128550	128900	128100
            5821	GOLD OFFLINE	12860	12861	12900	12800
            5874	SILVER OFFLINE	149480	149490	150100	149000
        """.trimIndent()
        val offlineParsed = VijayBullionApiClient.parseVotsBroadcast(
            raw = rawOfflineWithMcx,
            sourceLabel = VijayBullionApiClient.EXTENDED_FEED_LABEL,
            useRavindranCodes = true,
            includeOfflineRates = true
        )
        assertTrue(offlineParsed.isOfflineFeedActive)
        assertFalse("Offline-only physical rows must NOT report live broadcast open", offlineParsed.isBroadcastOpen)

        val closedPrimary = VijayBullionFeed(
            goldBarRate10g = 0.0,
            silverBarRate1kg = 0.0,
            hasPhysicalBullionQuotes = false,
            isBroadcastOpen = false,
            isServerExplicitlyClosed = true,
            priceSource = VijayBullionApiClient.PRIMARY_FEED_LABEL
        )
        val merged = VijayBullionApiClient.mergeWithRavindranBackup(closedPrimary, offlineParsed)
        assertTrue("Closed primary + offline backup must remain explicitly closed", merged.isServerExplicitlyClosed)
        assertTrue(merged.isOfflineFeedActive)
        assertFalse(merged.isBroadcastOpen)

        // Ensure yesterday's opens remain untouched when an offline feed arrives on a new day
        WidgetPriceTracker.saveSessionOpenPrices(
            ctx,
            SessionOpenPrices(
                sessionDateKey = dayPrev,
                gold999 = 128000.0,
                silver1kg = 149000.0
            )
        )
        WidgetPriceTracker.updateWithFeed(
            context = ctx,
            newFeed = merged,
            markRealApi = true,
            sessionDateKey = dayNext
        )
        assertEquals(dayPrev, WidgetPriceTracker.loadSessionOpenPrices(ctx).sessionDateKey)

        // Once a live open-market feed arrives, it cleanly latches the real opening price for dayNext
        val liveDayNext = merged.copy(
            goldBarRate10g = 129500.0,
            silverBarRate1kg = 151200.0,
            hasPhysicalBullionQuotes = true,
            isBroadcastOpen = true,
            isServerExplicitlyClosed = false,
            isOfflineFeedActive = false,
            hasPrimaryLiveGold = true,
            hasPrimaryLiveSilver = true
        )
        WidgetPriceTracker.updateWithFeed(
            context = ctx,
            newFeed = liveDayNext,
            markRealApi = true,
            sessionDateKey = dayNext
        )
        val opens = WidgetPriceTracker.loadSessionOpenPrices(ctx)
        assertEquals(dayNext, opens.sessionDateKey)
        assertEquals(129500.0, opens.gold999, 0.01)
        assertEquals(151200.0, opens.silver1kg, 0.01)
    }

    @Test
    fun repository_syncFromTrackerNow_reflectsSessionOpenAndDailyHighLowImmediately() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val sessionKey = WidgetPriceTracker.getTradingSessionDateKey()

        val initialFeed = VijayBullionFeed(
            goldBarRate10g = 128000.0,
            goldBarBuy10g = 127950.0,
            goldBarHigh10g = 128200.0,
            goldBarLow10g = 127800.0,
            silverBarRate1kg = 149500.0,
            silverBarBuy1kg = 149400.0,
            silverBarHigh1kg = 149800.0,
            silverBarLow1kg = 149200.0,
            mcxGoldBid = 127900.0,
            mcxGoldAsk = 127950.0,
            mcxGoldLtp = 127920.0,
            mcxSilverBid = 149400.0,
            mcxSilverAsk = 149450.0,
            mcxSilverLtp = 149420.0,
            spotGoldBid = 3520.0,
            spotSilverBid = 41.10,
            spotInrBid = 85.40,
            hasPhysicalBullionQuotes = true,
            isBroadcastOpen = true,
            isServerExplicitlyClosed = false,
            hasPrimaryLiveGold = true,
            hasPrimaryLiveSilver = true,
            priceSource = VijayBullionApiClient.PRIMARY_FEED_LABEL
        )
        WidgetPriceTracker.saveSessionOpenPrices(
            ctx,
            SessionOpenPrices(
                sessionDateKey = sessionKey,
                gold999 = 128000.0,
                silver1kg = 149500.0,
                mcxGold = 127920.0,
                mcxSilver = 149420.0,
                spotGoldCent = 3520.0,
                spotSilverCent = 41.10,
                spotInr = 85.40
            )
        )
        WidgetPriceTracker.updateWithFeed(
            context = ctx,
            newFeed = initialFeed,
            markRealApi = true,
            sessionDateKey = sessionKey
        )

        val repo = com.example.data.McxRatesRepository(ctx)
        try {
            val updatedFeed = initialFeed.copy(
                silverBarRate1kg = 150300.0,
                silverBarHigh1kg = 150500.0,
                silverBarLow1kg = 149100.0
            )
            WidgetPriceTracker.updateWithFeed(
                context = ctx,
                newFeed = updatedFeed,
                markRealApi = true,
                sessionDateKey = sessionKey
            )
            repo.syncFromTrackerNow()

            val silverContract = repo.contracts.value.firstOrNull { it.id == "silver_1kg" }
            assertTrue(silverContract != null)
            assertEquals(150300.0, silverContract!!.ltp, 0.01)
            assertEquals(149500.0, silverContract.open, 0.01)
            assertTrue("Expected widened silver high >= 150500.0, got ${silverContract.high}", silverContract.high >= 150500.0)
            assertTrue("Expected widened silver low <= 149100.0, got ${silverContract.low}", silverContract.low <= 149100.0)
        } finally {
            repo.shutdown()
        }
    }

    @Test
    fun liveChartsDashboard_rendersLiveContractLtpAndHighLowImmediately() {
        val silverContract = CommodityContract(
            id = "silver_1kg",
            symbol = "SILVER 1KG",
            name = "Silver 1kg Bar",
            expiry = "SPOT",
            type = CommodityType.SILVER,
            unit = ContractUnit.KILOGRAM,
            ltp = 150250.0,
            previousClose = 149000.0,
            high = 151000.0,
            low = 148800.0,
            open = 149500.0,
            volume = 1200,
            openInterest = 600,
            bidPrice = 150200.0,
            bidQty = 10,
            askPrice = 150250.0,
            askQty = 10,
            lastTickDirection = PriceTickDirection.UP
        )
        val staleHistory = mapOf(
            "silver_1kg" to listOf(
                PricePoint(1000L, 149500.0),
                PricePoint(2000L, 149900.0)
            )
        )
        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                LiveChartsDashboardView(
                    contracts = listOf(silverContract),
                    historyMap = staleHistory,
                    isMarketOpen = true,
                    isPhysicalBullionOpen = true
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("₹150,250").onFirst().performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Open: ₹149,500").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Close: ₹149,000").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("H: ₹151,000 • L: ₹148,800").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun homeScreenWidgetPromoCard_updatesOpenPriceImmediatelyFromContractsAndTracker() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val sessionKey = WidgetPriceTracker.getTradingSessionDateKey()
        WidgetPriceTracker.saveSessionOpenPrices(
            ctx,
            SessionOpenPrices(
                sessionDateKey = sessionKey,
                gold999 = 128400.0,
                silver1kg = 149500.0
            )
        )

        val goldContract = CommodityContract(
            id = "gold_999",
            symbol = "GOLD 999",
            name = "Gold 999 (10g)",
            expiry = "SPOT",
            type = CommodityType.GOLD,
            unit = ContractUnit.TEN_GRAMS,
            ltp = 128900.0,
            previousClose = 128100.0,
            high = 129100.0,
            low = 128200.0,
            open = 128400.0,
            volume = 100,
            openInterest = 100,
            bidPrice = 128850.0,
            bidQty = 1,
            askPrice = 128900.0,
            askQty = 1,
            lastTickDirection = PriceTickDirection.UP
        )
        val silverContract = CommodityContract(
            id = "silver_1kg",
            symbol = "SILVER 1KG",
            name = "Silver 1kg Bar",
            expiry = "SPOT",
            type = CommodityType.SILVER,
            unit = ContractUnit.KILOGRAM,
            ltp = 150100.0,
            previousClose = 149100.0,
            high = 150400.0,
            low = 149300.0,
            open = 149500.0,
            volume = 100,
            openInterest = 100,
            bidPrice = 150050.0,
            bidQty = 1,
            askPrice = 150100.0,
            askQty = 1,
            lastTickDirection = PriceTickDirection.UP
        )

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    HomeScreenWidgetPromoCard(
                        goldContract = goldContract,
                        silverContract = silverContract,
                        isMarketOpen = true,
                        isPhysicalBullionOpen = true
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("promo_gold_open")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextEquals("Open: ₹128,400")
        composeRule.onNodeWithTag("promo_silver_open")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextEquals("Open: ₹149,500")
        composeRule.onNodeWithTag("promo_phys_silver_open")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextEquals("Open: ₹149,500")
    }

    @Test
    fun allWidgets_displayCorrectDailyPriceChangeFromYesterdayNightClosingPrice() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)

        val day1Key = "2026-12-29"
        val day2Key = "2026-12-30"

        // 1. Yesterday night final live closing prices: Silver 1kg = 150,000, Gold 999 = 128,000
        val yesterdayNightClose = VijayBullionFeed(
            goldBarRate10g = 128000.0,
            silverBarRate1kg = 150000.0,
            mcxGoldLtp = 127500.0,
            mcxSilverLtp = 149000.0,
            spotGoldBid = 3500.00,
            spotSilverBid = 41.00,
            spotInrBid = 85.00,
            hasPhysicalBullionQuotes = true,
            isBroadcastOpen = true,
            isServerExplicitlyClosed = false,
            isOfflineFeedActive = false,
            hasPrimaryLiveGold = true,
            hasPrimaryLiveSilver = true
        )
        WidgetPriceTracker.updateWithFeed(ctx, yesterdayNightClose, markRealApi = true, sessionDateKey = day1Key)

        // Overnight offline/after-hours quote must NOT corrupt yesterday night's final closing baseline
        val overnightOffline = yesterdayNightClose.copy(
            goldBarRate10g = 128900.0,
            silverBarRate1kg = 151200.0,
            isBroadcastOpen = false,
            isServerExplicitlyClosed = true,
            isOfflineFeedActive = true
        )
        WidgetPriceTracker.updateWithFeed(ctx, overnightOffline, markRealApi = true, sessionDateKey = day1Key)
        WidgetPriceTracker.updateWithFeed(ctx, overnightOffline, markRealApi = true, sessionDateKey = day2Key)

        // 2. Today morning opening price: Silver 1kg opens at 153,000 (+3,000 vs 150,000 yesterday close!)
        val todayOpenFeed = yesterdayNightClose.copy(
            goldBarRate10g = 129500.0,
            silverBarRate1kg = 153000.0,
            mcxGoldLtp = 128500.0,
            mcxSilverLtp = 152000.0,
            spotGoldBid = 3525.00,
            spotSilverBid = 42.00,
            hasPrimaryLiveGold = true,
            hasPrimaryLiveSilver = true
        )
        val dirsOpen = WidgetPriceTracker.updateWithFeed(ctx, todayOpenFeed, markRealApi = true, sessionDateKey = day2Key)
        val baselines = WidgetPriceTracker.loadSessionBaselines(ctx)
        val opens = WidgetPriceTracker.loadSessionOpenPrices(ctx)

        assertEquals(day2Key, baselines.sessionDateKey)
        assertEquals(150000.0, baselines.silver1kg, 0.01)
        assertEquals(153000.0, opens.silver1kg, 0.01)
        assertEquals(128000.0, baselines.gold999, 0.01)
        assertEquals(129500.0, opens.gold999, 0.01)

        // Verify ALL 4 AppWidgets compute movement strictly against the displayed session Open price
        val bullionDisplay = BullionAppWidgetProvider.formatBullionRatesForWidget(
            feed = todayOpenFeed,
            marketOpen = true,
            directions = dirsOpen,
            baselines = baselines,
            sessionOpens = opens
        )
        assertEquals("• ₹0 (0.00%)", bullionDisplay.silverTickMoveText)
        assertEquals(0.0, bullionDisplay.silverTickDelta, 0.01)
        assertEquals("• ₹0 (0.00%)", bullionDisplay.goldTickMoveText)
        assertEquals(0.0, bullionDisplay.goldTickDelta, 0.01)
        assertEquals("• $0.00 (0.00%)", bullionDisplay.goldCentTickMoveText)
        assertEquals("• $0.00 (0.00%)", bullionDisplay.silverCentTickMoveText)

        val silverDisplay = SilverAppWidgetProvider.formatSilverRatesForWidget(
            feed = todayOpenFeed,
            marketOpen = true,
            physicalOpen = true,
            directions = dirsOpen,
            baselines = baselines,
            sessionOpens = opens
        )
        assertEquals("• ₹0 (0.00%)", silverDisplay.mcxTickMoveText)
        assertEquals("• ₹0 (0.00%)", silverDisplay.physicalTickMoveText)
        assertEquals("• $0.00 (0.00%)", silverDisplay.centTickMoveText)
        assertEquals(0.0, silverDisplay.physicalTickDelta, 0.01)

        val goldGraphDisplay = GoldGraphAppWidgetProvider.formatGoldGraphDisplay(
            feed = todayOpenFeed,
            directions = dirsOpen,
            baselines = baselines,
            sessionOpens = opens
        )
        assertEquals("• ₹0 (0.00%)", goldGraphDisplay.tickMoveText)
        assertEquals(0.0, goldGraphDisplay.tickDelta, 0.01)

        val silverGraphDisplay = SilverGraphAppWidgetProvider.formatSilverGraphDisplay(
            feed = todayOpenFeed,
            directions = dirsOpen,
            baselines = baselines,
            sessionOpens = opens
        )
        assertEquals("• ₹0 (0.00%)", silverGraphDisplay.tickMoveText)
        assertEquals(0.0, silverGraphDisplay.tickDelta, 0.01)

        // Verify live drop below today's open price (153,000 -> 149,000 => ▼ -₹4,000 (-2.61%))
        val dropFeed = todayOpenFeed.copy(silverBarRate1kg = 149000.0)
        val dropSilverGraph = SilverGraphAppWidgetProvider.formatSilverGraphDisplay(
            feed = dropFeed,
            directions = dirsOpen,
            baselines = baselines,
            sessionOpens = opens
        )
        assertEquals("▼ -₹4,000 (-2.61%)", dropSilverGraph.tickMoveText)
        assertEquals(-4000.0, dropSilverGraph.tickDelta, 0.01)

        // Verify HomeScreenWidgetPromoCard previews match the widgets strictly (Current - Open)
        val goldContract = CommodityContract(
            id = "gold_999", symbol = "GOLD 999", name = "Gold 999", expiry = "SPOT",
            type = CommodityType.GOLD, unit = ContractUnit.TEN_GRAMS,
            ltp = 129500.0, previousClose = 128000.0, high = 129500.0, low = 129500.0, open = 129500.0,
            volume = 100L, openInterest = 100L, bidPrice = 129500.0, bidQty = 1, askPrice = 129500.0, askQty = 1
        )
        val silverContract = CommodityContract(
            id = "silver_1kg", symbol = "SILVER 1KG", name = "Silver 1kg", expiry = "SPOT",
            type = CommodityType.SILVER, unit = ContractUnit.KILOGRAM,
            ltp = 153000.0, previousClose = 150000.0, high = 153000.0, low = 153000.0, open = 153000.0,
            volume = 100L, openInterest = 100L, bidPrice = 153000.0, bidQty = 1, askPrice = 153000.0, askQty = 1
        )
        val mcxSilverContract = silverContract.copy(
            id = "mcx_silver", symbol = "SILVERMCX", name = "Silver MCX",
            ltp = 152000.0, previousClose = 149000.0, open = 152000.0, bidPrice = 152000.0, askPrice = 152000.0
        )

        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    HomeScreenWidgetPromoCard(
                        goldContract = goldContract,
                        silverContract = silverContract,
                        mcxSilverContract = mcxSilverContract,
                        isMarketOpen = true,
                        isPhysicalBullionOpen = true
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("promo_gold_move", useUnmergedTree = true)
            .performScrollTo().assertTextEquals("• ₹0 (0.00%)")
        composeRule.onNodeWithTag("promo_silver_move", useUnmergedTree = true)
            .performScrollTo().assertTextEquals("• ₹0 (0.00%)")
        composeRule.onNodeWithTag("promo_mcx_silver_move", useUnmergedTree = true)
            .performScrollTo().assertTextEquals("• ₹0 (0.00%)")
        composeRule.onNodeWithTag("promo_phys_silver_move", useUnmergedTree = true)
            .performScrollTo().assertTextEquals("• ₹0 (0.00%)")
        composeRule.onNodeWithTag("gold_graph_widget_preview_move", useUnmergedTree = true)
            .performScrollTo().assertTextEquals("• ₹0 (0.00%)")
        composeRule.onNodeWithTag("silver_graph_widget_preview_move", useUnmergedTree = true)
            .performScrollTo().assertTextEquals("• ₹0 (0.00%)")
    }

    @Test
    fun userScenario_open150390Current151900_ignoresStaleBaselineAndAiMonitorGuards() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPriceTracker.resetForTesting(ctx)
        com.example.data.AiPriceMonitor.resetForTesting()

        val todayKey = "2026-12-30"
        val staleYesterdayKey = "2026-12-28"

        val feed = VijayBullionFeed(
            goldBarRate10g = 151900.0,
            goldBarBuy10g = 151800.0,
            silverBarRate1kg = 151900.0,
            silverBarBuy1kg = 151800.0,
            mcxGoldBid = 151800.0,
            mcxGoldAsk = 151900.0,
            mcxGoldLtp = 151900.0,
            mcxSilverBid = 151800.0,
            mcxSilverAsk = 151900.0,
            mcxSilverLtp = 151900.0,
            spotGoldBid = 3525.00,
            spotGoldAsk = 3525.50,
            spotSilverBid = 42.00,
            spotSilverAsk = 42.05,
            spotInrBid = 85.00,
            spotInrAsk = 85.05,
            hasPhysicalBullionQuotes = true,
            isBroadcastOpen = true,
            hasPrimaryLiveGold = true,
            hasPrimaryLiveSilver = true
        )
        val opens = SessionOpenPrices(
            sessionDateKey = todayKey,
            gold999 = 150390.0,
            silver1kg = 150390.0,
            mcxGold = 150390.0,
            mcxSilver = 150390.0,
            spotGoldCent = 3500.00,
            spotSilverCent = 41.00,
            spotInr = 85.00
        )
        // Simulate stale baseline that used to produce ±₹3,900 difference (151,900 - 148,000 = +3,900 / 151,900 - 155,800 = -3,900)
        val staleBaselines = MarketOpenBaselines(
            sessionDateKey = staleYesterdayKey,
            gold999 = 148000.0,
            silver1kg = 155800.0,
            mcxGold = 148000.0,
            mcxSilver = 155800.0,
            spotGoldCent = 3400.00,
            spotSilverCent = 45.00,
            spotInr = 84.00
        )

        val bullion = BullionAppWidgetProvider.formatBullionRatesForWidget(
            feed = feed,
            marketOpen = true,
            baselines = staleBaselines,
            sessionOpens = opens
        )
        assertEquals("▲ +₹1,510 (+1.00%)", bullion.goldTickMoveText)
        assertEquals("Open: ₹150,390", bullion.goldChgText)
        assertEquals("▲ +₹1,510 (+1.00%)", bullion.silverTickMoveText)

        val silver = SilverAppWidgetProvider.formatSilverRatesForWidget(
            feed = feed,
            marketOpen = true,
            physicalOpen = true,
            baselines = staleBaselines,
            sessionOpens = opens
        )
        assertEquals("▲ +₹1,510 (+1.00%)", silver.mcxTickMoveText)
        assertEquals("▲ +₹1,510 (+1.00%)", silver.physicalTickMoveText)

        val goldGraph = GoldGraphAppWidgetProvider.formatGoldGraphDisplay(
            feed = feed,
            baselines = staleBaselines,
            sessionOpens = opens
        )
        assertEquals("▲ +₹1,510 (+1.00%)", goldGraph.tickMoveText)
        assertEquals("Open: ₹150,390", goldGraph.openText)

        val silverGraph = SilverGraphAppWidgetProvider.formatSilverGraphDisplay(
            feed = feed,
            baselines = staleBaselines,
            sessionOpens = opens
        )
        assertEquals("▲ +₹1,510 (+1.00%)", silverGraph.tickMoveText)
        assertEquals("Open: ₹150,390", silverGraph.openText)

        // Verify AiPriceMonitor catches the stale prior-day baseline, AUTO-FIXES & persists it, and verifies exact +₹1,510 math
        val result = com.example.data.AiPriceMonitor.verifyTick(
            feed = feed,
            sessionDateKey = todayKey,
            sessionOpens = opens,
            baselines = staleBaselines,
            isMarketOpen = true,
            context = ctx,
            allowCloudAudit = false
        )
        assertTrue(result.didAutoFix)
        assertTrue(result.autoHealedCount >= 1)
        assertEquals(todayKey, result.healedBaselines.sessionDateKey)
        assertEquals(150390.0, result.healedBaselines.gold999, 0.01)
        assertEquals(150390.0, result.healedBaselines.silver1kg, 0.01)
        assertEquals(todayKey, WidgetPriceTracker.loadSessionBaselines(ctx).sessionDateKey)
        assertEquals(150390.0, WidgetPriceTracker.loadSessionBaselines(ctx).gold999, 0.01)
        val monState = com.example.data.AiPriceMonitor.state.value
        assertEquals("Gold: Open ₹150,390 → ₹151,900 (+₹1,510, +1.00%)", monState.goldVerificationLine)
        assertEquals("Silver: Open ₹150,390 → ₹151,900 (+₹1,510, +1.00%)", monState.silverVerificationLine)
        assertTrue(monState.paritySummaryLine.contains("XAU Parity"))
        assertTrue(
            "Expected 150,390 in '${monState.lastAutoFixSummary}'",
            monState.lastAutoFixSummary.contains("150,390")
        )

        // Verify inverted bid/ask is auto-healed directly
        val invertedFeed = feed.copy(mcxGoldBid = 152500.0, mcxGoldAsk = 151900.0)
        val invertedRes = com.example.data.AiPriceMonitor.verifyTick(
            feed = invertedFeed,
            sessionDateKey = todayKey,
            sessionOpens = opens,
            baselines = result.healedBaselines,
            isMarketOpen = true,
            context = ctx,
            allowCloudAudit = false
        )
        assertTrue(invertedRes.didAutoFix)
        assertEquals(151900.0, invertedRes.healedFeed.mcxGoldBid, 0.01)
        assertEquals(152500.0, invertedRes.healedFeed.mcxGoldAsk, 0.01)

        // Verify autoCorrectAndValidateFeed blocks extreme 10x single-tick spike
        val spike = feed.copy(goldBarRate10g = 1519000.0)
        val sanitized = com.example.data.VijayBullionApiClient.autoCorrectAndValidateFeed(spike, feed)
        assertEquals(151900.0, sanitized.goldBarRate10g, 0.01)
        assertTrue(sanitized.isAutoCorrected)
        assertEquals("Au +₹1,510 (+1.0%) • Ag +₹1,510 (+1.0%)", monState.miniSummaryLine)
    }

    @Test
    fun aiPriceMonitorMiniBar_displaysCompactHeaderAndExpandsToBullionDetailsAndTrigger() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        com.example.data.AiPriceMonitor.resetForTesting()
        val todayKey = WidgetPriceTracker.getTradingSessionDateKey()
        val feed = VijayBullionFeed(
            goldBarRate10g = 151900.0,
            goldBarBuy10g = 152400.0, // Invalid Buy > Sell should auto-clamp
            silverBarRate1kg = 151900.0,
            silverBarBuy1kg = 151800.0,
            mcxGoldBid = 151800.0,
            mcxGoldAsk = 151900.0,
            mcxGoldLtp = 151900.0,
            mcxSilverBid = 151800.0,
            mcxSilverAsk = 151900.0,
            mcxSilverLtp = 151900.0,
            spotGoldBid = 3525.00,
            spotGoldAsk = 3525.50,
            spotSilverBid = 42.00,
            spotSilverAsk = 42.05,
            spotInrBid = 85.00,
            spotInrAsk = 85.05,
            hasPhysicalBullionQuotes = true,
            isBroadcastOpen = true
        )
        val opens = SessionOpenPrices(
            sessionDateKey = todayKey,
            gold999 = 150390.0,
            silver1kg = 150390.0,
            mcxGold = 150390.0,
            mcxSilver = 150390.0,
            spotGoldCent = 3500.00,
            spotSilverCent = 41.00,
            spotInr = 85.00
        )
        val baselines = MarketOpenBaselines(
            sessionDateKey = todayKey,
            gold999 = 150390.0,
            silver1kg = 150390.0,
            mcxGold = 150390.0,
            mcxSilver = 150390.0,
            spotGoldCent = 3500.00,
            spotSilverCent = 41.00,
            spotInr = 85.00
        )
        val res = com.example.data.AiPriceMonitor.verifyTick(
            feed = feed,
            sessionDateKey = todayKey,
            sessionOpens = opens,
            baselines = baselines,
            isMarketOpen = true,
            context = ctx,
            allowCloudAudit = false
        )
        assertTrue(res.didAutoFix)
        assertEquals(151900.0, res.healedFeed.goldBarBuy10g, 0.01)

        val state = com.example.data.AiPriceMonitor.state.value.copy(isWebPriceVerified = true)
        var manualClicks = 0
        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                AiPriceMonitorBanner(
                    state = state,
                    onAuditNow = { manualClicks++ }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("ai_price_monitor_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_monitor_status_text", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains("JASHX AI", substring = true)
        composeRule.onNodeWithTag("ai_monitor_mini_summary", useUnmergedTree = true)
            .assertIsDisplayed()
        // Details & button stay collapsed in mini mode until tapped
        composeRule.onNodeWithTag("ai_monitor_gold_line").assertDoesNotExist()
        composeRule.onNodeWithTag("ai_monitor_audit_now_button").assertDoesNotExist()

        // Tap mini bar to expand details
        composeRule.onNodeWithTag("ai_monitor_toggle_row").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("ai_monitor_gold_line").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_monitor_silver_line").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_monitor_parity_line").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_monitor_audit_now_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, manualClicks)
    }

    @Test
    fun aiPriceMonitor_quotaCooldown_staysLiveWithAmberNoticeAndNoRedError() {
        com.example.data.JashxAiEngine.clearTierCooldowns()
        com.example.data.JashxAiEngine.markTierQuotaCooldown(com.example.data.AiTier.LITE, 60_000L)
        assertFalse(com.example.data.JashxAiEngine.isTierAvailable(com.example.data.AiTier.LITE))
        assertTrue(com.example.data.JashxAiEngine.isQuotaOrRateLimitFailure(IllegalStateException("HTTP 429 quota exceeded")))
        com.example.data.JashxAiEngine.clearTierCooldowns()

        val cooldownState = com.example.data.AiPriceMonitorState(
            status = com.example.data.AiMonitorStatus.MONITORING,
            isActive = true,
            isWebPriceVerified = true,
            isQuotaCooldown = true,
            quotaRetryTimeIst = "05:30:00 PM",
            aiError = "AI rate limit reached — 1s auto-fix & live bullion internet feeds remain active. Auto-retry at 05:30:00 PM.",
            miniSummaryLine = "Au +₹1,510 (+1.0%) • Ag +₹900 (+0.6%)",
            goldVerificationLine = "Gold: Open ₹150,390 → ₹151,900 (+₹1,510, +1.00%)"
        )
        composeRule.setContent {
            KrsBullionTheme(darkTheme = true) {
                AiPriceMonitorBanner(state = cooldownState, onAuditNow = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ai_monitor_status_text", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains("Live", substring = true)
        composeRule.onNodeWithTag("ai_monitor_cooldown_badge", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("ai_monitor_toggle_row").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ai_monitor_cooldown_text").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_monitor_error_text").assertDoesNotExist()
    }
}



