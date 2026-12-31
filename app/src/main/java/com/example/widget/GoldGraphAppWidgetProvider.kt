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
import com.example.model.MarketStatusMode
import com.example.model.PricePoint
import com.example.model.PriceTickDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class GraphWidgetDisplay(
    val priceText: String,
    val changeText: String,
    val openText: String,
    val highLowText: String,
    val statusText: String,
    val footerText: String,
    val badgeText: String,
    val displayDirection: PriceTickDirection,
    val changeMetrics: PriceChangeMetrics,
    val tickMoveText: String = "• ₹0",
    val tickDelta: Double = 0.0
)

/**
 * Dedicated Gold 999 (10g) 1-Second Live Graph Home Screen Widget.
 */
class GoldGraphAppWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_REFRESH_GOLD_GRAPH = "com.example.widget.ACTION_REFRESH_GOLD_GRAPH"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile
        private var lastKnownFeed: VijayBullionFeed = VijayBullionFeed()

        @Volatile
        private var isLastFetchSuccessful: Boolean = true

        @Volatile
        private var hasReceivedRealApiResponse: Boolean = false

        private val lastWidgetSignatures = ConcurrentHashMap<Int, String>()

        @Volatile
        private var lastDirections: WidgetTickDirections = WidgetTickDirections()

        @Volatile
        private var cachedGraphKey: String = ""

        @Volatile
        private var cachedGraphBitmap: android.graphics.Bitmap? = null

        fun startOneSecondWidgetTicker(context: Context) {
            WidgetLiveTickerService.startSharedWidgetTicker(context.applicationContext)
        }

        fun formatGoldGraphDisplay(
            feed: VijayBullionFeed,
            directions: WidgetTickDirections = WidgetTickDirections(),
            baselines: MarketOpenBaselines? = null,
            sessionOpens: SessionOpenPrices? = null,
            dailyHighLow: DailyCommodityHighLow? = null,
            points: List<PricePoint> = emptyList(),
            statusMode: MarketStatusMode = MarketStatusMode.LIVE_MARKET,
            scheduleNote: String = "Closes 12:00 AM",
            lastValidSyncMs: Long = 0L,
            tickDeltas: WidgetTickDeltas = WidgetTickDeltas()
        ): GraphWidgetDisplay {
            val price = feed.goldBarRate10g
            val prevClose = (baselines?.gold999 ?: 0.0).takeIf { it > 0.0 } ?: price
            val open = (sessionOpens?.gold999 ?: 0.0).takeIf { it > 0.0 } ?: prevClose
            val pointsMax = points.maxOfOrNull { it.price }?.takeIf { price <= 0.0 || it in (price * 0.92)..(price * 1.08) } ?: 0.0
            val pointsMin = points.minOfOrNull { it.price }?.takeIf { price <= 0.0 || it in (price * 0.92)..(price * 1.08) } ?: 0.0
            val safeOpenHl = open.takeIf { price <= 0.0 || it in (price * 0.92)..(price * 1.08) } ?: price
            val safeDailyHigh = dailyHighLow?.gold999High?.takeIf { it > 0.0 && (price <= 0.0 || it in (price * 0.92)..(price * 1.08)) } ?: 0.0
            val safeDailyLow = dailyHighLow?.gold999Low?.takeIf { it > 0.0 && (price <= 0.0 || it in (price * 0.92)..(price * 1.08)) } ?: 0.0
            val safeApiHigh = feed.goldBarHigh10g.takeIf { it > 0.0 && (price <= 0.0 || it in (price * 0.92)..(price * 1.08)) } ?: 0.0
            val safeApiLow = feed.goldBarLow10g.takeIf { it > 0.0 && (price <= 0.0 || it in (price * 0.92)..(price * 1.08)) } ?: 0.0
            val safeBuyHl = feed.goldBarBuy10g.takeIf { it > 10000.0 && (price <= 0.0 || it in (price * 0.92)..(price * 1.08)) } ?: 0.0
            val high = maxOf(price, safeOpenHl, safeDailyHigh, safeApiHigh, safeBuyHl, pointsMax)
            val lowCandidates = listOfNotNull(
                price.takeIf { it > 0.0 },
                safeOpenHl.takeIf { it > 0.0 },
                safeDailyLow.takeIf { it > 0.0 },
                safeApiLow.takeIf { it > 0.0 },
                safeBuyHl.takeIf { it > 0.0 },
                pointsMin.takeIf { it > 0.0 }
            )
            val low = lowCandidates.minOrNull() ?: price

            val displayDir = WidgetPriceTracker.resolveDisplayDirection(
                tickDir = directions.gold999,
                currentPrice = price,
                previousClosePrice = open,
                openPrice = open
            )
            val metrics = WidgetPriceTracker.computePriceChange(price, open)
            val compactTime = WidgetPriceTracker.formatCompactIstTime(lastValidSyncMs)
            val statusStr = when (statusMode) {
                MarketStatusMode.DATA_DELAYED ->
                    if (compactTime.isNotBlank()) "Last valid $compactTime • $scheduleNote" else "Data Delayed • $scheduleNote"
                MarketStatusMode.MARKET_CLOSED ->
                    if (compactTime.isNotBlank()) "Last Close $compactTime • $scheduleNote" else "Chart Open 24/7 • $scheduleNote"
                MarketStatusMode.LIVE_MARKET ->
                    if (compactTime.isNotBlank()) "$scheduleNote • Synced $compactTime" else "$scheduleNote • 1s Live"
            }
            val pointCount = maxOf(points.size, 2)
            val footerStr = when (statusMode) {
                MarketStatusMode.LIVE_MARKET -> "1s Live Stream • $pointCount pts"
                MarketStatusMode.DATA_DELAYED -> "1s Feed Delayed • $pointCount pts"
                MarketStatusMode.MARKET_CLOSED -> "Market Closed • $pointCount pts Saved"
            }
            return GraphWidgetDisplay(
                priceText = "₹${String.format(Locale.US, "%,.0f", price)}",
                changeText = "",
                openText = "Open: ₹${String.format(Locale.US, "%,.0f", open)}",
                highLowText = "H: ₹${String.format(Locale.US, "%,.0f", high)} • L: ₹${String.format(Locale.US, "%,.0f", low)}",
                statusText = statusStr,
                footerText = footerStr,
                badgeText = "● ${statusMode.label}",
                displayDirection = displayDir,
                changeMetrics = metrics,
                tickMoveText = WidgetPriceTracker.formatMovementLine(metrics, twoDecimals = false, currencySymbol = "₹"),
                tickDelta = metrics.change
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
            val mode = marketStatus.mode
            val currentSessionKey = WidgetPriceTracker.getTradingSessionDateKey()
            val baselines = WidgetPriceTracker.loadSessionBaselines(context)
                .takeIf { it.sessionDateKey == currentSessionKey }
                ?: MarketOpenBaselines()
            val sessionOpens = WidgetPriceTracker.loadSessionOpenPrices(context)
                .takeIf { it.sessionDateKey == currentSessionKey }
                ?: SessionOpenPrices()
            val dailyHighLow = WidgetPriceTracker.loadDailyCommodityHighLow(context)
            val history = WidgetPriceTracker.loadGraphHistory(context, "gold_999")
            val tickDeltas = WidgetPriceTracker.getCachedTickDeltas(context)

            val display = formatGoldGraphDisplay(
                feed = feed,
                directions = directions,
                baselines = baselines,
                sessionOpens = sessionOpens,
                dailyHighLow = dailyHighLow,
                points = history,
                statusMode = mode,
                scheduleNote = marketStatus.nextTransitionShort,
                lastValidSyncMs = lastValidSyncMs,
                tickDeltas = tickDeltas
            )

            val prevClose = baselines.gold999.takeIf { it > 0.0 } ?: feed.goldBarRate10g
            val openPrice = sessionOpens.gold999.takeIf { it > 0.0 } ?: prevClose
            val firstPtPrice = history.firstOrNull()?.price ?: 0.0
            val prevPtPrice = if (history.size >= 2) history[history.size - 2].price else 0.0
            val lastPtPrice = history.lastOrNull()?.price ?: 0.0
            val renderKey = "${sessionOpens.sessionDateKey}|${dailyHighLow?.sessionDateKey}|${feed.goldBarRate10g}|$prevClose|$openPrice|${display.displayDirection}|${history.size}|$firstPtPrice|$prevPtPrice|$lastPtPrice"
            val widgetSig = "$renderKey|${display.tickMoveText}|${display.statusText}|${display.footerText}|${display.badgeText}|${display.highLowText}"
            if (!forceRender && lastWidgetSignatures[appWidgetId] == widgetSig) {
                return
            }
            val views = RemoteViews(context.packageName, R.layout.widget_gold_graph)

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
            val statusColor = when (mode) {
                MarketStatusMode.LIVE_MARKET -> Color.parseColor("#69F0AE")
                MarketStatusMode.MARKET_CLOSED -> Color.parseColor("#FF8A80")
                MarketStatusMode.DATA_DELAYED -> Color.parseColor("#FFB74D")
            }

            views.setTextViewText(R.id.gold_graph_widget_badge, display.badgeText)
            views.setInt(R.id.gold_graph_widget_badge, "setBackgroundResource", badgeBgRes)
            views.setTextColor(R.id.gold_graph_widget_badge, badgeTextColor)
            views.setTextViewText(R.id.gold_graph_widget_status, display.statusText)
            views.setTextColor(R.id.gold_graph_widget_status, statusColor)

            views.setTextViewText(R.id.gold_graph_widget_price, display.priceText)
            views.setTextColor(
                R.id.gold_graph_widget_price,
                WidgetPriceTracker.colorForDirection(display.displayDirection)
            )
            views.setViewVisibility(R.id.gold_graph_widget_move, View.VISIBLE)
            views.setTextViewText(R.id.gold_graph_widget_move, display.tickMoveText)
            views.setTextColor(R.id.gold_graph_widget_move, WidgetPriceTracker.colorForTickDelta(display.tickDelta))
            views.setViewVisibility(R.id.gold_graph_widget_chg, View.GONE)
            views.setTextViewText(R.id.gold_graph_widget_open, display.openText)
            views.setTextViewText(R.id.gold_graph_widget_hl, display.highLowText)
            views.setTextViewText(R.id.gold_graph_widget_footer, display.footerText)

            val cachedBmp = cachedGraphBitmap
            val bitmap = if (cachedBmp != null && !cachedBmp.isRecycled && cachedGraphKey == renderKey) {
                cachedBmp
            } else {
                WidgetGraphBitmapRenderer.renderGraphBitmap(
                    points = history,
                    currentPrice = feed.goldBarRate10g,
                    prevClose = openPrice,
                    openPrice = openPrice,
                    direction = display.displayDirection,
                    frameBorderColor = Color.argb(135, 255, 215, 0)
                ).also {
                    cachedGraphKey = renderKey
                    cachedGraphBitmap = it
                }
            }
            views.setImageViewBitmap(R.id.gold_graph_widget_chart, bitmap)

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingLaunch = PendingIntent.getActivity(
                context,
                appWidgetId + 6000,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.gold_graph_widget_root, pendingLaunch)
            views.setOnClickPendingIntent(R.id.gold_graph_widget_chart, pendingLaunch)

            val refreshIntent = Intent(context, GoldGraphAppWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_GOLD_GRAPH
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(appWidgetId))
            }
            val pendingRefresh = PendingIntent.getBroadcast(
                context,
                appWidgetId + 7000,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.gold_graph_widget_btn_refresh, pendingRefresh)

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
                val thisWidget = ComponentName(context, GoldGraphAppWidgetProvider::class.java)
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
            cachedGraphBitmap = null
            cachedGraphKey = ""
            lastWidgetSignatures.clear()
            WidgetLiveTickerService.stopSharedTickerIfNoWidgets(context)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        runCatching {
            startOneSecondWidgetTicker(context)
            if (intent.action == ACTION_REFRESH_GOLD_GRAPH) {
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
