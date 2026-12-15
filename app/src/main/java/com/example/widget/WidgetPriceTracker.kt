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
    val spotInr: Double = 0.0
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
    private var cachedBaselines: MarketOpenBaselines? = null

    @Volatile
    private var cachedSessionOpens: SessionOpenPrices? = null

    @Volatile
    private var cachedIndicativeRates: com.example.model.IndicativeInrRates? = null

    @Volatile
    private var lastRepoPushMs: Long = 0L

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
        }
    }

    fun recordRepoPush(nowMs: Long = System.currentTimeMillis()) {
        lastRepoPushMs = nowMs
    }

    fun shouldBackgroundServicePoll(nowMs: Long = System.currentTimeMillis()): Boolean {
        return (nowMs - lastRepoPushMs) > 1500L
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

    private fun saveSessionBaselines(context: Context, baselines: MarketOpenBaselines) {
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
        if (!markRealApi && !alreadyHasReal) {
            return current
        }

        val prev = cachedFeed ?: loadLastFeed(context)
        val coldDefaults = VijayBullionFeed()
        val incomingFromFeed = extractBaselinesFromFeed(sessionDateKey, feed)
        val prevIsReal = alreadyHasReal && prev != coldDefaults
        val prevFromFeed = if (prevIsReal) extractBaselinesFromFeed(sessionDateKey, prev) else incomingFromFeed

        val updated = when {
            // Cold first-ever real session initialization -> capture market open / initial live prices
            current.sessionDateKey.isBlank() -> incomingFromFeed

            // New Market Open (new trading day at 09:00 AM IST) -> All 7 contracts roll prior session closing price into PrevClose
            current.sessionDateKey != sessionDateKey -> {
                MarketOpenBaselines(
                    sessionDateKey = sessionDateKey,
                    gold999 = prevFromFeed.gold999.takeIf { it > 0.0 } ?: incomingFromFeed.gold999,
                    silver1kg = prevFromFeed.silver1kg.takeIf { it > 0.0 } ?: incomingFromFeed.silver1kg,
                    mcxGold = prevFromFeed.mcxGold.takeIf { it > 0.0 } ?: incomingFromFeed.mcxGold,
                    mcxSilver = prevFromFeed.mcxSilver.takeIf { it > 0.0 } ?: incomingFromFeed.mcxSilver,
                    spotGoldCent = prevFromFeed.spotGoldCent.takeIf { it > 0.0 } ?: incomingFromFeed.spotGoldCent,
                    spotSilverCent = prevFromFeed.spotSilverCent.takeIf { it > 0.0 } ?: incomingFromFeed.spotSilverCent,
                    spotInr = prevFromFeed.spotInr.takeIf { it > 0.0 } ?: incomingFromFeed.spotInr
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

        // Maintain distinct current-session Opening Prices (`Open`) completely separate from Previous Day Close!
        val currentOpens = loadSessionOpenPrices(context)
        val updatedOpens = when {
            currentOpens.sessionDateKey.isBlank() || currentOpens.sessionDateKey != sessionDateKey -> SessionOpenPrices(
                sessionDateKey = sessionDateKey,
                gold999 = incomingFromFeed.gold999,
                silver1kg = incomingFromFeed.silver1kg,
                mcxGold = incomingFromFeed.mcxGold,
                mcxSilver = incomingFromFeed.mcxSilver,
                spotGoldCent = incomingFromFeed.spotGoldCent,
                spotSilverCent = incomingFromFeed.spotSilverCent,
                spotInr = incomingFromFeed.spotInr
            )
            else -> currentOpens.copy(
                gold999 = pickValidRate(currentOpens.gold999, incomingFromFeed.gold999, coldDefaults.goldBarRate10g, markRealApi),
                silver1kg = pickValidRate(currentOpens.silver1kg, incomingFromFeed.silver1kg, coldDefaults.silverBarRate1kg, markRealApi),
                mcxGold = pickValidRate(currentOpens.mcxGold, incomingFromFeed.mcxGold, coldDefaults.mcxGoldLtp, markRealApi),
                mcxSilver = pickValidRate(currentOpens.mcxSilver, incomingFromFeed.mcxSilver, coldDefaults.mcxSilverLtp, markRealApi),
                spotGoldCent = pickValidRate(currentOpens.spotGoldCent, incomingFromFeed.spotGoldCent, coldDefaults.spotGoldBid, markRealApi),
                spotSilverCent = pickValidRate(currentOpens.spotSilverCent, incomingFromFeed.spotSilverCent, coldDefaults.spotSilverBid, markRealApi),
                spotInr = pickValidRate(currentOpens.spotInr, incomingFromFeed.spotInr, coldDefaults.spotInrBid, markRealApi)
            )
        }
        if (updatedOpens != currentOpens) {
            saveSessionOpenPrices(context, updatedOpens)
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
                spotInr = prefs.getExactDouble("open_spot_inr", 0.0)
            ).also { cachedSessionOpens = it }
        } catch (_: Throwable) {
            SessionOpenPrices().also { cachedSessionOpens = it }
        }
    }


    @Synchronized
    fun saveSessionOpenPrices(context: Context, opens: SessionOpenPrices) {
        cachedSessionOpens = opens
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().apply {
                putString("open_session_date", opens.sessionDateKey)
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
                    silverBarBuy1kg = prefs.getExactDouble("silver_bar_buy_1kg", 0.0)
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
        val changed = prev != effectiveFeed || dirs != cachedDirections || (markRealApi && !hasRealApi)

        cachedFeed = effectiveFeed
        cachedDirections = dirs
        if (markRealApi) {
            hasRealApi = true
        }

        if (changed) {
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
                    .putBoolean("has_real_api", hasRealApi)
                    .apply {
                        if (effectiveFeed.goldBarBuy10g > 10000.0) putExactDouble("gold_bar_buy_10g", effectiveFeed.goldBarBuy10g)
                        if (effectiveFeed.silverBarBuy1kg > 10000.0) putExactDouble("silver_bar_buy_1kg", effectiveFeed.silverBarBuy1kg)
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
                    .apply()
            }
        }
        if (markRealApi || alreadyHasReal) {
            recordGraphPoints(
                context = context,
                gold999Price = effectiveFeed.goldBarRate10g,
                silver1kgPrice = effectiveFeed.silverBarRate1kg
            )
            // Keep daily High/Low synchronized even when background widget service polls while app is closed
            if (markRealApi) {
                val hl = loadDailyCommodityHighLow(context, sessionDateKey)
                val gRate = effectiveFeed.goldBarRate10g
                val sRate = effectiveFeed.silverBarRate1kg
                val newGHigh = if (gRate > 10000.0) maxOf(hl.gold999High.takeIf { it in (gRate * 0.95)..(gRate * 1.05) } ?: gRate, gRate) else hl.gold999High
                val newGLow = if (gRate > 10000.0) minOf(hl.gold999Low.takeIf { it in (gRate * 0.95)..(gRate * 1.05) } ?: gRate, gRate) else hl.gold999Low
                val newSHigh = if (sRate > 10000.0) maxOf(hl.silver1kgHigh.takeIf { it in (sRate * 0.95)..(sRate * 1.05) } ?: sRate, sRate) else hl.silver1kgHigh
                val newSLow = if (sRate > 10000.0) minOf(hl.silver1kgLow.takeIf { it in (sRate * 0.95)..(sRate * 1.05) } ?: sRate, sRate) else hl.silver1kgLow
                val updatedHl = hl.copy(
                    gold999High = newGHigh,
                    gold999Low = newGLow,
                    silver1kgHigh = newSHigh,
                    silver1kgLow = newSLow
                )
                if (updatedHl != hl) {
                    saveDailyCommodityHighLow(context, updatedHl)
                }
            }
        }
        return dirs
    }

    @Synchronized
    fun getCachedDirections(context: Context): WidgetTickDirections {
        if (cachedFeed == null) {
            loadLastFeed(context)
        }
        return cachedDirections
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

            if (memoryChanged && (lastGraphPersistMs == 0L || abs(timestampMs - lastGraphPersistMs) >= 3_000L)) {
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
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong("last_valid_sync_ms", syncTimeMs)
                .putBoolean("last_sync_failed", false)
                .apply()
        }
    }

    @Synchronized
    fun recordSyncFailure(context: Context) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("last_sync_failed", true)
                .apply()
        }
    }

    fun getLastValidSyncMs(context: Context): Long {
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val validMs = prefs.getLong("last_valid_sync_ms", 0L)
            if (validMs > 0L) validMs else prefs.getLong("last_updated_ms", 0L)
        } catch (_: Throwable) {
            0L
        }
    }

    fun isLastSyncFailed(context: Context): Boolean {
        return try {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean("last_sync_failed", false)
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
        cachedIndicativeRates = rates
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
                .putString("ind_source_label", rates.sourceLabel)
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
                sourceLabel = prefs.getString("ind_source_label", "").orEmpty(),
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
        cachedBaselines = null
        cachedSessionOpens = null
        cachedIndicativeRates = null
        cachedDailyHighLow = null
        cachedHasActiveWidgets = false
        lastActiveWidgetsCheckMs = 0L
        lastGraphPersistMs = 0L
        lastRepoPushMs = 0L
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

