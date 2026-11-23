package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.McxRatesRepository
import com.example.data.VijayBullionApiClient
import com.example.data.VijayBullionFeed
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

class BullionAppWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_REFRESH_RATES = "com.example.widget.ACTION_REFRESH_RATES"
        const val ACTION_START_TICKER = "com.example.widget.ACTION_START_TICKER"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val timeSecondsFormat = SimpleDateFormat("hh:mm:ss a", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }

        // Cached latest feed so cold widget updates have instant accurate values
        @Volatile
        private var lastKnownFeed: VijayBullionFeed = VijayBullionFeed()

        @Volatile
        private var isLastFetchSuccessful: Boolean = true

        @Volatile
        private var hasReceivedRealApiResponse: Boolean = false

        @Volatile
        private var lastDirections: WidgetTickDirections = WidgetTickDirections()

        private var tickerJob: Job? = null

        fun isMcxMarketOpen(): Boolean {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
            return McxRatesRepository.isMcxMarketOpenForCalendar(cal)
        }

        fun getMarketReopenLabel(serverExplicitlyClosed: Boolean = false): String {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
            return McxRatesRepository.getCompactReopenLabel(cal, serverExplicitlyClosed)
        }

        fun startOneSecondWidgetTicker(context: Context) {
            val appContext = context.applicationContext
            WidgetLiveTickerService.ensureRunning(appContext)
            if (tickerJob?.isActive == true) return

            lastKnownFeed = WidgetPriceTracker.loadLastFeed(appContext)
            hasReceivedRealApiResponse = hasReceivedRealApiResponse || WidgetPriceTracker.hasReceivedRealResponse(appContext)

            tickerJob = scope.launch {
                while (isActive) {
                    val cycleStartMs = System.currentTimeMillis()
                    if (!WidgetPriceTracker.hasActiveWidgets(appContext)) {
                        delay(2000L)
                        continue
                    }
                    try {
                        if (WidgetPriceTracker.shouldBackgroundServicePoll()) {
                            val persisted = WidgetPriceTracker.loadLastFeed(appContext)
                            lastKnownFeed = persisted
                            val rawFeed = withTimeoutOrNull(2500L) {
                                VijayBullionApiClient.fetchLatestBroadcast()
                            }
                            if (rawFeed != null) {
                                val validated = VijayBullionApiClient.autoCorrectAndValidateFeed(rawFeed, lastKnownFeed)
                                updateAllWidgets(appContext, validated, markSynced = true)
                            } else {
                                updateAllWidgets(appContext, lastKnownFeed, markSynced = hasReceivedRealApiResponse)
                            }
                        }
                    } catch (_: Exception) {
                        updateAllWidgets(appContext, lastKnownFeed, markSynced = hasReceivedRealApiResponse)
                    }
                    val elapsed = System.currentTimeMillis() - cycleStartMs
                    val sleepMs = (1000L - elapsed).coerceIn(150L, 1000L)
                    delay(sleepMs) // Strict 1-second continuous live update
                }
            }
        }

        fun updateWidgetViews(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            feed: VijayBullionFeed,
            directions: WidgetTickDirections = lastDirections
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_bullion_rates)

            val timeStr = timeSecondsFormat.format(Date())
            val realResponseSeen = hasReceivedRealApiResponse || WidgetPriceTracker.hasReceivedRealResponse(context)
            val serverClosed = realResponseSeen && feed.isServerExplicitlyClosed
            val marketStatus = McxRatesRepository.getWidgetMarketStatusInfo(
                cal = McxRatesRepository.getIstCalendar(),
                serverExplicitlyClosed = serverClosed
            )
            val marketOpen = marketStatus.isOpen

            // Always show the latest / lastly updated prices (never replace prices with "CLOSED")
            val gold10gStr = "₹${String.format("%,.0f", feed.goldBarRate10g)}"
            val silver1kgStr = "₹${String.format("%,.0f", feed.silverBarRate1kg)}"
            val goldCentStr = "$${String.format("%.2f", feed.spotGoldBid)}"
            val silverCentStr = "$${String.format("%.2f", feed.spotSilverBid)}"

            val inrArrow = WidgetPriceTracker.arrowForDirection(directions.spotInr)
            val spotStr = if (marketOpen) {
                "USD/INR ₹${String.format("%.2f", feed.spotInrBid)} $inrArrow • Live 1s"
            } else {
                "USD/INR ₹${String.format("%.2f", feed.spotInrBid)} • Last Rate"
            }

            // Compact Market Open/Closed pill badge + when it opens or closes again
            views.setTextViewText(R.id.widget_market_badge, "● ${marketStatus.badgeText}")
            views.setInt(
                R.id.widget_market_badge,
                "setBackgroundResource",
                if (marketOpen) R.drawable.bg_widget_market_open else R.drawable.bg_widget_market_closed
            )
            views.setTextColor(
                R.id.widget_market_badge,
                if (marketOpen) Color.parseColor("#00E676") else Color.parseColor("#FF5252")
            )

            val statusStr = "${marketStatus.nextTransitionShort} • $timeStr"
            val statusColor = when {
                !marketOpen -> Color.parseColor("#FF8A80")
                isLastFetchSuccessful || realResponseSeen -> Color.parseColor("#69F0AE")
                else -> Color.parseColor("#FFD700")
            }

            // Gold 999 (10g) - always shows latest price
            views.setTextViewText(R.id.widget_gold_price, gold10gStr)
            views.setTextColor(R.id.widget_gold_price, WidgetPriceTracker.colorForDirection(directions.gold999))
            views.setTextViewText(
                R.id.widget_gold_sub,
                if (marketOpen) "Physical ${WidgetPriceTracker.arrowForDirection(directions.gold999)}" else "Last Updated"
            )
            views.setTextColor(
                R.id.widget_gold_sub,
                if (marketOpen) WidgetPriceTracker.subColorForDirection(directions.gold999) else Color.parseColor("#B0B8C4")
            )

            // Silver 1kg - always shows latest price
            views.setTextViewText(R.id.widget_silver_price, silver1kgStr)
            views.setTextColor(R.id.widget_silver_price, WidgetPriceTracker.colorForDirection(directions.silver1kg))
            views.setTextViewText(
                R.id.widget_silver_sub,
                if (marketOpen) "Physical ${WidgetPriceTracker.arrowForDirection(directions.silver1kg)}" else "Last Updated"
            )
            views.setTextColor(
                R.id.widget_silver_sub,
                if (marketOpen) WidgetPriceTracker.subColorForDirection(directions.silver1kg) else Color.parseColor("#B0B8C4")
            )

            // Gold Cent ($) - always shows latest price
            views.setTextViewText(R.id.widget_mcx_gold_label, "GOLD CENT ($)")
            views.setTextViewText(R.id.widget_mcx_gold_price, goldCentStr)
            views.setTextColor(R.id.widget_mcx_gold_price, WidgetPriceTracker.colorForDirection(directions.spotGoldCent))
            views.setTextViewText(
                R.id.widget_mcx_gold_sub,
                if (marketOpen) "Spot Cent/Oz ${WidgetPriceTracker.arrowForDirection(directions.spotGoldCent)}" else "Spot • Last Rate"
            )
            views.setTextColor(
                R.id.widget_mcx_gold_sub,
                if (marketOpen) WidgetPriceTracker.subColorForDirection(directions.spotGoldCent) else Color.parseColor("#B0B8C4")
            )

            // Silver Cent ($) - always shows latest price
            views.setTextViewText(R.id.widget_mcx_silver_label, "SILVER CENT ($)")
            views.setTextViewText(R.id.widget_mcx_silver_price, silverCentStr)
            views.setTextColor(R.id.widget_mcx_silver_price, WidgetPriceTracker.colorForDirection(directions.spotSilverCent))
            views.setTextViewText(
                R.id.widget_mcx_silver_sub,
                if (marketOpen) "Spot Cent/Oz ${WidgetPriceTracker.arrowForDirection(directions.spotSilverCent)}" else "Spot • Last Rate"
            )
            views.setTextColor(
                R.id.widget_mcx_silver_sub,
                if (marketOpen) WidgetPriceTracker.subColorForDirection(directions.spotSilverCent) else Color.parseColor("#B0B8C4")
            )

            views.setTextViewText(R.id.widget_spot_summary, spotStr)
            views.setTextColor(
                R.id.widget_spot_summary,
                when {
                    !marketOpen -> Color.parseColor("#CBD5E1")
                    directions.spotInr == com.example.model.PriceTickDirection.UNCHANGED -> Color.parseColor("#9E9EA8")
                    else -> WidgetPriceTracker.subColorForDirection(directions.spotInr)
                }
            )
            views.setTextViewText(R.id.widget_status, statusStr)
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

            // Click refresh icon -> Immediate live rate sync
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
        }

        fun updateAllWidgets(
            context: Context,
            feed: VijayBullionFeed,
            markSynced: Boolean? = null
        ) {
            try {
                lastKnownFeed = feed
                if (markSynced == true) {
                    isLastFetchSuccessful = true
                    hasReceivedRealApiResponse = true
                } else if (markSynced == false && !hasReceivedRealApiResponse) {
                    isLastFetchSuccessful = false
                }
                val dirs = WidgetPriceTracker.updateWithFeed(
                    context = context,
                    newFeed = feed,
                    markRealApi = (markSynced == true)
                )
                lastDirections = dirs
                val appWidgetManager = AppWidgetManager.getInstance(context) ?: return
                val thisWidget = ComponentName(context, BullionAppWidgetProvider::class.java)
                val allWidgetIds = appWidgetManager.getAppWidgetIds(thisWidget)
                if (allWidgetIds != null && allWidgetIds.isNotEmpty()) {
                    for (id in allWidgetIds) {
                        try {
                            updateWidgetViews(context, appWidgetManager, id, feed, dirs)
                        } catch (_: Throwable) {}
                    }
                }
            } catch (_: Throwable) {}
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        startOneSecondWidgetTicker(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        lastKnownFeed = WidgetPriceTracker.loadLastFeed(context)
        val dirs = WidgetPriceTracker.updateWithFeed(context, lastKnownFeed)
        lastDirections = dirs
        startOneSecondWidgetTicker(context)
        for (appWidgetId in appWidgetIds) {
            updateWidgetViews(context, appWidgetManager, appWidgetId, lastKnownFeed, dirs)
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        tickerJob?.cancel()
        tickerJob = null
        WidgetLiveTickerService.stopIfNoWidgets(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        startOneSecondWidgetTicker(context)
        if (intent.action == ACTION_REFRESH_RATES) {
            scope.launch {
                try {
                    val persisted = WidgetPriceTracker.loadLastFeed(context)
                    lastKnownFeed = persisted
                    val liveFeed = withTimeoutOrNull(2500L) {
                        VijayBullionApiClient.fetchLatestBroadcast()
                    }
                    if (liveFeed != null) {
                        val validated = VijayBullionApiClient.autoCorrectAndValidateFeed(liveFeed, lastKnownFeed)
                        updateAllWidgets(context, validated, markSynced = true)
                    } else {
                        updateAllWidgets(context, lastKnownFeed, markSynced = hasReceivedRealApiResponse)
                    }
                } catch (_: Exception) {
                    updateAllWidgets(context, lastKnownFeed, markSynced = hasReceivedRealApiResponse)
                }
            }
        }
    }
}
