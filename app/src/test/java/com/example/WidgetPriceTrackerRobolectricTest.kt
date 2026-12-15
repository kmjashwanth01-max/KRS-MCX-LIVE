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
import com.example.data.VijayBullionFeed
import com.example.data.repository.CloudAppUpdateConfig
import com.example.model.CommodityContract
import com.example.model.CommodityType
import com.example.model.ContractUnit
import com.example.model.IndicativeInrRates
import com.example.model.MarketStatusMode
import com.example.model.PricePoint
import com.example.model.PriceTickDirection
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
import androidx.compose.ui.test.onNodeWithText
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

            // All widgets display ONLY Live Price + Market Open price (no Close or movement line in widgets)
            assertEquals("Open: ₹133,000", bullionDisplay.goldChgText)
            assertEquals("", bullionDisplay.goldSubText)
            assertEquals("▲ +₹1,910 (+1.44%)", WidgetPriceTracker.formatMovementLine(bullionDisplay.goldMetrics, twoDecimals = false, currencySymbol = "₹"))
            assertEquals("Open: ₹165,850", bullionDisplay.silverChgText)
            assertEquals("", bullionDisplay.silverSubText)
            assertEquals("▼ -₹100 (-0.06%)", WidgetPriceTracker.formatMovementLine(bullionDisplay.silverMetrics, twoDecimals = false, currencySymbol = "₹"))
            assertEquals("Open: $4,060.00", bullionDisplay.goldCentChgText)
            assertEquals("", bullionDisplay.goldCentSubText)
            assertEquals("▲ +$22.10 (+0.55%)", WidgetPriceTracker.formatMovementLine(bullionDisplay.goldCentMetrics, twoDecimals = true, currencySymbol = "$"))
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
            assertEquals("▼ -₹100 (-0.06%)", WidgetPriceTracker.formatMovementLine(silverDisplay.physicalChangeMetrics, twoDecimals = false, currencySymbol = "₹"))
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
        composeRule.onNodeWithTag("promo_gold_move", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("promo_gold_close", useUnmergedTree = true).assertDoesNotExist()

        assertEquals("Open: ₹165,900", readText("promo_silver_open"))
        composeRule.onNodeWithTag("promo_silver_move", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("promo_silver_close", useUnmergedTree = true).assertDoesNotExist()

        assertEquals("Open: $4,055.00", readText("promo_gold_cent_open"))
        composeRule.onNodeWithTag("promo_gold_cent_move", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("promo_gold_cent_close", useUnmergedTree = true).assertDoesNotExist()

        assertEquals("Open: $52.00", readText("promo_silver_cent_open"))
        composeRule.onNodeWithTag("promo_silver_cent_move", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("promo_silver_cent_close", useUnmergedTree = true).assertDoesNotExist()

        assertEquals("Open: ₹164,600", readText("promo_mcx_silver_open"))
        composeRule.onNodeWithTag("promo_mcx_silver_move", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("promo_mcx_silver_close", useUnmergedTree = true).assertDoesNotExist()
        assertEquals("Open: ₹165,900", readText("promo_phys_silver_open"))
        composeRule.onNodeWithTag("promo_phys_silver_move", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("promo_phys_silver_close", useUnmergedTree = true).assertDoesNotExist()
        assertEquals("Open: $52.00", readText("promo_cent_silver_open"))
        composeRule.onNodeWithTag("promo_cent_silver_move", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("promo_cent_silver_close", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("home_share_apk_btn", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("home_save_apk_btn", useUnmergedTree = true).assertDoesNotExist()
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
}


