package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import com.example.data.VijayBullionFeed
import com.example.model.PricePoint
import com.example.model.PriceTickDirection
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToLong

data class WidgetTickDirections(
    val gold999: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val silver1kg: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val mcxGold: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val mcxSilver: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val spotGoldCent: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val spotSilverCent: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val spotInr: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val gold999Buy: PriceTickDirection = gold999,
    val silver1kgBuy: PriceTickDirection = silver1kg,
    val mcxGoldBuy: PriceTickDirection = mcxGold,
    val mcxGoldSell: PriceTickDirection = mcxGold,
    val mcxSilverBuy: PriceTickDirection = mcxSilver,
    val mcxSilverSell: PriceTickDirection = mcxSilver,
    val spotGoldBuy: PriceTickDirection = spotGoldCent,
    val spotGoldSell: PriceTickDirection = spotGoldCent,
    val spotSilverBuy: PriceTickDirection = spotSilverCent,
    val spotSilverSell: PriceTickDirection = spotSilverCent,
    val spotInrBuy: PriceTickDirection = spotInr,
    val spotInrSell: PriceTickDirection = spotInr
)

data class WidgetTickDeltas(
    val gold999: Double = 0.0,
    val silver1kg: Double = 0.0,
    val mcxGold: Double = 0.0,
    val mcxSilver: Double = 0.0,
    val spotGoldCent: Double = 0.0,
    val spotSilverCent: Double = 0.0,
    val spotInr: Double = 0.0
)

data class PersistedPhysicalHighLow(
    val goldHigh: Double,
    val goldLow: Double,
    val silverHigh: Double,
    val silverLow: Double
)

/**
 * Tracks the day's true highest and lowest rates across Physical Bullion, MCX Futures (DESC),
 * and Spot Cent markets. Keyed by trading session date (IST) so H and L lively update while
 * market is open, are safely preserved when market closes, and cleanly reset everyday at market open.
 */
data class DailyCommodityHighLow(
    val sessionDateKey: String = "",
    val gold999High: Double = 0.0,
    val gold999Low: Double = 0.0,
    val silver1kgHigh: Double = 0.0,
    val silver1kgLow: Double = 0.0,
    val mcxGoldHigh: Double = 0.0,
    val mcxGoldLow: Double = 0.0,
    val mcxSilverHigh: Double = 0.0,
    val mcxSilverLow: Double = 0.0,
    val spotGoldHigh: Double = 0.0,
    val spotGoldLow: Double = 0.0,
    val spotSilverHigh: Double = 0.0,
    val spotSilverLow: Double = 0.0,
    val spotInrHigh: Double = 0.0,
    val spotInrLow: Double = 0.0
)

/**
 * Persisted reference prices captured on every trading-day market open (Mon-Fri 09:00 AM IST).
 * When a new trading session opens, the prior session's last-updated prices become the baseline
 * so both widgets and the app accurately show how much price increased or decreased (`Chg`).
 */
data class MarketOpenBaselines(
    val sessionDateKey: String = "",
    val gold999: Double = 0.0,
    val silver1kg: Double = 0.0,
    val mcxGold: Double = 0.0,
    val mcxSilver: Double = 0.0,
    val spotGoldCent: Double = 0.0,
    val spotSilverCent: Double = 0.0,
    val spotInr: Double = 0.0
)

/**
 * Distinct persisted current-trading-day opening prices (`open`), strictly separate from
 * previous trading day closing prices (`MarketOpenBaselines` / `previousClose`).
 */
data class SessionOpenPrices(
    val sessionDateKey: String = "",
    val gold999: Double = 0.0,
    val silver1kg: Double = 0.0,
    val mcxGold: Double = 0.0,
    val mcxSilver: Double = 0.0,
    val spotGoldCent: Double = 0.0,
    val spotSilverCent: Double = 0.0,
    val spotInr: Double = 0.0,
    val openRecordedAtMs: Long = 0L
)

/**
 * Cross-device daily trading session snapshot synced via `/daily_sessions/{sessionDateKey}`.
 * Ensures late-opening devices adopt the earliest recorded session Open/PrevClose and the
 * widest combined intraday High/Low across all 7 contracts.
 */
data class SharedDailySession(
    val sessionDateKey: String = "",
    val openRecordedAtMs: Long = 0L,
    val opens: SessionOpenPrices = SessionOpenPrices(),
    val prevCloses: MarketOpenBaselines = MarketOpenBaselines(),
    val highLow: DailyCommodityHighLow = DailyCommodityHighLow(),
    val updatedAtMs: Long = 0L
)

data class PriceChangeMetrics(
    val change: Double = 0.0,
    val changePercent: Double = 0.0
) {
    val isPositive: Boolean get() = change > 0.0001
    val isNegative: Boolean get() = change < -0.0001
    val isZero: Boolean get() = !isPositive && !isNegative
}

/**
 * Tracks real-time 1-second price movement directions (Green = UP, Red = DOWN, Grey = No Change),
 * separate previous-trading-day closing baselines (for daily `Change` & `%`) and current-session Open prices,
 * persists exact Double quotes, sync timestamps, and indicative INR rates across restarts.
 */
object WidgetPriceTracker {

    private const val PREFS_NAME = "krs_widget_tick_prefs"

    val COLOR_UP: Int = Color.parseColor("#00E676")
    val COLOR_DOWN: Int = Color.parseColor("#FF5252")
    val COLOR_NEUTRAL: Int = Color.parseColor("#B0B8C4")

    val SUB_COLOR_UP: Int = Color.parseColor("#69F0AE")
    val SUB_COLOR_DOWN: Int = Color.parseColor("#FF8A80")
    val SUB_COLOR_NEUTRAL: Int = Color.parseColor("#9E9EA8")

    @Volatile
    private var cachedFeed: VijayBullionFeed? = null

    @Volatile
    private var cachedDirections: WidgetTickDirections = WidgetTickDirections()

    @Volatile
    private var cachedTickDeltas: WidgetTickDeltas = WidgetTickDeltas()

    @Volatile
    private var cachedBaselines: MarketOpenBaselines? = null

    @Volatile
    private var cachedLastLiveCloseBaselines: MarketOpenBaselines? = null

    @Volatile
    private var cachedSessionOpens: SessionOpenPrices? = null

    @Volatile
    private var cachedIndicativeRates: com.example.model.IndicativeInrRates? = null

    private val lastRepoPushMsAtomic = AtomicLong(0L)

    @Volatile
    private var hasRealApi: Boolean = false

    @Volatile
    private var spotNineAmSchemaChecked: Boolean = false

    private val graphHistoryLock = Any()
    private const val MAX_PERSISTED_GRAPH_POINTS = 90
    private var cachedGoldGraphHistory: MutableList<PricePoint>? = null
    private var cachedSilverGraphHistory: MutableList<PricePoint>? = null

    @Volatile
    private var lastGraphPersistMs: Long = 0L

    @Volatile
    private var cachedDailyHighLow: DailyCommodityHighLow? = null

    @Volatile
    private var cachedHasActiveWidgets: Boolean = false

    @Volatile
    private var lastActiveWidgetsCheckMs: Long = 0L

    @Volatile
    private var cachedLastValidSyncMs: Long = -1L

    @Volatile
    private var cachedLastSyncFailed: Boolean? = null

    @Volatile
    private var lastValidSyncDiskWriteMs: Long = 0L

    @Volatile
    private var lastFeedPersistMs: Long = 0L

    @Volatile
    private var lastLiveClosePersistMs: Long = 0L

    @Volatile
    private var lastIndicativePersistMs: Long = 0L

