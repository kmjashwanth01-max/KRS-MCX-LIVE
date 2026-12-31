package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.McxRatesRepository
import com.example.data.VijayBullionApiClient
import com.example.data.VijayBullionFeed
import com.example.model.IndicativeInrRates
import com.example.model.MarketStatusMode
import com.example.model.PriceTickDirection
import kotlinx.coroutines.*
import java.util.*
import java.util.concurrent.ConcurrentHashMap

class BullionAppWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_REFRESH_RATES = "com.example.widget.ACTION_REFRESH_RATES"
        const val ACTION_START_TICKER = "com.example.widget.ACTION_START_TICKER"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile
        private var lastKnownFeed: VijayBullionFeed = VijayBullionFeed()

        @Volatile
        private var isLastFetchSuccessful: Boolean = true

        @Volatile
        private var hasReceivedRealApiResponse: Boolean = false

        @Volatile
        private var lastDirections: WidgetTickDirections = WidgetTickDirections()

        private val lastWidgetSignatures = ConcurrentHashMap<Int, String>()

        fun startOneSecondWidgetTicker(context: Context) {
            WidgetLiveTickerService.startSharedWidgetTicker(context.applicationContext)
        }

        internal suspend fun pollAndRefreshWidgets(appContext: Context, forceManual: Boolean) {
            WidgetLiveTickerService.pollOnceAndBroadcastWidgets(appContext, forceManual = forceManual)
        }

        fun formatBullionRatesForWidget(
            feed: VijayBullionFeed,
            marketOpen: Boolean,
            directions: WidgetTickDirections = WidgetTickDirections(),
            scheduleNote: String = if (marketOpen) "Closes 12:00 AM" else "Opens 9:00 AM",
            baselines: MarketOpenBaselines? = null,
            sessionOpens: SessionOpenPrices? = null,
            statusMode: MarketStatusMode = if (marketOpen) MarketStatusMode.LIVE_MARKET else MarketStatusMode.MARKET_CLOSED,
            indicativeRates: IndicativeInrRates? = null,
            lastValidSyncMs: Long = 0L,
            tickDeltas: WidgetTickDeltas = WidgetTickDeltas()
        ): BullionWidgetDisplay {
            // Movement strictly matches the displayed session Open price (Current - Open)
            val prevCloseGold = baselines?.gold999?.takeIf { it > 0.0 } ?: feed.goldBarRate10g
            val prevCloseSilver = baselines?.silver1kg?.takeIf { it > 0.0 } ?: feed.silverBarRate1kg

            val openGold = sessionOpens?.gold999?.takeIf { it > 0.0 } ?: prevCloseGold
            val openSilver = sessionOpens?.silver1kg?.takeIf { it > 0.0 } ?: prevCloseSilver
            val openGoldCent = sessionOpens?.spotGoldCent?.takeIf { it > 0.0 }
                ?: baselines?.spotGoldCent?.takeIf { it > 0.0 }
                ?: feed.spotGoldBid
            val openSilverCent = sessionOpens?.spotSilverCent?.takeIf { it > 0.0 }
                ?: baselines?.spotSilverCent?.takeIf { it > 0.0 }
                ?: feed.spotSilverBid
            val openInr = sessionOpens?.spotInr?.takeIf { it > 0.0 }
                ?: baselines?.spotInr?.takeIf { it > 0.0 }
                ?: feed.spotInrBid

            val goldChg = WidgetPriceTracker.computePriceChange(feed.goldBarRate10g, openGold)
            val silverChg = WidgetPriceTracker.computePriceChange(feed.silverBarRate1kg, openSilver)
            val goldCentChg = WidgetPriceTracker.computePriceChange(feed.spotGoldBid, openGoldCent)
            val silverCentChg = WidgetPriceTracker.computePriceChange(feed.spotSilverBid, openSilverCent)
            val inrChg = WidgetPriceTracker.computePriceChange(feed.spotInrBid, openInr)

            val openGoldStr = String.format(Locale.US, "%,.0f", openGold)
            val openSilverStr = String.format(Locale.US, "%,.0f", openSilver)
            val openGoldCentStr = String.format(Locale.US, "%,.2f", openGoldCent)
            val openSilverCentStr = String.format(Locale.US, "%,.2f", openSilverCent)

            val compactTime = WidgetPriceTracker.formatCompactIstTime(lastValidSyncMs)
            val statusStr = when (statusMode) {
                MarketStatusMode.DATA_DELAYED -> {
                    if (compactTime.isNotBlank()) "Last valid $compactTime • $scheduleNote"
                    else "Data Delayed • $scheduleNote"
                }
                MarketStatusMode.MARKET_CLOSED -> {
                    if (compactTime.isNotBlank()) "Last MCX $compactTime • $scheduleNote"
                    else "MCX Official Close • $scheduleNote"
                }
                MarketStatusMode.LIVE_MARKET -> {
                    if (compactTime.isNotBlank()) "$scheduleNote • Synced $compactTime"
                    else "$scheduleNote • Live MCX"
                }
            }

            val inrRate = feed.spotInrBid
            val footerStr = "USD/INR ₹${String.format(Locale.US, "%.2f", inrRate)} • Open: ₹${String.format(Locale.US, "%.2f", openInr)}"

            return BullionWidgetDisplay(
                statusText = statusStr,
                goldSubText = "",
                silverSubText = "",
                goldCentSubText = "",
                silverCentSubText = "",
                goldChgText = "Open: ₹$openGoldStr",
                silverChgText = "Open: ₹$openSilverStr",
                goldCentChgText = "Open: \$$openGoldCentStr",
                silverCentChgText = "Open: \$$openSilverCentStr",
                goldMetrics = goldChg,
                silverMetrics = silverChg,
                goldCentMetrics = goldCentChg,
                silverCentMetrics = silverCentChg,
                inrMetrics = inrChg,
                footerSpotText = footerStr,
                goldTickMoveText = WidgetPriceTracker.formatMovementLine(goldChg, twoDecimals = false, currencySymbol = "₹"),
                silverTickMoveText = WidgetPriceTracker.formatMovementLine(silverChg, twoDecimals = false, currencySymbol = "₹"),
                goldCentTickMoveText = WidgetPriceTracker.formatMovementLine(goldCentChg, twoDecimals = true, currencySymbol = "$"),
                silverCentTickMoveText = WidgetPriceTracker.formatMovementLine(silverCentChg, twoDecimals = true, currencySymbol = "$"),
                goldTickDelta = goldChg.change,
                silverTickDelta = silverChg.change,
                goldCentTickDelta = goldCentChg.change,
                silverCentTickDelta = silverCentChg.change
            )
        }

        fun updateWidgetViews(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            feed: VijayBullionFeed,
            directions: WidgetTickDirections = lastDirections,
            forceRender: Boolean = true
        ) {
            val realResponseSeen = hasReceivedRealApiResponse || WidgetPriceTracker.hasReceivedRealResponse(context)
            val serverClosed = realResponseSeen && feed.isServerExplicitlyClosed
            val lastValidSyncMs = WidgetPriceTracker.getLastValidSyncMs(context)
            val isLastSyncFailed = WidgetPriceTracker.isLastSyncFailed(context) || !isLastFetchSuccessful
            val marketStatus = McxRatesRepository.getWidgetMarketStatusInfo(
                cal = McxRatesRepository.getIstCalendar(),
                serverExplicitlyClosed = serverClosed,
                lastValidSyncMs = lastValidSyncMs,
                isLastFetchFailed = isLastSyncFailed
            )
            val marketOpen = marketStatus.isOpen
            val mode = marketStatus.mode

            val currentSessionKey = WidgetPriceTracker.getTradingSessionDateKey()
            val baselines = WidgetPriceTracker.loadSessionBaselines(context)
                .takeIf { it.sessionDateKey == currentSessionKey }
                ?: MarketOpenBaselines()
            val sessionOpens = WidgetPriceTracker.loadSessionOpenPrices(context)
                .takeIf { it.sessionDateKey == currentSessionKey }
                ?: SessionOpenPrices()
            val indicativeRates = WidgetPriceTracker.loadIndicativeRates(context)
            val tickDeltas = WidgetPriceTracker.getCachedTickDeltas(context)

            val gold10gStr = "₹${String.format(Locale.US, "%,.0f", feed.goldBarRate10g)}"
            val silver1kgStr = "₹${String.format(Locale.US, "%,.0f", feed.silverBarRate1kg)}"
            val goldCentStr = "$${String.format(Locale.US, "%,.2f", feed.spotGoldBid)}"
            val silverCentStr = "$${String.format(Locale.US, "%,.2f", feed.spotSilverBid)}"

            val badgeBgRes = when (mode) {
                MarketStatusMode.LIVE_MARKET -> R.drawable.bg_widget_market_open
                MarketStatusMode.MARKET_CLOSED -> R.drawable.bg_widget_market_closed
                MarketStatusMode.DATA_DELAYED -> R.drawable.bg_widget_market_delayed
            }
            val badgeTextColor = when (mode) {
                MarketStatusMode.LIVE_MARKET -> Color.parseColor("#00E676")
                MarketStatusMode.MARKET_CLOSED -> Color.parseColor("#FF5252")
                MarketStatusMode.DATA_DELAYED -> Color.parseColor("#FF9800")
            }

            val display = formatBullionRatesForWidget(
                feed = feed,
                marketOpen = marketOpen,
                directions = directions,
                scheduleNote = marketStatus.nextTransitionShort,
                baselines = baselines,
                sessionOpens = sessionOpens,
                statusMode = mode,
                indicativeRates = indicativeRates,
                lastValidSyncMs = lastValidSyncMs,
                tickDeltas = tickDeltas
            )
            val widgetSig = "$gold10gStr|$silver1kgStr|$goldCentStr|$silverCentStr|${marketStatus.badgeText}|${display.goldTickMoveText}|${display.silverTickMoveText}|${display.goldCentTickMoveText}|${display.silverCentTickMoveText}|${display.goldChgText}|${display.silverChgText}|${display.goldCentChgText}|${display.silverCentChgText}|${display.footerSpotText}|${baselines.sessionDateKey}|${baselines.gold999}|${baselines.silver1kg}|${baselines.spotGoldCent}|${baselines.spotSilverCent}|${sessionOpens.sessionDateKey}|${sessionOpens.gold999}|${sessionOpens.silver1kg}|${sessionOpens.spotGoldCent}|${sessionOpens.spotSilverCent}|${display.statusText}|$directions"
            if (!forceRender && lastWidgetSignatures[appWidgetId] == widgetSig) {
                return
            }
            val views = RemoteViews(context.packageName, R.layout.widget_bullion_rates)

            views.setTextViewText(R.id.widget_market_badge, "● ${marketStatus.badgeText}")
            views.setInt(R.id.widget_market_badge, "setBackgroundResource", badgeBgRes)
            views.setTextColor(R.id.widget_market_badge, badgeTextColor)

            val statusColor = when (mode) {
                MarketStatusMode.LIVE_MARKET -> Color.parseColor("#69F0AE")
                MarketStatusMode.MARKET_CLOSED -> Color.parseColor("#FF8A80")
                MarketStatusMode.DATA_DELAYED -> Color.parseColor("#FFB74D")
            }
            val resolvedOpenGold = sessionOpens.gold999.takeIf { it > 0.0 } ?: baselines.gold999
            val resolvedOpenSilver = sessionOpens.silver1kg.takeIf { it > 0.0 } ?: baselines.silver1kg
            val resolvedOpenGoldCent = sessionOpens.spotGoldCent.takeIf { it > 0.0 } ?: baselines.spotGoldCent
            val resolvedOpenSilverCent = sessionOpens.spotSilverCent.takeIf { it > 0.0 } ?: baselines.spotSilverCent
            val goldDisplayDir = WidgetPriceTracker.resolveDisplayDirection(
                directions.gold999,
                feed.goldBarRate10g,
                resolvedOpenGold,
                resolvedOpenGold
            )
            val silverDisplayDir = WidgetPriceTracker.resolveDisplayDirection(
                directions.silver1kg,
                feed.silverBarRate1kg,
                resolvedOpenSilver,
                resolvedOpenSilver
            )
            val spotGoldDisplayDir = WidgetPriceTracker.resolveDisplayDirection(
                directions.spotGoldCent,
                feed.spotGoldBid,
                resolvedOpenGoldCent,
                resolvedOpenGoldCent
            )
            val spotSilverDisplayDir = WidgetPriceTracker.resolveDisplayDirection(
                directions.spotSilverCent,
                feed.spotSilverBid,
                resolvedOpenSilverCent,
                resolvedOpenSilverCent
            )

            // Card 1: GOLD 999 (10g) — Live Price + 1s Tick Delta + Market Open
            views.setTextViewText(R.id.widget_gold_label, "GOLD 999 (10g)")
            views.setTextViewText(R.id.widget_gold_price, gold10gStr)
            views.setTextColor(
                R.id.widget_gold_price,
                WidgetPriceTracker.colorForDirection(goldDisplayDir)
            )
            views.setViewVisibility(R.id.widget_gold_move, View.VISIBLE)
            views.setTextViewText(R.id.widget_gold_move, display.goldTickMoveText)
            views.setTextColor(R.id.widget_gold_move, WidgetPriceTracker.colorForTickDelta(display.goldTickDelta))
            views.setTextViewText(R.id.widget_gold_chg, display.goldChgText)
            views.setTextColor(R.id.widget_gold_chg, Color.parseColor("#CBD5E1"))
            views.setViewVisibility(R.id.widget_gold_sub, View.GONE)

            // Card 2: SILVER 1KG — Live Price + 1s Tick Delta + Market Open
            views.setTextViewText(R.id.widget_silver_label, "SILVER 1KG")
            views.setTextViewText(R.id.widget_silver_price, silver1kgStr)
            views.setTextColor(
                R.id.widget_silver_price,
                WidgetPriceTracker.colorForDirection(silverDisplayDir)
            )
            views.setViewVisibility(R.id.widget_silver_move, View.VISIBLE)
            views.setTextViewText(R.id.widget_silver_move, display.silverTickMoveText)
            views.setTextColor(R.id.widget_silver_move, WidgetPriceTracker.colorForTickDelta(display.silverTickDelta))
            views.setTextViewText(R.id.widget_silver_chg, display.silverChgText)
            views.setTextColor(R.id.widget_silver_chg, Color.parseColor("#CBD5E1"))
            views.setViewVisibility(R.id.widget_silver_sub, View.GONE)

            // Card 3: GOLD CENT ($) — Live Price + 1s Tick Delta + Market Open
            views.setTextViewText(R.id.widget_mcx_gold_label, "GOLD CENT ($)")
            views.setTextViewText(R.id.widget_mcx_gold_price, goldCentStr)
            views.setTextColor(
                R.id.widget_mcx_gold_price,
                WidgetPriceTracker.colorForDirection(spotGoldDisplayDir)
            )
            views.setViewVisibility(R.id.widget_mcx_gold_move, View.VISIBLE)
            views.setTextViewText(R.id.widget_mcx_gold_move, display.goldCentTickMoveText)
            views.setTextColor(R.id.widget_mcx_gold_move, WidgetPriceTracker.colorForTickDelta(display.goldCentTickDelta))
            views.setTextViewText(R.id.widget_mcx_gold_chg, display.goldCentChgText)
            views.setTextColor(R.id.widget_mcx_gold_chg, Color.parseColor("#CBD5E1"))
            views.setViewVisibility(R.id.widget_mcx_gold_sub, View.GONE)

            // Card 4: SILVER CENT ($) — Live Price + 1s Tick Delta + Market Open
            views.setTextViewText(R.id.widget_mcx_silver_label, "SILVER CENT ($)")
            views.setTextViewText(R.id.widget_mcx_silver_price, silverCentStr)
            views.setTextColor(
                R.id.widget_mcx_silver_price,
                WidgetPriceTracker.colorForDirection(spotSilverDisplayDir)
            )
            views.setViewVisibility(R.id.widget_mcx_silver_move, View.VISIBLE)
            views.setTextViewText(R.id.widget_mcx_silver_move, display.silverCentTickMoveText)
            views.setTextColor(R.id.widget_mcx_silver_move, WidgetPriceTracker.colorForTickDelta(display.silverCentTickDelta))
            views.setTextViewText(R.id.widget_mcx_silver_chg, display.silverCentChgText)
            views.setTextColor(R.id.widget_mcx_silver_chg, Color.parseColor("#CBD5E1"))
            views.setViewVisibility(R.id.widget_mcx_silver_sub, View.GONE)

            views.setTextViewText(R.id.widget_spot_summary, display.footerSpotText)
            views.setTextColor(R.id.widget_spot_summary, Color.parseColor("#CBD5E1"))
            views.setTextViewText(R.id.widget_status, display.statusText)
            views.setTextColor(R.id.widget_status, statusColor)

            // Click entire widget body or any rate card -> Opens full App (MainActivity)
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingLaunch = PendingIntent.getActivity(
                context,
                appWidgetId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pendingLaunch)
            views.setOnClickPendingIntent(R.id.widget_gold_box, pendingLaunch)
            views.setOnClickPendingIntent(R.id.widget_silver_box, pendingLaunch)
            views.setOnClickPendingIntent(R.id.widget_mcx_gold_box, pendingLaunch)
            views.setOnClickPendingIntent(R.id.widget_mcx_silver_box, pendingLaunch)

            // Click refresh icon -> Immediate rate sync
            val refreshIntent = Intent(context, BullionAppWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_RATES
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(appWidgetId))
            }
            val pendingRefresh = PendingIntent.getBroadcast(
                context,
                appWidgetId + 1000,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_refresh, pendingRefresh)

            appWidgetManager.updateAppWidget(appWidgetId, views)
            lastWidgetSignatures[appWidgetId] = widgetSig
        }

        fun updateAllWidgets(
            context: Context,
            feed: VijayBullionFeed,
            markSynced: Boolean? = null
        ) {
            try {
                val dirs = WidgetPriceTracker.updateWithFeed(
                    context = context,
                    newFeed = feed,
                    markRealApi = (markSynced == true)
                )
                updateAllWidgetsWithDirections(context, feed, dirs, markSynced)
            } catch (_: Throwable) {}
        }

        fun updateAllWidgetsWithDirections(
            context: Context,
            feed: VijayBullionFeed,
            directions: WidgetTickDirections,
            markSynced: Boolean? = null
        ) {
            try {
                lastKnownFeed = feed
                lastDirections = directions
                if (markSynced == true) {
                    isLastFetchSuccessful = true
                    hasReceivedRealApiResponse = true
                } else if (markSynced == false) {
                    isLastFetchSuccessful = false
                }
                val appWidgetManager = AppWidgetManager.getInstance(context) ?: return
                val thisWidget = ComponentName(context, BullionAppWidgetProvider::class.java)
                val allWidgetIds = appWidgetManager.getAppWidgetIds(thisWidget)
                if (allWidgetIds == null || allWidgetIds.isEmpty()) return

                for (id in allWidgetIds) {
                    try {
                        updateWidgetViews(context, appWidgetManager, id, feed, directions, forceRender = false)
                    } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {}
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        runCatching {
            WidgetPriceTracker.invalidateActiveWidgetsCache()
            startOneSecondWidgetTicker(context)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        runCatching {
            WidgetPriceTracker.invalidateActiveWidgetsCache()
            lastKnownFeed = WidgetPriceTracker.loadLastFeed(context)
            val dirs = WidgetPriceTracker.updateWithFeed(context, lastKnownFeed)
            lastDirections = dirs
            startOneSecondWidgetTicker(context)
            for (appWidgetId in appWidgetIds) {
                runCatching {
                    updateWidgetViews(context, appWidgetManager, appWidgetId, lastKnownFeed, dirs)
                }
            }
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        runCatching {
            WidgetPriceTracker.invalidateActiveWidgetsCache()
            lastWidgetSignatures.clear()
            WidgetLiveTickerService.stopSharedTickerIfNoWidgets(context)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        runCatching {
            startOneSecondWidgetTicker(context)
            if (intent.action == ACTION_REFRESH_RATES) {
                val appContext = context.applicationContext
                val pendingResult = goAsync()
                scope.launch {
                    try {
                        withTimeoutOrNull(8_000L) {
                            WidgetLiveTickerService.pollOnceAndBroadcastWidgets(appContext, forceManual = true)
                        }
                    } catch (_: Exception) {
                        WidgetPriceTracker.recordSyncFailure(appContext)
                        updateAllWidgets(appContext, lastKnownFeed, markSynced = false)
                    } finally {
                        runCatching { pendingResult.finish() }
                    }
                }
            }
        }
    }
}

data class BullionWidgetDisplay(
    val statusText: String,
    val goldSubText: String,
    val silverSubText: String,
    val goldCentSubText: String,
    val silverCentSubText: String,
    val goldChgText: String = "Open: ₹0",
    val silverChgText: String = "Open: ₹0",
    val goldCentChgText: String = "Open: $0.00",
    val silverCentChgText: String = "Open: $0.00",
    val goldMetrics: PriceChangeMetrics = PriceChangeMetrics(),
    val silverMetrics: PriceChangeMetrics = PriceChangeMetrics(),
    val goldCentMetrics: PriceChangeMetrics = PriceChangeMetrics(),
    val silverCentMetrics: PriceChangeMetrics = PriceChangeMetrics(),
    val inrMetrics: PriceChangeMetrics = PriceChangeMetrics(),
    val footerSpotText: String = "USD/INR ₹93.90 • Open: ₹93.90",
    val goldTickMoveText: String = "• ₹0",
    val silverTickMoveText: String = "• ₹0",
    val goldCentTickMoveText: String = "• $0.00",
    val silverCentTickMoveText: String = "• $0.00",
    val goldTickDelta: Double = 0.0,
    val silverTickDelta: Double = 0.0,
    val goldCentTickDelta: Double = 0.0,
    val silverCentTickDelta: Double = 0.0
)


