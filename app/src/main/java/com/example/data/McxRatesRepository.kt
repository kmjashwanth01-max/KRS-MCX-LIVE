package com.example.data

import android.content.Context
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
    private var isLastFetchFailed: Boolean = false

    @Volatile
    private var hasReceivedRealApiResponse: Boolean = false

    private val historyLock = Any()

    @Volatile
    private var lastChartSnapshotMs: Long = 0L

    @Volatile
    private var lastWidgetPushMs: Long = 0L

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

        repositoryScope.launch {
            if (context != null) {
                hasReceivedRealApiResponse = WidgetPriceTracker.hasReceivedRealResponse(context)
                _lastValidSyncMs.value = WidgetPriceTracker.getLastValidSyncMs(context)
                _indicativeRates.value = WidgetPriceTracker.loadIndicativeRates(context)
                val savedGoldHist = WidgetPriceTracker.loadGraphHistory(context, "gold_999")
                val savedSilverHist = WidgetPriceTracker.loadGraphHistory(context, "silver_1kg")
                if (savedGoldHist.isNotEmpty() || savedSilverHist.isNotEmpty()) {
                    synchronized(historyLock) {
                        val merged = _historyMap.value.toMutableMap()
                        if (savedGoldHist.isNotEmpty()) {
                            val liveGold = merged["gold_999"].orEmpty()
                            merged["gold_999"] = (savedGoldHist + liveGold).takeLast(120)
                        }
                        if (savedSilverHist.isNotEmpty()) {
                            val liveSilver = merged["silver_1kg"].orEmpty()
                            merged["silver_1kg"] = (savedSilverHist + liveSilver).takeLast(120)
                        }
                        _historyMap.value = merged
                    }
                }
            }
            loadSavedAlerts()
        }

        // Start dedicated 1-second clock & market status heartbeat (never stalls on network latency)
        startOneSecondClockAndStatusLoop()
        // Start continuous 24-hour 1-second live stream polling strictly across Vijay Bullion + Ravindran
        startOneSecondFeedLoop()
    }

    private fun startOneSecondClockAndStatusLoop() {
        repositoryScope.launch {
            while (isActive) {
                val tickStartMs = System.currentTimeMillis()
                try {
                    val currentFeed = _activeVijayFeed.value
                    updateMarketStatus(currentFeed)
                    val snapshotContracts = _contracts.value
                    if (tickStartMs - lastChartSnapshotMs >= 950L && snapshotContracts.isNotEmpty()) {
                        appendChartPoints(tickStartMs, snapshotContracts)
                    }
                    if (context != null &&
                        WidgetPriceTracker.hasActiveWidgetsCached(context) &&
                        (tickStartMs - lastWidgetPushMs) >= 1800L
                    ) {
                        lastWidgetPushMs = tickStartMs
                        WidgetPriceTracker.recordRepoPush()
                        val dirs = WidgetPriceTracker.updateWithFeed(
                            context = context,
                            newFeed = currentFeed,
                            markRealApi = hasReceivedRealApiResponse
                        )
                        runCatching { BullionAppWidgetProvider.updateAllWidgetsWithDirections(context, currentFeed, dirs, hasReceivedRealApiResponse) }
                        runCatching { SilverAppWidgetProvider.updateAllWidgetsWithDirections(context, currentFeed, dirs, hasReceivedRealApiResponse) }
                        runCatching { GoldGraphAppWidgetProvider.updateAllWidgetsWithDirections(context, currentFeed, dirs, hasReceivedRealApiResponse) }
                        runCatching { SilverGraphAppWidgetProvider.updateAllWidgetsWithDirections(context, currentFeed, dirs, hasReceivedRealApiResponse) }
                    }
                } catch (_: Exception) {}
                val elapsed = System.currentTimeMillis() - tickStartMs
                val sleepMs = (1000L - elapsed).coerceIn(150L, 1000L)
                delay(sleepMs) // Strict drift-compensated 1-second tick without fault
            }
        }
    }

    private fun appendChartPoints(now: Long, contractsList: List<CommodityContract>) {
        if (contractsList.isEmpty()) return
        var goldLtp = 0.0
        var silverLtp = 0.0
        synchronized(historyLock) {
            lastChartSnapshotMs = now
            val currentHistory = _historyMap.value.toMutableMap()
            for (c in contractsList) {
                if (c.id == "gold_999") goldLtp = c.ltp
                if (c.id == "silver_1kg") silverLtp = c.ltp
                val list = currentHistory[c.id]?.toMutableList() ?: mutableListOf()
                list.add(PricePoint(timestamp = now, price = c.ltp))
                if (list.size > 120) {
                    list.removeAt(0)
                }
                currentHistory[c.id] = list
            }
            _historyMap.value = currentHistory
        }
        if (context != null && hasReceivedRealApiResponse && (goldLtp > 10000.0 || silverLtp > 10000.0)) {
            WidgetPriceTracker.recordGraphPoints(context, goldLtp, silverLtp, now)
        }
    }

    private fun startOneSecondFeedLoop() {
        repositoryScope.launch {
            var lastValidFeed: VijayBullionFeed = _activeVijayFeed.value
            var lastNetworkFeed: VijayBullionFeed? = null
            while (isActive) {
                val cycleStartMs = System.currentTimeMillis()
                try {
                    val cal = getIstCalendar()
                    val isScheduledOpen = isMcxMarketOpenForCalendar(cal)

                    // If background widget service synced a fresher verified tick, adopt it before validation
                    if (context != null && WidgetPriceTracker.hasReceivedRealResponse(context)) {
                        val trackerSyncMs = WidgetPriceTracker.getLastValidSyncMs(context)
                        if (trackerSyncMs > _lastValidSyncMs.value) {
                            lastValidFeed = WidgetPriceTracker.loadLastFeed(context)
                            _lastValidSyncMs.value = trackerSyncMs
                        }
                    }

                    // Seamless 24-hour 1-second polling across primary live bullion feed + backup
                    val rawFeed = withTimeoutOrNull(1850L) {
                        VijayBullionApiClient.fetchLatestBroadcast()
                    }
                    val syncNow = System.currentTimeMillis()

                    val liveFeed = if (rawFeed != null) {
                        val effectiveRaw = rawFeed.copy(isOfflineFeedActive = false)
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
                            _indicativeRates.value = derivedInd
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
                    _activeVijayFeed.value = liveFeed
                    if (rawFeed != null) {
                        com.example.util.AppDiagnosticsManager.logSyncSuccess(liveFeed.serverTime)
                        if (context != null) {
                            WidgetPriceTracker.updateWithFeed(context, liveFeed, markRealApi = true)
                        }
                    }
                    updateMarketStatus(liveFeed)
                    updateContractsFromFeed(liveFeed, isInitial = false)
                    generateCityRates(liveFeed)
                    generateOrderBook(liveFeed)
                    checkPriceAlerts()
                    if (context != null && WidgetPriceTracker.hasActiveWidgetsCached(context)) {
                        lastWidgetPushMs = System.currentTimeMillis()
                        WidgetPriceTracker.recordRepoPush()
                        val widgetSynced = rawFeed != null || (hasReceivedRealApiResponse && !isLastFetchFailed)
                        val dirs = WidgetPriceTracker.getCachedDirections(context)
                        runCatching { BullionAppWidgetProvider.updateAllWidgetsWithDirections(context, liveFeed, dirs, widgetSynced) }
                        runCatching { SilverAppWidgetProvider.updateAllWidgetsWithDirections(context, liveFeed, dirs, widgetSynced) }
                        runCatching { GoldGraphAppWidgetProvider.updateAllWidgetsWithDirections(context, liveFeed, dirs, widgetSynced) }
                        runCatching { SilverGraphAppWidgetProvider.updateAllWidgetsWithDirections(context, liveFeed, dirs, widgetSynced) }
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
                    _activeVijayFeed.value = recoveryFeed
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
            val cached = activeDailyHighLow ?: WidgetPriceTracker.loadDailyCommodityHighLow(context, currentSessionKey)
            if (cached.sessionDateKey != currentSessionKey) {
                WidgetPriceTracker.loadDailyCommodityHighLow(context, currentSessionKey)
            } else {
                cached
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
                loaded
            }
        } else {
            com.example.widget.MarketOpenBaselines()
        }

        val sessionOpens = if (context != null) {
            WidgetPriceTracker.loadSessionOpenPrices(context)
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
        val baseGoldHigh = if (dailyHl.gold999High in (goldLtp * 0.95)..(goldLtp * 1.05)) {
            dailyHl.gold999High
        } else if (prevGoldHigh in (goldLtp * 0.95)..(goldLtp * 1.05)) {
            prevGoldHigh
        } else {
            goldLtp
        }
        val baseGoldLow = if (dailyHl.gold999Low in (goldLtp * 0.95)..(goldLtp * 1.05)) {
            dailyHl.gold999Low
        } else if (prevGoldLow in (goldLtp * 0.95)..(goldLtp * 1.05)) {
            prevGoldLow
        } else {
            goldLtp
        }
        val goldHigh = maxOf(baseGoldHigh, goldLtp, goldBid, goldAsk)
        val goldLow = minOf(baseGoldLow, goldLtp, goldBid, goldAsk)
        val goldExpiry = resolveDynamicMcxExpiryLabel(isSilver = false)
        val silverExpiry = resolveDynamicMcxExpiryLabel(isSilver = true)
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
        val baseSilverHigh = if (dailyHl.silver1kgHigh in (silverLtp * 0.95)..(silverLtp * 1.05)) {
            dailyHl.silver1kgHigh
        } else if (prevSilverHigh in (silverLtp * 0.95)..(silverLtp * 1.05)) {
            prevSilverHigh
        } else {
            silverLtp
        }
        val baseSilverLow = if (dailyHl.silver1kgLow in (silverLtp * 0.95)..(silverLtp * 1.05)) {
            dailyHl.silver1kgLow
        } else if (prevSilverLow in (silverLtp * 0.95)..(silverLtp * 1.05)) {
            prevSilverLow
        } else {
            silverLtp
        }
        val silverHigh = maxOf(baseSilverHigh, silverLtp, silverBid, silverAsk)
        val silverLow = minOf(baseSilverLow, silverLtp, silverBid, silverAsk)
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
        val apiMcxGoldHigh = if (feed.mcxGoldHigh in mcxGoldLtp..(mcxGoldLtp * 1.04)) feed.mcxGoldHigh else mcxGoldLtp
        val apiMcxGoldLow = if (feed.mcxGoldLow in (mcxGoldLtp * 0.96)..mcxGoldLtp) feed.mcxGoldLow else mcxGoldLtp
        val baseMcxGoldHigh = if (dailyHl.mcxGoldHigh in (mcxGoldLtp * 0.95)..(mcxGoldLtp * 1.05)) {
            dailyHl.mcxGoldHigh
        } else if (prevMcxGoldHigh in (mcxGoldLtp * 0.95)..(mcxGoldLtp * 1.05)) {
            prevMcxGoldHigh
        } else {
            apiMcxGoldHigh
        }
        val baseMcxGoldLow = if (dailyHl.mcxGoldLow in (mcxGoldLtp * 0.95)..(mcxGoldLtp * 1.05)) {
            dailyHl.mcxGoldLow
        } else if (prevMcxGoldLow in (mcxGoldLtp * 0.95)..(mcxGoldLtp * 1.05)) {
            prevMcxGoldLow
        } else {
            apiMcxGoldLow
        }
        val mcxGoldHigh = maxOf(baseMcxGoldHigh, mcxGoldLtp, mcxGoldBid, mcxGoldAsk, apiMcxGoldHigh)
        val mcxGoldLow = minOf(baseMcxGoldLow, mcxGoldLtp, mcxGoldBid, mcxGoldAsk, apiMcxGoldLow)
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
        val apiMcxSilverHigh = if (feed.mcxSilverHigh in mcxSilverLtp..(mcxSilverLtp * 1.04)) feed.mcxSilverHigh else mcxSilverLtp
        val apiMcxSilverLow = if (feed.mcxSilverLow in (mcxSilverLtp * 0.96)..mcxSilverLtp) feed.mcxSilverLow else mcxSilverLtp
        val baseMcxSilverHigh = if (dailyHl.mcxSilverHigh in (mcxSilverLtp * 0.95)..(mcxSilverLtp * 1.05)) {
            dailyHl.mcxSilverHigh
        } else if (prevMcxSilverHigh in (mcxSilverLtp * 0.95)..(mcxSilverLtp * 1.05)) {
            prevMcxSilverHigh
        } else {
            apiMcxSilverHigh
        }
        val baseMcxSilverLow = if (dailyHl.mcxSilverLow in (mcxSilverLtp * 0.95)..(mcxSilverLtp * 1.05)) {
            dailyHl.mcxSilverLow
        } else if (prevMcxSilverLow in (mcxSilverLtp * 0.95)..(mcxSilverLtp * 1.05)) {
            prevMcxSilverLow
        } else {
            apiMcxSilverLow
        }
        val mcxSilverHigh = maxOf(baseMcxSilverHigh, mcxSilverLtp, mcxSilverBid, mcxSilverAsk, apiMcxSilverHigh)
        val mcxSilverLow = minOf(baseMcxSilverLow, mcxSilverLtp, mcxSilverBid, mcxSilverAsk, apiMcxSilverLow)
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
        val apiSpotGoldHigh = if (feed.spotGoldHigh in spotGoldBid..(spotGoldBid * 1.04)) feed.spotGoldHigh else spotGoldBid
        val apiSpotGoldLow = if (feed.spotGoldLow in (spotGoldBid * 0.96)..spotGoldBid) feed.spotGoldLow else spotGoldBid
        val baseSpotGoldHigh = if (dailyHl.spotGoldHigh in (spotGoldBid * 0.95)..(spotGoldBid * 1.05)) {
            dailyHl.spotGoldHigh
        } else if (prevSpotGoldHigh in (spotGoldBid * 0.95)..(spotGoldBid * 1.05)) {
            prevSpotGoldHigh
        } else {
            apiSpotGoldHigh
        }
        val baseSpotGoldLow = if (dailyHl.spotGoldLow in (spotGoldBid * 0.95)..(spotGoldBid * 1.05)) {
            dailyHl.spotGoldLow
        } else if (prevSpotGoldLow in (spotGoldBid * 0.95)..(spotGoldBid * 1.05)) {
            prevSpotGoldLow
        } else {
            apiSpotGoldLow
        }
        val safeOpenGoldHl = spotGoldOpen.takeIf { it in (spotGoldBid * 0.95)..(spotGoldBid * 1.05) } ?: spotGoldBid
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
        val apiSpotSilverHigh = if (feed.spotSilverHigh in spotSilverBid..(spotSilverBid * 1.04)) feed.spotSilverHigh else spotSilverBid
        val apiSpotSilverLow = if (feed.spotSilverLow in (spotSilverBid * 0.96)..spotSilverBid) feed.spotSilverLow else spotSilverBid
        val baseSpotSilverHigh = if (dailyHl.spotSilverHigh in (spotSilverBid * 0.95)..(spotSilverBid * 1.05)) {
            dailyHl.spotSilverHigh
        } else if (prevSpotSilverHigh in (spotSilverBid * 0.95)..(spotSilverBid * 1.05)) {
            prevSpotSilverHigh
        } else {
            apiSpotSilverHigh
        }
        val baseSpotSilverLow = if (dailyHl.spotSilverLow in (spotSilverBid * 0.95)..(spotSilverBid * 1.05)) {
            dailyHl.spotSilverLow
        } else if (prevSpotSilverLow in (spotSilverBid * 0.95)..(spotSilverBid * 1.05)) {
            prevSpotSilverLow
        } else {
            apiSpotSilverLow
        }
        val safeOpenSilverHl = spotSilverOpen.takeIf { it in (spotSilverBid * 0.95)..(spotSilverBid * 1.05) } ?: spotSilverBid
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
        val apiSpotInrHigh = if (feed.spotInrHigh in spotInrBid..(spotInrBid * 1.04)) feed.spotInrHigh else spotInrBid
        val apiSpotInrLow = if (feed.spotInrLow in (spotInrBid * 0.96)..spotInrBid) feed.spotInrLow else spotInrBid
        val baseSpotInrHigh = if (dailyHl.spotInrHigh in (spotInrBid * 0.95)..(spotInrBid * 1.05)) {
            dailyHl.spotInrHigh
        } else if (prevSpotInrHigh in (spotInrBid * 0.95)..(spotInrBid * 1.05)) {
            prevSpotInrHigh
        } else {
            apiSpotInrHigh
        }
        val baseSpotInrLow = if (dailyHl.spotInrLow in (spotInrBid * 0.95)..(spotInrBid * 1.05)) {
            dailyHl.spotInrLow
        } else if (prevSpotInrLow in (spotInrBid * 0.95)..(spotInrBid * 1.05)) {
            prevSpotInrLow
        } else {
            apiSpotInrLow
        }
        val safeOpenInrHl = spotInrOpen.takeIf { it in (spotInrBid * 0.95)..(spotInrBid * 1.05) } ?: spotInrBid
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
        activeDailyHighLow = updatedDailyHl
        if (context != null) {
            WidgetPriceTracker.saveDailyCommodityHighLow(context, updatedDailyHl)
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
        _contracts.value = updatedList

        // Append to history points for live 1-second chart (retain last 120 seconds)
        appendChartPoints(System.currentTimeMillis(), updatedList)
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
                _marketSessionDetail.value = detail
                _marketStatusText.value = "🟢 LIVE MARKET ($detail) • Live: $timeString"
            }
            MarketStatusMode.DATA_DELAYED -> {
                val lastTs = WidgetPriceTracker.formatIstTimestamp(_lastValidSyncMs.value).ifBlank { timeString }
                val detail = "Provider Unavailable • Last Valid Quote: $lastTs"
                _marketSessionDetail.value = detail
                _marketStatusText.value = "🟠 DATA DELAYED ($detail)"
            }
            MarketStatusMode.MARKET_CLOSED -> {
                val detail = getMarketReopenNote(cal, serverClosedFlag)
                _marketSessionDetail.value = detail
                _marketStatusText.value = "🔴 MARKET CLOSED ($detail) • $timeString"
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
