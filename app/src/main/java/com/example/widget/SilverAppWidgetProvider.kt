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

/**
 * Dedicated Silver Home Screen Widget showing:
 * 1) Silver MCX (1kg Futures LTP + Open + Bid/Ask)
 * 2) Silver 1kg (Physical Bar + Open)
 * 3) Silver Cent ($) (Spot Silver USD/oz + Open)
 */
class SilverAppWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_REFRESH_SILVER_RATES = "com.example.widget.ACTION_REFRESH_SILVER_RATES"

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

        fun formatSilverRatesForWidget(
            feed: VijayBullionFeed,
            marketOpen: Boolean,
            physicalOpen: Boolean,
            directions: WidgetTickDirections = WidgetTickDirections(),
            scheduleNote: String = if (marketOpen) "Closes 12:00 AM" else "Opens 9:00 AM",
            baselines: MarketOpenBaselines? = null,
            sessionOpens: SessionOpenPrices? = null,
            statusMode: MarketStatusMode = if (marketOpen) MarketStatusMode.LIVE_MARKET else MarketStatusMode.MARKET_CLOSED,
            indicativeRates: IndicativeInrRates? = null,
            tickDeltas: WidgetTickDeltas = WidgetTickDeltas()
        ): SilverWidgetDisplay {
            val mcxLtp = if (feed.mcxSilverLtp > 10000.0) feed.mcxSilverLtp else feed.mcxSilverBid
            val mcxPriceStr = "₹${String.format(Locale.US, "%,.0f", mcxLtp)}"
            val mcxSubStr = "B:₹${String.format(Locale.US, "%,.0f", feed.mcxSilverBid)} • A:₹${String.format(Locale.US, "%,.0f", feed.mcxSilverAsk)}"

            val physicalPriceStr = "₹${String.format(Locale.US, "%,.0f", feed.silverBarRate1kg)}"
            val physicalSubStr = if (marketOpen && physicalOpen) {
                "Physical 1kg"
            } else {
                "Last Session Close"
            }

            val centPriceStr = "$${String.format(Locale.US, "%,.2f", feed.spotSilverBid)}"
            val centSubStr = if (marketOpen) {
                "Spot Cent/Oz • Live"
            } else {
                "Spot Cent/Oz • Last"
            }

            // Movement strictly matches the displayed session Open price (Current - Open)
            val prevCloseMcxSilver = baselines?.mcxSilver?.takeIf { it > 0.0 } ?: mcxLtp
            val prevClosePhysicalSilver = baselines?.silver1kg?.takeIf { it > 0.0 } ?: feed.silverBarRate1kg

            val openMcxSilver = sessionOpens?.mcxSilver?.takeIf { it > 0.0 } ?: prevCloseMcxSilver
            val openPhysicalSilver = sessionOpens?.silver1kg?.takeIf { it > 0.0 } ?: prevClosePhysicalSilver
            val openCentSilver = sessionOpens?.spotSilverCent?.takeIf { it > 0.0 }
                ?: baselines?.spotSilverCent?.takeIf { it > 0.0 }
                ?: feed.spotSilverBid

            val mcxMetrics = WidgetPriceTracker.computePriceChange(mcxLtp, openMcxSilver)
            val physicalMetrics = WidgetPriceTracker.computePriceChange(feed.silverBarRate1kg, openPhysicalSilver)
            val centMetrics = WidgetPriceTracker.computePriceChange(feed.spotSilverBid, openCentSilver)

            val mcxOpenStr = "Open: ₹${String.format(Locale.US, "%,.0f", openMcxSilver)}"
            val physicalOpenStr = "Open: ₹${String.format(Locale.US, "%,.0f", openPhysicalSilver)}"
            val centOpenStr = "Open: \$${String.format(Locale.US, "%,.2f", openCentSilver)}"

            val summaryStr = when {
                statusMode == MarketStatusMode.DATA_DELAYED -> "Data Delayed • Holding Last Valid Rate"
                marketOpen -> "Silver MCX + 1kg + Cent • Live MCX"
                else -> "Last Session Close • $scheduleNote"
            }

            return SilverWidgetDisplay(
                mcxSilverPrice = mcxPriceStr,
                mcxSilverSub = mcxSubStr,
                physicalSilver1kgPrice = physicalPriceStr,
                physicalSilver1kgSub = physicalSubStr,
                summaryText = summaryStr,
                silverCentPrice = centPriceStr,
                silverCentSub = centSubStr,
                mcxDirection = directions.mcxSilver,
                physicalDirection = directions.silver1kg,
                centDirection = directions.spotSilverCent,
                marketBadgeText = "● ${statusMode.label}",
                scheduleText = scheduleNote,
                mcxSilverChg = mcxOpenStr,
                physicalSilver1kgChg = physicalOpenStr,
                silverCentChg = "",
                mcxChangeMetrics = mcxMetrics,
                physicalChangeMetrics = physicalMetrics,
                centChangeMetrics = centMetrics,
                mcxSilverOpenClose = "",
                silverCentOpenClose = centOpenStr,
                physicalSilverOpen = "",
                mcxTickMoveText = WidgetPriceTracker.formatMovementLine(mcxMetrics, twoDecimals = false, currencySymbol = "₹"),
                physicalTickMoveText = WidgetPriceTracker.formatMovementLine(physicalMetrics, twoDecimals = false, currencySymbol = "₹"),
                centTickMoveText = WidgetPriceTracker.formatMovementLine(centMetrics, twoDecimals = true, currencySymbol = "$"),
                mcxTickDelta = mcxMetrics.change,
                physicalTickDelta = physicalMetrics.change,
                centTickDelta = centMetrics.change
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
            val physicalOpen = marketOpen && (!realResponseSeen || feed.hasPhysicalBullionQuotes)
            val currentSessionKey = WidgetPriceTracker.getTradingSessionDateKey()
            val baselines = WidgetPriceTracker.loadSessionBaselines(context)
                .takeIf { it.sessionDateKey == currentSessionKey }
                ?: MarketOpenBaselines()
            val sessionOpens = WidgetPriceTracker.loadSessionOpenPrices(context)
                .takeIf { it.sessionDateKey == currentSessionKey }
                ?: SessionOpenPrices()
            val indicativeRates = WidgetPriceTracker.loadIndicativeRates(context)
            val tickDeltas = WidgetPriceTracker.getCachedTickDeltas(context)

            val display = formatSilverRatesForWidget(
                feed = feed,
                marketOpen = marketOpen,
                physicalOpen = physicalOpen,
                directions = directions,
                scheduleNote = marketStatus.nextTransitionShort,
                baselines = baselines,
                sessionOpens = sessionOpens,
                statusMode = mode,
                indicativeRates = indicativeRates,
                tickDeltas = tickDeltas
            )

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

            val syncTime = WidgetPriceTracker.formatCompactIstTime(lastValidSyncMs)
            val statusStr = when (mode) {
                MarketStatusMode.DATA_DELAYED -> if (syncTime.isNotBlank()) "Last valid $syncTime • ${marketStatus.nextTransitionShort}" else marketStatus.compactStatusLine
                else -> if (syncTime.isNotBlank()) "${marketStatus.nextTransitionShort} • $syncTime" else marketStatus.nextTransitionShort
            }
            val widgetSig = "${display.mcxSilverPrice}|${display.physicalSilver1kgPrice}|${display.silverCentPrice}|${display.marketBadgeText}|${display.mcxTickMoveText}|${display.physicalTickMoveText}|${display.centTickMoveText}|${display.mcxSilverChg}|${display.physicalSilver1kgChg}|${display.silverCentOpenClose}|${baselines.sessionDateKey}|${baselines.mcxSilver}|${baselines.silver1kg}|${baselines.spotSilverCent}|${sessionOpens.sessionDateKey}|${sessionOpens.mcxSilver}|${sessionOpens.silver1kg}|${sessionOpens.spotSilverCent}|$statusStr|${display.mcxDirection}|${display.physicalDirection}|${display.centDirection}"
            if (!forceRender && lastWidgetSignatures[appWidgetId] == widgetSig) {
                return
            }
            val views = RemoteViews(context.packageName, R.layout.widget_silver_rates)

            views.setTextViewText(R.id.silver_widget_market_badge, display.marketBadgeText)
            views.setInt(R.id.silver_widget_market_badge, "setBackgroundResource", badgeBgRes)
            views.setTextColor(R.id.silver_widget_market_badge, badgeTextColor)
            val statusColor = when (mode) {
                MarketStatusMode.LIVE_MARKET -> Color.parseColor("#69F0AE")
                MarketStatusMode.MARKET_CLOSED -> Color.parseColor("#FF8A80")
                MarketStatusMode.DATA_DELAYED -> Color.parseColor("#FFB74D")
            }
            val resolvedOpenMcx = sessionOpens.mcxSilver.takeIf { it > 0.0 } ?: baselines.mcxSilver
            val resolvedOpenPhys = sessionOpens.silver1kg.takeIf { it > 0.0 } ?: baselines.silver1kg
            val resolvedOpenCent = sessionOpens.spotSilverCent.takeIf { it > 0.0 } ?: baselines.spotSilverCent
            val mcxDisplayDir = WidgetPriceTracker.resolveDisplayDirection(
                display.mcxDirection,
                if (feed.mcxSilverLtp > 10000.0) feed.mcxSilverLtp else feed.mcxSilverBid,
                resolvedOpenMcx,
                resolvedOpenMcx
            )
            val physDisplayDir = WidgetPriceTracker.resolveDisplayDirection(
                display.physicalDirection,
                feed.silverBarRate1kg,
                resolvedOpenPhys,
                resolvedOpenPhys
            )
            val centDisplayDir = WidgetPriceTracker.resolveDisplayDirection(
                display.centDirection,
                feed.spotSilverBid,
                resolvedOpenCent,
                resolvedOpenCent
            )

            // Box 1: Silver MCX (1kg) — Live Price + 1s Tick Delta + Market Open
            views.setTextViewText(R.id.silver_widget_mcx_price, display.mcxSilverPrice)
            views.setTextColor(
                R.id.silver_widget_mcx_price,
                WidgetPriceTracker.colorForDirection(mcxDisplayDir)
            )
            views.setViewVisibility(R.id.silver_widget_mcx_move, View.VISIBLE)
            views.setTextViewText(R.id.silver_widget_mcx_move, display.mcxTickMoveText)
            views.setTextColor(R.id.silver_widget_mcx_move, WidgetPriceTracker.colorForTickDelta(display.mcxTickDelta))
            views.setTextViewText(R.id.silver_widget_mcx_chg, display.mcxSilverChg)
            views.setTextColor(R.id.silver_widget_mcx_chg, Color.parseColor("#CBD5E1"))
            views.setViewVisibility(R.id.silver_widget_mcx_open_close, View.GONE)
            views.setTextViewText(R.id.silver_widget_mcx_sub, display.mcxSilverSub)
            views.setTextColor(
                R.id.silver_widget_mcx_sub,
                WidgetPriceTracker.subColorForDirection(mcxDisplayDir)
            )

            // Box 2: Silver 1kg (Physical) — Live Price + 1s Tick Delta + Market Open
            views.setTextViewText(R.id.silver_widget_physical_price, display.physicalSilver1kgPrice)
            views.setTextColor(
                R.id.silver_widget_physical_price,
                WidgetPriceTracker.colorForDirection(physDisplayDir)
            )
            views.setViewVisibility(R.id.silver_widget_physical_move, View.VISIBLE)
            views.setTextViewText(R.id.silver_widget_physical_move, display.physicalTickMoveText)
            views.setTextColor(R.id.silver_widget_physical_move, WidgetPriceTracker.colorForTickDelta(display.physicalTickDelta))
            views.setTextViewText(R.id.silver_widget_physical_chg, display.physicalSilver1kgChg)
            views.setTextColor(R.id.silver_widget_physical_chg, Color.parseColor("#CBD5E1"))
            views.setViewVisibility(R.id.silver_widget_physical_open, View.GONE)
            views.setTextViewText(R.id.silver_widget_physical_sub, display.physicalSilver1kgSub)
            views.setTextColor(
                R.id.silver_widget_physical_sub,
                WidgetPriceTracker.subColorForDirection(physDisplayDir)
            )

            // Box 3: Silver Cent ($) — Live Price + 1s Tick Delta + Market Open
            views.setTextViewText(R.id.silver_widget_cent_price, display.silverCentPrice)
            views.setTextColor(
                R.id.silver_widget_cent_price,
                WidgetPriceTracker.colorForDirection(centDisplayDir)
            )
            views.setViewVisibility(R.id.silver_widget_cent_move, View.VISIBLE)
            views.setTextViewText(R.id.silver_widget_cent_move, display.centTickMoveText)
            views.setTextColor(R.id.silver_widget_cent_move, WidgetPriceTracker.colorForTickDelta(display.centTickDelta))
            views.setViewVisibility(R.id.silver_widget_cent_chg, View.GONE)
            views.setTextViewText(R.id.silver_widget_cent_sub, display.silverCentSub)
            views.setTextColor(
                R.id.silver_widget_cent_sub,
                WidgetPriceTracker.subColorForDirection(centDisplayDir)
            )
            views.setTextViewText(R.id.silver_widget_cent_open_close, display.silverCentOpenClose)
            views.setTextColor(R.id.silver_widget_cent_open_close, Color.parseColor("#CBD5E1"))

            views.setTextViewText(R.id.silver_widget_summary, display.summaryText)
            views.setTextColor(
                R.id.silver_widget_summary,
                Color.parseColor("#CBD5E1")
            )
            views.setTextViewText(R.id.silver_widget_status, statusStr)
            views.setTextColor(R.id.silver_widget_status, statusColor)

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingLaunch = PendingIntent.getActivity(
                context,
                appWidgetId + 4000,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.silver_widget_root, pendingLaunch)
            views.setOnClickPendingIntent(R.id.silver_widget_mcx_box, pendingLaunch)
            views.setOnClickPendingIntent(R.id.silver_widget_physical_box, pendingLaunch)
            views.setOnClickPendingIntent(R.id.silver_widget_cent_box, pendingLaunch)

            val refreshIntent = Intent(context, SilverAppWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_SILVER_RATES
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(appWidgetId))
            }
            val pendingRefresh = PendingIntent.getBroadcast(
                context,
                appWidgetId + 5000,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.silver_widget_btn_refresh, pendingRefresh)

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
                val thisWidget = ComponentName(context, SilverAppWidgetProvider::class.java)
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
            if (intent.action == ACTION_REFRESH_SILVER_RATES) {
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

data class SilverWidgetDisplay(
    val mcxSilverPrice: String,
    val mcxSilverSub: String,
    val physicalSilver1kgPrice: String,
    val physicalSilver1kgSub: String,
    val summaryText: String,
    val silverCentPrice: String = "$52.01",
    val silverCentSub: String = "Spot Cent/Oz •",
    val mcxDirection: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val physicalDirection: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val centDirection: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val marketBadgeText: String = "● LIVE MARKET",
    val scheduleText: String = "Closes 12:00 AM",
    val mcxSilverChg: String = "Open: ₹0",
    val physicalSilver1kgChg: String = "Open: ₹0",
    val silverCentChg: String = "",
    val mcxChangeMetrics: PriceChangeMetrics = PriceChangeMetrics(),
    val physicalChangeMetrics: PriceChangeMetrics = PriceChangeMetrics(),
    val centChangeMetrics: PriceChangeMetrics = PriceChangeMetrics(),
    val mcxSilverOpenClose: String = "",
    val silverCentOpenClose: String = "",
    val physicalSilverOpen: String = "",
    val mcxTickMoveText: String = "• ₹0",
    val physicalTickMoveText: String = "• ₹0",
    val centTickMoveText: String = "• $0.00",
    val mcxTickDelta: Double = 0.0,
    val physicalTickDelta: Double = 0.0,
    val centTickDelta: Double = 0.0
)

