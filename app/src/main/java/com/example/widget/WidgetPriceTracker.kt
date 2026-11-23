package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import com.example.data.VijayBullionFeed
import com.example.model.PriceTickDirection

data class WidgetTickDirections(
    val gold999: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val silver1kg: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val mcxGold: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val mcxSilver: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val spotGoldCent: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val spotSilverCent: PriceTickDirection = PriceTickDirection.UNCHANGED,
    val spotInr: PriceTickDirection = PriceTickDirection.UNCHANGED
)

data class PersistedPhysicalHighLow(
    val goldHigh: Double,
    val goldLow: Double,
    val silverHigh: Double,
    val silverLow: Double
)

/**
 * Tracks real-time 1-second price movement directions (Green = UP, Red = DOWN)
 * across both home screen widgets and the main app, persists exact Double last-verified
 * quotes across app restarts and midnight closures, and coordinates polling so
 * McxRatesRepository and WidgetLiveTickerService never double-fetch.
 */
object WidgetPriceTracker {

    private const val PREFS_NAME = "krs_widget_tick_prefs"

    val COLOR_UP: Int = Color.parseColor("#00E676")
    val COLOR_DOWN: Int = Color.parseColor("#FF5252")
    val COLOR_NEUTRAL: Int = Color.WHITE

    val SUB_COLOR_UP: Int = Color.parseColor("#69F0AE")
    val SUB_COLOR_DOWN: Int = Color.parseColor("#FF8A80")
    val SUB_COLOR_NEUTRAL: Int = Color.parseColor("#9E9EA8")

    @Volatile
    private var cachedFeed: VijayBullionFeed? = null

    @Volatile
    private var cachedDirections: WidgetTickDirections = WidgetTickDirections()

    @Volatile
    private var lastRepoPushMs: Long = 0L

    @Volatile
    private var hasRealApi: Boolean = false

    fun recordRepoPush(nowMs: Long = System.currentTimeMillis()) {
        lastRepoPushMs = nowMs
    }

    fun shouldBackgroundServicePoll(nowMs: Long = System.currentTimeMillis()): Boolean {
        return (nowMs - lastRepoPushMs) > 1500L
    }

