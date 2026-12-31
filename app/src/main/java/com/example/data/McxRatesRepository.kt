package com.example.data

import android.content.Context
import android.os.Build
import com.example.data.repository.AdminCloudDatabaseRepository
import com.example.model.*
import com.example.util.NotificationHelper
import com.example.widget.BullionAppWidgetProvider
import com.example.widget.GoldGraphAppWidgetProvider
import com.example.widget.SilverAppWidgetProvider
import com.example.widget.SilverGraphAppWidgetProvider
import com.example.widget.WidgetPriceTracker
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class ActivePriceAlert(
    val id: String = java.util.UUID.randomUUID().toString(),
    val contractId: String,
    val contractSymbol: String = "",
    val targetPrice: Double,
    val isAbove: Boolean,
    var isTriggered: Boolean = false,
    val isBuyTarget: Boolean = !isAbove,
    val createdAt: Long = System.currentTimeMillis(),
    var triggeredAt: Long? = null
)

class McxRatesRepository(private val context: Context? = null) {

    companion object {
        private val istTimeSecondsFormatTL = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat =
                SimpleDateFormat("hh:mm:ss a 'IST'", Locale.ENGLISH).apply {
                    timeZone = TimeZone.getTimeZone("Asia/Kolkata")
                }
        }

        fun getIstCalendar(): Calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))

        /**
         * Market opens Mon-Fri from 09:00 AM (540 mins) through 11:59:59 PM (1439 mins) IST
         * and closes strictly at 12:00 AM IST midnight.
         */
        fun isMcxMarketOpenForCalendar(cal: Calendar): Boolean {
            val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            val minute = cal.get(Calendar.MINUTE)
            val isWeekday = dayOfWeek in Calendar.MONDAY..Calendar.FRIDAY
            val currentMinutesOfDay = hour * 60 + minute
            return isWeekday && (currentMinutesOfDay in 540..1439)
        }

        fun getMarketReopenNote(
            cal: Calendar = getIstCalendar(),
            serverExplicitlyClosed: Boolean = false
        ): String {
            val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            val minute = cal.get(Calendar.MINUTE)
            val currentMinutesOfDay = hour * 60 + minute
            val isWeekday = dayOfWeek in Calendar.MONDAY..Calendar.FRIDAY

            return when {
                dayOfWeek == Calendar.SATURDAY -> {
                    val minsUntilOpen = ((24 * 60 - currentMinutesOfDay) + 24 * 60 + 540).coerceAtLeast(1)
                    val d = minsUntilOpen / (24 * 60)
                    val h = (minsUntilOpen % (24 * 60)) / 60
                    val m = minsUntilOpen % 60
                    "Weekend Closure • Reopens Monday at 09:00 AM IST (in ${d}d ${h}h ${m}m)"
                }
                dayOfWeek == Calendar.SUNDAY -> {
                    val minsUntilOpen = ((24 * 60 - currentMinutesOfDay) + 540).coerceAtLeast(1)
                    val h = minsUntilOpen / 60
                    val m = minsUntilOpen % 60
                    "Weekend Closure • Reopens Monday at 09:00 AM IST (in ${h}h ${m}m)"
                }
                isWeekday && currentMinutesOfDay < 540 -> {
                    val minsUntilOpen = (540 - currentMinutesOfDay).coerceAtLeast(1)
                    val h = minsUntilOpen / 60
                    val m = minsUntilOpen % 60
                    "Closed at 12:00 AM IST • Reopens Today at 09:00 AM IST (in ${h}h ${m}m)"
                }
                serverExplicitlyClosed -> {
                    if (dayOfWeek == Calendar.FRIDAY) {
                        "Market Closed • Reopens Monday at 09:00 AM IST"
                    } else {
                        "Market Closed • Reopens Tomorrow at 09:00 AM IST"
                    }
                }
                else -> "Closed at 12:00 AM IST • Reopens at 09:00 AM IST"
            }
        }

        fun getCompactReopenLabel(
            cal: Calendar = getIstCalendar(),
            serverExplicitlyClosed: Boolean = false
        ): String {
            val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
            val currentMinutesOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val isWeekday = dayOfWeek in Calendar.MONDAY..Calendar.FRIDAY
            return when {
                dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY -> "Reopens Mon 9:00 AM"
                isWeekday && currentMinutesOfDay < 540 -> "Reopens Today 9:00 AM"
                serverExplicitlyClosed && dayOfWeek == Calendar.FRIDAY -> "Reopens Mon 9:00 AM"
                else -> "Reopens Next 9:00 AM"
            }
        }

        data class WidgetMarketStatusInfo(
            val isOpen: Boolean,
            val badgeText: String,
            val nextTransitionShort: String,
            val compactStatusLine: String,
            val mode: MarketStatusMode = if (isOpen) MarketStatusMode.LIVE_MARKET else MarketStatusMode.MARKET_CLOSED
        )

        /**
         * Resolves dynamic bi-monthly MCX expiry contract label in IST for 35+ years ahead:
         * - Gold cycles: Feb, Apr, Jun, Aug, Oct, Dec (5th of month)
         * - Silver cycles: Mar, May, Jul, Sep, Dec (5th of month)
         */
        fun resolveDynamicMcxExpiryLabel(
            isSilver: Boolean,
            cal: Calendar = getIstCalendar()
        ): String {
            val cycles = if (isSilver) {
                intArrayOf(Calendar.MARCH, Calendar.MAY, Calendar.JULY, Calendar.SEPTEMBER, Calendar.DECEMBER)
            } else {
                intArrayOf(Calendar.FEBRUARY, Calendar.APRIL, Calendar.JUNE, Calendar.AUGUST, Calendar.OCTOBER, Calendar.DECEMBER)
            }
            val monthNames = arrayOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
            val curYear = cal.get(Calendar.YEAR)
            val curMonth = cal.get(Calendar.MONTH)
            val curDay = cal.get(Calendar.DAY_OF_MONTH)

            for (m in cycles) {
                if (m > curMonth || (m == curMonth && curDay <= 5)) {
                    return "05 ${monthNames[m]} $curYear"
                }
            }
            val nextYear = curYear + 1
            return "05 ${monthNames[cycles.first()]} $nextYear"
        }

        /**
         * Resolves automatic market states for app & home screen widgets:
         * 1) LIVE MARKET (Mon-Fri 09:00 AM - 11:59:59 PM IST with fresh feed)
         * 2) MARKET CLOSED (Weekends Sat/Sun IST, weekday overnight, or server desk closed)
         * 3) DATA DELAYED (Provider unavailable or feed stale during active weekday session)
         */
        fun getWidgetMarketStatusInfo(
            cal: Calendar = getIstCalendar(),
            serverExplicitlyClosed: Boolean = false,
            lastValidSyncMs: Long = 0L,
            nowMs: Long = cal.timeInMillis,
            isLastFetchFailed: Boolean = false,
            delayThresholdMs: Long = 45_000L
        ): WidgetMarketStatusInfo {
            val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
            val currentMinutesOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val isWeekday = dayOfWeek in Calendar.MONDAY..Calendar.FRIDAY
            val isWeekend = dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY
            val isScheduledOpen = isMcxMarketOpenForCalendar(cal) && !serverExplicitlyClosed

            val isStale = lastValidSyncMs > 0L && (nowMs - lastValidSyncMs) > delayThresholdMs
            val isDelayed = isScheduledOpen && (isStale || (isLastFetchFailed && (lastValidSyncMs == 0L || (nowMs - lastValidSyncMs) >= 20_000L)))

            if (isDelayed) {
                return WidgetMarketStatusInfo(
                    isOpen = false,
                    badgeText = MarketStatusMode.DATA_DELAYED.label,
                    nextTransitionShort = "Retrying Feed • Closes 12:00 AM",
                    compactStatusLine = "Data Delayed • Holding Last Valid Price",
                    mode = MarketStatusMode.DATA_DELAYED
                )
            }

            if (isWeekend) {
                return WidgetMarketStatusInfo(
                    isOpen = false,
                    badgeText = MarketStatusMode.MARKET_CLOSED.label,
                    nextTransitionShort = "Opens Mon 9:00 AM",
                    compactStatusLine = "Market Closed • Opens Mon 9:00 AM",
                    mode = MarketStatusMode.MARKET_CLOSED
                )
            }

            if (isScheduledOpen) {
                val minsToClose = (1440 - currentMinutesOfDay).coerceAtLeast(1)
                val h = minsToClose / 60
                val m = minsToClose % 60
                val countdown = if (h > 0) "${h}h ${m}m" else "${m}m"
                return WidgetMarketStatusInfo(
                    isOpen = true,
                    badgeText = MarketStatusMode.LIVE_MARKET.label,
                    nextTransitionShort = "Closes 12:00 AM ($countdown)",
                    compactStatusLine = "Live Market • Closes 12:00 AM",
                    mode = MarketStatusMode.LIVE_MARKET
                )
            }

            return when {
                isWeekday && currentMinutesOfDay < 540 -> {
                    val minsToOpen = (540 - currentMinutesOfDay).coerceAtLeast(1)
                    val h = minsToOpen / 60
                    val m = minsToOpen % 60
                    val countdown = if (h > 0) "${h}h ${m}m" else "${m}m"
                    WidgetMarketStatusInfo(
                        isOpen = false,
                        badgeText = MarketStatusMode.MARKET_CLOSED.label,
                        nextTransitionShort = "Opens 9:00 AM ($countdown)",
                        compactStatusLine = "Market Closed • Opens Today 9:00 AM",
                        mode = MarketStatusMode.MARKET_CLOSED
                    )
                }
                serverExplicitlyClosed && dayOfWeek == Calendar.FRIDAY -> WidgetMarketStatusInfo(
                    isOpen = false,
                    badgeText = MarketStatusMode.MARKET_CLOSED.label,
                    nextTransitionShort = "Opens Mon 9:00 AM",
                    compactStatusLine = "Market Closed • Opens Mon 9:00 AM",
                    mode = MarketStatusMode.MARKET_CLOSED
                )
                else -> WidgetMarketStatusInfo(
                    isOpen = false,
                    badgeText = MarketStatusMode.MARKET_CLOSED.label,
                    nextTransitionShort = "Opens 9:00 AM",
                    compactStatusLine = "Market Closed • Opens Tomorrow 9:00 AM",
                    mode = MarketStatusMode.MARKET_CLOSED
                )
            }
        }
    }

    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _contracts = MutableStateFlow<List<CommodityContract>>(emptyList())
    val contracts: StateFlow<List<CommodityContract>> = _contracts.asStateFlow()

    private val _activeVijayFeed = MutableStateFlow(VijayBullionFeed())
    val activeVijayFeed: StateFlow<VijayBullionFeed> = _activeVijayFeed.asStateFlow()

    private val _historyMap = MutableStateFlow<Map<String, List<PricePoint>>>(emptyMap())
    val historyMap: StateFlow<Map<String, List<PricePoint>>> = _historyMap.asStateFlow()

    private val _orderBook = MutableStateFlow<List<OrderBookEntry>>(emptyList())
    val orderBook: StateFlow<List<OrderBookEntry>> = _orderBook.asStateFlow()

    private val _cityRates = MutableStateFlow<List<BullionCityRate>>(emptyList())
    val cityRates: StateFlow<List<BullionCityRate>> = _cityRates.asStateFlow()

    private val _isMarketOpen = MutableStateFlow(false)
    val isMarketOpen: StateFlow<Boolean> = _isMarketOpen.asStateFlow()

    private val _isPhysicalBullionOpen = MutableStateFlow(false)
    val isPhysicalBullionOpen: StateFlow<Boolean> = _isPhysicalBullionOpen.asStateFlow()

    private val _marketStatusMode = MutableStateFlow(MarketStatusMode.MARKET_CLOSED)
    val marketStatusMode: StateFlow<MarketStatusMode> = _marketStatusMode.asStateFlow()

    private val _indicativeRates = MutableStateFlow<IndicativeInrRates?>(null)
    val indicativeRates: StateFlow<IndicativeInrRates?> = _indicativeRates.asStateFlow()

    private val _lastValidSyncMs = MutableStateFlow(0L)
    val lastValidSyncMs: StateFlow<Long> = _lastValidSyncMs.asStateFlow()

    private val _marketStatusText = MutableStateFlow("Initializing MCX & Bullion Feed...")
    val marketStatusText: StateFlow<String> = _marketStatusText.asStateFlow()

    private val _liveIstClock = MutableStateFlow("Live IST")
    val liveIstClock: StateFlow<String> = _liveIstClock.asStateFlow()

    private val _marketSessionDetail = MutableStateFlow("Session: 09:00 AM - 12:00 AM IST")
    val marketSessionDetail: StateFlow<String> = _marketSessionDetail.asStateFlow()

    private val alertPrefs = try {
        context?.getSharedPreferences("krs_price_alerts_prefs", Context.MODE_PRIVATE)
    } catch (_: Throwable) {
        null
    }
    private val _priceAlerts = MutableStateFlow<List<ActivePriceAlert>>(emptyList())
    val priceAlerts: StateFlow<List<ActivePriceAlert>> = _priceAlerts.asStateFlow()

    // Track ONLY verified real API price movements (starts at 0L so closed market is never marked open at startup)
    @Volatile
    private var lastPriceMovementTimestampMs: Long = 0L

    @Volatile
    private var consecutivePriceChanges: Int = 0

    @Volatile
    private var consecutiveFetchFailures: Int = 0

    @Volatile
    private var lastObservedScheduledMarketOpen: Boolean? = null

    @Volatile
    private var isLastFetchFailed: Boolean = false

    @Volatile
    private var hasReceivedRealApiResponse: Boolean = false

    private val historyLock = Any()

    @Volatile
    private var lastChartSnapshotMs: Long = 0L

    @Volatile
    private var lastChartPriceSignature: String = ""

    @Volatile
    private var lastContractsFeed: VijayBullionFeed? = null

    @Volatile
    private var lastContractsSessionKey: String = ""

    @Volatile
    private var lastContractsFetchFailed: Boolean? = null

    @Volatile
    private var lastContractsMetaSignature: String = ""

    private fun buildTrackerMetaSignature(ctx: Context?, sessionKey: String): String {
        if (ctx == null) return ""
        val opens = WidgetPriceTracker.loadSessionOpenPrices(ctx)
        val baselines = WidgetPriceTracker.loadSessionBaselines(ctx)
        val hl = WidgetPriceTracker.loadDailyCommodityHighLow(ctx, sessionKey)
        return "${opens.sessionDateKey}|${opens.openRecordedAtMs}|${opens.gold999}|${opens.silver1kg}|${opens.mcxGold}|${opens.mcxSilver}|${opens.spotGoldCent}|${opens.spotSilverCent}|${opens.spotInr}|" +
            "${baselines.sessionDateKey}|${baselines.gold999}|${baselines.silver1kg}|${baselines.mcxGold}|${baselines.mcxSilver}|${baselines.spotGoldCent}|${baselines.spotSilverCent}|${baselines.spotInr}|" +
            "${hl.sessionDateKey}|${hl.gold999High}|${hl.gold999Low}|${hl.silver1kgHigh}|${hl.silver1kgLow}|${hl.mcxGoldHigh}|${hl.mcxGoldLow}|${hl.mcxSilverHigh}|${hl.mcxSilverLow}|${hl.spotGoldHigh}|${hl.spotGoldLow}|${hl.spotSilverHigh}|${hl.spotSilverLow}|${hl.spotInrHigh}|${hl.spotInrLow}"
    }

    private fun hasSameQuoteValues(a: VijayBullionFeed?, b: VijayBullionFeed): Boolean {
        if (a == null) return false
        return a.goldBarRate10g == b.goldBarRate10g &&
            a.goldBarBuy10g == b.goldBarBuy10g &&
            a.goldBarHigh10g == b.goldBarHigh10g &&
            a.goldBarLow10g == b.goldBarLow10g &&
            a.silverBarRate1kg == b.silverBarRate1kg &&
            a.silverBarBuy1kg == b.silverBarBuy1kg &&
            a.silverBarHigh1kg == b.silverBarHigh1kg &&
            a.silverBarLow1kg == b.silverBarLow1kg &&
            a.mcxGoldBid == b.mcxGoldBid &&
            a.mcxGoldAsk == b.mcxGoldAsk &&
            a.mcxGoldLtp == b.mcxGoldLtp &&
            a.mcxGoldHigh == b.mcxGoldHigh &&
            a.mcxGoldLow == b.mcxGoldLow &&
            a.mcxSilverBid == b.mcxSilverBid &&
            a.mcxSilverAsk == b.mcxSilverAsk &&
            a.mcxSilverLtp == b.mcxSilverLtp &&
            a.mcxSilverHigh == b.mcxSilverHigh &&
            a.mcxSilverLow == b.mcxSilverLow &&
            a.spotGoldBid == b.spotGoldBid &&
            a.spotGoldAsk == b.spotGoldAsk &&
            a.spotGoldHigh == b.spotGoldHigh &&
            a.spotGoldLow == b.spotGoldLow &&
            a.spotSilverBid == b.spotSilverBid &&
            a.spotSilverAsk == b.spotSilverAsk &&
            a.spotSilverHigh == b.spotSilverHigh &&
            a.spotSilverLow == b.spotSilverLow &&
            a.spotInrBid == b.spotInrBid &&
            a.spotInrAsk == b.spotInrAsk &&
            a.spotInrHigh == b.spotInrHigh &&
            a.spotInrLow == b.spotInrLow &&
            a.isBroadcastOpen == b.isBroadcastOpen &&
            a.hasPhysicalBullionQuotes == b.hasPhysicalBullionQuotes &&
            a.isServerExplicitlyClosed == b.isServerExplicitlyClosed &&
            a.isOfflineFeedActive == b.isOfflineFeedActive &&
            a.hasPrimaryLiveGold == b.hasPrimaryLiveGold &&
            a.hasPrimaryLiveSilver == b.hasPrimaryLiveSilver &&
            a.priceSource == b.priceSource
    }

    private fun hasSameIndicativeValues(a: IndicativeInrRates?, b: IndicativeInrRates): Boolean {
        if (a == null) return false
        return a.xauUsd == b.xauUsd &&
            a.xagUsd == b.xagUsd &&
            a.usdInr == b.usdInr &&
            a.xauAsk == b.xauAsk &&
            a.xagAsk == b.xagAsk &&
            a.usdInrAsk == b.usdInrAsk &&
            a.xauHigh == b.xauHigh &&
            a.xauLow == b.xauLow &&
            a.xagHigh == b.xagHigh &&
            a.xagLow == b.xagLow &&
            a.indicativeGold10gInr == b.indicativeGold10gInr &&
            a.indicativeSilver1kgInr == b.indicativeSilver1kgInr &&
            a.mcxGoldLast == b.mcxGoldLast &&
            a.mcxSilverLast == b.mcxSilverLast &&
            a.sourceLabel == b.sourceLabel
    }

    @Volatile
    private var lastPrimarySpotSignature: String = ""

    @Volatile
    private var lastPrimarySpotChangedAtMs: Long = 0L

    @Volatile
    private var activeDailyHighLow: com.example.widget.DailyCommodityHighLow? = null

    @Volatile
    private var latestPrimaryIndianFeed: VijayBullionFeed? = null

    @Volatile
    private var lastCityGoldRate: Double = Double.NaN

    @Volatile
    private var lastCitySilverRate: Double = Double.NaN

    @Volatile
    private var lastOrderBookBid: Double = Double.NaN

    @Volatile
    private var lastOrderBookAsk: Double = Double.NaN

    @Volatile
    private var cachedExpirySessionKey: String = ""

    @Volatile
    private var cachedGoldExpiry: String = ""

    @Volatile
    private var cachedSilverExpiry: String = ""

    private val cloudSessionRepo: AdminCloudDatabaseRepository? by lazy {
        val ctx = context
        if (ctx == null || isRunningUnderRobolectric()) null
        else runCatching { AdminCloudDatabaseRepository(ctx) }.getOrNull()
    }

    private var dailySessionObserverJob: Job? = null

    @Volatile
    private var observedSessionDateKey: String = ""

    @Volatile
    private var lastDailySessionSyncWriteMs: Long = 0L

    @Volatile
    private var lastSyncedSessionSnapshot: com.example.widget.SharedDailySession? = null

    private fun isRunningUnderRobolectric(): Boolean {
        return Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    }

    private fun ensureDailySessionObserver(sessionDateKey: String) {
        val appCtx = context ?: return
        if (sessionDateKey.isBlank() || isRunningUnderRobolectric()) return
        if (observedSessionDateKey == sessionDateKey && dailySessionObserverJob?.isActive == true) return
        val repo = cloudSessionRepo ?: return
        observedSessionDateKey = sessionDateKey
        dailySessionObserverJob?.cancel()
        dailySessionObserverJob = repositoryScope.launch {
            try {
                repo.observeDailySession(sessionDateKey).collect { shared ->
                    if (shared == null) return@collect
                    val changed = WidgetPriceTracker.applySharedDailySession(
                        context = appCtx,
                        shared = shared,
                        currentFeed = _activeVijayFeed.value
                    )
                    if (changed) {
                        activeDailyHighLow = WidgetPriceTracker.loadDailyCommodityHighLow(appCtx, sessionDateKey)
                        val feedNow = _activeVijayFeed.value
                        updateContractsFromFeed(feedNow, isInitial = false)
                        if (WidgetPriceTracker.hasActiveWidgetsCached(appCtx)) {
                            val dirs = WidgetPriceTracker.getCachedDirections(appCtx)
                            val synced = hasReceivedRealApiResponse && !isLastFetchFailed
                            runCatching { BullionAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, feedNow, dirs, synced) }
                            runCatching { SilverAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, feedNow, dirs, synced) }
                            runCatching { GoldGraphAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, feedNow, dirs, synced) }
                            runCatching { SilverGraphAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, feedNow, dirs, synced) }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Keep live feed uninterrupted if rules are not yet deployed or offline
            }
        }
    }

    private fun maybeSyncDailySessionToCloud(sessionDateKey: String) {
        val appCtx = context ?: return
        if (!hasReceivedRealApiResponse || isRunningUnderRobolectric()) return
        val repo = cloudSessionRepo ?: return
        val snapshot = WidgetPriceTracker.buildSharedDailySession(appCtx, sessionDateKey) ?: return
        val nowMs = System.currentTimeMillis()
        val prev = lastSyncedSessionSnapshot
        val unchanged = prev != null &&
            prev.sessionDateKey == snapshot.sessionDateKey &&
            prev.opens == snapshot.opens &&
            prev.prevCloses == snapshot.prevCloses &&
            prev.highLow == snapshot.highLow
        val minIntervalMs = if (unchanged) 300_000L else 30_000L
        if (lastDailySessionSyncWriteMs > 0L && (nowMs - lastDailySessionSyncWriteMs) < minIntervalMs) {
            return
        }
        lastDailySessionSyncWriteMs = nowMs
        lastSyncedSessionSnapshot = snapshot
        repositoryScope.launch {
            runCatching {
                repo.syncDailySession(snapshot)
            }
        }
    }

    suspend fun applyAdminOpeningPricesOverride(
        gold999Open: Double? = null,
        silver1kgOpen: Double? = null,
        mcxGoldOpen: Double? = null,
        mcxSilverOpen: Double? = null
    ): Result<Unit> {
        val appCtx = context ?: return Result.failure(IllegalStateException("App context unavailable"))
        val sessionDateKey = WidgetPriceTracker.getTradingSessionDateKey()
        val session = WidgetPriceTracker.overrideSessionOpenPrices(
            context = appCtx,
            gold999Open = gold999Open,
            silver1kgOpen = silver1kgOpen,
            mcxGoldOpen = mcxGoldOpen,
            mcxSilverOpen = mcxSilverOpen,
            sessionDateKey = sessionDateKey
        )
        activeDailyHighLow = WidgetPriceTracker.loadDailyCommodityHighLow(appCtx, session.sessionDateKey)
        val feedNow = _activeVijayFeed.value
        updateContractsFromFeed(feedNow, isInitial = false)
        lastSyncedSessionSnapshot = session
        lastDailySessionSyncWriteMs = System.currentTimeMillis()
        if (WidgetPriceTracker.hasActiveWidgetsCached(appCtx)) {
            val dirs = WidgetPriceTracker.getCachedDirections(appCtx)
            val synced = hasReceivedRealApiResponse && !isLastFetchFailed
            runCatching { BullionAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, feedNow, dirs, synced) }
            runCatching { SilverAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, feedNow, dirs, synced) }
            runCatching { GoldGraphAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, feedNow, dirs, synced) }
            runCatching { SilverGraphAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, feedNow, dirs, synced) }
        }
        val repo = cloudSessionRepo ?: return Result.success(Unit)
        return repo.syncDailySession(session, forceAdminOverride = true)
    }

    init {
        // Hydrate exact lastly-updated prices quickly while offloading heavier JSON/history/alerts disk I/O to IO thread
        val initialFeed = if (context != null) {
            WidgetPriceTracker.loadLastFeed(context)
        } else {
            VijayBullionFeed()
        }
        _activeVijayFeed.value = initialFeed
        updateMarketStatus(initialFeed)
        updateContractsFromFeed(initialFeed, isInitial = true)
        generateCityRates(initialFeed)
        generateOrderBook(initialFeed)

        // Start dedicated 1-second clock & market status heartbeat (never stalls on network latency)
        startOneSecondClockAndStatusLoop()
        // Hydrate disk state sequentially before tick #1 so saved history/opens never race live polling
        repositoryScope.launch {
            hydrateInitialDiskState()
            startOneSecondFeedLoop()
        }
    }

    private fun hydrateInitialDiskState() {
        val appCtx = context ?: return
        hasReceivedRealApiResponse = WidgetPriceTracker.hasReceivedRealResponse(appCtx)
        _lastValidSyncMs.value = WidgetPriceTracker.getLastValidSyncMs(appCtx)
        _indicativeRates.value = WidgetPriceTracker.loadIndicativeRates(appCtx)
        val savedGoldHist = WidgetPriceTracker.loadGraphHistory(appCtx, "gold_999")
        val savedSilverHist = WidgetPriceTracker.loadGraphHistory(appCtx, "silver_1kg")
        if (savedGoldHist.isNotEmpty() || savedSilverHist.isNotEmpty()) {
            synchronized(historyLock) {
                val merged = _historyMap.value.toMutableMap()
                if (savedGoldHist.isNotEmpty()) {
                    val lastSavedTs = savedGoldHist.last().timestamp
                    val liveGold = merged["gold_999"].orEmpty().filter { it.timestamp > lastSavedTs }
                    merged["gold_999"] = (savedGoldHist + liveGold).takeLast(120)
                }
                if (savedSilverHist.isNotEmpty()) {
                    val lastSavedTs = savedSilverHist.last().timestamp
                    val liveSilver = merged["silver_1kg"].orEmpty().filter { it.timestamp > lastSavedTs }
                    merged["silver_1kg"] = (savedSilverHist + liveSilver).takeLast(120)
                }
                _historyMap.value = merged
            }
        }
        loadSavedAlerts()
        syncFromTrackerNow()
    }

    /**
     * Synchronizes repository StateFlows immediately with any newer rates/opens/High-Low recorded
     * by the background widget ticker or cloud daily-session sync when the app returns to foreground.
     */
    fun syncFromTrackerNow() {
        val appCtx = context ?: return
        runCatching {
            val sessionKey = WidgetPriceTracker.getTradingSessionDateKey()
            if (WidgetPriceTracker.hasReceivedRealResponse(appCtx)) {
                hasReceivedRealApiResponse = true
            }
            val trackerSyncMs = WidgetPriceTracker.getLastValidSyncMs(appCtx)
            if (trackerSyncMs > _lastValidSyncMs.value) {
                _lastValidSyncMs.value = trackerSyncMs
            }
            val latestTrackerFeed = WidgetPriceTracker.loadLastFeed(appCtx)
            val currentFeed = _activeVijayFeed.value
            val trackerMetaSig = buildTrackerMetaSignature(appCtx, sessionKey)
            val feedChanged = !hasSameQuoteValues(currentFeed, latestTrackerFeed)
            val metaChanged = trackerMetaSig != lastContractsMetaSignature || sessionKey != lastContractsSessionKey
            if (feedChanged || metaChanged || _contracts.value.isEmpty()) {
                val effectiveFeed = if (feedChanged && (!VijayBullionApiClient.isColdDefaultFeed(latestTrackerFeed) || VijayBullionApiClient.isColdDefaultFeed(currentFeed))) {
                    latestTrackerFeed
                } else {
                    currentFeed
                }
                if (_activeVijayFeed.value != effectiveFeed) {
                    _activeVijayFeed.value = effectiveFeed
                }
                lastContractsFeed = effectiveFeed
                lastContractsSessionKey = sessionKey
                lastContractsMetaSignature = trackerMetaSig
                updateMarketStatus(effectiveFeed)
                updateContractsFromFeed(effectiveFeed, isInitial = false)
                generateCityRates(effectiveFeed)
                generateOrderBook(effectiveFeed)
                checkPriceAlerts()
            }
        }
    }

    private fun startOneSecondClockAndStatusLoop() {
        repositoryScope.launch {
            while (isActive) {
                val tickStartMs = System.currentTimeMillis()
                try {
                    val currentFeed = _activeVijayFeed.value
                    updateMarketStatus(currentFeed)
                    val snapshotContracts = _contracts.value
                    val isForeground = com.example.KrsApplication.isAppInForeground
                    if (isForeground && snapshotContracts.isNotEmpty()) {
                        val priceSig = buildString(96) {
                            for (c in snapshotContracts) {
                                append(c.ltp)
                                append('|')
                            }
                        }
                        val priceMoved = priceSig != lastChartPriceSignature
                        val requiredCadenceMs = if (priceMoved || _isMarketOpen.value) 1_000L else 4_000L
                        if (tickStartMs - lastChartSnapshotMs >= requiredCadenceMs) {
                            lastChartPriceSignature = priceSig
                            appendChartPoints(tickStartMs, snapshotContracts, persistGraph = false)
                        }
                    }
                } catch (_: Exception) {}
                val elapsed = System.currentTimeMillis() - tickStartMs
                val sleepMs = (1000L - elapsed).coerceIn(150L, 1000L)
                delay(sleepMs) // Strict drift-compensated 1-second tick without fault
            }
        }
    }

    private fun appendChartPoints(
        now: Long,
        contractsList: List<CommodityContract>,
        persistGraph: Boolean = true
    ) {
        if (contractsList.isEmpty()) return
        var goldLtp = 0.0
        var silverLtp = 0.0
        synchronized(historyLock) {
            lastChartSnapshotMs = now
            val prevMap = _historyMap.value
            val currentHistory = HashMap<String, List<PricePoint>>(prevMap.size.coerceAtLeast(contractsList.size))
            for (c in contractsList) {
                if (c.id == "gold_999") goldLtp = c.ltp
                if (c.id == "silver_1kg") silverLtp = c.ltp
                val existing = prevMap[c.id]
                val list = if (existing != null) ArrayList<PricePoint>(existing.size + 1).apply { addAll(existing) } else ArrayList(4)
                list.add(PricePoint(timestamp = now, price = c.ltp))
                if (list.size > 120) {
                    list.removeAt(0)
                }
                currentHistory[c.id] = list
            }
            _historyMap.value = currentHistory
        }
        if (persistGraph && context != null && hasReceivedRealApiResponse && (goldLtp > 10000.0 || silverLtp > 10000.0)) {
            WidgetPriceTracker.recordGraphPoints(context, goldLtp, silverLtp, now)
        }
    }

    private suspend fun startOneSecondFeedLoop() {
        var lastValidFeed: VijayBullionFeed = _activeVijayFeed.value
        var lastNetworkFeed: VijayBullionFeed? = null
        while (currentCoroutineContext().isActive) {
            val cycleStartMs = System.currentTimeMillis()
            try {
                val cal = getIstCalendar()
                val isScheduledOpen = isMcxMarketOpenForCalendar(cal)
                val currentSessionKey = WidgetPriceTracker.getTradingSessionDateKey(cal)
                val preMetaSig = buildTrackerMetaSignature(context, currentSessionKey)

                // If background widget service synced a fresher verified tick, adopt it before validation
                if (context != null && WidgetPriceTracker.hasReceivedRealResponse(context)) {
                    val trackerSyncMs = WidgetPriceTracker.getLastValidSyncMs(context)
                    if (trackerSyncMs > _lastValidSyncMs.value) {
                        lastValidFeed = WidgetPriceTracker.loadLastFeed(context)
                        _lastValidSyncMs.value = trackerSyncMs
                    }
                }

                // Seamless 24-hour 1-second polling: primary feed when open, extended feed when closed
                val rawFeed = withTimeoutOrNull(2600L) {
                    VijayBullionApiClient.fetchLatestBroadcast(isMarketOpen = isScheduledOpen)
                }
                val syncNow = System.currentTimeMillis()

                val liveFeed = if (rawFeed != null) {
                    val effectiveRaw = if (!isScheduledOpen && rawFeed.priceSource.contains("Extended", ignoreCase = true)) {
                        rawFeed.copy(isOfflineFeedActive = true)
                    } else {
                        rawFeed
                    }
                    if (effectiveRaw.goldBarRate10g > 10000.0 && effectiveRaw.silverBarRate1kg > 10000.0) {
                        latestPrimaryIndianFeed = effectiveRaw
                    }
                    hasReceivedRealApiResponse = true
                    consecutiveFetchFailures = 0
                    isLastFetchFailed = false
                    _lastValidSyncMs.value = syncNow
                    if (context != null) WidgetPriceTracker.recordValidSync(context, syncNow)

                    val validated = VijayBullionApiClient.autoCorrectAndValidateFeed(effectiveRaw, lastValidFeed)
                    val derivedInd = VijayBullionApiClient.buildIndicativeRatesFromFeed(validated)
                    if (derivedInd != null) {
                        if (!hasSameIndicativeValues(_indicativeRates.value, derivedInd)) {
                            _indicativeRates.value = derivedInd
                        }
                        if (context != null) WidgetPriceTracker.saveIndicativeRates(context, derivedInd)
                    }

                    val primarySpotSig = "${validated.spotGoldBid}|${validated.spotGoldAsk}|${validated.spotSilverBid}|${validated.spotSilverAsk}|${validated.spotInrBid}|${validated.spotInrAsk}"
                    if (primarySpotSig != lastPrimarySpotSignature) {
                        lastPrimarySpotSignature = primarySpotSig
                        lastPrimarySpotChangedAtMs = syncNow
                    }
                    val prevNet = lastNetworkFeed
                    if (prevNet != null) {
                        val priceChanged = validated.goldBarRate10g != prevNet.goldBarRate10g ||
                            validated.silverBarRate1kg != prevNet.silverBarRate1kg ||
                            validated.mcxGoldBid != prevNet.mcxGoldBid ||
                            validated.mcxGoldAsk != prevNet.mcxGoldAsk ||
                            validated.mcxSilverBid != prevNet.mcxSilverBid ||
                            validated.mcxSilverAsk != prevNet.mcxSilverAsk ||
                            validated.spotGoldBid != prevNet.spotGoldBid ||
                            validated.spotSilverBid != prevNet.spotSilverBid ||
                            validated.spotInrBid != prevNet.spotInrBid
                        if (priceChanged) {
                            lastPriceMovementTimestampMs = syncNow
                            consecutivePriceChanges++
                        }
                    }
                    lastNetworkFeed = validated
                    validated
                } else {
                    if (isScheduledOpen) {
                        consecutiveFetchFailures++
                        if (consecutiveFetchFailures >= 5) {
                            isLastFetchFailed = true
                            if (context != null) WidgetPriceTracker.recordSyncFailure(context)
                        }
                    }
                    // Hold exact verified rates so prices never artificially drift
                    VijayBullionApiClient.holdVerifiedLastTick(lastValidFeed)
                }

                lastValidFeed = liveFeed
                if (_activeVijayFeed.value != liveFeed) {
                    _activeVijayFeed.value = liveFeed
                }
                val hasPinnedWidgets = context != null && WidgetPriceTracker.hasActiveWidgetsCached(context)
                val feedChanged = !hasSameQuoteValues(lastContractsFeed, liveFeed)
                if (rawFeed != null) {
                    com.example.util.AppDiagnosticsManager.logSyncSuccess(liveFeed.serverTime)
                    if (context != null) {
                        WidgetPriceTracker.updateWithFeed(
                            context = context,
                            newFeed = liveFeed,
                            markRealApi = true,
                            sessionDateKey = currentSessionKey
                        )
                    }
                } else if (hasPinnedWidgets && hasReceivedRealApiResponse && isScheduledOpen) {
                    WidgetPriceTracker.recordGraphPoints(
                        context = context,
                        gold999Price = liveFeed.goldBarRate10g,
                        silver1kgPrice = liveFeed.silverBarRate1kg
                    )
                }
                updateMarketStatus(liveFeed)
                if (context != null) {
                    ensureDailySessionObserver(currentSessionKey)
                    if (rawFeed != null) {
                        maybeSyncDailySessionToCloud(currentSessionKey)
                    }
                }
                val postMetaSig = buildTrackerMetaSignature(context, currentSessionKey)
                val metaChanged = postMetaSig != lastContractsMetaSignature || postMetaSig != preMetaSig
                val shouldRecomputeContracts = feedChanged ||
                    metaChanged ||
                    currentSessionKey != lastContractsSessionKey ||
                    isLastFetchFailed != lastContractsFetchFailed ||
                    _contracts.value.isEmpty()
                if (shouldRecomputeContracts) {
                    lastContractsFeed = liveFeed
                    lastContractsSessionKey = currentSessionKey
                    lastContractsFetchFailed = isLastFetchFailed
                    updateContractsFromFeed(liveFeed, isInitial = false)
                    lastContractsMetaSignature = buildTrackerMetaSignature(context, currentSessionKey)
                    generateCityRates(liveFeed)
                    generateOrderBook(liveFeed)
                    checkPriceAlerts()
                }
                val ctxForMonitor = context
                var effectiveWidgetFeed = liveFeed
                if (ctxForMonitor != null) {
                    runCatching {
                        AiPriceMonitor.ensureAlwaysActive(ctxForMonitor)
                        val monitorResult = AiPriceMonitor.verifyTick(
                            feed = liveFeed,
                            sessionDateKey = currentSessionKey,
                            sessionOpens = WidgetPriceTracker.loadSessionOpenPrices(ctxForMonitor),
                            baselines = WidgetPriceTracker.loadSessionBaselines(ctxForMonitor),
                            dailyHighLow = activeDailyHighLow,
                            isMarketOpen = _isMarketOpen.value,
                            lastValidSyncMs = _lastValidSyncMs.value,
                            context = ctxForMonitor
                        )
                        if (monitorResult.didAutoFix && monitorResult.healedFeed != liveFeed) {
                            effectiveWidgetFeed = monitorResult.healedFeed
                            lastValidFeed = monitorResult.healedFeed
                            _activeVijayFeed.value = monitorResult.healedFeed
                            updateContractsFromFeed(monitorResult.healedFeed, isInitial = false)
                        }
                    }
                }
                val nowWidgetMs = System.currentTimeMillis()
                val widgetMinIntervalMs = if (com.example.KrsApplication.isAppInForeground && !feedChanged && !metaChanged) 10_000L else 950L
                val ctx = context
                if (ctx != null &&
                    hasPinnedWidgets &&
                    WidgetPriceTracker.tryClaimWidgetPush(nowWidgetMs, minIntervalMs = widgetMinIntervalMs)
                ) {
                    val widgetSynced = rawFeed != null || (hasReceivedRealApiResponse && !isLastFetchFailed)
                    val dirs = WidgetPriceTracker.getCachedDirections(ctx)
                    runCatching { BullionAppWidgetProvider.updateAllWidgetsWithDirections(ctx, effectiveWidgetFeed, dirs, widgetSynced) }
                    runCatching { SilverAppWidgetProvider.updateAllWidgetsWithDirections(ctx, effectiveWidgetFeed, dirs, widgetSynced) }
                    runCatching { GoldGraphAppWidgetProvider.updateAllWidgetsWithDirections(ctx, effectiveWidgetFeed, dirs, widgetSynced) }
                    runCatching { SilverGraphAppWidgetProvider.updateAllWidgetsWithDirections(ctx, effectiveWidgetFeed, dirs, widgetSynced) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                consecutiveFetchFailures++
                if (consecutiveFetchFailures >= 5) {
                    isLastFetchFailed = true
                    if (context != null) WidgetPriceTracker.recordSyncFailure(context)
                }
                val recoveryFeed = VijayBullionApiClient.holdVerifiedLastTick(lastValidFeed)
                lastValidFeed = recoveryFeed
                if (_activeVijayFeed.value != recoveryFeed) {
                    _activeVijayFeed.value = recoveryFeed
                }
                updateMarketStatus(recoveryFeed)
                updateContractsFromFeed(recoveryFeed, isInitial = false)
                checkPriceAlerts()
                com.example.util.AppDiagnosticsManager.logSyncError("Sync hold: ${e.message}")
            }
            val elapsed = System.currentTimeMillis() - cycleStartMs
            val sleepMs = (1000L - elapsed).coerceIn(50L, 1000L)
            delay(sleepMs) // Strict 1-second cadence 24h without network-latency drift
        }
    }

    private var tickCycleCounter = 0L

    private fun updateContractsFromFeed(feed: VijayBullionFeed, isInitial: Boolean) {
        tickCycleCounter++
        val currentList = _contracts.value.associateBy { it.id }

        fun resolveTick(newPrice: Double, prevPrice: Double, defaultIfSame: PriceTickDirection): PriceTickDirection {
            return when {
                newPrice > prevPrice + 0.0001 -> PriceTickDirection.UP
                newPrice < prevPrice - 0.0001 -> PriceTickDirection.DOWN
                else -> defaultIfSame
            }
        }

        val persistedDirs = if (context != null) {
            WidgetPriceTracker.getCachedDirections(context)
        } else {
            com.example.widget.WidgetTickDirections()
        }

        fun resolveInitOrBaselineDir(
            savedDir: PriceTickDirection,
            currentPrice: Double,
            baselinePrice: Double,
            openPrice: Double
        ): PriceTickDirection {
            if (savedDir == PriceTickDirection.UP || savedDir == PriceTickDirection.DOWN) return savedDir
            return when {
                currentPrice > 0.0 && baselinePrice > 0.0 && currentPrice > baselinePrice + 0.0001 -> PriceTickDirection.UP
                currentPrice > 0.0 && baselinePrice > 0.0 && currentPrice < baselinePrice - 0.0001 -> PriceTickDirection.DOWN
                currentPrice > 0.0 && openPrice > 0.0 && currentPrice > openPrice + 0.0001 -> PriceTickDirection.UP
                currentPrice > 0.0 && openPrice > 0.0 && currentPrice < openPrice - 0.0001 -> PriceTickDirection.DOWN
                else -> PriceTickDirection.UNCHANGED
            }
        }

        val currentSessionKey = WidgetPriceTracker.getTradingSessionDateKey()
        val dailyHl = if (context != null) {
            WidgetPriceTracker.loadDailyCommodityHighLow(context, currentSessionKey).also {
                activeDailyHighLow = it
            }
        } else {
            activeDailyHighLow ?: com.example.widget.DailyCommodityHighLow(sessionDateKey = currentSessionKey)
        }

        val baselines = if (context != null) {
            val loaded = WidgetPriceTracker.loadSessionBaselines(context)
            if (!isInitial && hasReceivedRealApiResponse && loaded.sessionDateKey != currentSessionKey) {
                WidgetPriceTracker.updateAndGetSessionBaselines(
                    context = context,
                    feed = feed,
                    markRealApi = true,
                    sessionDateKey = currentSessionKey
                )
            } else {
                loaded.takeIf { it.sessionDateKey == currentSessionKey }
                    ?: com.example.widget.MarketOpenBaselines()
            }
        } else {
            com.example.widget.MarketOpenBaselines()
        }

        val sessionOpens = if (context != null) {
            WidgetPriceTracker.loadSessionOpenPrices(context)
                .takeIf { it.sessionDateKey == currentSessionKey }
                ?: com.example.widget.SessionOpenPrices()
        } else {
            com.example.widget.SessionOpenPrices()
        }

        // 1. Physical Gold 999 10g (Exact sync with live bullion feed)
        val prevGold = currentList["gold_999"]
        val goldLtp = feed.goldBarRate10g
        val goldPrev = prevGold?.ltp ?: goldLtp
        val goldBid = if (feed.goldBarBuy10g > 10000.0) feed.goldBarBuy10g else goldLtp
        val goldAsk = goldLtp
        val goldBaseline = baselines.gold999.takeIf { it > 0.0 } ?: goldLtp
        val goldOpen = sessionOpens.gold999.takeIf { it > 0.0 } ?: goldLtp
        val goldInitBidDir = resolveInitOrBaselineDir(persistedDirs.gold999Buy, goldBid, goldBaseline, goldOpen)
        val goldInitAskDir = resolveInitOrBaselineDir(persistedDirs.gold999, goldAsk, goldBaseline, goldOpen)
        val goldBidTick = if (isInitial) goldInitBidDir else resolveTick(goldBid, prevGold?.bidPrice ?: goldPrev, prevGold?.bidTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: goldInitBidDir)
        val goldAskTick = if (isInitial) goldInitAskDir else resolveTick(goldAsk, prevGold?.askPrice ?: goldPrev, prevGold?.askTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: goldInitAskDir)
        val prevGoldHigh = prevGold?.high ?: 0.0
        val prevGoldLow = prevGold?.low ?: 0.0
        val apiGoldHigh = if (goldLtp > 0.0 && feed.goldBarHigh10g in (goldLtp * 0.92)..(goldLtp * 1.08)) feed.goldBarHigh10g else goldLtp
        val apiGoldLow = if (goldLtp > 0.0 && feed.goldBarLow10g in (goldLtp * 0.92)..(goldLtp * 1.08)) feed.goldBarLow10g else goldLtp
        val safeOpenGoldPhysHl = goldOpen.takeIf { goldLtp > 0.0 && it in (goldLtp * 0.92)..(goldLtp * 1.08) } ?: goldLtp
        val baseGoldHigh = if (dailyHl.gold999High in (goldLtp * 0.92)..(goldLtp * 1.08)) {
            dailyHl.gold999High
        } else if (prevGoldHigh in (goldLtp * 0.92)..(goldLtp * 1.08)) {
            prevGoldHigh
        } else {
            apiGoldHigh
        }
        val baseGoldLow = if (dailyHl.gold999Low in (goldLtp * 0.92)..(goldLtp * 1.08)) {
            dailyHl.gold999Low
        } else if (prevGoldLow in (goldLtp * 0.92)..(goldLtp * 1.08)) {
            prevGoldLow
        } else {
            apiGoldLow
        }
        val goldHigh = maxOf(baseGoldHigh, goldLtp, goldBid, goldAsk, apiGoldHigh, safeOpenGoldPhysHl)
        val goldLow = minOf(baseGoldLow, goldLtp, goldBid, goldAsk, apiGoldLow, safeOpenGoldPhysHl)
        if (cachedExpirySessionKey != currentSessionKey || cachedGoldExpiry.isBlank() || cachedSilverExpiry.isBlank()) {
            cachedGoldExpiry = resolveDynamicMcxExpiryLabel(isSilver = false)
            cachedSilverExpiry = resolveDynamicMcxExpiryLabel(isSilver = true)
            cachedExpirySessionKey = currentSessionKey
        }
        val goldExpiry = cachedGoldExpiry
        val silverExpiry = cachedSilverExpiry
        val goldContract = CommodityContract(
            id = "gold_999",
            symbol = "GOLD 999",
            name = "Gold 999 (10g) • MCX INDIA",
            expiry = goldExpiry,
            type = CommodityType.GOLD,
            unit = ContractUnit.TEN_GRAMS,
            ltp = goldLtp,
            previousClose = goldBaseline,
            high = goldHigh,
            low = goldLow,
            open = goldOpen,
            volume = 25023,
            openInterest = 18485,
            bidPrice = goldBid,
            bidQty = 15,
            askPrice = goldAsk,
            askQty = 10,
            lastTickDirection = goldBidTick,
            bidTickDirection = goldBidTick,
            askTickDirection = goldAskTick
        )

        // 2. Physical Silver 1kg (Exact sync with live bullion feed)
        val prevSilver = currentList["silver_1kg"]
        val silverLtp = feed.silverBarRate1kg
        val silverPrev = prevSilver?.ltp ?: silverLtp
        val silverBid = if (feed.silverBarBuy1kg > 10000.0) feed.silverBarBuy1kg else silverLtp
        val silverAsk = silverLtp
        val silverBaseline = baselines.silver1kg.takeIf { it > 0.0 } ?: silverLtp
        val silverOpen = sessionOpens.silver1kg.takeIf { it > 0.0 } ?: silverLtp
        val silverInitBidDir = resolveInitOrBaselineDir(persistedDirs.silver1kgBuy, silverBid, silverBaseline, silverOpen)
        val silverInitAskDir = resolveInitOrBaselineDir(persistedDirs.silver1kg, silverAsk, silverBaseline, silverOpen)
        val silverBidTick = if (isInitial) silverInitBidDir else resolveTick(silverBid, prevSilver?.bidPrice ?: silverPrev, prevSilver?.bidTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: silverInitBidDir)
        val silverAskTick = if (isInitial) silverInitAskDir else resolveTick(silverAsk, prevSilver?.askPrice ?: silverPrev, prevSilver?.askTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: silverInitAskDir)
        val prevSilverHigh = prevSilver?.high ?: 0.0
        val prevSilverLow = prevSilver?.low ?: 0.0
        val apiSilverHigh = if (silverLtp > 0.0 && feed.silverBarHigh1kg in (silverLtp * 0.92)..(silverLtp * 1.08)) feed.silverBarHigh1kg else silverLtp
        val apiSilverLow = if (silverLtp > 0.0 && feed.silverBarLow1kg in (silverLtp * 0.92)..(silverLtp * 1.08)) feed.silverBarLow1kg else silverLtp
        val safeOpenSilverPhysHl = silverOpen.takeIf { silverLtp > 0.0 && it in (silverLtp * 0.92)..(silverLtp * 1.08) } ?: silverLtp
        val baseSilverHigh = if (dailyHl.silver1kgHigh in (silverLtp * 0.92)..(silverLtp * 1.08)) {
            dailyHl.silver1kgHigh
        } else if (prevSilverHigh in (silverLtp * 0.92)..(silverLtp * 1.08)) {
            prevSilverHigh
        } else {
            apiSilverHigh
        }
        val baseSilverLow = if (dailyHl.silver1kgLow in (silverLtp * 0.92)..(silverLtp * 1.08)) {
            dailyHl.silver1kgLow
        } else if (prevSilverLow in (silverLtp * 0.92)..(silverLtp * 1.08)) {
            prevSilverLow
        } else {
            apiSilverLow
        }
        val silverHigh = maxOf(baseSilverHigh, silverLtp, silverBid, silverAsk, apiSilverHigh, safeOpenSilverPhysHl)
        val silverLow = minOf(baseSilverLow, silverLtp, silverBid, silverAsk, apiSilverLow, safeOpenSilverPhysHl)
        val silverContract = CommodityContract(
            id = "silver_1kg",
            symbol = "SILVER 1KG",
            name = "Silver 1kg (Fine 999)",
            expiry = silverExpiry,
            type = CommodityType.SILVER,
            unit = ContractUnit.KILOGRAM,
            ltp = silverLtp,
            previousClose = silverBaseline,
            high = silverHigh,
            low = silverLow,
            open = silverOpen,
            volume = 38410,
            openInterest = 22100,
            bidPrice = silverBid,
            bidQty = 25,
            askPrice = silverAsk,
            askQty = 18,
            lastTickDirection = silverBidTick,
            bidTickDirection = silverBidTick,
            askTickDirection = silverAskTick
        )

        // 3. MCX Gold Futures (DESC Table)
        val prevMcxGold = currentList["mcx_gold"]
        val mcxGoldLtp = feed.mcxGoldLtp.takeIf { it > 10000.0 } ?: feed.mcxGoldBid
        val mcxGoldBid = feed.mcxGoldBid
        val mcxGoldAsk = feed.mcxGoldAsk
        val mcxGoldBaseline = baselines.mcxGold.takeIf { it > 0.0 } ?: mcxGoldLtp
        val mcxGoldOpen = sessionOpens.mcxGold.takeIf { it > 0.0 } ?: mcxGoldLtp
        val mcxGoldInitBidDir = resolveInitOrBaselineDir(persistedDirs.mcxGoldBuy, mcxGoldBid, mcxGoldBaseline, mcxGoldOpen)
        val mcxGoldInitAskDir = resolveInitOrBaselineDir(persistedDirs.mcxGoldSell, mcxGoldAsk, mcxGoldBaseline, mcxGoldOpen)
        val mcxGoldBidTick = if (isInitial) mcxGoldInitBidDir else resolveTick(mcxGoldBid, prevMcxGold?.bidPrice ?: mcxGoldBid, prevMcxGold?.bidTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: mcxGoldInitBidDir)
        val mcxGoldAskTick = if (isInitial) mcxGoldInitAskDir else resolveTick(mcxGoldAsk, prevMcxGold?.askPrice ?: mcxGoldAsk, prevMcxGold?.askTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: mcxGoldInitAskDir)
        val prevMcxGoldHigh = prevMcxGold?.high ?: 0.0
        val prevMcxGoldLow = prevMcxGold?.low ?: 0.0
        val apiMcxGoldHigh = if (feed.mcxGoldHigh in (mcxGoldLtp * 0.92)..(mcxGoldLtp * 1.08)) maxOf(feed.mcxGoldHigh, mcxGoldLtp) else mcxGoldLtp
        val apiMcxGoldLow = if (feed.mcxGoldLow in (mcxGoldLtp * 0.92)..(mcxGoldLtp * 1.08)) minOf(feed.mcxGoldLow, mcxGoldLtp) else mcxGoldLtp
        val safeOpenMcxGoldHl = mcxGoldOpen.takeIf { it in (mcxGoldLtp * 0.92)..(mcxGoldLtp * 1.08) } ?: mcxGoldLtp
        val baseMcxGoldHigh = if (dailyHl.mcxGoldHigh in (mcxGoldLtp * 0.92)..(mcxGoldLtp * 1.08)) {
            dailyHl.mcxGoldHigh
        } else if (prevMcxGoldHigh in (mcxGoldLtp * 0.92)..(mcxGoldLtp * 1.08)) {
            prevMcxGoldHigh
        } else {
            apiMcxGoldHigh
        }
        val baseMcxGoldLow = if (dailyHl.mcxGoldLow in (mcxGoldLtp * 0.92)..(mcxGoldLtp * 1.08)) {
            dailyHl.mcxGoldLow
        } else if (prevMcxGoldLow in (mcxGoldLtp * 0.92)..(mcxGoldLtp * 1.08)) {
            prevMcxGoldLow
        } else {
            apiMcxGoldLow
        }
        val mcxGoldHigh = maxOf(baseMcxGoldHigh, mcxGoldLtp, mcxGoldBid, mcxGoldAsk, apiMcxGoldHigh, safeOpenMcxGoldHl)
        val mcxGoldLow = minOf(baseMcxGoldLow, mcxGoldLtp, mcxGoldBid, mcxGoldAsk, apiMcxGoldLow, safeOpenMcxGoldHl)
        val mcxGoldContract = CommodityContract(
            id = "mcx_gold",
            symbol = "GOLDMCX",
            name = "MCX Gold Futures (10g)",
            expiry = goldExpiry,
            type = CommodityType.GOLD,
            unit = ContractUnit.TEN_GRAMS,
            ltp = mcxGoldLtp,
            previousClose = mcxGoldBaseline,
            high = mcxGoldHigh,
            low = mcxGoldLow,
            open = mcxGoldOpen,
            volume = 42100,
            openInterest = 31200,
            bidPrice = mcxGoldBid,
            bidQty = 50,
            askPrice = mcxGoldAsk,
            askQty = 45,
            lastTickDirection = mcxGoldBidTick,
            bidTickDirection = mcxGoldBidTick,
            askTickDirection = mcxGoldAskTick
        )

        // 4. MCX Silver Futures (DESC Table)
        val prevMcxSilver = currentList["mcx_silver"]
        val mcxSilverLtp = feed.mcxSilverLtp.takeIf { it > 10000.0 } ?: feed.mcxSilverBid
        val mcxSilverBid = feed.mcxSilverBid
        val mcxSilverAsk = feed.mcxSilverAsk
        val mcxSilverBaseline = baselines.mcxSilver.takeIf { it > 0.0 } ?: mcxSilverLtp
        val mcxSilverOpen = sessionOpens.mcxSilver.takeIf { it > 0.0 } ?: mcxSilverLtp
        val mcxSilverInitBidDir = resolveInitOrBaselineDir(persistedDirs.mcxSilverBuy, mcxSilverBid, mcxSilverBaseline, mcxSilverOpen)
        val mcxSilverInitAskDir = resolveInitOrBaselineDir(persistedDirs.mcxSilverSell, mcxSilverAsk, mcxSilverBaseline, mcxSilverOpen)
        val mcxSilverBidTick = if (isInitial) mcxSilverInitBidDir else resolveTick(mcxSilverBid, prevMcxSilver?.bidPrice ?: mcxSilverBid, prevMcxSilver?.bidTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: mcxSilverInitBidDir)
        val mcxSilverAskTick = if (isInitial) mcxSilverInitAskDir else resolveTick(mcxSilverAsk, prevMcxSilver?.askPrice ?: mcxSilverAsk, prevMcxSilver?.askTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: mcxSilverInitAskDir)
        val prevMcxSilverHigh = prevMcxSilver?.high ?: 0.0
        val prevMcxSilverLow = prevMcxSilver?.low ?: 0.0
        val apiMcxSilverHigh = if (feed.mcxSilverHigh in (mcxSilverLtp * 0.92)..(mcxSilverLtp * 1.08)) maxOf(feed.mcxSilverHigh, mcxSilverLtp) else mcxSilverLtp
        val apiMcxSilverLow = if (feed.mcxSilverLow in (mcxSilverLtp * 0.92)..(mcxSilverLtp * 1.08)) minOf(feed.mcxSilverLow, mcxSilverLtp) else mcxSilverLtp
        val safeOpenMcxSilverHl = mcxSilverOpen.takeIf { it in (mcxSilverLtp * 0.92)..(mcxSilverLtp * 1.08) } ?: mcxSilverLtp
        val baseMcxSilverHigh = if (dailyHl.mcxSilverHigh in (mcxSilverLtp * 0.92)..(mcxSilverLtp * 1.08)) {
            dailyHl.mcxSilverHigh
        } else if (prevMcxSilverHigh in (mcxSilverLtp * 0.92)..(mcxSilverLtp * 1.08)) {
            prevMcxSilverHigh
        } else {
            apiMcxSilverHigh
        }
        val baseMcxSilverLow = if (dailyHl.mcxSilverLow in (mcxSilverLtp * 0.92)..(mcxSilverLtp * 1.08)) {
            dailyHl.mcxSilverLow
        } else if (prevMcxSilverLow in (mcxSilverLtp * 0.92)..(mcxSilverLtp * 1.08)) {
            prevMcxSilverLow
        } else {
            apiMcxSilverLow
        }
        val mcxSilverHigh = maxOf(baseMcxSilverHigh, mcxSilverLtp, mcxSilverBid, mcxSilverAsk, apiMcxSilverHigh, safeOpenMcxSilverHl)
        val mcxSilverLow = minOf(baseMcxSilverLow, mcxSilverLtp, mcxSilverBid, mcxSilverAsk, apiMcxSilverLow, safeOpenMcxSilverHl)
        val mcxSilverContract = CommodityContract(
            id = "mcx_silver",
            symbol = "SILVERMCX",
            name = "MCX Silver Futures (1kg)",
            expiry = silverExpiry,
            type = CommodityType.SILVER,
            unit = ContractUnit.KILOGRAM,
            ltp = mcxSilverLtp,
            previousClose = mcxSilverBaseline,
            high = mcxSilverHigh,
            low = mcxSilverLow,
            open = mcxSilverOpen,
            volume = 51200,
            openInterest = 39800,
            bidPrice = mcxSilverBid,
            bidQty = 60,
            askPrice = mcxSilverAsk,
            askQty = 55,
            lastTickDirection = mcxSilverBidTick,
            bidTickDirection = mcxSilverBidTick,
            askTickDirection = mcxSilverAskTick
        )

        // 5. Spot Gold Cent ($) (SPOT CENT Table — anchored to today's 9:00 AM IST Open)
        val prevSpotGold = currentList["spot_gold"]
        val spotGoldBid = feed.spotGoldBid
        val spotGoldAsk = feed.spotGoldAsk
        val spotGoldOpen = sessionOpens.spotGoldCent.takeIf { it > 0.0 }
            ?: baselines.spotGoldCent.takeIf { it > 0.0 }
            ?: spotGoldBid
        val spotGoldBaseline = baselines.spotGoldCent.takeIf { it > 0.0 } ?: spotGoldOpen
        val spotGoldInitBidDir = resolveInitOrBaselineDir(persistedDirs.spotGoldBuy, spotGoldBid, spotGoldBaseline, spotGoldOpen)
        val spotGoldInitAskDir = resolveInitOrBaselineDir(persistedDirs.spotGoldSell, spotGoldAsk, spotGoldBaseline, spotGoldOpen)
        val spotGoldBidTick = if (isInitial) spotGoldInitBidDir else resolveTick(spotGoldBid, prevSpotGold?.bidPrice ?: spotGoldBid, prevSpotGold?.bidTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: spotGoldInitBidDir)
        val spotGoldAskTick = if (isInitial) spotGoldInitAskDir else resolveTick(spotGoldAsk, prevSpotGold?.askPrice ?: spotGoldAsk, prevSpotGold?.askTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: spotGoldInitAskDir)
        val prevSpotGoldHigh = prevSpotGold?.high ?: 0.0
        val prevSpotGoldLow = prevSpotGold?.low ?: 0.0
        val apiSpotGoldHigh = if (feed.spotGoldHigh in (spotGoldBid * 0.92)..(spotGoldBid * 1.08)) maxOf(feed.spotGoldHigh, spotGoldBid) else spotGoldBid
        val apiSpotGoldLow = if (feed.spotGoldLow in (spotGoldBid * 0.92)..(spotGoldBid * 1.08)) minOf(feed.spotGoldLow, spotGoldBid) else spotGoldBid
        val baseSpotGoldHigh = if (dailyHl.spotGoldHigh in (spotGoldBid * 0.92)..(spotGoldBid * 1.08)) {
            dailyHl.spotGoldHigh
        } else if (prevSpotGoldHigh in (spotGoldBid * 0.92)..(spotGoldBid * 1.08)) {
            prevSpotGoldHigh
        } else {
            apiSpotGoldHigh
        }
        val baseSpotGoldLow = if (dailyHl.spotGoldLow in (spotGoldBid * 0.92)..(spotGoldBid * 1.08)) {
            dailyHl.spotGoldLow
        } else if (prevSpotGoldLow in (spotGoldBid * 0.92)..(spotGoldBid * 1.08)) {
            prevSpotGoldLow
        } else {
            apiSpotGoldLow
        }
        val safeOpenGoldHl = spotGoldOpen.takeIf { it in (spotGoldBid * 0.92)..(spotGoldBid * 1.08) } ?: spotGoldBid
        val spotGoldHigh = maxOf(baseSpotGoldHigh, spotGoldBid, spotGoldAsk, apiSpotGoldHigh, safeOpenGoldHl)
        val spotGoldLow = minOf(baseSpotGoldLow, spotGoldBid, spotGoldAsk, apiSpotGoldLow, safeOpenGoldHl)
        val spotGoldContract = CommodityContract(
            id = "spot_gold",
            symbol = "GOLD($)",
            name = "Spot Gold (USD/oz)",
            expiry = "SPOT",
            type = CommodityType.GOLD,
            unit = ContractUnit.TROY_OUNCE,
            ltp = spotGoldBid,
            previousClose = spotGoldBaseline,
            high = spotGoldHigh,
            low = spotGoldLow,
            open = spotGoldOpen,
            volume = 12040,
            openInterest = 8900,
            bidPrice = spotGoldBid,
            bidQty = 10,
            askPrice = spotGoldAsk,
            askQty = 10,
            lastTickDirection = spotGoldBidTick,
            bidTickDirection = spotGoldBidTick,
            askTickDirection = spotGoldAskTick
        )

        // 6. Spot Silver Cent ($) (SPOT CENT Table — anchored to today's 9:00 AM IST Open)
        val prevSpotSilver = currentList["spot_silver"]
        val spotSilverBid = feed.spotSilverBid
        val spotSilverAsk = feed.spotSilverAsk
        val spotSilverOpen = sessionOpens.spotSilverCent.takeIf { it > 0.0 }
            ?: baselines.spotSilverCent.takeIf { it > 0.0 }
            ?: spotSilverBid
        val spotSilverBaseline = baselines.spotSilverCent.takeIf { it > 0.0 } ?: spotSilverOpen
        val spotSilverInitBidDir = resolveInitOrBaselineDir(persistedDirs.spotSilverBuy, spotSilverBid, spotSilverBaseline, spotSilverOpen)
        val spotSilverInitAskDir = resolveInitOrBaselineDir(persistedDirs.spotSilverSell, spotSilverAsk, spotSilverBaseline, spotSilverOpen)
        val spotSilverBidTick = if (isInitial) spotSilverInitBidDir else resolveTick(spotSilverBid, prevSpotSilver?.bidPrice ?: spotSilverBid, prevSpotSilver?.bidTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: spotSilverInitBidDir)
        val spotSilverAskTick = if (isInitial) spotSilverInitAskDir else resolveTick(spotSilverAsk, prevSpotSilver?.askPrice ?: spotSilverAsk, prevSpotSilver?.askTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: spotSilverInitAskDir)
        val prevSpotSilverHigh = prevSpotSilver?.high ?: 0.0
        val prevSpotSilverLow = prevSpotSilver?.low ?: 0.0
        val apiSpotSilverHigh = if (feed.spotSilverHigh in (spotSilverBid * 0.92)..(spotSilverBid * 1.08)) maxOf(feed.spotSilverHigh, spotSilverBid) else spotSilverBid
        val apiSpotSilverLow = if (feed.spotSilverLow in (spotSilverBid * 0.92)..(spotSilverBid * 1.08)) minOf(feed.spotSilverLow, spotSilverBid) else spotSilverBid
        val baseSpotSilverHigh = if (dailyHl.spotSilverHigh in (spotSilverBid * 0.92)..(spotSilverBid * 1.08)) {
            dailyHl.spotSilverHigh
        } else if (prevSpotSilverHigh in (spotSilverBid * 0.92)..(spotSilverBid * 1.08)) {
            prevSpotSilverHigh
        } else {
            apiSpotSilverHigh
        }
        val baseSpotSilverLow = if (dailyHl.spotSilverLow in (spotSilverBid * 0.92)..(spotSilverBid * 1.08)) {
            dailyHl.spotSilverLow
        } else if (prevSpotSilverLow in (spotSilverBid * 0.92)..(spotSilverBid * 1.08)) {
            prevSpotSilverLow
        } else {
            apiSpotSilverLow
        }
        val safeOpenSilverHl = spotSilverOpen.takeIf { it in (spotSilverBid * 0.92)..(spotSilverBid * 1.08) } ?: spotSilverBid
        val spotSilverHigh = maxOf(baseSpotSilverHigh, spotSilverBid, spotSilverAsk, apiSpotSilverHigh, safeOpenSilverHl)
        val spotSilverLow = minOf(baseSpotSilverLow, spotSilverBid, spotSilverAsk, apiSpotSilverLow, safeOpenSilverHl)
        val spotSilverContract = CommodityContract(
            id = "spot_silver",
            symbol = "SILVER($)",
            name = "Spot Silver (USD/oz)",
            expiry = "SPOT",
            type = CommodityType.SILVER,
            unit = ContractUnit.TROY_OUNCE,
            ltp = spotSilverBid,
            previousClose = spotSilverBaseline,
            high = spotSilverHigh,
            low = spotSilverLow,
            open = spotSilverOpen,
            volume = 18900,
            openInterest = 14200,
            bidPrice = spotSilverBid,
            bidQty = 15,
            askPrice = spotSilverAsk,
            askQty = 15,
            lastTickDirection = spotSilverBidTick,
            bidTickDirection = spotSilverBidTick,
            askTickDirection = spotSilverAskTick
        )

        // 7. Spot INR (₹) (SPOT CENT Table — anchored to today's 9:00 AM IST Open)
        val prevSpotInr = currentList["spot_inr"]
        val spotInrBid = feed.spotInrBid
        val spotInrAsk = feed.spotInrAsk
        val spotInrOpen = sessionOpens.spotInr.takeIf { it > 0.0 }
            ?: baselines.spotInr.takeIf { it > 0.0 }
            ?: spotInrBid
        val spotInrBaseline = baselines.spotInr.takeIf { it > 0.0 } ?: spotInrOpen
        val spotInrInitBidDir = resolveInitOrBaselineDir(persistedDirs.spotInrBuy, spotInrBid, spotInrBaseline, spotInrOpen)
        val spotInrInitAskDir = resolveInitOrBaselineDir(persistedDirs.spotInrSell, spotInrAsk, spotInrBaseline, spotInrOpen)
        val spotInrBidTick = if (isInitial) spotInrInitBidDir else resolveTick(spotInrBid, prevSpotInr?.bidPrice ?: spotInrBid, prevSpotInr?.bidTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: spotInrInitBidDir)
        val spotInrAskTick = if (isInitial) spotInrInitAskDir else resolveTick(spotInrAsk, prevSpotInr?.askPrice ?: spotInrAsk, prevSpotInr?.askTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: spotInrInitAskDir)
        val prevSpotInrHigh = prevSpotInr?.high ?: 0.0
        val prevSpotInrLow = prevSpotInr?.low ?: 0.0
        val apiSpotInrHigh = if (feed.spotInrHigh in (spotInrBid * 0.92)..(spotInrBid * 1.08)) maxOf(feed.spotInrHigh, spotInrBid) else spotInrBid
        val apiSpotInrLow = if (feed.spotInrLow in (spotInrBid * 0.92)..(spotInrBid * 1.08)) minOf(feed.spotInrLow, spotInrBid) else spotInrBid
        val baseSpotInrHigh = if (dailyHl.spotInrHigh in (spotInrBid * 0.92)..(spotInrBid * 1.08)) {
            dailyHl.spotInrHigh
        } else if (prevSpotInrHigh in (spotInrBid * 0.92)..(spotInrBid * 1.08)) {
            prevSpotInrHigh
        } else {
            apiSpotInrHigh
        }
        val baseSpotInrLow = if (dailyHl.spotInrLow in (spotInrBid * 0.92)..(spotInrBid * 1.08)) {
            dailyHl.spotInrLow
        } else if (prevSpotInrLow in (spotInrBid * 0.92)..(spotInrBid * 1.08)) {
            prevSpotInrLow
        } else {
            apiSpotInrLow
        }
        val safeOpenInrHl = spotInrOpen.takeIf { it in (spotInrBid * 0.92)..(spotInrBid * 1.08) } ?: spotInrBid
        val spotInrHigh = maxOf(baseSpotInrHigh, spotInrBid, spotInrAsk, apiSpotInrHigh, safeOpenInrHl)
        val spotInrLow = minOf(baseSpotInrLow, spotInrBid, spotInrAsk, apiSpotInrLow, safeOpenInrHl)
        val spotInrContract = CommodityContract(
            id = "spot_inr",
            symbol = "INR(₹)",
            name = "USD / INR Forex Spot",
            expiry = "FOREX",
            type = CommodityType.FOREX,
            unit = ContractUnit.CURRENCY,
            ltp = spotInrBid,
            previousClose = spotInrBaseline,
            high = spotInrHigh,
            low = spotInrLow,
            open = spotInrOpen,
            volume = 45000,
            openInterest = 32000,
            bidPrice = spotInrBid,
            bidQty = 20,
            askPrice = spotInrAsk,
            askQty = 20,
            lastTickDirection = spotInrBidTick,
            bidTickDirection = spotInrBidTick,
            askTickDirection = spotInrAskTick
        )

        // Persist true daily High/Low across all contracts so they stay lively updated and preserved during market closure
        val updatedDailyHl = com.example.widget.DailyCommodityHighLow(
            sessionDateKey = currentSessionKey,
            gold999High = goldHigh,
            gold999Low = goldLow,
            silver1kgHigh = silverHigh,
            silver1kgLow = silverLow,
            mcxGoldHigh = mcxGoldHigh,
            mcxGoldLow = mcxGoldLow,
            mcxSilverHigh = mcxSilverHigh,
            mcxSilverLow = mcxSilverLow,
            spotGoldHigh = spotGoldHigh,
            spotGoldLow = spotGoldLow,
            spotSilverHigh = spotSilverHigh,
            spotSilverLow = spotSilverLow,
            spotInrHigh = spotInrHigh,
            spotInrLow = spotInrLow
        )
        val isFakeColdDefault = isInitial && !hasReceivedRealApiResponse && VijayBullionApiClient.isColdDefaultFeed(feed)
        val hlChanged = activeDailyHighLow != updatedDailyHl
        if (hlChanged && !isFakeColdDefault) {
            activeDailyHighLow = updatedDailyHl
            if (context != null) {
                WidgetPriceTracker.saveDailyCommodityHighLow(context, updatedDailyHl)
            }
        }

        val updatedList = listOf(
            goldContract,
            silverContract,
            mcxGoldContract,
            mcxSilverContract,
            spotGoldContract,
            spotSilverContract,
            spotInrContract
        )
        val contractsChanged = updatedList != _contracts.value
        if (contractsChanged) {
            _contracts.value = updatedList
            val priceMoved = updatedList.any { next ->
                val prev = currentList[next.id]
                prev == null || prev.ltp != next.ltp || prev.bidPrice != next.bidPrice || prev.askPrice != next.askPrice
            }
            if (priceMoved) {
                lastChartPriceSignature = buildString(96) {
                    for (c in updatedList) {
                        append(c.ltp)
                        append('|')
                    }
                }
                appendChartPoints(System.currentTimeMillis(), updatedList)
            }
        }
    }

    private fun generateCityRates(feed: VijayBullionFeed) {
        val baseGold10g = feed.goldBarRate10g
        val baseSilver1kg = feed.silverBarRate1kg
        if (baseGold10g == lastCityGoldRate && baseSilver1kg == lastCitySilverRate && _cityRates.value.isNotEmpty()) {
            return
        }
        lastCityGoldRate = baseGold10g
        lastCitySilverRate = baseSilver1kg

        val cities = listOf(
            Triple("Mumbai", "Maharashtra", 0.0),
            Triple("Delhi", "NCR", 0.22),
            Triple("Chennai", "Tamil Nadu", 0.35),
            Triple("Kolkata", "West Bengal", 0.30),
            Triple("Ahmedabad", "Gujarat", 0.08),
            Triple("Hyderabad", "Telangana", 0.25),
            Triple("Bangalore", "Karnataka", 0.28),
            Triple("Jaipur", "Rajasthan", 0.15),
            Triple("Coimbatore", "Tamil Nadu", 0.32),
            Triple("Surat", "Gujarat", 0.06)
        )

        _cityRates.value = cities.map { (cityName, stateName, premiumPct) ->
            val factor = 1.0 + (premiumPct / 100.0)
            val gold24k = baseGold10g * factor
            val gold22k = (baseGold10g * (22.0 / 24.0)) * factor
            val silver1kg = baseSilver1kg * factor
            BullionCityRate(
                city = cityName,
                state = stateName,
                gold24k = gold24k,
                gold22k = gold22k,
                silver1kg = silver1kg,
                cityPremiumPercent = premiumPct
            )
        }
    }

    private fun generateOrderBook(feed: VijayBullionFeed) {
        val baseBid = feed.mcxGoldBid
        val baseAsk = feed.mcxGoldAsk
        if (baseBid == lastOrderBookBid && baseAsk == lastOrderBookAsk && _orderBook.value.isNotEmpty()) {
            return
        }
        lastOrderBookBid = baseBid
        lastOrderBookAsk = baseAsk
        val entries = mutableListOf<OrderBookEntry>()

        for (i in 0 until 5) {
            val bidP = baseBid - (i * 15.0)
            val askP = baseAsk + (i * 15.0)
            entries.add(
                OrderBookEntry(
                    bidQty = 12 + (i * 7),
                    bidOrders = 3 + i,
                    bidPrice = bidP,
                    askPrice = askP,
                    askOrders = 2 + i,
                    askQty = 10 + (i * 6)
                )
            )
        }
        _orderBook.value = entries
    }

    /**
     * Automatically detects market open/close state every second based on
     * IST market schedule (Mon-Fri 09:00 AM - 12:00 AM Midnight IST) and broadcast flags.
     */
    private fun updateMarketStatus(
        currentFeed: VijayBullionFeed = _activeVijayFeed.value
    ) {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)

        val timeString = (istTimeSecondsFormatTL.get() ?: SimpleDateFormat("hh:mm:ss a 'IST'", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }).format(cal.time)
        _liveIstClock.value = timeString

        val currentMinutesOfDay = hour * 60 + minute
        val serverClosedFlag = hasReceivedRealApiResponse && currentFeed.isServerExplicitlyClosed
        val widgetInfo = getWidgetMarketStatusInfo(
            cal = cal,
            serverExplicitlyClosed = serverClosedFlag,
            lastValidSyncMs = _lastValidSyncMs.value,
            nowMs = System.currentTimeMillis(),
            isLastFetchFailed = isLastFetchFailed,
            delayThresholdMs = 60_000L
        )

        val scheduledOpenNow = isMcxMarketOpenForCalendar(cal)
        val previousScheduledOpen = lastObservedScheduledMarketOpen
        lastObservedScheduledMarketOpen = scheduledOpenNow
        val appCtx = context
        if (appCtx != null) {
            runCatching {
                val transitioned = if (previousScheduledOpen != null && previousScheduledOpen != scheduledOpenNow) {
                    com.example.util.MarketSessionAlertScheduler.onLiveMarketTransition(
                        context = appCtx,
                        previouslyScheduledOpen = previousScheduledOpen,
                        currentlyScheduledOpen = scheduledOpenNow,
                        nowIst = cal,
                        goldRate10g = currentFeed.goldBarRate10g,
                        silverRate1kg = currentFeed.silverBarRate1kg
                    )
                } else false
                if (!transitioned) {
                    com.example.util.MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(
                        context = appCtx,
                        nowIst = cal,
                        goldRate10g = currentFeed.goldBarRate10g,
                        silverRate1kg = currentFeed.silverBarRate1kg
                    )
                }
            }
        }

        val isOpenNow = widgetInfo.mode == MarketStatusMode.LIVE_MARKET
        val physicalOpenNow = isOpenNow && (!hasReceivedRealApiResponse || currentFeed.hasPhysicalBullionQuotes)

        _isMarketOpen.value = isOpenNow
        _isPhysicalBullionOpen.value = physicalOpenNow
        _marketStatusMode.value = widgetInfo.mode

        when (widgetInfo.mode) {
            MarketStatusMode.LIVE_MARKET -> {
                val minsToClose = (1440 - currentMinutesOfDay).coerceAtLeast(1)
                val h = minsToClose / 60
                val m = minsToClose % 60
                val detail = if (physicalOpenNow) {
                    "Live 1s Feed Active • Closes at 12:00 AM IST (in ${h}h ${m}m)"
                } else {
                    "MCX Open • Physical Desk Closed • Closes at 12:00 AM IST (in ${h}h ${m}m)"
                }
                if (_marketSessionDetail.value != detail) {
                    _marketSessionDetail.value = detail
                }
                val nextStatus = "🟢 LIVE MARKET ($detail)"
                if (_marketStatusText.value != nextStatus) {
                    _marketStatusText.value = nextStatus
                }
            }
            MarketStatusMode.DATA_DELAYED -> {
                val lastTs = WidgetPriceTracker.formatIstTimestamp(_lastValidSyncMs.value).ifBlank { timeString }
                val detail = "Provider Unavailable • Last Valid Quote: $lastTs"
                if (_marketSessionDetail.value != detail) {
                    _marketSessionDetail.value = detail
                }
                val nextStatus = "🟠 DATA DELAYED ($detail)"
                if (_marketStatusText.value != nextStatus) {
                    _marketStatusText.value = nextStatus
                }
            }
            MarketStatusMode.MARKET_CLOSED -> {
                val detail = getMarketReopenNote(cal, serverClosedFlag)
                if (_marketSessionDetail.value != detail) {
                    _marketSessionDetail.value = detail
                }
                val nextStatus = "🔴 MARKET CLOSED ($detail)"
                if (_marketStatusText.value != nextStatus) {
                    _marketStatusText.value = nextStatus
                }
            }
        }
    }

    private fun loadSavedAlerts() {
        try {
            val jsonStr = alertPrefs?.getString("alerts_list_json", null) ?: return
            val arr = org.json.JSONArray(jsonStr)
            val list = mutableListOf<ActivePriceAlert>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val targetPrice = obj.optDouble("targetPrice", 0.0)
                if (targetPrice <= 0.0) continue
                list.add(
                    ActivePriceAlert(
                        id = obj.optString("id", System.currentTimeMillis().toString()),
                        contractId = obj.getString("contractId"),
                        contractSymbol = obj.optString("contractSymbol", ""),
                        targetPrice = targetPrice,
                        isAbove = obj.getBoolean("isAbove"),
                        isTriggered = obj.optBoolean("isTriggered", false),
                        isBuyTarget = obj.optBoolean("isBuyTarget", !obj.getBoolean("isAbove")),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                        triggeredAt = if (obj.has("triggeredAt")) obj.getLong("triggeredAt") else null
                    )
                )
            }
            _priceAlerts.value = list
        } catch (_: Exception) {}
    }

    private fun saveAlertsToDisk() {
        try {
            val arr = org.json.JSONArray()
            for (a in _priceAlerts.value) {
                val obj = org.json.JSONObject().apply {
                    put("id", a.id)
                    put("contractId", a.contractId)
                    put("contractSymbol", a.contractSymbol)
                    put("targetPrice", a.targetPrice)
                    put("isAbove", a.isAbove)
                    put("isTriggered", a.isTriggered)
                    put("isBuyTarget", a.isBuyTarget)
                    put("createdAt", a.createdAt)
                    if (a.triggeredAt != null) put("triggeredAt", a.triggeredAt)
                }
                arr.put(obj)
            }
            alertPrefs?.edit()?.putString("alerts_list_json", arr.toString())?.apply()
        } catch (_: Exception) {}
    }

    fun addPriceAlert(contractId: String, targetPrice: Double, isAbove: Boolean) {
        if (targetPrice <= 0.0 || targetPrice.isNaN() || targetPrice.isInfinite()) return
        val sym = _contracts.value.firstOrNull {
            it.id.equals(contractId, ignoreCase = true) || it.symbol.equals(contractId, ignoreCase = true)
        }?.symbol ?: contractId.uppercase()
        val newAlert = ActivePriceAlert(
            id = System.currentTimeMillis().toString(),
            contractId = contractId,
            contractSymbol = sym,
            targetPrice = targetPrice,
            isAbove = isAbove,
            isBuyTarget = !isAbove
        )
        val updated = _priceAlerts.value.filter { it.contractId != contractId }.toMutableList()
        updated.add(0, newAlert)
        _priceAlerts.value = updated
        saveAlertsToDisk()
        checkPriceAlerts()
    }

    fun removePriceAlert(alertId: String) {
        val updated = _priceAlerts.value.filter { it.id != alertId }
        _priceAlerts.value = updated
        saveAlertsToDisk()
    }

    fun rearmPriceAlert(alertId: String) {
        val alerts = _priceAlerts.value.map {
            if (it.id == alertId) {
                it.copy(isTriggered = false, triggeredAt = null)
            } else it
        }
        _priceAlerts.value = alerts
        saveAlertsToDisk()
        checkPriceAlerts()
    }

    fun checkPriceAlerts() {
        val currentContracts = _contracts.value.associateBy { it.id.lowercase() }
        var hasChanges = false
        val alerts = _priceAlerts.value
        for (alert in alerts) {
            if (alert.isTriggered) continue
            val contract = currentContracts[alert.contractId.lowercase()]
                ?: currentContracts.values.firstOrNull {
                    it.id.equals(alert.contractId, ignoreCase = true) ||
                    it.symbol.equals(alert.contractSymbol, ignoreCase = true) ||
                    it.name.contains(alert.contractId, ignoreCase = true)
                }
                ?: continue
            val effectivePrice = if (contract.ltp > 0.0) contract.ltp else maxOf(contract.bidPrice, contract.askPrice)
            if (effectivePrice <= 0.0) continue
            val hit = if (alert.isAbove) effectivePrice >= alert.targetPrice else effectivePrice <= alert.targetPrice
            if (hit) {
                alert.isTriggered = true
                alert.triggeredAt = System.currentTimeMillis()
                hasChanges = true
                com.example.util.AppDiagnosticsManager.logAlert(contract.symbol, effectivePrice)
                val dir = if (alert.isAbove) "crossed above" else "dropped below"
                val targetType = if (alert.isBuyTarget) "BUY Target Hit" else "SELL Target Hit"
                val ctx = context
                if (ctx != null) {
                    NotificationHelper.createNotificationChannel(ctx)
                    NotificationHelper.sendPriceAlertNotification(
                        context = ctx,
                        notificationId = alert.id.hashCode(),
                        title = "🚨 $targetType: ${contract.symbol}",
                        message = "${contract.name} has $dir ₹${String.format("%,.2f", alert.targetPrice)}! Current Rate: ₹${String.format("%,.2f", effectivePrice)}"
                    )
                }
            }
        }
        if (hasChanges) {
            _priceAlerts.value = alerts.toList()
            saveAlertsToDisk()
        }
    }

    fun shutdown() {
        repositoryScope.cancel()
    }
}
