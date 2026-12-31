package com.example.widget

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.KrsApplication
import com.example.MainActivity
import com.example.R
import com.example.data.McxRatesRepository
import com.example.data.VijayBullionApiClient
import com.example.data.VijayBullionFeed
import com.example.util.AppCrashlyticsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps all K.R.S. Home Screen Widgets updating with real-time red/green ticks and 1-second graphs.
 *
 * Cross-OEM Android OS crash safety guarantees (Pixel OS, One UI, MIUI/HyperOS, OriginOS,
 * Funtouch OS, OxygenOS, ColorOS, Realme UI, Nothing OS, AOSP — Android 9 through 16):
 * - NEVER invokes startForegroundService() from background AppWidgetProvider broadcasts.
 * - Uses monochrome vector small icon (ic_bullion_notification) for the foreground notification.
 * - Handles Android 15+ dataSync FGS onTimeout() cleanly without RemoteServiceException.
 * - If startForeground() throws on any OEM skin, immediately calls stopSelf().
 * - Coordinates ONE shared ticker loop across all 4 widget providers to eliminate duplicate HTTP/UI churn.
 */
class WidgetLiveTickerService : Service() {

    companion object {
        private const val CHANNEL_ID = "krs_widget_live_ticker"
        private const val NOTIFICATION_ID = 4901

        @Volatile
        var isRunning: Boolean = false
            internal set

        @Volatile
        internal var lastFgsStartAttemptRejected: Boolean = false
            private set

        private val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile
        private var sharedTickerJob: Job? = null

        @Volatile
        private var lastOffHoursMcxMs: Long = 0L

        @Volatile
        private var lastObservedScheduledOpenInWidget: Boolean? = null

        fun ensureRunning(
            context: Context,
            fromForeground: Boolean = KrsApplication.isAppInForeground
        ): Boolean {
            if (isRunning) return true
            val appCtx = context.applicationContext
            if (!WidgetPriceTracker.hasActiveWidgetsCached(appCtx)) return false

            // On Android 8+ / 12+ across all OEMs (Pixel OS, One UI, MIUI/HyperOS, OriginOS, Funtouch OS,
            // OxygenOS, ColorOS), calling startForegroundService() from background widget broadcasts is restricted.
            if (!fromForeground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                lastFgsStartAttemptRejected = true
                return false
            }

            return try {
                lastFgsStartAttemptRejected = false
                val intent = Intent(appCtx, WidgetLiveTickerService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(appCtx, intent)
                } else {
                    appCtx.startService(intent)
                }
                true
            } catch (t: Throwable) {
                lastFgsStartAttemptRejected = true
                AppCrashlyticsManager.recordException(t, "WidgetLiveTickerService.ensureRunning")
                false
            }
        }

        fun startSharedWidgetTicker(
            context: Context,
            fromForeground: Boolean = KrsApplication.isAppInForeground
        ) {
            val appCtx = context.applicationContext
            if (fromForeground) {
                ensureRunning(appCtx, fromForeground = true)
            }
            if (sharedTickerJob?.isActive == true) return
            synchronized(this) {
                if (sharedTickerJob?.isActive == true) return
                sharedTickerJob = coordinatorScope.launch {
                    runSharedTickerLoop(appCtx)
                }
            }
        }

        fun stopSharedTickerIfNoWidgets(context: Context) {
            val appCtx = context.applicationContext
            if (!WidgetPriceTracker.hasActiveWidgetsCached(appCtx, forceRefresh = true)) {
                sharedTickerJob?.cancel()
                sharedTickerJob = null
                stopIfNoWidgets(appCtx)
            }
        }

        fun stopIfNoWidgets(context: Context) {
            val appCtx = context.applicationContext
            if (!WidgetPriceTracker.hasActiveWidgetsCached(appCtx, forceRefresh = true)) {
                runCatching {
                    appCtx.stopService(Intent(appCtx, WidgetLiveTickerService::class.java))
                }
            }
        }

        internal fun stopSharedTickerForTesting() {
            sharedTickerJob?.cancel()
            sharedTickerJob = null
            isRunning = false
        }

        internal suspend fun pollOnceAndBroadcastWidgets(
            appCtx: Context,
            forceManual: Boolean = false
        ) {
            val cycleStartMs = System.currentTimeMillis()
            val cal = McxRatesRepository.getIstCalendar()
            val isLiveWindow = McxRatesRepository.isMcxMarketOpenForCalendar(cal)
            val lastKnown = WidgetPriceTracker.loadLastFeed(appCtx)
            val shouldPollMcx = true

            var currentFeed: VijayBullionFeed = lastKnown
            var synced = false

            if (shouldPollMcx) {
                if (!isLiveWindow) lastOffHoursMcxMs = cycleStartMs
                val rawFeed = withTimeoutOrNull(2600L) {
                    VijayBullionApiClient.fetchLatestBroadcast(isMarketOpen = isLiveWindow)
                }
                if (rawFeed != null) {
                    val effectiveRaw = if (!isLiveWindow && rawFeed.priceSource.contains("Extended", ignoreCase = true)) {
                        rawFeed.copy(isOfflineFeedActive = true)
                    } else {
                        rawFeed
                    }
                    currentFeed = VijayBullionApiClient.autoCorrectAndValidateFeed(
                        effectiveRaw,
                        lastKnown
                    )
                    synced = true
                    VijayBullionApiClient.buildIndicativeRatesFromFeed(currentFeed)?.let { ind ->
                        WidgetPriceTracker.saveIndicativeRates(appCtx, ind)
                    }
                }
            }

            val markSynced: Boolean? = when {
                synced -> {
                    WidgetPriceTracker.recordValidSync(appCtx, cycleStartMs)
                    true
                }
                shouldPollMcx -> {
                    WidgetPriceTracker.recordSyncFailure(appCtx)
                    false
                }
                else -> null
            }

            val feedToRender = if (synced) currentFeed else lastKnown
            runCatching {
                val prevWidgetOpen = lastObservedScheduledOpenInWidget
                lastObservedScheduledOpenInWidget = isLiveWindow
                val firedTransition = if (prevWidgetOpen != null && prevWidgetOpen != isLiveWindow) {
                    com.example.util.MarketSessionAlertScheduler.onLiveMarketTransition(
                        context = appCtx,
                        previouslyScheduledOpen = prevWidgetOpen,
                        currentlyScheduledOpen = isLiveWindow,
                        nowIst = cal,
                        goldRate10g = feedToRender.goldBarRate10g,
                        silverRate1kg = feedToRender.silverBarRate1kg
                    )
                } else false
                if (!firedTransition) {
                    com.example.util.MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(
                        context = appCtx,
                        nowIst = cal,
                        goldRate10g = feedToRender.goldBarRate10g,
                        silverRate1kg = feedToRender.silverBarRate1kg
                    )
                }
            }
            // Record ticks / update directions ONCE for this cycle before pushing views
            val dirs = WidgetPriceTracker.updateWithFeed(
                context = appCtx,
                newFeed = feedToRender,
                markRealApi = (markSynced == true)
            )
            var verifiedFeed = feedToRender
            runCatching {
                val sessionKey = WidgetPriceTracker.getTradingSessionDateKey(cal)
                val monitorResult = com.example.data.AiPriceMonitor.verifyTick(
                    feed = feedToRender,
                    sessionDateKey = sessionKey,
                    sessionOpens = WidgetPriceTracker.loadSessionOpenPrices(appCtx),
                    baselines = WidgetPriceTracker.loadSessionBaselines(appCtx),
                    dailyHighLow = WidgetPriceTracker.loadDailyCommodityHighLow(appCtx, sessionKey),
                    isMarketOpen = isLiveWindow,
                    lastValidSyncMs = WidgetPriceTracker.getLastValidSyncMs(appCtx),
                    context = appCtx,
                    allowCloudAudit = false
                )
                if (monitorResult.didAutoFix) {
                    verifiedFeed = monitorResult.healedFeed
                }
            }
            BullionAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, verifiedFeed, dirs, markSynced)
            SilverAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, verifiedFeed, dirs, markSynced)
            GoldGraphAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, verifiedFeed, dirs, markSynced)
            SilverGraphAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, verifiedFeed, dirs, markSynced)
        }

        private suspend fun runSharedTickerLoop(appCtx: Context) {
            while (coordinatorScope.isActive) {
                val cycleStartMs = System.currentTimeMillis()
                if (isRunning || !WidgetPriceTracker.hasActiveWidgetsCached(appCtx)) {
                    delay(if (isRunning) 1_000L else 4_000L)
                    continue
                }
                if (WidgetPriceTracker.shouldBackgroundServicePoll()) {
                    try {
                        pollOnceAndBroadcastWidgets(appCtx, forceManual = false)
                    } catch (t: Throwable) {
                        WidgetPriceTracker.recordSyncFailure(appCtx)
                        AppCrashlyticsManager.recordException(t, "WidgetTicker.loop")
                    }
                }
                val elapsed = System.currentTimeMillis() - cycleStartMs
                val targetDelay = 1_000L
                val sleepMs = (targetDelay - elapsed).coerceIn(200L, targetDelay)
                delay(sleepMs)
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tickerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!promoteToForeground()) {
            isRunning = false
            stopSelf()
            return
        }
        isRunning = true
        startTickerLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!WidgetPriceTracker.hasActiveWidgetsCached(applicationContext)) {
            isRunning = false
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!promoteToForeground()) {
            isRunning = false
            stopSelf(startId)
            return START_NOT_STICKY
        }
        isRunning = true
        if (tickerJob?.isActive != true) {
            startTickerLoop()
        }
        return START_NOT_STICKY
    }

    internal fun buildForegroundNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Live Widget 1s Price Ticker",
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    description = "Streams real-time 1-second Gold, Silver & Cent rates to pinned home screen widgets"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(channel)
            }
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bullion_notification)
            .setContentTitle("K.R.S. Live 1s Widget Sync")
            .setContentText("Updating MCX, Physical & Spot Cent widgets every second")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .build()
    }

    private fun promoteToForeground(): Boolean {
        return try {
            val notification = buildForegroundNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (t: Throwable) {
            AppCrashlyticsManager.recordException(t, "WidgetLiveTickerService.promoteToForeground")
            false
        }
    }

    private fun startTickerLoop() {
        tickerJob?.cancel()
        tickerJob = serviceScope.launch {
            while (isActive) {
                val cycleStartMs = System.currentTimeMillis()
                if (!WidgetPriceTracker.hasActiveWidgetsCached(this@WidgetLiveTickerService)) {
                    stopSelf()
                    break
                }
                if (WidgetPriceTracker.shouldBackgroundServicePoll()) {
                    try {
                        pollOnceAndBroadcastWidgets(this@WidgetLiveTickerService, forceManual = false)
                    } catch (_: Throwable) {
                        WidgetPriceTracker.recordSyncFailure(this@WidgetLiveTickerService)
                    }
                }
                val elapsed = System.currentTimeMillis() - cycleStartMs
                val targetDelay = 1_000L
                val sleepMs = (targetDelay - elapsed).coerceIn(200L, targetDelay)
                delay(sleepMs)
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Required on Android 15+ (API 35+) across Pixel OS, One UI 7, HyperOS 2, OriginOS 5,
        // Funtouch OS 15, and OxygenOS 15 for FOREGROUND_SERVICE_TYPE_DATA_SYNC 6-hour limit
        isRunning = false
        tickerJob?.cancel()
        runCatching { stopSelf(startId) }
    }

    override fun onDestroy() {
        isRunning = false
        tickerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }
}