    fun colorForDirection(direction: PriceTickDirection): Int = when (direction) {
        PriceTickDirection.UP -> COLOR_UP
        PriceTickDirection.DOWN -> COLOR_DOWN
        PriceTickDirection.UNCHANGED -> COLOR_NEUTRAL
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
     * - Equal (== prev) -> holds previous non-UNCHANGED color, or on cold start compares vs intraday midpoint.
     */
    fun evaluateFeedTicks(
        prevFeed: VijayBullionFeed?,
        prevDirs: WidgetTickDirections?,
        newFeed: VijayBullionFeed
    ): WidgetTickDirections {
        fun resolve(
            newPrice: Double,
            prevPrice: Double?,
            prevDir: PriceTickDirection?,
            high: Double = 0.0,
            low: Double = 0.0
        ): PriceTickDirection {
            if (newPrice <= 0.0) return prevDir ?: PriceTickDirection.UNCHANGED
            if (prevPrice != null && prevPrice > 0.0) {
                return when {
                    newPrice > prevPrice -> PriceTickDirection.UP
                    newPrice < prevPrice -> PriceTickDirection.DOWN
                    else -> prevDir?.takeIf { it != PriceTickDirection.UNCHANGED } ?: PriceTickDirection.UNCHANGED
                }
            }
            if (high > low && low > 0.0) {
                val mid = (high + low) / 2.0
                return if (newPrice >= mid) PriceTickDirection.UP else PriceTickDirection.DOWN
            }
            return prevDir?.takeIf { it != PriceTickDirection.UNCHANGED } ?: PriceTickDirection.UP
        }

        val newMcxGold = if (newFeed.mcxGoldLtp > 0.0) newFeed.mcxGoldLtp else newFeed.mcxGoldBid
        val prevMcxGold = prevFeed?.let { if (it.mcxGoldLtp > 0.0) it.mcxGoldLtp else it.mcxGoldBid }

        val newMcxSilver = if (newFeed.mcxSilverLtp > 0.0) newFeed.mcxSilverLtp else newFeed.mcxSilverBid
        val prevMcxSilver = prevFeed?.let { if (it.mcxSilverLtp > 0.0) it.mcxSilverLtp else it.mcxSilverBid }

        return WidgetTickDirections(
            gold999 = resolve(
                newFeed.goldBarRate10g,
                prevFeed?.goldBarRate10g,
                prevDirs?.gold999
            ),
            silver1kg = resolve(
                newFeed.silverBarRate1kg,
                prevFeed?.silverBarRate1kg,
                prevDirs?.silver1kg
            ),
            mcxGold = resolve(
                newMcxGold,
                prevMcxGold,
                prevDirs?.mcxGold,
                newFeed.mcxGoldHigh,
                newFeed.mcxGoldLow
            ),
            mcxSilver = resolve(
                newMcxSilver,
                prevMcxSilver,
                prevDirs?.mcxSilver,
                newFeed.mcxSilverHigh,
                newFeed.mcxSilverLow
            ),
            spotGoldCent = resolve(
                newFeed.spotGoldBid,
                prevFeed?.spotGoldBid,
                prevDirs?.spotGoldCent,
                newFeed.spotGoldHigh,
                newFeed.spotGoldLow
            ),
            spotSilverCent = resolve(
                newFeed.spotSilverBid,
                prevFeed?.spotSilverBid,
                prevDirs?.spotSilverCent,
                newFeed.spotSilverHigh,
                newFeed.spotSilverLow
            ),
            spotInr = resolve(
                newFeed.spotInrBid,
                prevFeed?.spotInrBid,
                prevDirs?.spotInr,
                newFeed.spotInrHigh,
                newFeed.spotInrLow
            )
        )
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
                    isBroadcastOpen = prefs.getBoolean("broadcast_open", true)
                )
                hasRealApi = prefs.getBoolean("has_real_api", false)
                cachedDirections = WidgetTickDirections(
                    gold999 = parseDir(prefs.getString("dir_gold999", null)),
                    silver1kg = parseDir(prefs.getString("dir_silver1kg", null)),
                    mcxGold = parseDir(prefs.getString("dir_mcxGold", null)),
                    mcxSilver = parseDir(prefs.getString("dir_mcxSilver", null)),
                    spotGoldCent = parseDir(prefs.getString("dir_spotGoldCent", null)),
                    spotSilverCent = parseDir(prefs.getString("dir_spotSilverCent", null)),
                    spotInr = parseDir(prefs.getString("dir_spotInr", null))
                )
                cachedFeed = restored
                restored
            }
        } catch (_: Throwable) {
            VijayBullionFeed().also { cachedFeed = it }
        }
    }

    @Synchronized
    fun loadPhysicalHighLow(context: Context): PersistedPhysicalHighLow? {
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (!prefs.contains("d_phys_gold_high")) return null
            PersistedPhysicalHighLow(
                goldHigh = prefs.getExactDouble("phys_gold_high", 0.0),
                goldLow = prefs.getExactDouble("phys_gold_low", 0.0),
                silverHigh = prefs.getExactDouble("phys_silver_high", 0.0),
                silverLow = prefs.getExactDouble("phys_silver_low", 0.0)
            ).takeIf { it.goldHigh > 0.0 && it.goldLow > 0.0 && it.silverHigh > 0.0 && it.silverLow > 0.0 }
        } catch (_: Throwable) {
            null
        }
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
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putExactDouble("phys_gold_high", goldHigh)
                .putExactDouble("phys_gold_low", goldLow)
                .putExactDouble("phys_silver_high", silverHigh)
                .putExactDouble("phys_silver_low", silverLow)
                .apply()
        }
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
        markRealApi: Boolean = false
    ): WidgetTickDirections {
        val prev = cachedFeed ?: loadLastFeed(context)
        val alreadyHasReal = hasRealApi || hasReceivedRealResponse(context)

        // Never overwrite verified persisted prices with unverified cold defaults
        val effectiveFeed = if (!markRealApi && alreadyHasReal && newFeed == VijayBullionFeed() && prev != VijayBullionFeed()) {
            prev
        } else {
            newFeed
        }

        val dirs = evaluateFeedTicks(prev, cachedDirections, effectiveFeed)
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
                    .putString("dir_gold999", dirs.gold999.name)
                    .putString("dir_silver1kg", dirs.silver1kg.name)
                    .putString("dir_mcxGold", dirs.mcxGold.name)
                    .putString("dir_mcxSilver", dirs.mcxSilver.name)
                    .putString("dir_spotGoldCent", dirs.spotGoldCent.name)
                    .putString("dir_spotSilverCent", dirs.spotSilverCent.name)
                    .putString("dir_spotInr", dirs.spotInr.name)
                    .apply()
            }
        }
        return dirs
    }

    fun hasActiveWidgets(context: Context): Boolean {
        return try {
            val mgr = AppWidgetManager.getInstance(context) ?: return false
            val bullionIds = mgr.getAppWidgetIds(ComponentName(context, BullionAppWidgetProvider::class.java))
            val silverIds = mgr.getAppWidgetIds(ComponentName(context, SilverAppWidgetProvider::class.java))
            (bullionIds != null && bullionIds.isNotEmpty()) ||
                (silverIds != null && silverIds.isNotEmpty())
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
}