    @Synchronized
    private fun ensureSpotNineAmSchemaMigrated(context: Context) {
        if (spotNineAmSchemaChecked) return
        spotNineAmSchemaChecked = true
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (!prefs.getBoolean("vijay_ravindran_only_baselines_v3", false)) {
                prefs.edit()
                    .remove("baseline_gold_999").remove("d_baseline_gold_999")
                    .remove("baseline_silver_1kg").remove("d_baseline_silver_1kg")
                    .remove("baseline_mcx_gold").remove("d_baseline_mcx_gold")
                    .remove("baseline_mcx_silver").remove("d_baseline_mcx_silver")
                    .remove("baseline_spot_gold").remove("d_baseline_spot_gold")
                    .remove("baseline_spot_silver").remove("d_baseline_spot_silver")
                    .remove("baseline_spot_inr").remove("d_baseline_spot_inr")
                    .remove("baseline_session_date")
                    .remove("open_gold_999").remove("d_open_gold_999")
                    .remove("open_silver_1kg").remove("d_open_silver_1kg")
                    .remove("open_mcx_gold").remove("d_open_mcx_gold")
                    .remove("open_mcx_silver").remove("d_open_mcx_silver")
                    .remove("open_spot_gold").remove("d_open_spot_gold")
                    .remove("open_spot_silver").remove("d_open_spot_silver")
                    .remove("open_spot_inr").remove("d_open_spot_inr")
                    .remove("open_session_date")
                    .remove("open_recorded_at_ms")
                    .remove("ind_xau_prev_close").remove("d_ind_xau_prev_close")
                    .remove("ind_xag_prev_close").remove("d_ind_xag_prev_close")
                    .remove("ind_inr_prev_close").remove("d_ind_inr_prev_close")
                    .remove("ind_xau_open").remove("d_ind_xau_open")
                    .remove("ind_xag_open").remove("d_ind_xag_open")
                    .remove("ind_inr_open").remove("d_ind_inr_open")
                    .remove("ind_mcx_gold_last").remove("d_ind_mcx_gold_last")
                    .remove("ind_mcx_gold_prev_close").remove("d_ind_mcx_gold_prev_close")
                    .remove("ind_mcx_gold_open").remove("d_ind_mcx_gold_open")
                    .remove("ind_mcx_gold_high").remove("d_ind_mcx_gold_high")
                    .remove("ind_mcx_gold_low").remove("d_ind_mcx_gold_low")
                    .remove("ind_mcx_silver_last").remove("d_ind_mcx_silver_last")
                    .remove("ind_mcx_silver_prev_close").remove("d_ind_mcx_silver_prev_close")
                    .remove("ind_mcx_silver_open").remove("d_ind_mcx_silver_open")
                    .remove("ind_mcx_silver_high").remove("d_ind_mcx_silver_high")
                    .remove("ind_mcx_silver_low").remove("d_ind_mcx_silver_low")
                    .remove("ind_fetched_ms")
                    .remove("ind_source_label")
                    .remove("spot_9am_anchored_session")
                    .remove("rolled_over_physical_session")
                    .remove("coldstart_phys_gold_session")
                    .remove("coldstart_phys_silver_session")
                    .putBoolean("vijay_ravindran_only_baselines_v3", true)
                    .apply()
                cachedBaselines = null
                cachedSessionOpens = null
                cachedIndicativeRates = null
            }
            // One-time fix for 2026-12-24: correct stale midday-latched Silver 1kg open (₹152,000 -> ₹149,500)
            // without affecting future trading sessions.
            if (!prefs.getBoolean("silver_open_fix_2026_12_24_applied", false)) {
                val todayKey = getTradingSessionDateKey()
                val editor = prefs.edit().putBoolean("silver_open_fix_2026_12_24_applied", true)
                if (todayKey == "2026-12-24") {
                    val existingOpenDate = prefs.getString("open_session_date", "").orEmpty()
                    if (existingOpenDate != "2026-12-24") {
                        editor
                            .remove("open_gold_999")
                            .remove("open_mcx_gold")
                            .remove("open_mcx_silver")
                            .remove("open_spot_gold")
                            .remove("open_spot_silver")
                            .remove("open_spot_inr")
                    }
                    editor
                        .putString("open_session_date", "2026-12-24")
                        .putLong("open_recorded_at_ms", 1L)
                        .putExactDouble("open_silver_1kg", 149500.0)
                    val curLow = prefs.getExactDouble("daily_silver1kg_low", 0.0)
                    if (curLow <= 0.0 || curLow > 149500.0) {
                        editor.putExactDouble("daily_silver1kg_low", 149500.0)
                        editor.putExactDouble("phys_silver_low", 149500.0)
                    }
                    cachedSessionOpens = null
                    cachedDailyHighLow = null
                }
                editor.apply()
            }
        }
    }

    fun recordRepoPush(nowMs: Long = System.currentTimeMillis()) {
        lastRepoPushMsAtomic.set(nowMs)
    }

    /**
     * Atomically claims the next widget broadcast slot so concurrent repository loops
     * never double-push RemoteViews or bitmaps inside the same cadence window.
     */
    fun tryClaimWidgetPush(nowMs: Long = System.currentTimeMillis(), minIntervalMs: Long = 950L): Boolean {
        while (true) {
            val prev = lastRepoPushMsAtomic.get()
            if (prev > 0L && (nowMs - prev) < minIntervalMs) {
                return false
            }
            if (lastRepoPushMsAtomic.compareAndSet(prev, nowMs)) {
                return true
            }
        }
    }

    fun shouldBackgroundServicePoll(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (com.example.KrsApplication.isAppInForeground) return false
        return (nowMs - lastRepoPushMsAtomic.get()) > 1500L
    }

    /**
     * Returns the active IST trading-session key (`yyyy-MM-dd`).
     * Market opens Mon-Fri at 09:00 AM IST:
     * - Mon-Fri >= 09:00 AM -> today's IST date
     * - Mon-Fri < 09:00 AM (overnight closed) or Sat/Sun -> the most recent weekday session's date,
     *   preserving the prior session's daily movement until the next 09:00 AM IST market open triggers rollover.
     */
    private val istTz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    private val sessionDateFormatTL = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = istTz
        }
    }
    private val istTimestampFormatTL = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("hh:mm:ss a 'IST'", Locale.ENGLISH).apply {
            timeZone = istTz
        }
    }
    private val istCompactFormatTL = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("hh:mm a", Locale.ENGLISH).apply {
            timeZone = istTz
        }
    }

    fun getTradingSessionDateKey(cal: Calendar = Calendar.getInstance(istTz)): String {
        val effectiveCal = (cal.clone() as Calendar).apply {
            timeZone = istTz
        }
        val dow = effectiveCal.get(Calendar.DAY_OF_WEEK)
        val hour = effectiveCal.get(Calendar.HOUR_OF_DAY)
        when {
            dow == Calendar.SATURDAY -> effectiveCal.add(Calendar.DAY_OF_MONTH, -1)
            dow == Calendar.SUNDAY -> effectiveCal.add(Calendar.DAY_OF_MONTH, -2)
            dow == Calendar.MONDAY && hour < 9 -> effectiveCal.add(Calendar.DAY_OF_MONTH, -3)
            dow in Calendar.TUESDAY..Calendar.FRIDAY && hour < 9 -> effectiveCal.add(Calendar.DAY_OF_MONTH, -1)
        }
        val sdf = sessionDateFormatTL.get() ?: SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = istTz
        }
        return sdf.format(effectiveCal.time)
    }

    /**
     * Calculates daily price movement strictly against the previous trading day's closing price:
     * Price Difference = Latest Price - Previous Trading Day Closing Price
     * Percentage Change = (Price Difference / Previous Trading Day Closing Price) * 100
     */
    fun computePriceChange(currentPrice: Double, previousClosingPrice: Double): PriceChangeMetrics {
        if (currentPrice <= 0.0 || previousClosingPrice <= 0.0 || !currentPrice.isFinite() || !previousClosingPrice.isFinite()) {
            return PriceChangeMetrics(0.0, 0.0)
        }
        val diff = currentPrice - previousClosingPrice
        val pct = (diff / previousClosingPrice) * 100.0
        return PriceChangeMetrics(change = diff, changePercent = pct)
    }

    /**
     * Formats exact movement indicator line:
     * - Positive: `▲ +₹1,910 (+1.44%)` / `▲ +$12.40 (+0.31%)`
     * - Negative: `▼ -₹850 (-0.63%)` / `▼ -$0.45 (-0.86%)`
     * - Zero:     `• ₹0 (0.00%)` / `• $0.00 (0.00%)`
     */
    fun formatMovementLine(
        metrics: PriceChangeMetrics,
        twoDecimals: Boolean = false,
        currencySymbol: String = "₹"
    ): String {
        val absDiff = abs(metrics.change)
        val absPct = abs(metrics.changePercent)
        val arrow = when {
            metrics.isPositive -> "▲"
            metrics.isNegative -> "▼"
            else -> "•"
        }
        val sign = when {
            metrics.isPositive -> "+"
            metrics.isNegative -> "-"
            else -> ""
        }
        val formattedDiff = when {
            metrics.isZero && !twoDecimals -> "0"
            metrics.isZero && twoDecimals -> "0.00"
            twoDecimals -> String.format(Locale.US, "%,.2f", absDiff)
            absDiff >= 100.0 -> String.format(Locale.US, "%,.0f", absDiff)
            else -> String.format(Locale.US, "%,.2f", absDiff)
        }
        val formattedPct = String.format(Locale.US, "%.2f", absPct)
        return "$arrow $sign$currencySymbol$formattedDiff ($sign$formattedPct%)"
    }

    fun formatChangeLabel(
        metrics: PriceChangeMetrics,
        twoDecimals: Boolean = false,
        includeRupeeSymbol: Boolean = false,
        prefix: String = "Chg: "
    ): String {
        val absDiff = abs(metrics.change)
        val absPct = abs(metrics.changePercent)
        val sign = when {
            metrics.isPositive -> "+"
            metrics.isNegative -> "-"
            else -> ""
        }
        val currencyPrefix = if (includeRupeeSymbol) "₹" else ""
        val formattedDiff = when {
            twoDecimals -> String.format(Locale.US, "%,.2f", absDiff)
            absDiff >= 100.0 || absDiff == 0.0 -> String.format(Locale.US, "%,.0f", absDiff)
            else -> String.format(Locale.US, "%,.2f", absDiff)
        }
        val formattedPct = String.format(Locale.US, "%.2f", absPct)
        return "$prefix$sign$currencyPrefix$formattedDiff ($sign$formattedPct%)"
    }

    fun changeColorInt(metrics: PriceChangeMetrics): Int = when {
        metrics.isPositive -> SUB_COLOR_UP
        metrics.isNegative -> SUB_COLOR_DOWN
        else -> SUB_COLOR_NEUTRAL
    }

    fun colorForDirection(direction: PriceTickDirection): Int = when (direction) {
        PriceTickDirection.UP -> COLOR_UP
        PriceTickDirection.DOWN -> COLOR_DOWN
        PriceTickDirection.UNCHANGED -> COLOR_NEUTRAL
    }

    /**
     * Resolves a guaranteed Green (UP) or Red (DOWN) display direction for BUY/SELL/LTP rates.
     * Holds the last directional tick across pauses/market close; if UNCHANGED, compares against
     * previous close / session open and defaults to UP (Green) so displayed prices never turn white.
     */
    fun resolveDisplayDirection(
        tickDir: PriceTickDirection?,
        currentPrice: Double,
        previousClosePrice: Double = 0.0,
        openPrice: Double = 0.0
    ): PriceTickDirection {
        if (tickDir == PriceTickDirection.UP || tickDir == PriceTickDirection.DOWN) {
            return tickDir
        }
        if (currentPrice > 0.0 && previousClosePrice > 0.0) {
            if (currentPrice > previousClosePrice + 0.0001) return PriceTickDirection.UP
            if (currentPrice < previousClosePrice - 0.0001) return PriceTickDirection.DOWN
        }
        if (currentPrice > 0.0 && openPrice > 0.0) {
            if (currentPrice > openPrice + 0.0001) return PriceTickDirection.UP
            if (currentPrice < openPrice - 0.0001) return PriceTickDirection.DOWN
        }
        return PriceTickDirection.UP
    }

    fun subColorForDirection(direction: PriceTickDirection): Int = when (direction) {
        PriceTickDirection.UP -> SUB_COLOR_UP
        PriceTickDirection.DOWN -> SUB_COLOR_DOWN
        PriceTickDirection.UNCHANGED -> SUB_COLOR_NEUTRAL
    }

    fun arrowForDirection(direction: PriceTickDirection): String = when (direction) {
        PriceTickDirection.UP -> "▲"
        PriceTickDirection.DOWN -> "▼"
        PriceTickDirection.UNCHANGED -> "•"
    }

    /**
     * Formats exact 1-second tick increase/decrease amount for widgets:
     * - Increase: `▲ +₹50` or `▲ +$1.25`
     * - Decrease: `▼ -₹30` or `▼ -$0.45`
     * - No tick yet: `• ₹0` or `• $0.00`
     */
    fun formatTickDeltaLine(
        delta: Double,
        twoDecimals: Boolean = false,
        currencySymbol: String = "₹"
    ): String {
        if (!delta.isFinite() || abs(delta) <= 0.0001) {
            val zeroStr = if (twoDecimals) "0.00" else "0"
            return "• $currencySymbol$zeroStr"
        }
        val isUp = delta > 0.0
        val arrow = if (isUp) "▲" else "▼"
        val sign = if (isUp) "+" else "-"
        val absDiff = abs(delta)
        val formatted = when {
            twoDecimals -> String.format(Locale.US, "%,.2f", absDiff)
            absDiff >= 100.0 || abs(absDiff - absDiff.roundToLong()) < 0.01 -> String.format(Locale.US, "%,.0f", absDiff)
            else -> String.format(Locale.US, "%,.2f", absDiff)
        }
        return "$arrow $sign$currencySymbol$formatted"
    }

    fun colorForTickDelta(delta: Double): Int = when {
        delta > 0.0001 -> COLOR_UP
        delta < -0.0001 -> COLOR_DOWN
        else -> COLOR_NEUTRAL
    }

    private fun SharedPreferences.Editor.putExactDouble(key: String, value: Double): SharedPreferences.Editor {
        putLong("d_$key", java.lang.Double.doubleToRawLongBits(value))
        putFloat(key, value.toFloat())
        return this
    }

    private fun SharedPreferences.getExactDouble(key: String, defaultValue: Double): Double {
        val bitsKey = "d_$key"
        if (contains(bitsKey)) {
            val v = java.lang.Double.longBitsToDouble(getLong(bitsKey, 0L))
            if (v.isFinite() && v > 0.0) return v
        }
        if (contains(key)) {
            val v = getFloat(key, defaultValue.toFloat()).toDouble()
            if (v.isFinite() && v > 0.0) return v
        }
        return defaultValue
    }

    private fun SharedPreferences.Editor.putSignedDouble(key: String, value: Double): SharedPreferences.Editor {
        putLong("sd_$key", java.lang.Double.doubleToRawLongBits(value))
        return this
    }

    private fun SharedPreferences.getSignedDouble(key: String, defaultValue: Double = 0.0): Double {
        val bitsKey = "sd_$key"
        if (contains(bitsKey)) {
            val v = java.lang.Double.longBitsToDouble(getLong(bitsKey, 0L))
            if (v.isFinite()) return v
        }
        return defaultValue
    }

    /**
     * Pure comparison of incoming prices vs previous prices.
     * - Strictly UP (> prev) -> Green
     * - Strictly DOWN (< prev) -> Red
     * - Equal (== prev) or cold start (no prev price yet) -> holds prior non-UNCHANGED color or UNCHANGED.
     */
    fun evaluateFeedTicks(
        prevFeed: VijayBullionFeed?,
        prevDirs: WidgetTickDirections?,
        newFeed: VijayBullionFeed
    ): WidgetTickDirections {
        fun resolve(
            newPrice: Double,
            prevPrice: Double?,
            prevDir: PriceTickDirection?
        ): PriceTickDirection {
            if (newPrice <= 0.0) return prevDir ?: PriceTickDirection.UNCHANGED
            if (prevPrice != null && prevPrice > 0.0) {
                return when {
                    newPrice > prevPrice -> PriceTickDirection.UP
                    newPrice < prevPrice -> PriceTickDirection.DOWN
                    else -> prevDir?.takeIf { it != PriceTickDirection.UNCHANGED } ?: PriceTickDirection.UNCHANGED
                }
            }
            return prevDir?.takeIf { it != PriceTickDirection.UNCHANGED } ?: PriceTickDirection.UNCHANGED
        }

        val newMcxGold = if (newFeed.mcxGoldLtp > 0.0) newFeed.mcxGoldLtp else newFeed.mcxGoldBid
        val prevMcxGold = prevFeed?.let { if (it.mcxGoldLtp > 0.0) it.mcxGoldLtp else it.mcxGoldBid }

        val newMcxSilver = if (newFeed.mcxSilverLtp > 0.0) newFeed.mcxSilverLtp else newFeed.mcxSilverBid
        val prevMcxSilver = prevFeed?.let { if (it.mcxSilverLtp > 0.0) it.mcxSilverLtp else it.mcxSilverBid }

        val newGoldBuy = if (newFeed.goldBarBuy10g > 10000.0) newFeed.goldBarBuy10g else newFeed.goldBarRate10g
        val prevGoldBuy = prevFeed?.let { if (it.goldBarBuy10g > 10000.0) it.goldBarBuy10g else it.goldBarRate10g }
        val newSilverBuy = if (newFeed.silverBarBuy1kg > 10000.0) newFeed.silverBarBuy1kg else newFeed.silverBarRate1kg
        val prevSilverBuy = prevFeed?.let { if (it.silverBarBuy1kg > 10000.0) it.silverBarBuy1kg else it.silverBarRate1kg }

        val gold999Dir = resolve(newFeed.goldBarRate10g, prevFeed?.goldBarRate10g, prevDirs?.gold999)
        val silver1kgDir = resolve(newFeed.silverBarRate1kg, prevFeed?.silverBarRate1kg, prevDirs?.silver1kg)
        val mcxGoldDir = resolve(newMcxGold, prevMcxGold, prevDirs?.mcxGold)
        val mcxSilverDir = resolve(newMcxSilver, prevMcxSilver, prevDirs?.mcxSilver)
        val spotGoldDir = resolve(newFeed.spotGoldBid, prevFeed?.spotGoldBid, prevDirs?.spotGoldCent)
        val spotSilverDir = resolve(newFeed.spotSilverBid, prevFeed?.spotSilverBid, prevDirs?.spotSilverCent)
        val spotInrDir = resolve(newFeed.spotInrBid, prevFeed?.spotInrBid, prevDirs?.spotInr)

        return WidgetTickDirections(
            gold999 = gold999Dir,
            silver1kg = silver1kgDir,
            mcxGold = mcxGoldDir,
            mcxSilver = mcxSilverDir,
            spotGoldCent = spotGoldDir,
            spotSilverCent = spotSilverDir,
            spotInr = spotInrDir,
            gold999Buy = resolve(newGoldBuy, prevGoldBuy, prevDirs?.gold999Buy ?: gold999Dir),
            silver1kgBuy = resolve(newSilverBuy, prevSilverBuy, prevDirs?.silver1kgBuy ?: silver1kgDir),
            mcxGoldBuy = resolve(newFeed.mcxGoldBid, prevFeed?.mcxGoldBid, prevDirs?.mcxGoldBuy ?: mcxGoldDir),
            mcxGoldSell = resolve(newFeed.mcxGoldAsk, prevFeed?.mcxGoldAsk, prevDirs?.mcxGoldSell ?: mcxGoldDir),
            mcxSilverBuy = resolve(newFeed.mcxSilverBid, prevFeed?.mcxSilverBid, prevDirs?.mcxSilverBuy ?: mcxSilverDir),
            mcxSilverSell = resolve(newFeed.mcxSilverAsk, prevFeed?.mcxSilverAsk, prevDirs?.mcxSilverSell ?: mcxSilverDir),
            spotGoldBuy = spotGoldDir,
            spotGoldSell = resolve(newFeed.spotGoldAsk, prevFeed?.spotGoldAsk, prevDirs?.spotGoldSell ?: spotGoldDir),
            spotSilverBuy = spotSilverDir,
            spotSilverSell = resolve(newFeed.spotSilverAsk, prevFeed?.spotSilverAsk, prevDirs?.spotSilverSell ?: spotSilverDir),
            spotInrBuy = spotInrDir,
            spotInrSell = resolve(newFeed.spotInrAsk, prevFeed?.spotInrAsk, prevDirs?.spotInrSell ?: spotInrDir)
        )
    }

    fun evaluateFeedTickDeltas(
        prevFeed: VijayBullionFeed?,
        prevDeltas: WidgetTickDeltas?,
        newFeed: VijayBullionFeed
    ): WidgetTickDeltas {
        fun resolveDelta(newPrice: Double, prevPrice: Double?, prevDelta: Double?): Double {
            if (newPrice <= 0.0 || !newPrice.isFinite()) return prevDelta ?: 0.0
            if (prevPrice != null && prevPrice > 0.0 && prevPrice.isFinite()) {
                val diff = newPrice - prevPrice
                if (abs(diff) > 0.0001) return diff
            }
            return prevDelta ?: 0.0
        }

        val newMcxGold = if (newFeed.mcxGoldLtp > 0.0) newFeed.mcxGoldLtp else newFeed.mcxGoldBid
        val prevMcxGold = prevFeed?.let { if (it.mcxGoldLtp > 0.0) it.mcxGoldLtp else it.mcxGoldBid }

        val newMcxSilver = if (newFeed.mcxSilverLtp > 0.0) newFeed.mcxSilverLtp else newFeed.mcxSilverBid
        val prevMcxSilver = prevFeed?.let { if (it.mcxSilverLtp > 0.0) it.mcxSilverLtp else it.mcxSilverBid }

        return WidgetTickDeltas(
            gold999 = resolveDelta(newFeed.goldBarRate10g, prevFeed?.goldBarRate10g, prevDeltas?.gold999),
            silver1kg = resolveDelta(newFeed.silverBarRate1kg, prevFeed?.silverBarRate1kg, prevDeltas?.silver1kg),
            mcxGold = resolveDelta(newMcxGold, prevMcxGold, prevDeltas?.mcxGold),
            mcxSilver = resolveDelta(newMcxSilver, prevMcxSilver, prevDeltas?.mcxSilver),
            spotGoldCent = resolveDelta(newFeed.spotGoldBid, prevFeed?.spotGoldBid, prevDeltas?.spotGoldCent),
            spotSilverCent = resolveDelta(newFeed.spotSilverBid, prevFeed?.spotSilverBid, prevDeltas?.spotSilverCent),
            spotInr = resolveDelta(newFeed.spotInrBid, prevFeed?.spotInrBid, prevDeltas?.spotInr)
        )
    }

    @Synchronized
    fun loadSessionBaselines(context: Context): MarketOpenBaselines {
        ensureSpotNineAmSchemaMigrated(context)
        cachedBaselines?.let { return it }
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val dateKey = prefs.getString("baseline_session_date", "").orEmpty()
            MarketOpenBaselines(
                sessionDateKey = dateKey,
                gold999 = prefs.getExactDouble("baseline_gold_999", 0.0),
                silver1kg = prefs.getExactDouble("baseline_silver_1kg", 0.0),
                mcxGold = prefs.getExactDouble("baseline_mcx_gold", 0.0),
                mcxSilver = prefs.getExactDouble("baseline_mcx_silver", 0.0),
                spotGoldCent = prefs.getExactDouble("baseline_spot_gold", 0.0),
                spotSilverCent = prefs.getExactDouble("baseline_spot_silver", 0.0),
                spotInr = prefs.getExactDouble("baseline_spot_inr", 0.0)
            ).also { cachedBaselines = it }
        } catch (_: Throwable) {
            MarketOpenBaselines().also { cachedBaselines = it }
        }
    }

    private fun extractBaselinesFromFeed(sessionDateKey: String, feed: VijayBullionFeed): MarketOpenBaselines {
        val mcxGold = if (feed.mcxGoldLtp > 10000.0) feed.mcxGoldLtp else feed.mcxGoldBid
        val mcxSilver = if (feed.mcxSilverLtp > 10000.0) feed.mcxSilverLtp else feed.mcxSilverBid
        return MarketOpenBaselines(
            sessionDateKey = sessionDateKey,
            gold999 = feed.goldBarRate10g.takeIf { it > 0.0 } ?: 0.0,
            silver1kg = feed.silverBarRate1kg.takeIf { it > 0.0 } ?: 0.0,
            mcxGold = mcxGold.takeIf { it > 0.0 } ?: 0.0,
            mcxSilver = mcxSilver.takeIf { it > 0.0 } ?: 0.0,
            spotGoldCent = feed.spotGoldBid.takeIf { it > 0.0 } ?: 0.0,
            spotSilverCent = feed.spotSilverBid.takeIf { it > 0.0 } ?: 0.0,
            spotInr = feed.spotInrBid.takeIf { it > 0.0 } ?: 0.0
        )
    }

    private fun isColdDefaultRate(stored: Double, incoming: Double, coldDefault: Double): Boolean {
        return stored > 0.0 && incoming > 0.0 &&
            abs(stored - coldDefault) < 0.001 &&
            abs(incoming - coldDefault) > 0.001
    }

    private fun pickValidRate(stored: Double, incoming: Double, coldDefault: Double, replaceColdDefault: Boolean): Double {
        if (stored <= 0.0) return incoming
        if (replaceColdDefault && isColdDefaultRate(stored, incoming, coldDefault)) return incoming
        return stored
    }

    private fun loadLastLiveCloseBaselines(context: Context): MarketOpenBaselines {
        cachedLastLiveCloseBaselines?.let { return it }
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val dateKey = prefs.getString("last_live_close_session_date", "").orEmpty()
            MarketOpenBaselines(
                sessionDateKey = dateKey,
                gold999 = prefs.getExactDouble("last_live_close_gold_999", 0.0),
                silver1kg = prefs.getExactDouble("last_live_close_silver_1kg", 0.0),
                mcxGold = prefs.getExactDouble("last_live_close_mcx_gold", 0.0),
                mcxSilver = prefs.getExactDouble("last_live_close_mcx_silver", 0.0),
                spotGoldCent = prefs.getExactDouble("last_live_close_spot_gold", 0.0),
                spotSilverCent = prefs.getExactDouble("last_live_close_spot_silver", 0.0),
                spotInr = prefs.getExactDouble("last_live_close_spot_inr", 0.0)
            ).also { cachedLastLiveCloseBaselines = it }
        } catch (_: Throwable) {
            MarketOpenBaselines().also { cachedLastLiveCloseBaselines = it }
        }
    }

    private fun saveLastLiveCloseBaselines(
        context: Context,
        baselines: MarketOpenBaselines,
        force: Boolean = false
    ) {
        if (baselines.sessionDateKey.isBlank()) return
        val prev = cachedLastLiveCloseBaselines
        cachedLastLiveCloseBaselines = baselines
        val nowMs = System.currentTimeMillis()
        val sessionChanged = prev?.sessionDateKey != baselines.sessionDateKey
        if (!force && !sessionChanged && lastLiveClosePersistMs > 0L && (nowMs - lastLiveClosePersistMs) < 3_000L) {
            return
        }
        lastLiveClosePersistMs = nowMs
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().apply {
                putString("last_live_close_session_date", baselines.sessionDateKey)
                if (baselines.gold999 > 0.0) putExactDouble("last_live_close_gold_999", baselines.gold999)
                if (baselines.silver1kg > 0.0) putExactDouble("last_live_close_silver_1kg", baselines.silver1kg)
                if (baselines.mcxGold > 0.0) putExactDouble("last_live_close_mcx_gold", baselines.mcxGold)
                if (baselines.mcxSilver > 0.0) putExactDouble("last_live_close_mcx_silver", baselines.mcxSilver)
                if (baselines.spotGoldCent > 0.0) putExactDouble("last_live_close_spot_gold", baselines.spotGoldCent)
                if (baselines.spotSilverCent > 0.0) putExactDouble("last_live_close_spot_silver", baselines.spotSilverCent)
                if (baselines.spotInr > 0.0) putExactDouble("last_live_close_spot_inr", baselines.spotInr)
                apply()
            }
        }
    }

    internal fun saveSessionBaselines(context: Context, baselines: MarketOpenBaselines) {
        ensureSpotNineAmSchemaMigrated(context)
        cachedBaselines = baselines
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().apply {
                putString("baseline_session_date", baselines.sessionDateKey)
                if (baselines.gold999 > 0.0) putExactDouble("baseline_gold_999", baselines.gold999)
                if (baselines.silver1kg > 0.0) putExactDouble("baseline_silver_1kg", baselines.silver1kg)
                if (baselines.mcxGold > 0.0) putExactDouble("baseline_mcx_gold", baselines.mcxGold)
                if (baselines.mcxSilver > 0.0) putExactDouble("baseline_mcx_silver", baselines.mcxSilver)
                if (baselines.spotGoldCent > 0.0) putExactDouble("baseline_spot_gold", baselines.spotGoldCent)
                if (baselines.spotSilverCent > 0.0) putExactDouble("baseline_spot_silver", baselines.spotSilverCent)
                if (baselines.spotInr > 0.0) putExactDouble("baseline_spot_inr", baselines.spotInr)
                apply()
            }
        }
    }

    @Synchronized
    fun updateAndGetSessionBaselines(
        context: Context,
        feed: VijayBullionFeed,
        markRealApi: Boolean,
        sessionDateKey: String = getTradingSessionDateKey()
    ): MarketOpenBaselines {
        val current = loadSessionBaselines(context)
        val alreadyHasReal = hasRealApi || hasReceivedRealResponse(context)
        val isColdDefault = com.example.data.VijayBullionApiClient.isColdDefaultFeed(feed)
        if ((!markRealApi && !alreadyHasReal) || (!markRealApi && isColdDefault)) {
            return current
        }

        val prev = cachedFeed ?: loadLastFeed(context)
        val coldDefaults = VijayBullionFeed()
        val incomingFromFeed = extractBaselinesFromFeed(sessionDateKey, feed)
        val prevIsReal = alreadyHasReal && prev != coldDefaults
        val prevFromFeed = if (prevIsReal) extractBaselinesFromFeed(sessionDateKey, prev) else incomingFromFeed
        val storedLastLiveClose = loadLastLiveCloseBaselines(context)
        val lastLiveForPriorSession = storedLastLiveClose.takeIf {
            it.sessionDateKey.isNotBlank() && it.sessionDateKey == current.sessionDateKey
        }

        val canRolloverOrLatchOpen = markRealApi &&
            !isColdDefault &&
            !feed.isServerExplicitlyClosed &&
            !feed.isOfflineFeedActive &&
            feed.goldBarRate10g > 10000.0 &&
            feed.silverBarRate1kg > 10000.0

        val updated = when {
            // Cold first-ever real session initialization -> capture market open / initial live prices
            current.sessionDateKey.isBlank() -> if (canRolloverOrLatchOpen) incomingFromFeed else current

            // New Market Open (new trading day at 09:00 AM IST) -> All 7 contracts roll prior session closing price into PrevClose
            // Only roll over on a REAL live API feed so yesterday's cached feed or overnight offline ticks never corrupt today's baseline/open!
            current.sessionDateKey != sessionDateKey -> {
                if (!canRolloverOrLatchOpen) return current
                MarketOpenBaselines(
                    sessionDateKey = sessionDateKey,
                    gold999 = lastLiveForPriorSession?.gold999?.takeIf { it > 0.0 }
                        ?: prevFromFeed.gold999.takeIf { it > 0.0 }
                        ?: incomingFromFeed.gold999,
                    silver1kg = lastLiveForPriorSession?.silver1kg?.takeIf { it > 0.0 }
                        ?: prevFromFeed.silver1kg.takeIf { it > 0.0 }
                        ?: incomingFromFeed.silver1kg,
                    mcxGold = lastLiveForPriorSession?.mcxGold?.takeIf { it > 0.0 }
                        ?: prevFromFeed.mcxGold.takeIf { it > 0.0 }
                        ?: incomingFromFeed.mcxGold,
                    mcxSilver = lastLiveForPriorSession?.mcxSilver?.takeIf { it > 0.0 }
                        ?: prevFromFeed.mcxSilver.takeIf { it > 0.0 }
                        ?: incomingFromFeed.mcxSilver,
                    spotGoldCent = lastLiveForPriorSession?.spotGoldCent?.takeIf { it > 0.0 }
                        ?: prevFromFeed.spotGoldCent.takeIf { it > 0.0 }
                        ?: incomingFromFeed.spotGoldCent,
                    spotSilverCent = lastLiveForPriorSession?.spotSilverCent?.takeIf { it > 0.0 }
                        ?: prevFromFeed.spotSilverCent.takeIf { it > 0.0 }
                        ?: incomingFromFeed.spotSilverCent,
                    spotInr = lastLiveForPriorSession?.spotInr?.takeIf { it > 0.0 }
                        ?: prevFromFeed.spotInr.takeIf { it > 0.0 }
                        ?: incomingFromFeed.spotInr
                )
            }

            // Same trading session -> fill any missing zero baseline fields or replace stale cold defaults cleanly
            else -> current.copy(
                gold999 = pickValidRate(current.gold999, incomingFromFeed.gold999, coldDefaults.goldBarRate10g, markRealApi),
                silver1kg = pickValidRate(current.silver1kg, incomingFromFeed.silver1kg, coldDefaults.silverBarRate1kg, markRealApi),
                mcxGold = pickValidRate(current.mcxGold, incomingFromFeed.mcxGold, coldDefaults.mcxGoldLtp, markRealApi),
                mcxSilver = pickValidRate(current.mcxSilver, incomingFromFeed.mcxSilver, coldDefaults.mcxSilverLtp, markRealApi),
                spotGoldCent = pickValidRate(current.spotGoldCent, incomingFromFeed.spotGoldCent, coldDefaults.spotGoldBid, markRealApi),
                spotSilverCent = pickValidRate(current.spotSilverCent, incomingFromFeed.spotSilverCent, coldDefaults.spotSilverBid, markRealApi),
                spotInr = pickValidRate(current.spotInr, incomingFromFeed.spotInr, coldDefaults.spotInrBid, markRealApi)
            )
        }

        if (updated != current) {
            saveSessionBaselines(context, updated)
        }
        if (canRolloverOrLatchOpen) {
            saveLastLiveCloseBaselines(
                context = context,
                baselines = incomingFromFeed,
                force = (current.sessionDateKey != sessionDateKey || storedLastLiveClose.sessionDateKey != sessionDateKey)
            )
        }

        // Maintain distinct current-session Opening Prices (`Open`) completely separate from Previous Day Close!
        val currentOpens = loadSessionOpenPrices(context)
        val nowMs = System.currentTimeMillis()
        val prefs = runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }.getOrNull()
        val goldFromPrimaryToday = prefs?.getString("open_gold_from_primary_date", "").orEmpty() == sessionDateKey
        val silverFromPrimaryToday = prefs?.getString("open_silver_from_primary_date", "").orEmpty() == sessionDateKey
        val feedSuppliesPrimaryGold = canRolloverOrLatchOpen &&
            !feed.isOfflineFeedActive &&
            feed.hasPrimaryLiveGold &&
            incomingFromFeed.gold999 > 10000.0
        val feedSuppliesPrimarySilver = canRolloverOrLatchOpen &&
            !feed.isOfflineFeedActive &&
            feed.hasPrimaryLiveSilver &&
            incomingFromFeed.silver1kg > 10000.0
        val shouldUpgradeGoldFromPrimary = currentOpens.openRecordedAtMs != 1L &&
            !goldFromPrimaryToday &&
            feedSuppliesPrimaryGold
        val shouldUpgradeSilverFromPrimary = currentOpens.openRecordedAtMs != 1L &&
            !silverFromPrimaryToday &&
            feedSuppliesPrimarySilver

        val updatedOpens = when {
            currentOpens.sessionDateKey.isBlank() || currentOpens.sessionDateKey != sessionDateKey -> {
                if (!canRolloverOrLatchOpen) return updated
                SessionOpenPrices(
                    sessionDateKey = sessionDateKey,
                    gold999 = incomingFromFeed.gold999,
                    silver1kg = incomingFromFeed.silver1kg,
                    mcxGold = incomingFromFeed.mcxGold,
                    mcxSilver = incomingFromFeed.mcxSilver,
                    spotGoldCent = incomingFromFeed.spotGoldCent,
                    spotSilverCent = incomingFromFeed.spotSilverCent,
                    spotInr = incomingFromFeed.spotInr,
                    openRecordedAtMs = nowMs
                )
            }
            // Respect Admin-pinned official opening prices (openRecordedAtMs == 1L) — never overwrite on normal ticks!
            currentOpens.openRecordedAtMs == 1L -> currentOpens.copy(
                gold999 = currentOpens.gold999.takeIf { it > 0.0 } ?: incomingFromFeed.gold999,
                silver1kg = currentOpens.silver1kg.takeIf { it > 0.0 } ?: incomingFromFeed.silver1kg,
                mcxGold = currentOpens.mcxGold.takeIf { it > 0.0 } ?: incomingFromFeed.mcxGold,
                mcxSilver = currentOpens.mcxSilver.takeIf { it > 0.0 } ?: incomingFromFeed.mcxSilver,
                spotGoldCent = currentOpens.spotGoldCent.takeIf { it > 0.0 } ?: incomingFromFeed.spotGoldCent,
                spotSilverCent = currentOpens.spotSilverCent.takeIf { it > 0.0 } ?: incomingFromFeed.spotSilverCent,
                spotInr = currentOpens.spotInr.takeIf { it > 0.0 } ?: incomingFromFeed.spotInr
            )
            else -> currentOpens.copy(
                gold999 = if (shouldUpgradeGoldFromPrimary) {
                    incomingFromFeed.gold999
                } else {
                    pickValidRate(currentOpens.gold999, incomingFromFeed.gold999, coldDefaults.goldBarRate10g, markRealApi)
                },
                silver1kg = if (shouldUpgradeSilverFromPrimary) {
                    incomingFromFeed.silver1kg
                } else {
                    pickValidRate(currentOpens.silver1kg, incomingFromFeed.silver1kg, coldDefaults.silverBarRate1kg, markRealApi)
                },
                mcxGold = pickValidRate(currentOpens.mcxGold, incomingFromFeed.mcxGold, coldDefaults.mcxGoldLtp, markRealApi),
                mcxSilver = pickValidRate(currentOpens.mcxSilver, incomingFromFeed.mcxSilver, coldDefaults.mcxSilverLtp, markRealApi),
                spotGoldCent = pickValidRate(currentOpens.spotGoldCent, incomingFromFeed.spotGoldCent, coldDefaults.spotGoldBid, markRealApi),
                spotSilverCent = pickValidRate(currentOpens.spotSilverCent, incomingFromFeed.spotSilverCent, coldDefaults.spotSilverBid, markRealApi),
                spotInr = pickValidRate(currentOpens.spotInr, incomingFromFeed.spotInr, coldDefaults.spotInrBid, markRealApi),
                openRecordedAtMs = currentOpens.openRecordedAtMs.takeIf { it > 0L } ?: if (isColdDefault) 0L else nowMs
            )
        }
        if (updatedOpens != currentOpens) {
            saveSessionOpenPrices(context, updatedOpens)
        }
        // Keep session baselines aligned when a primary live feed upgrades a pre-primary opening rate
        // on the SAME trading day so stale fallback baselines never create bogus price-difference jumps.
        val isSameSessionUpgrade = currentOpens.sessionDateKey == sessionDateKey
        if (isSameSessionUpgrade && (shouldUpgradeGoldFromPrimary || shouldUpgradeSilverFromPrimary)) {
            val syncedBaselines = updated.copy(
                gold999 = if (shouldUpgradeGoldFromPrimary && !goldFromPrimaryToday && abs(updated.gold999 - currentOpens.gold999) < 0.001) {
                    incomingFromFeed.gold999
                } else {
                    updated.gold999
                },
                silver1kg = if (shouldUpgradeSilverFromPrimary && !silverFromPrimaryToday && abs(updated.silver1kg - currentOpens.silver1kg) < 0.001) {
                    incomingFromFeed.silver1kg
                } else {
                    updated.silver1kg
                }
            )
            if (syncedBaselines != updated) {
                saveSessionBaselines(context, syncedBaselines)
            }
        }
        if (prefs != null && (feedSuppliesPrimaryGold || feedSuppliesPrimarySilver)) {
            val rolledSession = currentOpens.sessionDateKey != sessionDateKey
            val markGold = feedSuppliesPrimaryGold && (rolledSession || !goldFromPrimaryToday)
            val markSilver = feedSuppliesPrimarySilver && (rolledSession || !silverFromPrimaryToday)
            if (markGold || markSilver) {
                prefs.edit().apply {
                    if (markGold) putString("open_gold_from_primary_date", sessionDateKey)
                    if (markSilver) putString("open_silver_from_primary_date", sessionDateKey)
                    apply()
                }
            }
        }

        return updated
    }

    @Synchronized
    fun loadSessionOpenPrices(context: Context): SessionOpenPrices {
        ensureSpotNineAmSchemaMigrated(context)
        cachedSessionOpens?.let { return it }
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val dateKey = prefs.getString("open_session_date", "").orEmpty()
            if (dateKey.isBlank()) {
                // Migrate gracefully if only legacy baseline existed prior to upgrade
                val legacy = loadSessionBaselines(context)
                if (legacy.sessionDateKey.isNotBlank()) {
                    return SessionOpenPrices(
                        sessionDateKey = legacy.sessionDateKey,
                        gold999 = legacy.gold999,
                        silver1kg = legacy.silver1kg,
                        mcxGold = legacy.mcxGold,
                        mcxSilver = legacy.mcxSilver,
                        spotGoldCent = legacy.spotGoldCent,
                        spotSilverCent = legacy.spotSilverCent,
                        spotInr = legacy.spotInr
                    ).also { cachedSessionOpens = it }
                }
            }
            SessionOpenPrices(
                sessionDateKey = dateKey,
                gold999 = prefs.getExactDouble("open_gold_999", 0.0),
                silver1kg = prefs.getExactDouble("open_silver_1kg", 0.0),
                mcxGold = prefs.getExactDouble("open_mcx_gold", 0.0),
                mcxSilver = prefs.getExactDouble("open_mcx_silver", 0.0),
                spotGoldCent = prefs.getExactDouble("open_spot_gold", 0.0),
                spotSilverCent = prefs.getExactDouble("open_spot_silver", 0.0),
                spotInr = prefs.getExactDouble("open_spot_inr", 0.0),
                openRecordedAtMs = prefs.getLong("open_recorded_at_ms", 0L)
            ).also { cachedSessionOpens = it }
        } catch (_: Throwable) {
            SessionOpenPrices().also { cachedSessionOpens = it }
        }
    }


    @Synchronized
    fun saveSessionOpenPrices(context: Context, opens: SessionOpenPrices) {
        ensureSpotNineAmSchemaMigrated(context)
        cachedSessionOpens = opens
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().apply {
                putString("open_session_date", opens.sessionDateKey)
                putLong("open_recorded_at_ms", opens.openRecordedAtMs)
                if (opens.gold999 > 0.0) putExactDouble("open_gold_999", opens.gold999)
                if (opens.silver1kg > 0.0) putExactDouble("open_silver_1kg", opens.silver1kg)
                if (opens.mcxGold > 0.0) putExactDouble("open_mcx_gold", opens.mcxGold)
                if (opens.mcxSilver > 0.0) putExactDouble("open_mcx_silver", opens.mcxSilver)
                if (opens.spotGoldCent > 0.0) putExactDouble("open_spot_gold", opens.spotGoldCent)
                if (opens.spotSilverCent > 0.0) putExactDouble("open_spot_silver", opens.spotSilverCent)
                if (opens.spotInr > 0.0) putExactDouble("open_spot_inr", opens.spotInr)
                apply()
            }
        }
    }

    /**
     * Authoritatively sets today's official session opening prices (Admin override).
     * Uses `openRecordedAtMs = 1L` so it overrides any late/midday-latched opens across all
     * devices while remaining strictly compatible with `/daily_sessions/{sessionDateKey}` rules.
     */
    @Synchronized
    fun overrideSessionOpenPrices(
        context: Context,
        gold999Open: Double? = null,
        silver1kgOpen: Double? = null,
        mcxGoldOpen: Double? = null,
        mcxSilverOpen: Double? = null,
        sessionDateKey: String = getTradingSessionDateKey()
    ): SharedDailySession {
        val currentOpens = loadSessionOpenPrices(context)
        val currentBaselines = loadSessionBaselines(context)
        val currentHl = loadDailyCommodityHighLow(context, sessionDateKey)
        val feed = cachedFeed ?: loadLastFeed(context)

        val newGoldOpen = gold999Open?.takeIf { it > 10000.0 && it.isFinite() }
            ?: currentOpens.gold999.takeIf { it > 10000.0 }
            ?: feed.goldBarRate10g
        val newSilverOpen = silver1kgOpen?.takeIf { it > 10000.0 && it.isFinite() }
            ?: currentOpens.silver1kg.takeIf { it > 10000.0 }
            ?: feed.silverBarRate1kg
        val newMcxGoldOpen = mcxGoldOpen?.takeIf { it > 10000.0 && it.isFinite() }
            ?: currentOpens.mcxGold.takeIf { it > 10000.0 }
            ?: (feed.mcxGoldLtp.takeIf { it > 10000.0 } ?: feed.mcxGoldBid)
        val newMcxSilverOpen = mcxSilverOpen?.takeIf { it > 10000.0 && it.isFinite() }
            ?: currentOpens.mcxSilver.takeIf { it > 10000.0 }
            ?: (feed.mcxSilverLtp.takeIf { it > 10000.0 } ?: feed.mcxSilverBid)

        val updatedOpens = currentOpens.copy(
            sessionDateKey = sessionDateKey,
            gold999 = newGoldOpen,
            silver1kg = newSilverOpen,
            mcxGold = newMcxGoldOpen,
            mcxSilver = newMcxSilverOpen,
            openRecordedAtMs = 1L
        )
        saveSessionOpenPrices(context, updatedOpens)
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString("open_gold_from_primary_date", sessionDateKey)
                .putString("open_silver_from_primary_date", sessionDateKey)
                .apply()
        }

        // Ensure today's intraday High/Low spans the authoritative opening prices too
        fun widenHigh(cur: Double, open: Double): Double =
            if (cur > 0.0 && open > 0.0) maxOf(cur, open) else if (open > 0.0) open else cur
        fun widenLow(cur: Double, open: Double): Double =
            if (cur > 0.0 && open > 0.0) minOf(cur, open) else if (open > 0.0) open else cur

        val updatedHl = currentHl.copy(
            sessionDateKey = sessionDateKey,
            gold999High = widenHigh(currentHl.gold999High, newGoldOpen),
            gold999Low = widenLow(currentHl.gold999Low, newGoldOpen),
            silver1kgHigh = widenHigh(currentHl.silver1kgHigh, newSilverOpen),
            silver1kgLow = widenLow(currentHl.silver1kgLow, newSilverOpen),
            mcxGoldHigh = widenHigh(currentHl.mcxGoldHigh, newMcxGoldOpen),
            mcxGoldLow = widenLow(currentHl.mcxGoldLow, newMcxGoldOpen),
            mcxSilverHigh = widenHigh(currentHl.mcxSilverHigh, newMcxSilverOpen),
            mcxSilverLow = widenLow(currentHl.mcxSilverLow, newMcxSilverOpen)
        )
        saveDailyCommodityHighLow(context, updatedHl)

        val sameSessionBaseline = currentBaselines.sessionDateKey == sessionDateKey
        fun keepIfHealthy(candidate: Double, anchorOpen: Double): Double {
            if (!sameSessionBaseline || candidate <= 10000.0 || !candidate.isFinite()) return anchorOpen
            if (anchorOpen <= 10000.0) return candidate
            val drift = abs(candidate - anchorOpen) / anchorOpen
            return if (drift <= 0.15) candidate else anchorOpen
        }

        val normalizedBaselines = currentBaselines.copy(
            sessionDateKey = sessionDateKey,
            gold999 = keepIfHealthy(currentBaselines.gold999, newGoldOpen),
            silver1kg = keepIfHealthy(currentBaselines.silver1kg, newSilverOpen),
            mcxGold = keepIfHealthy(currentBaselines.mcxGold, newMcxGoldOpen),
            mcxSilver = keepIfHealthy(currentBaselines.mcxSilver, newMcxSilverOpen)
        )
        if (normalizedBaselines != currentBaselines) {
            saveSessionBaselines(context, normalizedBaselines)
        }

        return SharedDailySession(
            sessionDateKey = sessionDateKey,
            openRecordedAtMs = 1L,
            opens = updatedOpens,
            prevCloses = normalizedBaselines,
            highLow = updatedHl,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    @Synchronized
    fun buildSharedDailySession(
        context: Context,
        sessionDateKey: String = getTradingSessionDateKey()
    ): SharedDailySession? {
        if (sessionDateKey.isBlank()) return null
        if (!hasRealApi && !hasReceivedRealResponse(context)) return null
        val opens = loadSessionOpenPrices(context)
        val baselines = loadSessionBaselines(context)
        val hl = loadDailyCommodityHighLow(context, sessionDateKey)
        if (opens.sessionDateKey != sessionDateKey && baselines.sessionDateKey != sessionDateKey) {
            return null
        }
        val normalizedOpens = opens.copy(sessionDateKey = sessionDateKey)
        val normalizedBaselines = baselines.copy(sessionDateKey = sessionDateKey)
        val hasValidCore = normalizedOpens.gold999 > 10000.0 && normalizedOpens.silver1kg > 10000.0
        if (!hasValidCore) return null
        val recordedAt = normalizedOpens.openRecordedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        return SharedDailySession(
            sessionDateKey = sessionDateKey,
            openRecordedAtMs = recordedAt,
            opens = normalizedOpens.copy(openRecordedAtMs = recordedAt),
            prevCloses = normalizedBaselines,
            highLow = hl.copy(sessionDateKey = sessionDateKey),
            updatedAtMs = System.currentTimeMillis()
        )
    }

    private fun isWithinBand(value: Double, ref: Double, maxPct: Double = 0.10): Boolean {
        if (value <= 0.0 || !value.isFinite()) return false
        if (ref <= 0.0 || !ref.isFinite()) return true
        return value in (ref * (1.0 - maxPct))..(ref * (1.0 + maxPct))
    }

    private fun mergeHigh(local: Double, cloud: Double, ref: Double): Double {
        val lOk = isWithinBand(local, ref)
        val cOk = isWithinBand(cloud, ref)
        return when {
            lOk && cOk -> maxOf(local, cloud)
            cOk -> cloud
            lOk -> local
            else -> 0.0
        }
    }

    private fun mergeLow(local: Double, cloud: Double, ref: Double): Double {
        val lOk = isWithinBand(local, ref)
        val cOk = isWithinBand(cloud, ref)
        return when {
            lOk && cOk -> minOf(local, cloud)
            cOk -> cloud
            lOk -> local
            else -> 0.0
        }
    }

    /**
     * Merges a shared cloud daily session snapshot into this device's persisted session state.
     * - Adopts cloud Open & PrevClose when local is missing/cold-default, on a stale session date,
     *   or when the cloud session was recorded earlier (`shared.openRecordedAtMs < local - 1000ms`).
     * - Always widens intraday High/Low across all 7 contracts (never shrinks).
     * Returns true if any local value changed.
     */
    @Synchronized
    fun applySharedDailySession(
        context: Context,
        shared: SharedDailySession,
        currentFeed: VijayBullionFeed? = cachedFeed
    ): Boolean {
        val dateKey = shared.sessionDateKey
        if (dateKey.isBlank()) return false

        val coldDefaults = VijayBullionFeed()
        val localBaselines = loadSessionBaselines(context)
        val localOpens = loadSessionOpenPrices(context)
        val localHl = loadDailyCommodityHighLow(context, dateKey)
        val localReal = hasRealApi || hasReceivedRealResponse(context)
        val feedIsReal = currentFeed != null && localReal && !com.example.data.VijayBullionApiClient.isColdDefaultFeed(currentFeed)

        val localSessionStale = localOpens.sessionDateKey != dateKey || localBaselines.sessionDateKey != dateKey
        val cloudIsAdminPin = shared.openRecordedAtMs == 1L
        val localIsAdminPin = localOpens.openRecordedAtMs == 1L && !localSessionStale
        val cloudEarlier = cloudIsAdminPin || (!localIsAdminPin && shared.openRecordedAtMs > 0L && (
            localOpens.openRecordedAtMs <= 0L ||
                shared.openRecordedAtMs < localOpens.openRecordedAtMs - 1000L
            ))

        fun pickOpen(localVal: Double, cloudVal: Double, coldVal: Double): Double {
            if (cloudVal <= 0.0 || !cloudVal.isFinite()) return localVal
            if (localVal <= 0.0 || !localVal.isFinite()) return cloudVal
            if (cloudIsAdminPin) return cloudVal
            if (isColdDefaultRate(localVal, cloudVal, coldVal)) return cloudVal
            if (abs(cloudVal - coldVal) < 0.001 && abs(localVal - coldVal) > 0.001) return localVal
            if (localSessionStale || cloudEarlier) return cloudVal
            return localVal
        }

        fun pickPrev(
            localVal: Double,
            cloudVal: Double,
            coldVal: Double,
            localOpenVal: Double,
            cloudOpenVal: Double
        ): Double {
            if (cloudVal <= 0.0 || !cloudVal.isFinite()) return localVal
            if (localVal <= 0.0 || !localVal.isFinite()) return cloudVal
            if (isColdDefaultRate(localVal, cloudVal, coldVal)) return cloudVal
            if (abs(cloudVal - coldVal) < 0.001 && abs(localVal - coldVal) > 0.001) return localVal
            val localHasDistinctClose = !localSessionStale && localOpenVal > 0.0 && abs(localVal - localOpenVal) > 0.001
            val cloudEqualsOpen = cloudOpenVal > 0.0 && abs(cloudVal - cloudOpenVal) <= 0.001
            if (localHasDistinctClose && cloudEqualsOpen) return localVal
            if (localSessionStale || cloudEarlier) return cloudVal
            return localVal
        }

        val mergedOpenTs = when {
            localSessionStale && shared.openRecordedAtMs > 0L -> shared.openRecordedAtMs
            shared.openRecordedAtMs > 0L && localOpens.openRecordedAtMs > 0L -> minOf(shared.openRecordedAtMs, localOpens.openRecordedAtMs)
            shared.openRecordedAtMs > 0L -> shared.openRecordedAtMs
            else -> localOpens.openRecordedAtMs
        }

        val updatedOpens = SessionOpenPrices(
            sessionDateKey = dateKey,
            gold999 = pickOpen(localOpens.gold999, shared.opens.gold999, coldDefaults.goldBarRate10g),
            silver1kg = pickOpen(localOpens.silver1kg, shared.opens.silver1kg, coldDefaults.silverBarRate1kg),
            mcxGold = pickOpen(localOpens.mcxGold, shared.opens.mcxGold, coldDefaults.mcxGoldLtp),
            mcxSilver = pickOpen(localOpens.mcxSilver, shared.opens.mcxSilver, coldDefaults.mcxSilverLtp),
            spotGoldCent = pickOpen(localOpens.spotGoldCent, shared.opens.spotGoldCent, coldDefaults.spotGoldBid),
            spotSilverCent = pickOpen(localOpens.spotSilverCent, shared.opens.spotSilverCent, coldDefaults.spotSilverBid),
            spotInr = pickOpen(localOpens.spotInr, shared.opens.spotInr, coldDefaults.spotInrBid),
            openRecordedAtMs = mergedOpenTs
        )

        val updatedBaselines = MarketOpenBaselines(
            sessionDateKey = dateKey,
            gold999 = pickPrev(localBaselines.gold999, shared.prevCloses.gold999, coldDefaults.goldBarRate10g, localOpens.gold999, shared.opens.gold999),
            silver1kg = pickPrev(localBaselines.silver1kg, shared.prevCloses.silver1kg, coldDefaults.silverBarRate1kg, localOpens.silver1kg, shared.opens.silver1kg),
            mcxGold = pickPrev(localBaselines.mcxGold, shared.prevCloses.mcxGold, coldDefaults.mcxGoldLtp, localOpens.mcxGold, shared.opens.mcxGold),
            mcxSilver = pickPrev(localBaselines.mcxSilver, shared.prevCloses.mcxSilver, coldDefaults.mcxSilverLtp, localOpens.mcxSilver, shared.opens.mcxSilver),
            spotGoldCent = pickPrev(localBaselines.spotGoldCent, shared.prevCloses.spotGoldCent, coldDefaults.spotGoldBid, localOpens.spotGoldCent, shared.opens.spotGoldCent),
            spotSilverCent = pickPrev(localBaselines.spotSilverCent, shared.prevCloses.spotSilverCent, coldDefaults.spotSilverBid, localOpens.spotSilverCent, shared.opens.spotSilverCent),
            spotInr = pickPrev(localBaselines.spotInr, shared.prevCloses.spotInr, coldDefaults.spotInrBid, localOpens.spotInr, shared.opens.spotInr)
        )

        fun refPrice(feedVal: Double, openVal: Double, cloudHigh: Double): Double {
            if (feedIsReal && feedVal > 0.0) return feedVal
            if (openVal > 0.0) return openVal
            if (cloudHigh > 0.0) return cloudHigh
            return 0.0
        }

        val gRef = refPrice(currentFeed?.goldBarRate10g ?: 0.0, updatedOpens.gold999, shared.highLow.gold999High)
        val sRef = refPrice(currentFeed?.silverBarRate1kg ?: 0.0, updatedOpens.silver1kg, shared.highLow.silver1kgHigh)
        val mgRef = refPrice(
            currentFeed?.let { if (it.mcxGoldLtp > 10000.0) it.mcxGoldLtp else it.mcxGoldBid } ?: 0.0,
            updatedOpens.mcxGold,
            shared.highLow.mcxGoldHigh
        )
        val msRef = refPrice(
            currentFeed?.let { if (it.mcxSilverLtp > 10000.0) it.mcxSilverLtp else it.mcxSilverBid } ?: 0.0,
            updatedOpens.mcxSilver,
            shared.highLow.mcxSilverHigh
        )
        val sgRef = refPrice(currentFeed?.spotGoldBid ?: 0.0, updatedOpens.spotGoldCent, shared.highLow.spotGoldHigh)
        val ssRef = refPrice(currentFeed?.spotSilverBid ?: 0.0, updatedOpens.spotSilverCent, shared.highLow.spotSilverHigh)
        val siRef = refPrice(currentFeed?.spotInrBid ?: 0.0, updatedOpens.spotInr, shared.highLow.spotInrHigh)

        val gHigh = mergeHigh(mergeHigh(localHl.gold999High, shared.highLow.gold999High, gRef), updatedOpens.gold999, gRef)
        val gLow = mergeLow(mergeLow(localHl.gold999Low, shared.highLow.gold999Low, gRef), updatedOpens.gold999, gRef)
        val sHigh = mergeHigh(mergeHigh(localHl.silver1kgHigh, shared.highLow.silver1kgHigh, sRef), updatedOpens.silver1kg, sRef)
        val sLow = mergeLow(mergeLow(localHl.silver1kgLow, shared.highLow.silver1kgLow, sRef), updatedOpens.silver1kg, sRef)
        val mgHigh = mergeHigh(mergeHigh(localHl.mcxGoldHigh, shared.highLow.mcxGoldHigh, mgRef), updatedOpens.mcxGold, mgRef)
        val mgLow = mergeLow(mergeLow(localHl.mcxGoldLow, shared.highLow.mcxGoldLow, mgRef), updatedOpens.mcxGold, mgRef)
        val msHigh = mergeHigh(mergeHigh(localHl.mcxSilverHigh, shared.highLow.mcxSilverHigh, msRef), updatedOpens.mcxSilver, msRef)
        val msLow = mergeLow(mergeLow(localHl.mcxSilverLow, shared.highLow.mcxSilverLow, msRef), updatedOpens.mcxSilver, msRef)
        val sgHigh = mergeHigh(mergeHigh(localHl.spotGoldHigh, shared.highLow.spotGoldHigh, sgRef), updatedOpens.spotGoldCent, sgRef)
        val sgLow = mergeLow(mergeLow(localHl.spotGoldLow, shared.highLow.spotGoldLow, sgRef), updatedOpens.spotGoldCent, sgRef)
        val ssHigh = mergeHigh(mergeHigh(localHl.spotSilverHigh, shared.highLow.spotSilverHigh, ssRef), updatedOpens.spotSilverCent, ssRef)
        val ssLow = mergeLow(mergeLow(localHl.spotSilverLow, shared.highLow.spotSilverLow, ssRef), updatedOpens.spotSilverCent, ssRef)
        val siHigh = mergeHigh(mergeHigh(localHl.spotInrHigh, shared.highLow.spotInrHigh, siRef), updatedOpens.spotInr, siRef)
        val siLow = mergeLow(mergeLow(localHl.spotInrLow, shared.highLow.spotInrLow, siRef), updatedOpens.spotInr, siRef)

        val updatedHl = DailyCommodityHighLow(
            sessionDateKey = dateKey,
            gold999High = gHigh,
            gold999Low = gLow,
            silver1kgHigh = sHigh,
            silver1kgLow = sLow,
            mcxGoldHigh = mgHigh,
            mcxGoldLow = mgLow,
            mcxSilverHigh = msHigh,
            mcxSilverLow = msLow,
            spotGoldHigh = sgHigh,
            spotGoldLow = sgLow,
            spotSilverHigh = ssHigh,
            spotSilverLow = ssLow,
            spotInrHigh = siHigh,
            spotInrLow = siLow
        )

        var changed = false
        if (updatedOpens != localOpens) {
            saveSessionOpenPrices(context, updatedOpens)
            changed = true
        }
        if (updatedBaselines != localBaselines) {
            saveSessionBaselines(context, updatedBaselines)
            changed = true
        }
        if (updatedHl != localHl) {
            saveDailyCommodityHighLow(context, updatedHl)
            changed = true
        }
        return changed
    }

    @Synchronized
    fun loadLastFeed(context: Context): VijayBullionFeed {
        cachedFeed?.let { return it }
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val defaults = VijayBullionFeed()
            if (!prefs.contains("spot_gold_bid") && !prefs.contains("d_spot_gold_bid")) {
                defaults.also { cachedFeed = it }
            } else {
                val restored = VijayBullionFeed(
                    goldBarRate10g = prefs.getExactDouble("gold_999", defaults.goldBarRate10g),
                    silverBarRate1kg = prefs.getExactDouble("silver_1kg", defaults.silverBarRate1kg),
                    mcxGoldBid = prefs.getExactDouble("mcx_gold_bid", defaults.mcxGoldBid),
                    mcxGoldAsk = prefs.getExactDouble("mcx_gold_ask", defaults.mcxGoldAsk),
                    mcxGoldHigh = prefs.getExactDouble("mcx_gold_high", defaults.mcxGoldHigh),
                    mcxGoldLow = prefs.getExactDouble("mcx_gold_low", defaults.mcxGoldLow),
                    mcxGoldLtp = prefs.getExactDouble("mcx_gold_ltp", defaults.mcxGoldLtp),
                    mcxSilverBid = prefs.getExactDouble("mcx_silver_bid", defaults.mcxSilverBid),
                    mcxSilverAsk = prefs.getExactDouble("mcx_silver_ask", defaults.mcxSilverAsk),
                    mcxSilverHigh = prefs.getExactDouble("mcx_silver_high", defaults.mcxSilverHigh),
                    mcxSilverLow = prefs.getExactDouble("mcx_silver_low", defaults.mcxSilverLow),
                    mcxSilverLtp = prefs.getExactDouble("mcx_silver_ltp", defaults.mcxSilverLtp),
                    spotGoldBid = prefs.getExactDouble("spot_gold_bid", defaults.spotGoldBid),
                    spotGoldAsk = prefs.getExactDouble("spot_gold_ask", defaults.spotGoldAsk),
                    spotGoldHigh = prefs.getExactDouble("spot_gold_high", defaults.spotGoldHigh),
                    spotGoldLow = prefs.getExactDouble("spot_gold_low", defaults.spotGoldLow),
                    spotSilverBid = prefs.getExactDouble("spot_silver_bid", defaults.spotSilverBid),
                    spotSilverAsk = prefs.getExactDouble("spot_silver_ask", defaults.spotSilverAsk),
                    spotSilverHigh = prefs.getExactDouble("spot_silver_high", defaults.spotSilverHigh),
                    spotSilverLow = prefs.getExactDouble("spot_silver_low", defaults.spotSilverLow),
                    spotInrBid = prefs.getExactDouble("spot_inr_bid", defaults.spotInrBid),
                    spotInrAsk = prefs.getExactDouble("spot_inr_ask", defaults.spotInrAsk),
                    spotInrHigh = prefs.getExactDouble("spot_inr_high", defaults.spotInrHigh),
                    spotInrLow = prefs.getExactDouble("spot_inr_low", defaults.spotInrLow),
                    serverTime = prefs.getString("server_time", "Live") ?: "Live",
                    hasPhysicalBullionQuotes = prefs.getBoolean("has_physical", true),
                    isServerExplicitlyClosed = prefs.getBoolean("server_closed", false),
                    isBroadcastOpen = prefs.getBoolean("broadcast_open", true),
                    goldBarBuy10g = prefs.getExactDouble("gold_bar_buy_10g", 0.0),
                    silverBarBuy1kg = prefs.getExactDouble("silver_bar_buy_1kg", 0.0),
                    isOfflineFeedActive = prefs.getBoolean("is_offline_feed_active", false),
                    priceSource = com.example.data.VijayBullionApiClient.sanitizeSourceLabel(
                        prefs.getString("price_source_label", "").orEmpty()
                    ),
                    goldBarHigh10g = prefs.getExactDouble("gold_bar_high_10g", 0.0),
                    goldBarLow10g = prefs.getExactDouble("gold_bar_low_10g", 0.0),
                    silverBarHigh1kg = prefs.getExactDouble("silver_bar_high_1kg", 0.0),
                    silverBarLow1kg = prefs.getExactDouble("silver_bar_low_1kg", 0.0)
                )
                hasRealApi = prefs.getBoolean("has_real_api", false)
                val dGold = parseDir(prefs.getString("dir_gold999", null))
                val dSilver = parseDir(prefs.getString("dir_silver1kg", null))
                val dMcxGold = parseDir(prefs.getString("dir_mcxGold", null))
                val dMcxSilver = parseDir(prefs.getString("dir_mcxSilver", null))
                val dSpotGold = parseDir(prefs.getString("dir_spotGoldCent", null))
                val dSpotSilver = parseDir(prefs.getString("dir_spotSilverCent", null))
                val dSpotInr = parseDir(prefs.getString("dir_spotInr", null))
                cachedDirections = WidgetTickDirections(
                    gold999 = dGold,
                    silver1kg = dSilver,
                    mcxGold = dMcxGold,
                    mcxSilver = dMcxSilver,
                    spotGoldCent = dSpotGold,
                    spotSilverCent = dSpotSilver,
                    spotInr = dSpotInr,
                    gold999Buy = parseDirOrDefault(prefs.getString("dir_gold999_buy", null), dGold),
                    silver1kgBuy = parseDirOrDefault(prefs.getString("dir_silver1kg_buy", null), dSilver),
                    mcxGoldBuy = parseDirOrDefault(prefs.getString("dir_mcxGold_buy", null), dMcxGold),
                    mcxGoldSell = parseDirOrDefault(prefs.getString("dir_mcxGold_sell", null), dMcxGold),
                    mcxSilverBuy = parseDirOrDefault(prefs.getString("dir_mcxSilver_buy", null), dMcxSilver),
                    mcxSilverSell = parseDirOrDefault(prefs.getString("dir_mcxSilver_sell", null), dMcxSilver),
                    spotGoldBuy = dSpotGold,
                    spotGoldSell = parseDirOrDefault(prefs.getString("dir_spotGold_sell", null), dSpotGold),
                    spotSilverBuy = dSpotSilver,
                    spotSilverSell = parseDirOrDefault(prefs.getString("dir_spotSilver_sell", null), dSpotSilver),
                    spotInrBuy = dSpotInr,
                    spotInrSell = parseDirOrDefault(prefs.getString("dir_spotInr_sell", null), dSpotInr)
                )
                cachedTickDeltas = WidgetTickDeltas(
                    gold999 = prefs.getSignedDouble("delta_gold999", 0.0),
                    silver1kg = prefs.getSignedDouble("delta_silver1kg", 0.0),
                    mcxGold = prefs.getSignedDouble("delta_mcxGold", 0.0),
                    mcxSilver = prefs.getSignedDouble("delta_mcxSilver", 0.0),
                    spotGoldCent = prefs.getSignedDouble("delta_spotGoldCent", 0.0),
                    spotSilverCent = prefs.getSignedDouble("delta_spotSilverCent", 0.0),
                    spotInr = prefs.getSignedDouble("delta_spotInr", 0.0)
                )
                cachedFeed = restored
                restored
            }
        } catch (_: Throwable) {
            VijayBullionFeed().also { cachedFeed = it }
        }
    }

    @Synchronized
    fun loadDailyCommodityHighLow(
        context: Context,
        sessionDateKey: String = getTradingSessionDateKey()
    ): DailyCommodityHighLow {
        cachedDailyHighLow?.takeIf { it.sessionDateKey == sessionDateKey }?.let { return it }
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val storedDateKey = prefs.getString("daily_hl_session_date", "").orEmpty()

            // If session rolled over to a brand-new trading day, purge stale high/low and start fresh!
            if (storedDateKey.isBlank() || storedDateKey != sessionDateKey) {
                prefs.edit()
                    .remove("phys_gold_high")
                    .remove("phys_gold_low")
                    .remove("phys_silver_high")
                    .remove("phys_silver_low")
                    .remove("d_phys_gold_high")
                    .remove("d_phys_gold_low")
                    .remove("d_phys_silver_high")
                    .remove("d_phys_silver_low")
                    .putString("daily_hl_session_date", sessionDateKey)
                    .apply()
                return DailyCommodityHighLow(sessionDateKey = sessionDateKey).also {
                    cachedDailyHighLow = it
                }
            }

            val gHigh = prefs.getExactDouble("daily_gold999_high", 0.0)
            val gLow = prefs.getExactDouble("daily_gold999_low", 0.0)
            val sHigh = prefs.getExactDouble("daily_silver1kg_high", 0.0)
            val sLow = prefs.getExactDouble("daily_silver1kg_low", 0.0)
            val mgHigh = prefs.getExactDouble("daily_mcx_gold_high", 0.0)
            val mgLow = prefs.getExactDouble("daily_mcx_gold_low", 0.0)
            val msHigh = prefs.getExactDouble("daily_mcx_silver_high", 0.0)
            val msLow = prefs.getExactDouble("daily_mcx_silver_low", 0.0)
            val spgHigh = prefs.getExactDouble("daily_spot_gold_high", 0.0)
            val spgLow = prefs.getExactDouble("daily_spot_gold_low", 0.0)
            val spsHigh = prefs.getExactDouble("daily_spot_silver_high", 0.0)
            val spsLow = prefs.getExactDouble("daily_spot_silver_low", 0.0)
            val spiHigh = prefs.getExactDouble("daily_spot_inr_high", 0.0)
            val spiLow = prefs.getExactDouble("daily_spot_inr_low", 0.0)

            // Filter only physically impossible values while supporting 35-year future bullion appreciation
            val safeGHigh = if (gHigh in 10000.0..5000000.0) gHigh else 0.0
            val safeGLow = if (gLow in 10000.0..5000000.0) gLow else 0.0
            val safeSHigh = if (sHigh in 10000.0..10000000.0) sHigh else 0.0
            val safeSLow = if (sLow in 10000.0..10000000.0) sLow else 0.0
            val normalizedGHigh = if (safeGHigh > 0.0 && safeGLow > 0.0) maxOf(safeGHigh, safeGLow) else safeGHigh
            val normalizedGLow = if (safeGHigh > 0.0 && safeGLow > 0.0) minOf(safeGHigh, safeGLow) else safeGLow
            val normalizedSHigh = if (safeSHigh > 0.0 && safeSLow > 0.0) maxOf(safeSHigh, safeSLow) else safeSHigh
            val normalizedSLow = if (safeSHigh > 0.0 && safeSLow > 0.0) minOf(safeSHigh, safeSLow) else safeSLow

            DailyCommodityHighLow(
                sessionDateKey = sessionDateKey,
                gold999High = normalizedGHigh,
                gold999Low = normalizedGLow,
                silver1kgHigh = normalizedSHigh,
                silver1kgLow = normalizedSLow,
                mcxGoldHigh = mgHigh,
                mcxGoldLow = mgLow,
                mcxSilverHigh = msHigh,
                mcxSilverLow = msLow,
                spotGoldHigh = spgHigh,
                spotGoldLow = spgLow,
                spotSilverHigh = spsHigh,
                spotSilverLow = spsLow,
                spotInrHigh = spiHigh,
                spotInrLow = spiLow
            ).also { cachedDailyHighLow = it }
        } catch (_: Throwable) {
            DailyCommodityHighLow(sessionDateKey = sessionDateKey)
        }
    }

    @Synchronized
    fun saveDailyCommodityHighLow(
        context: Context,
        data: DailyCommodityHighLow
    ) {
        if (data.sessionDateKey.isBlank()) return
        if (data == cachedDailyHighLow) return
        cachedDailyHighLow = data
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().apply {
                putString("daily_hl_session_date", data.sessionDateKey)
                if (data.gold999High > 0.0) putExactDouble("daily_gold999_high", data.gold999High)
                if (data.gold999Low > 0.0) putExactDouble("daily_gold999_low", data.gold999Low)
                if (data.silver1kgHigh > 0.0) putExactDouble("daily_silver1kg_high", data.silver1kgHigh)
                if (data.silver1kgLow > 0.0) putExactDouble("daily_silver1kg_low", data.silver1kgLow)
                if (data.mcxGoldHigh > 0.0) putExactDouble("daily_mcx_gold_high", data.mcxGoldHigh)
                if (data.mcxGoldLow > 0.0) putExactDouble("daily_mcx_gold_low", data.mcxGoldLow)
                if (data.mcxSilverHigh > 0.0) putExactDouble("daily_mcx_silver_high", data.mcxSilverHigh)
                if (data.mcxSilverLow > 0.0) putExactDouble("daily_mcx_silver_low", data.mcxSilverLow)
                if (data.spotGoldHigh > 0.0) putExactDouble("daily_spot_gold_high", data.spotGoldHigh)
                if (data.spotGoldLow > 0.0) putExactDouble("daily_spot_gold_low", data.spotGoldLow)
                if (data.spotSilverHigh > 0.0) putExactDouble("daily_spot_silver_high", data.spotSilverHigh)
                if (data.spotSilverLow > 0.0) putExactDouble("daily_spot_silver_low", data.spotSilverLow)
                if (data.spotInrHigh > 0.0) putExactDouble("daily_spot_inr_high", data.spotInrHigh)
                if (data.spotInrLow > 0.0) putExactDouble("daily_spot_inr_low", data.spotInrLow)

                // Maintain clean legacy physical keys across real 35-year market ranges
                if (data.gold999High in 10000.0..5000000.0) putExactDouble("phys_gold_high", data.gold999High)
                if (data.gold999Low in 10000.0..5000000.0) putExactDouble("phys_gold_low", data.gold999Low)
                if (data.silver1kgHigh in 10000.0..10000000.0) putExactDouble("phys_silver_high", data.silver1kgHigh)
                if (data.silver1kgLow in 10000.0..10000000.0) putExactDouble("phys_silver_low", data.silver1kgLow)
                apply()
            }
        }
    }

    @Synchronized
    fun loadPhysicalHighLow(context: Context): PersistedPhysicalHighLow? {
        val daily = loadDailyCommodityHighLow(context)
        if (daily.gold999High > 0.0 && daily.gold999Low > 0.0 && daily.silver1kgHigh > 0.0 && daily.silver1kgLow > 0.0) {
            return PersistedPhysicalHighLow(
                goldHigh = daily.gold999High,
                goldLow = daily.gold999Low,
                silverHigh = daily.silver1kgHigh,
                silverLow = daily.silver1kgLow
            )
        }
        return null
    }

    @Synchronized
    fun savePhysicalHighLow(
        context: Context,
        goldHigh: Double,
        goldLow: Double,
        silverHigh: Double,
        silverLow: Double
    ) {
        if (goldHigh <= 0.0 || goldLow <= 0.0 || silverHigh <= 0.0 || silverLow <= 0.0) return
        val current = loadDailyCommodityHighLow(context)
        saveDailyCommodityHighLow(
            context = context,
            data = current.copy(
                gold999High = if (goldHigh in 10000.0..5000000.0) goldHigh else current.gold999High,
                gold999Low = if (goldLow in 10000.0..5000000.0) goldLow else current.gold999Low,
                silver1kgHigh = if (silverHigh in 10000.0..10000000.0) silverHigh else current.silver1kgHigh,
                silver1kgLow = if (silverLow in 10000.0..10000000.0) silverLow else current.silver1kgLow
            )
        )
    }

    @Synchronized
    fun hasReceivedRealResponse(context: Context): Boolean {
        if (hasRealApi) return true
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.getBoolean("has_real_api", false).also { hasRealApi = it }
        } catch (_: Throwable) {
            false
        }
    }

    @Synchronized
    fun updateWithFeed(
        context: Context,
        newFeed: VijayBullionFeed,
        markRealApi: Boolean = false,
        sessionDateKey: String = getTradingSessionDateKey()
    ): WidgetTickDirections {
        val prev = cachedFeed ?: loadLastFeed(context)
        val alreadyHasReal = hasRealApi || hasReceivedRealResponse(context)

        // Never overwrite verified persisted prices with unverified cold defaults
        val effectiveFeed = if (!markRealApi && alreadyHasReal && newFeed == VijayBullionFeed() && prev != VijayBullionFeed()) {
            prev
        } else {
            newFeed
        }

        // Update market-open baselines BEFORE overwriting cachedFeed so previous session closing rate is captured
        if (markRealApi || alreadyHasReal) {
            updateAndGetSessionBaselines(
                context = context,
                feed = effectiveFeed,
                markRealApi = markRealApi,
                sessionDateKey = sessionDateKey
            )
        }

        val comparisonPrev = if (!alreadyHasReal && markRealApi) null else prev
        val dirs = evaluateFeedTicks(comparisonPrev, cachedDirections, effectiveFeed)
        val deltas = evaluateFeedTickDeltas(comparisonPrev, cachedTickDeltas, effectiveFeed)
        val nowMs = System.currentTimeMillis()
        val criticalStateChanged =
            (markRealApi && !hasRealApi) ||
                dirs != cachedDirections ||
                prev.isBroadcastOpen != effectiveFeed.isBroadcastOpen ||
                prev.isServerExplicitlyClosed != effectiveFeed.isServerExplicitlyClosed ||
                prev.isOfflineFeedActive != effectiveFeed.isOfflineFeedActive
        val materialFeedChanged = hasFeedMaterialChange(prev, effectiveFeed)
        val feedPersistIntervalMs = if (com.example.KrsApplication.isAppInForeground) 10_000L else 3_000L
        val shouldPersistToDisk = criticalStateChanged ||
            ((materialFeedChanged || deltas != cachedTickDeltas || prev != effectiveFeed) &&
                (nowMs - lastFeedPersistMs) >= feedPersistIntervalMs)

        cachedFeed = effectiveFeed
        cachedDirections = dirs
        cachedTickDeltas = deltas
        if (markRealApi) {
            hasRealApi = true
        }

        if (shouldPersistToDisk) {
            lastFeedPersistMs = nowMs
            runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putExactDouble("gold_999", effectiveFeed.goldBarRate10g)
                    .putExactDouble("silver_1kg", effectiveFeed.silverBarRate1kg)
                    .putExactDouble("mcx_gold_bid", effectiveFeed.mcxGoldBid)
                    .putExactDouble("mcx_gold_ask", effectiveFeed.mcxGoldAsk)
                    .putExactDouble("mcx_gold_high", effectiveFeed.mcxGoldHigh)
                    .putExactDouble("mcx_gold_low", effectiveFeed.mcxGoldLow)
                    .putExactDouble("mcx_gold_ltp", effectiveFeed.mcxGoldLtp)
                    .putExactDouble("mcx_silver_bid", effectiveFeed.mcxSilverBid)
                    .putExactDouble("mcx_silver_ask", effectiveFeed.mcxSilverAsk)
                    .putExactDouble("mcx_silver_high", effectiveFeed.mcxSilverHigh)
                    .putExactDouble("mcx_silver_low", effectiveFeed.mcxSilverLow)
                    .putExactDouble("mcx_silver_ltp", effectiveFeed.mcxSilverLtp)
                    .putExactDouble("spot_gold_bid", effectiveFeed.spotGoldBid)
                    .putExactDouble("spot_gold_ask", effectiveFeed.spotGoldAsk)
                    .putExactDouble("spot_gold_high", effectiveFeed.spotGoldHigh)
                    .putExactDouble("spot_gold_low", effectiveFeed.spotGoldLow)
                    .putExactDouble("spot_silver_bid", effectiveFeed.spotSilverBid)
                    .putExactDouble("spot_silver_ask", effectiveFeed.spotSilverAsk)
                    .putExactDouble("spot_silver_high", effectiveFeed.spotSilverHigh)
                    .putExactDouble("spot_silver_low", effectiveFeed.spotSilverLow)
                    .putExactDouble("spot_inr_bid", effectiveFeed.spotInrBid)
                    .putExactDouble("spot_inr_ask", effectiveFeed.spotInrAsk)
                    .putExactDouble("spot_inr_high", effectiveFeed.spotInrHigh)
                    .putExactDouble("spot_inr_low", effectiveFeed.spotInrLow)
                    .putString("server_time", effectiveFeed.serverTime)
                    .putLong("last_updated_ms", System.currentTimeMillis())
                    .putBoolean("has_physical", effectiveFeed.hasPhysicalBullionQuotes)
                    .putBoolean("server_closed", effectiveFeed.isServerExplicitlyClosed)
                    .putBoolean("broadcast_open", effectiveFeed.isBroadcastOpen)
                    .putBoolean("is_offline_feed_active", effectiveFeed.isOfflineFeedActive)
                    .putString(
                        "price_source_label",
                        com.example.data.VijayBullionApiClient.sanitizeSourceLabel(effectiveFeed.priceSource)
                    )
                    .putBoolean("has_real_api", hasRealApi)
                    .apply {
                        if (effectiveFeed.goldBarBuy10g > 10000.0) putExactDouble("gold_bar_buy_10g", effectiveFeed.goldBarBuy10g)
                        if (effectiveFeed.silverBarBuy1kg > 10000.0) putExactDouble("silver_bar_buy_1kg", effectiveFeed.silverBarBuy1kg)
                        if (effectiveFeed.goldBarHigh10g > 10000.0) putExactDouble("gold_bar_high_10g", effectiveFeed.goldBarHigh10g)
                        if (effectiveFeed.goldBarLow10g > 10000.0) putExactDouble("gold_bar_low_10g", effectiveFeed.goldBarLow10g)
                        if (effectiveFeed.silverBarHigh1kg > 10000.0) putExactDouble("silver_bar_high_1kg", effectiveFeed.silverBarHigh1kg)
                        if (effectiveFeed.silverBarLow1kg > 10000.0) putExactDouble("silver_bar_low_1kg", effectiveFeed.silverBarLow1kg)
                    }
                    .putString("dir_gold999", dirs.gold999.name)
                    .putString("dir_silver1kg", dirs.silver1kg.name)
                    .putString("dir_mcxGold", dirs.mcxGold.name)
                    .putString("dir_mcxSilver", dirs.mcxSilver.name)
                    .putString("dir_spotGoldCent", dirs.spotGoldCent.name)
                    .putString("dir_spotSilverCent", dirs.spotSilverCent.name)
                    .putString("dir_spotInr", dirs.spotInr.name)
                    .putString("dir_gold999_buy", dirs.gold999Buy.name)
                    .putString("dir_silver1kg_buy", dirs.silver1kgBuy.name)
                    .putString("dir_mcxGold_buy", dirs.mcxGoldBuy.name)
                    .putString("dir_mcxGold_sell", dirs.mcxGoldSell.name)
                    .putString("dir_mcxSilver_buy", dirs.mcxSilverBuy.name)
                    .putString("dir_mcxSilver_sell", dirs.mcxSilverSell.name)
                    .putString("dir_spotGold_sell", dirs.spotGoldSell.name)
                    .putString("dir_spotSilver_sell", dirs.spotSilverSell.name)
                    .putString("dir_spotInr_sell", dirs.spotInrSell.name)
                    .putSignedDouble("delta_gold999", deltas.gold999)
                    .putSignedDouble("delta_silver1kg", deltas.silver1kg)
                    .putSignedDouble("delta_mcxGold", deltas.mcxGold)
                    .putSignedDouble("delta_mcxSilver", deltas.mcxSilver)
                    .putSignedDouble("delta_spotGoldCent", deltas.spotGoldCent)
                    .putSignedDouble("delta_spotSilverCent", deltas.spotSilverCent)
                    .putSignedDouble("delta_spotInr", deltas.spotInr)
                    .apply()
            }
        }
        if (markRealApi || alreadyHasReal) {
            recordGraphPoints(
                context = context,
                gold999Price = effectiveFeed.goldBarRate10g,
                silver1kgPrice = effectiveFeed.silverBarRate1kg
            )
            // Keep daily High/Low synchronized across all 7 contracts even when background widget service polls while app is closed
            if (markRealApi && !com.example.data.VijayBullionApiClient.isColdDefaultFeed(effectiveFeed)) {
                val hl = loadDailyCommodityHighLow(context, sessionDateKey)
                val opens = loadSessionOpenPrices(context)
                val opensForHl = if (opens.sessionDateKey == sessionDateKey) opens else SessionOpenPrices()
                fun boundHigh(existing: Double, ref: Double, vararg candidates: Double): Double {
                    var best = if (ref > 0.0 && existing in (ref * 0.90)..(ref * 1.10)) existing else 0.0
                    for (c in candidates) {
                        if (ref > 0.0 && c in (ref * 0.90)..(ref * 1.10)) {
                            best = if (best > 0.0) maxOf(best, c) else c
                        }
                    }
                    return best.takeIf { it > 0.0 } ?: existing
                }
                fun boundLow(existing: Double, ref: Double, vararg candidates: Double): Double {
                    var best = if (ref > 0.0 && existing in (ref * 0.90)..(ref * 1.10)) existing else 0.0
                    for (c in candidates) {
                        if (ref > 0.0 && c in (ref * 0.90)..(ref * 1.10)) {
                            best = if (best > 0.0) minOf(best, c) else c
                        }
                    }
                    return best.takeIf { it > 0.0 } ?: existing
                }

                val gRate = effectiveFeed.goldBarRate10g
                val sRate = effectiveFeed.silverBarRate1kg
                val mgRate = if (effectiveFeed.mcxGoldLtp > 10000.0) effectiveFeed.mcxGoldLtp else effectiveFeed.mcxGoldBid
                val msRate = if (effectiveFeed.mcxSilverLtp > 10000.0) effectiveFeed.mcxSilverLtp else effectiveFeed.mcxSilverBid
                val sgRate = effectiveFeed.spotGoldBid
                val ssRate = effectiveFeed.spotSilverBid
                val siRate = effectiveFeed.spotInrBid

                val updatedHl = DailyCommodityHighLow(
                    sessionDateKey = sessionDateKey,
                    gold999High = boundHigh(hl.gold999High, gRate, gRate, effectiveFeed.goldBarBuy10g, effectiveFeed.goldBarHigh10g, opensForHl.gold999),
                    gold999Low = boundLow(hl.gold999Low, gRate, gRate, effectiveFeed.goldBarBuy10g, effectiveFeed.goldBarLow10g, opensForHl.gold999),
                    silver1kgHigh = boundHigh(hl.silver1kgHigh, sRate, sRate, effectiveFeed.silverBarBuy1kg, effectiveFeed.silverBarHigh1kg, opensForHl.silver1kg),
                    silver1kgLow = boundLow(hl.silver1kgLow, sRate, sRate, effectiveFeed.silverBarBuy1kg, effectiveFeed.silverBarLow1kg, opensForHl.silver1kg),
                    mcxGoldHigh = boundHigh(hl.mcxGoldHigh, mgRate, mgRate, effectiveFeed.mcxGoldBid, effectiveFeed.mcxGoldAsk, effectiveFeed.mcxGoldHigh, opensForHl.mcxGold),
                    mcxGoldLow = boundLow(hl.mcxGoldLow, mgRate, mgRate, effectiveFeed.mcxGoldBid, effectiveFeed.mcxGoldAsk, effectiveFeed.mcxGoldLow, opensForHl.mcxGold),
                    mcxSilverHigh = boundHigh(hl.mcxSilverHigh, msRate, msRate, effectiveFeed.mcxSilverBid, effectiveFeed.mcxSilverAsk, effectiveFeed.mcxSilverHigh, opensForHl.mcxSilver),
                    mcxSilverLow = boundLow(hl.mcxSilverLow, msRate, msRate, effectiveFeed.mcxSilverBid, effectiveFeed.mcxSilverAsk, effectiveFeed.mcxSilverLow, opensForHl.mcxSilver),
                    spotGoldHigh = boundHigh(hl.spotGoldHigh, sgRate, sgRate, effectiveFeed.spotGoldAsk, effectiveFeed.spotGoldHigh, opensForHl.spotGoldCent),
                    spotGoldLow = boundLow(hl.spotGoldLow, sgRate, sgRate, effectiveFeed.spotGoldAsk, effectiveFeed.spotGoldLow, opensForHl.spotGoldCent),
                    spotSilverHigh = boundHigh(hl.spotSilverHigh, ssRate, ssRate, effectiveFeed.spotSilverAsk, effectiveFeed.spotSilverHigh, opensForHl.spotSilverCent),
                    spotSilverLow = boundLow(hl.spotSilverLow, ssRate, ssRate, effectiveFeed.spotSilverAsk, effectiveFeed.spotSilverLow, opensForHl.spotSilverCent),
                    spotInrHigh = boundHigh(hl.spotInrHigh, siRate, siRate, effectiveFeed.spotInrAsk, effectiveFeed.spotInrHigh, opensForHl.spotInr),
                    spotInrLow = boundLow(hl.spotInrLow, siRate, siRate, effectiveFeed.spotInrAsk, effectiveFeed.spotInrLow, opensForHl.spotInr)
                )
                if (updatedHl != hl) {
                    saveDailyCommodityHighLow(context, updatedHl)
                }
            }
        }
        return dirs
    }

    private fun hasFeedMaterialChange(prev: VijayBullionFeed, next: VijayBullionFeed): Boolean {
        return prev.goldBarRate10g != next.goldBarRate10g ||
            prev.silverBarRate1kg != next.silverBarRate1kg ||
            prev.goldBarBuy10g != next.goldBarBuy10g ||
            prev.silverBarBuy1kg != next.silverBarBuy1kg ||
            prev.goldBarHigh10g != next.goldBarHigh10g ||
            prev.goldBarLow10g != next.goldBarLow10g ||
            prev.silverBarHigh1kg != next.silverBarHigh1kg ||
            prev.silverBarLow1kg != next.silverBarLow1kg ||
            prev.mcxGoldBid != next.mcxGoldBid ||
            prev.mcxGoldAsk != next.mcxGoldAsk ||
            prev.mcxGoldLtp != next.mcxGoldLtp ||
            prev.mcxGoldHigh != next.mcxGoldHigh ||
            prev.mcxGoldLow != next.mcxGoldLow ||
            prev.mcxSilverBid != next.mcxSilverBid ||
            prev.mcxSilverAsk != next.mcxSilverAsk ||
            prev.mcxSilverLtp != next.mcxSilverLtp ||
            prev.mcxSilverHigh != next.mcxSilverHigh ||
            prev.mcxSilverLow != next.mcxSilverLow ||
            prev.spotGoldBid != next.spotGoldBid ||
            prev.spotGoldAsk != next.spotGoldAsk ||
            prev.spotGoldHigh != next.spotGoldHigh ||
            prev.spotGoldLow != next.spotGoldLow ||
            prev.spotSilverBid != next.spotSilverBid ||
            prev.spotSilverAsk != next.spotSilverAsk ||
            prev.spotSilverHigh != next.spotSilverHigh ||
            prev.spotSilverLow != next.spotSilverLow ||
            prev.spotInrBid != next.spotInrBid ||
            prev.spotInrAsk != next.spotInrAsk ||
            prev.spotInrHigh != next.spotInrHigh ||
            prev.spotInrLow != next.spotInrLow ||
            prev.hasPhysicalBullionQuotes != next.hasPhysicalBullionQuotes ||
            prev.isServerExplicitlyClosed != next.isServerExplicitlyClosed ||
            prev.isBroadcastOpen != next.isBroadcastOpen ||
            prev.isOfflineFeedActive != next.isOfflineFeedActive
    }

    @Synchronized
    fun getCachedDirections(context: Context): WidgetTickDirections {
        if (cachedFeed == null) {
            loadLastFeed(context)
        }
        return cachedDirections
    }

    @Synchronized
    fun getCachedTickDeltas(context: Context): WidgetTickDeltas {
        if (cachedFeed == null) {
            loadLastFeed(context)
        }
        return cachedTickDeltas
    }

    fun recordGraphPoints(
        context: Context,
        gold999Price: Double,
        silver1kgPrice: Double,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        synchronized(graphHistoryLock) {
            val prefs = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }.getOrNull() ?: return
            var memoryChanged = false
            var goldListRef: List<PricePoint>? = null
            var silverListRef: List<PricePoint>? = null

            if (gold999Price > 10000.0 && gold999Price.isFinite()) {
                val list = cachedGoldGraphHistory ?: decodeGraphSeries(prefs.getString("graph_hist_gold_999", null)).also {
                    cachedGoldGraphHistory = it
                }
                val last = list.lastOrNull()
                if (last == null || abs(timestampMs - last.timestamp) >= 850L || abs(gold999Price - last.price) > 0.01) {
                    list.add(PricePoint(timestamp = timestampMs, price = gold999Price))
                    while (list.size > MAX_PERSISTED_GRAPH_POINTS) {
                        list.removeAt(0)
                    }
                    memoryChanged = true
                }
                goldListRef = list
            }

            if (silver1kgPrice > 10000.0 && silver1kgPrice.isFinite()) {
                val list = cachedSilverGraphHistory ?: decodeGraphSeries(prefs.getString("graph_hist_silver_1kg", null)).also {
                    cachedSilverGraphHistory = it
                }
                val last = list.lastOrNull()
                if (last == null || abs(timestampMs - last.timestamp) >= 850L || abs(silver1kgPrice - last.price) > 0.01) {
                    list.add(PricePoint(timestamp = timestampMs, price = silver1kgPrice))
                    while (list.size > MAX_PERSISTED_GRAPH_POINTS) {
                        list.removeAt(0)
                    }
                    memoryChanged = true
                }
                silverListRef = list
            }

            val graphPersistIntervalMs = if (com.example.KrsApplication.isAppInForeground) 10_000L else 3_000L
            if (memoryChanged && (lastGraphPersistMs == 0L || abs(timestampMs - lastGraphPersistMs) >= graphPersistIntervalMs)) {
                lastGraphPersistMs = timestampMs
                val editor = prefs.edit()
                goldListRef?.let { editor.putString("graph_hist_gold_999", encodeGraphSeries(it)) }
                silverListRef?.let { editor.putString("graph_hist_silver_1kg", encodeGraphSeries(it)) }
                editor.apply()
            }
        }
    }

    fun loadGraphHistory(context: Context, contractId: String): List<PricePoint> {
        synchronized(graphHistoryLock) {
            val prefs = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }.getOrNull() ?: return emptyList()

            return when (contractId) {
                "gold_999" -> {
                    val list = cachedGoldGraphHistory ?: decodeGraphSeries(prefs.getString("graph_hist_gold_999", null)).also {
                        cachedGoldGraphHistory = it
                    }
                    list.toList()
                }
                "silver_1kg" -> {
                    val list = cachedSilverGraphHistory ?: decodeGraphSeries(prefs.getString("graph_hist_silver_1kg", null)).also {
                        cachedSilverGraphHistory = it
                    }
                    list.toList()
                }
                else -> emptyList()
            }
        }
    }

    private fun encodeGraphSeries(points: List<PricePoint>): String {
        return points.joinToString(";") { "${it.timestamp}:${it.price}" }
    }

    private fun decodeGraphSeries(raw: String?): MutableList<PricePoint> {
        if (raw.isNullOrBlank()) return mutableListOf()
        val out = mutableListOf<PricePoint>()
        for (entry in raw.split(";")) {
            val idx = entry.indexOf(':')
            if (idx <= 0) continue
            val ts = entry.substring(0, idx).toLongOrNull() ?: continue
            val price = entry.substring(idx + 1).toDoubleOrNull() ?: continue
            if (ts > 0L && price.isFinite() && price > 0.0) {
                out.add(PricePoint(timestamp = ts, price = price))
            }
        }
        return out.takeLast(MAX_PERSISTED_GRAPH_POINTS).toMutableList()
    }

    fun invalidateActiveWidgetsCache() {
        lastActiveWidgetsCheckMs = 0L
    }

    fun hasActiveWidgetsCached(context: Context, forceRefresh: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        if (!forceRefresh && lastActiveWidgetsCheckMs > 0L && (now - lastActiveWidgetsCheckMs) < 4_000L) {
            return cachedHasActiveWidgets
        }
        val active = hasActiveWidgets(context)
        cachedHasActiveWidgets = active
        lastActiveWidgetsCheckMs = now
        return active
    }

    fun hasActiveWidgets(context: Context): Boolean {
        return try {
            val mgr = AppWidgetManager.getInstance(context) ?: return false
            val bullionIds = mgr.getAppWidgetIds(ComponentName(context, BullionAppWidgetProvider::class.java))
            val silverIds = mgr.getAppWidgetIds(ComponentName(context, SilverAppWidgetProvider::class.java))
            val goldGraphIds = runCatching {
                mgr.getAppWidgetIds(ComponentName(context, GoldGraphAppWidgetProvider::class.java))
            }.getOrNull()
            val silverGraphIds = runCatching {
                mgr.getAppWidgetIds(ComponentName(context, SilverGraphAppWidgetProvider::class.java))
            }.getOrNull()
            val active = (bullionIds != null && bullionIds.isNotEmpty()) ||
                (silverIds != null && silverIds.isNotEmpty()) ||
                (goldGraphIds != null && goldGraphIds.isNotEmpty()) ||
                (silverGraphIds != null && silverGraphIds.isNotEmpty())
            cachedHasActiveWidgets = active
            lastActiveWidgetsCheckMs = System.currentTimeMillis()
            active
        } catch (_: Throwable) {
            false
        }
    }

    private fun parseDir(raw: String?): PriceTickDirection {
        return try {
            if (raw.isNullOrBlank()) PriceTickDirection.UNCHANGED else PriceTickDirection.valueOf(raw)
        } catch (_: Throwable) {
            PriceTickDirection.UNCHANGED
        }
    }

    private fun parseDirOrDefault(raw: String?, fallback: PriceTickDirection): PriceTickDirection {
        val parsed = parseDir(raw)
        return if (parsed == PriceTickDirection.UNCHANGED) fallback else parsed
    }

    @Synchronized
    fun recordValidSync(context: Context, syncTimeMs: Long = System.currentTimeMillis()) {
        val wasFailed = cachedLastSyncFailed == true
        val isFirstWrite = cachedLastValidSyncMs <= 0L || lastValidSyncDiskWriteMs == 0L
        cachedLastValidSyncMs = syncTimeMs
        cachedLastSyncFailed = false
        if (wasFailed || isFirstWrite || (syncTimeMs - lastValidSyncDiskWriteMs) >= 15_000L) {
            lastValidSyncDiskWriteMs = syncTimeMs
            runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putLong("last_valid_sync_ms", syncTimeMs)
                    .putBoolean("last_sync_failed", false)
                    .apply()
            }
        }
    }

    @Synchronized
    fun recordSyncFailure(context: Context) {
        if (cachedLastSyncFailed == true) return
        cachedLastSyncFailed = true
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("last_sync_failed", true)
                .apply()
        }
    }

    fun getLastValidSyncMs(context: Context): Long {
        val cached = cachedLastValidSyncMs
        if (cached >= 0L) return cached
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val validMs = prefs.getLong("last_valid_sync_ms", 0L)
            val resolved = if (validMs > 0L) validMs else prefs.getLong("last_updated_ms", 0L)
            cachedLastValidSyncMs = resolved
            resolved
        } catch (_: Throwable) {
            0L
        }
    }

    fun isLastSyncFailed(context: Context): Boolean {
        cachedLastSyncFailed?.let { return it }
        return try {
            val failed = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean("last_sync_failed", false)
            cachedLastSyncFailed = failed
            failed
        } catch (_: Throwable) {
            false
        }
    }

    fun formatIstTimestamp(timeMs: Long): String {
        if (timeMs <= 0L) return ""
        val sdf = istTimestampFormatTL.get() ?: SimpleDateFormat("hh:mm:ss a 'IST'", Locale.ENGLISH).apply {
            timeZone = istTz
        }
        return sdf.format(java.util.Date(timeMs))
    }

    fun formatCompactIstTime(timeMs: Long): String {
        if (timeMs <= 0L) return ""
        val sdf = istCompactFormatTL.get() ?: SimpleDateFormat("hh:mm a", Locale.ENGLISH).apply {
            timeZone = istTz
        }
        return sdf.format(java.util.Date(timeMs))
    }

    @Synchronized
    fun saveIndicativeRates(context: Context, rates: com.example.model.IndicativeInrRates) {
        val prev = cachedIndicativeRates
        val nowMs = System.currentTimeMillis()
        val sameValues = prev != null &&
            prev.xauUsd == rates.xauUsd &&
            prev.xagUsd == rates.xagUsd &&
            prev.usdInr == rates.usdInr &&
            prev.indicativeGold10gInr == rates.indicativeGold10gInr &&
            prev.indicativeSilver1kgInr == rates.indicativeSilver1kgInr &&
            prev.mcxGoldLast == rates.mcxGoldLast &&
            prev.mcxSilverLast == rates.mcxSilverLast
        cachedIndicativeRates = rates
        val indicativePersistIntervalMs = if (com.example.KrsApplication.isAppInForeground) 15_000L else 5_000L
        if (lastIndicativePersistMs > 0L && (nowMs - lastIndicativePersistMs) < indicativePersistIntervalMs &&
            (sameValues || com.example.KrsApplication.isAppInForeground)
        ) {
            return
        }
        lastIndicativePersistMs = nowMs
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putExactDouble("ind_xau_usd", rates.xauUsd)
                .putExactDouble("ind_xag_usd", rates.xagUsd)
                .putExactDouble("ind_usd_inr", rates.usdInr)
                .putExactDouble("ind_gold_10g", rates.indicativeGold10gInr)
                .putExactDouble("ind_silver_1kg", rates.indicativeSilver1kgInr)
                .putExactDouble("ind_xau_ask", rates.xauAsk)
                .putExactDouble("ind_xag_ask", rates.xagAsk)
                .putExactDouble("ind_usd_inr_ask", rates.usdInrAsk)
                .putExactDouble("ind_xau_prev_close", rates.xauPrevClose)
                .putExactDouble("ind_xag_prev_close", rates.xagPrevClose)
                .putExactDouble("ind_inr_prev_close", rates.usdInrPrevClose)
                .putExactDouble("ind_xau_open", rates.xauOpen)
                .putExactDouble("ind_xag_open", rates.xagOpen)
                .putExactDouble("ind_inr_open", rates.usdInrOpen)
                .putInt("ind_consensus_count", rates.spotConsensusCount)
                .putExactDouble("ind_mcx_gold_last", rates.mcxGoldLast)
                .putExactDouble("ind_mcx_gold_prev_close", rates.mcxGoldPrevClose)
                .putExactDouble("ind_mcx_gold_open", rates.mcxGoldOpen)
                .putExactDouble("ind_mcx_gold_high", rates.mcxGoldHigh)
                .putExactDouble("ind_mcx_gold_low", rates.mcxGoldLow)
                .putExactDouble("ind_mcx_silver_last", rates.mcxSilverLast)
                .putExactDouble("ind_mcx_silver_prev_close", rates.mcxSilverPrevClose)
                .putExactDouble("ind_mcx_silver_open", rates.mcxSilverOpen)
                .putExactDouble("ind_mcx_silver_high", rates.mcxSilverHigh)
                .putExactDouble("ind_mcx_silver_low", rates.mcxSilverLow)
                .putLong("ind_fetched_ms", rates.fetchedAtMillis)
                .putString("ind_source_label", com.example.data.VijayBullionApiClient.sanitizeSourceLabel(rates.sourceLabel))
                .apply()
        }
    }

    @Synchronized
    fun loadIndicativeRates(context: Context): com.example.model.IndicativeInrRates? {
        ensureSpotNineAmSchemaMigrated(context)
        cachedIndicativeRates?.let { return it }
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val fetchedAt = prefs.getLong("ind_fetched_ms", 0L)
            if (fetchedAt <= 0L) return null
            val loaded = com.example.model.IndicativeInrRates(
                xauUsd = prefs.getExactDouble("ind_xau_usd", 0.0),
                xagUsd = prefs.getExactDouble("ind_xag_usd", 0.0),
                usdInr = prefs.getExactDouble("ind_usd_inr", 0.0),
                indicativeGold10gInr = prefs.getExactDouble("ind_gold_10g", 0.0),
                indicativeSilver1kgInr = prefs.getExactDouble("ind_silver_1kg", 0.0),
                fetchedAtMillis = fetchedAt,
                sourceLabel = com.example.data.VijayBullionApiClient.sanitizeSourceLabel(prefs.getString("ind_source_label", "").orEmpty()),
                xauAsk = prefs.getExactDouble("ind_xau_ask", 0.0),
                xagAsk = prefs.getExactDouble("ind_xag_ask", 0.0),
                usdInrAsk = prefs.getExactDouble("ind_usd_inr_ask", 0.0),
                xauPrevClose = prefs.getExactDouble("ind_xau_prev_close", 0.0),
                xagPrevClose = prefs.getExactDouble("ind_xag_prev_close", 0.0),
                usdInrPrevClose = prefs.getExactDouble("ind_inr_prev_close", 0.0),
                xauOpen = prefs.getExactDouble("ind_xau_open", 0.0),
                xagOpen = prefs.getExactDouble("ind_xag_open", 0.0),
                usdInrOpen = prefs.getExactDouble("ind_inr_open", 0.0),
                spotConsensusCount = prefs.getInt("ind_consensus_count", 0),
                mcxGoldLast = prefs.getExactDouble("ind_mcx_gold_last", 0.0),
                mcxGoldPrevClose = prefs.getExactDouble("ind_mcx_gold_prev_close", 0.0),
                mcxGoldOpen = prefs.getExactDouble("ind_mcx_gold_open", 0.0),
                mcxGoldHigh = prefs.getExactDouble("ind_mcx_gold_high", 0.0),
                mcxGoldLow = prefs.getExactDouble("ind_mcx_gold_low", 0.0),
                mcxSilverLast = prefs.getExactDouble("ind_mcx_silver_last", 0.0),
                mcxSilverPrevClose = prefs.getExactDouble("ind_mcx_silver_prev_close", 0.0),
                mcxSilverOpen = prefs.getExactDouble("ind_mcx_silver_open", 0.0),
                mcxSilverHigh = prefs.getExactDouble("ind_mcx_silver_high", 0.0),
                mcxSilverLow = prefs.getExactDouble("ind_mcx_silver_low", 0.0)
            )
            if (loaded.hasAnyValidRef) {
                cachedIndicativeRates = loaded
                loaded
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    @Synchronized
    fun resetForTesting(context: Context? = null) {
        cachedFeed = null
        cachedDirections = WidgetTickDirections()
        cachedTickDeltas = WidgetTickDeltas()
        cachedBaselines = null
        cachedLastLiveCloseBaselines = null
        cachedSessionOpens = null
        cachedIndicativeRates = null
        cachedDailyHighLow = null
        cachedHasActiveWidgets = false
        lastActiveWidgetsCheckMs = 0L
        lastGraphPersistMs = 0L
        lastRepoPushMsAtomic.set(0L)
        cachedLastValidSyncMs = -1L
        cachedLastSyncFailed = null
        lastValidSyncDiskWriteMs = 0L
        lastFeedPersistMs = 0L
        lastLiveClosePersistMs = 0L
        lastIndicativePersistMs = 0L
        hasRealApi = false
        spotNineAmSchemaChecked = false
        synchronized(graphHistoryLock) {
            cachedGoldGraphHistory = null
            cachedSilverGraphHistory = null
        }
        context?.let {
            runCatching {
                it.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .commit()
            }
        }
    }
}

