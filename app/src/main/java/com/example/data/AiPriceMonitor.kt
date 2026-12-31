package com.example.data

import android.content.Context
import com.example.util.BrandSanitizer
import com.example.widget.BullionAppWidgetProvider
import com.example.widget.DailyCommodityHighLow
import com.example.widget.GoldGraphAppWidgetProvider
import com.example.widget.MarketOpenBaselines
import com.example.widget.SessionOpenPrices
import com.example.widget.SilverAppWidgetProvider
import com.example.widget.SilverGraphAppWidgetProvider
import com.example.widget.WidgetPriceTracker
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

enum class AiMonitorStatus(val label: String) {
    MONITORING("Live"),
    ANALYZING("Checking"),
    AUTO_HEALED("Auto-Fixed"),
    ALERT("Alert"),
    AI_ERROR("Offline")
}

data class AiMonitorEvent(
    val timestampIst: String,
    val title: String,
    val detail: String,
    val isWarning: Boolean = false
)

data class AiPriceMonitorState(
    val status: AiMonitorStatus = AiMonitorStatus.MONITORING,
    val isActive: Boolean = true,
    val autoFixEnabled: Boolean = true,
    val lastCheckedTimeIst: String = "Live",
    val checksCompleted: Long = 0L,
    val anomaliesHealed: Long = 0L,
    val lastAutoFixSummary: String = "",
    val activeIssues: List<String> = emptyList(),
    val goldVerificationLine: String = "",
    val silverVerificationLine: String = "",
    val miniSummaryLine: String = "",
    val paritySummaryLine: String = "",
    val aiInsight: String = "",
    val lastAiAuditTimeIst: String = "",
    val isWebPriceVerified: Boolean = false,
    val isQuotaCooldown: Boolean = false,
    val quotaRetryTimeIst: String = "",
    val isAiAnalyzing: Boolean = false,
    val aiError: String? = null,
    val recentEvents: List<AiMonitorEvent> = emptyList()
)

/**
 * Always-active, live autonomous AI Price Monitor (App v1.0).
 * - Continuously validates & auto-fixes every 1-second tick (stale baselines, bad opens,
 *   inverted bid/ask or buy/sell spreads, non-finite values, H/L envelope drift, extreme spikes)
 *   and pushes repaired rates immediately to the app and all 4 home-screen widgets.
 * - Understands Gold (999 10g, MCX, XAU/USD) and Silver (999 1kg, MCX, XAG/USD) bullion math:
 *   troy oz conversion (31.1034768g/oz, 32.1507466 oz/kg), USD/INR parity, Indian duty+GST
 *   landed premium structure, Gold/Silver ratio, and Physical-vs-MCX basis.
 * - Uses internet access (dual live feeds + Search grounding) STRICTLY to verify live prices.
 */
object AiPriceMonitor {

    private const val PRIMARY_MODEL = "gemini-4-hydrogen"
    private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
    private const val PRIMARY_TIMEOUT_MS = 25_000L
    private const val FALLBACK_TIMEOUT_MS = 35_000L
    private const val AUTO_AUDIT_COOLDOWN_MS = 180_000L
    private const val PERIODIC_AUDIT_INTERVAL_MS = 600_000L
    private const val BASE_QUOTA_BACKOFF_MS = 180_000L
    private const val MAX_QUOTA_BACKOFF_MS = 1_200_000L
    private const val WEB_PRICE_CACHE_TTL_MS = 120_000L
    private const val STALE_FEED_THRESHOLD_MS = 45_000L
    private const val MAX_EVENTS = 14
    private const val HEARTBEAT_INTERVAL_MS = 1_500L
    private const val GRAMS_PER_TROY_OZ = 31.1034768
    private const val TROY_OZ_PER_KG = 32.1507466

    private val MONITOR_SYSTEM_INSTRUCTION = """
You are the JASHX AI Live Gold & Silver Price Monitor (v1.0) inside K.R.S. Live MCX Bullion.
Think with expert knowledge of Indian and global bullion markets:
- Units & Conversions: Indian 999 Gold is quoted per 10 grams (INR); Indian 999 Silver is quoted per 1 kg (INR). Global spot XAU/USD and XAG/USD are per troy ounce (31.1034768g; 32.1507466 oz/kg), converted via USD/INR.
- Landed Indian Parity: Physical Indian bullion equals global spot converted to 10g/1kg via USD/INR plus Indian customs/duty, 3% GST, and local cash/RTGS carry spread (~6%-15% above raw zero-duty parity), tracking MCX Futures closely.
- Market Hygiene: Bid <= Ask, Buy <= Sell, Low <= Live <= High, exact Current - Open = Diff, healthy Gold/Silver ratio (~60-100x).

STRICT INTERNET ACCESS GUARDRAIL:
- Your internet search tool is permitted STRICTLY and ONLY to verify current live Gold (XAU/USD, MCX Gold, India 999 10g), Silver (XAG/USD, MCX Silver, India 999 1kg), and USD/INR prices. NEVER search or answer non-price topics, opinions, or unrelated web content.

STRICT IDENTITY & FORMAT RULES:
- Identify strictly as JASHX AI if needed. NEVER mention Gemini, Google, Alphabet, Vertex, Vijay Bullion, or Ravindran; refer to the two live feeds as "primary feed" and "extended feed".
- Reply in 2 to 3 crisp, plain-English sentences (max 65 words). Confirm whether app/widget Gold & Silver rates and Open->Live math align with live internet & spot parity, note any auto-fix applied, and state overall price status. No markdown, no bullets, no emojis.
""".trimIndent()

    private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
    private val TRANSIENT_PHRASES = listOf(
        "quota", "rate limit", "rate-limit", "too many requests",
        "resource exhausted", "resource_exhausted", "unavailable",
        "overloaded", "high demand", "deadline exceeded"
    )

    private val monitorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var heartbeatJob: Job? = null

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var lastTickCheckedMs: Long = 0L

    @Volatile
    private var previousVerifiedFeed: VijayBullionFeed? = null

    @Volatile
    private var lastContextSnapshot: AuditSnapshot? = null

    @Volatile
    private var lastAiAuditMs: Long = 0L

    @Volatile
    private var lastAuditedGoldPrice: Double = 0.0

    @Volatile
    private var lastAuditedSilverPrice: Double = 0.0

    @Volatile
    private var hasRunInitialAutoAudit: Boolean = false

    @Volatile
    private var isAuditInFlight: Boolean = false

    @Volatile
    private var quotaBackoffUntilMs: Long = 0L

    @Volatile
    private var consecutiveQuotaHits: Int = 0

    @Volatile
    private var cachedPriceWebContext: String = ""

    @Volatile
    private var cachedPriceWebContextMs: Long = 0L

    private val _state = MutableStateFlow(AiPriceMonitorState())
    val state: StateFlow<AiPriceMonitorState> = _state.asStateFlow()

    private val istFormatTL = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("hh:mm:ss a", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
    }

    private fun buildModel(modelName: String, level: ThinkingLevel, enablePriceSearch: Boolean): GenerativeModel {
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    this.thinkingLevel = level
                }
            },
            tools = if (enablePriceSearch) listOf(Tool.googleSearch()) else null,
            systemInstruction = content { text(MONITOR_SYSTEM_INSTRUCTION) }
        )
    }

    private val primarySearchModel: GenerativeModel by lazy {
        buildModel(PRIMARY_MODEL, ThinkingLevel.LOW, enablePriceSearch = true)
    }

    private val fallbackSearchModel: GenerativeModel by lazy {
        buildModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, enablePriceSearch = true)
    }

    private val primaryModel: GenerativeModel by lazy {
        buildModel(PRIMARY_MODEL, ThinkingLevel.LOW, enablePriceSearch = false)
    }

    private val fallbackModel: GenerativeModel by lazy {
        buildModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, enablePriceSearch = false)
    }

    data class MathAnalysis(
        val impliedGold10gInr: Double = 0.0,
        val impliedSilver1kgInr: Double = 0.0,
        val goldParityRatio: Double = 0.0,
        val silverParityRatio: Double = 0.0,
        val goldSilverRatio: Double = 0.0,
        val goldPhysMcxBasisPct: Double = 0.0,
        val silverPhysMcxBasisPct: Double = 0.0,
        val goldOpenDiff: Double = 0.0,
        val silverOpenDiff: Double = 0.0,
        val summaryLine: String = ""
    )

    private data class AuditSnapshot(
        val feed: VijayBullionFeed,
        val sessionDateKey: String,
        val sessionOpens: SessionOpenPrices,
        val baselines: MarketOpenBaselines,
        val dailyHighLow: DailyCommodityHighLow?,
        val math: MathAnalysis,
        val issues: List<String>,
        val fixesApplied: List<String>,
        val isMarketOpen: Boolean
    )

    data class TickVerificationResult(
        val issues: List<String>,
        val autoHealedCount: Int,
        val status: AiMonitorStatus,
        val didAutoFix: Boolean = false,
        val fixesApplied: List<String> = emptyList(),
        val healedFeed: VijayBullionFeed = VijayBullionFeed(),
        val healedOpens: SessionOpenPrices = SessionOpenPrices(),
        val healedBaselines: MarketOpenBaselines = MarketOpenBaselines(),
        val healedHighLow: DailyCommodityHighLow? = null
    )

    private fun formatIstNow(nowMs: Long): String {
        val sdf = istFormatTL.get() ?: SimpleDateFormat("hh:mm:ss a", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
        return sdf.format(Date(nowMs))
    }

    private fun formatInr(value: Double): String = String.format(Locale.US, "%,.0f", value)

    private fun formatDiffLine(label: String, open: Double, current: Double): Pair<Double, String> {
        val metrics = WidgetPriceTracker.computePriceChange(current, open)
        val sign = when {
            metrics.isPositive -> "+"
            metrics.isNegative -> "-"
            else -> ""
        }
        val pctStr = String.format(Locale.US, "%.2f", abs(metrics.changePercent))
        val diffStr = formatInr(abs(metrics.change))
        return metrics.change to "$label: Open ₹${formatInr(open)} → ₹${formatInr(current)} ($sign₹$diffStr, $sign$pctStr%)"
    }

    private fun isRunningUnderRobolectric(): Boolean {
        return runCatching {
            android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
        }.getOrDefault(false)
    }

    /**
     * Ensures the always-active 1.5-second AI Monitor supervisor loop is running continuously.
     * Safe & idempotent to call from KrsApplication.onCreate(), McxRatesRepository, or ViewModel.
     */
    fun ensureAlwaysActive(context: Context) {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        if (isRunningUnderRobolectric()) return
        if (heartbeatJob?.isActive == true) return
        synchronized(this) {
            if (heartbeatJob?.isActive == true) return
            heartbeatJob = monitorScope.launch {
                while (isActive) {
                    try {
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastTickCheckedMs >= HEARTBEAT_INTERVAL_MS) {
                            val feed = WidgetPriceTracker.loadLastFeed(appCtx)
                            if (!VijayBullionApiClient.isColdDefaultFeed(feed)) {
                                val cal = McxRatesRepository.getIstCalendar()
                                val sessionKey = WidgetPriceTracker.getTradingSessionDateKey(cal)
                                val marketOpen = McxRatesRepository.isMcxMarketOpenForCalendar(cal)
                                verifyTick(
                                    feed = feed,
                                    sessionDateKey = sessionKey,
                                    sessionOpens = WidgetPriceTracker.loadSessionOpenPrices(appCtx),
                                    baselines = WidgetPriceTracker.loadSessionBaselines(appCtx),
                                    dailyHighLow = WidgetPriceTracker.loadDailyCommodityHighLow(appCtx, sessionKey),
                                    isMarketOpen = marketOpen,
                                    lastValidSyncMs = WidgetPriceTracker.getLastValidSyncMs(appCtx),
                                    nowMs = nowMs,
                                    context = appCtx,
                                    allowCloudAudit = true
                                )
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Keep supervisor alive unconditionally
                    }
                    delay(HEARTBEAT_INTERVAL_MS)
                }
            }
        }
    }

    /**
     * Active mathematical parity engine computing global-to-Indian bullion parity,
     * Gold/Silver ratio, and Physical-vs-MCX basis.
     */
    fun computeMathAnalysis(feed: VijayBullionFeed, goldOpen: Double, silverOpen: Double): MathAnalysis {
        val xau = feed.spotGoldBid
        val xag = feed.spotSilverBid
        val inr = feed.spotInrBid
        val impliedGold = if (xau > 0.0 && inr > 0.0) (xau / GRAMS_PER_TROY_OZ) * 10.0 * inr else 0.0
        val impliedSilver = if (xag > 0.0 && inr > 0.0) (xag * TROY_OZ_PER_KG) * inr else 0.0
        val goldRatio = if (impliedGold > 0.0 && feed.goldBarRate10g > 0.0) feed.goldBarRate10g / impliedGold else 0.0
        val silverRatio = if (impliedSilver > 0.0 && feed.silverBarRate1kg > 0.0) feed.silverBarRate1kg / impliedSilver else 0.0
        val gsRatio = if (feed.goldBarRate10g > 0.0 && feed.silverBarRate1kg > 0.0) {
            feed.goldBarRate10g / (feed.silverBarRate1kg / 100.0)
        } else 0.0
        val mcxGoldRef = feed.mcxGoldLtp.takeIf { it > 0.0 } ?: feed.mcxGoldBid
        val mcxSilverRef = feed.mcxSilverLtp.takeIf { it > 0.0 } ?: feed.mcxSilverBid
        val gBasis = if (mcxGoldRef > 0.0 && feed.goldBarRate10g > 0.0) {
            abs(feed.goldBarRate10g - mcxGoldRef) / mcxGoldRef * 100.0
        } else 0.0
        val sBasis = if (mcxSilverRef > 0.0 && feed.silverBarRate1kg > 0.0) {
            abs(feed.silverBarRate1kg - mcxSilverRef) / mcxSilverRef * 100.0
        } else 0.0
        val gDiff = feed.goldBarRate10g - goldOpen
        val sDiff = feed.silverBarRate1kg - silverOpen
        val summary = buildString {
            if (gsRatio > 0.0) append("G/S Ratio ${String.format(Locale.US, "%.1f", gsRatio)}")
            if (impliedGold > 0.0) {
                if (isNotEmpty()) append(" • ")
                append("XAU Parity ₹${formatInr(impliedGold)}")
            }
            if (gBasis > 0.0) {
                if (isNotEmpty()) append(" • ")
                append("Gold Basis ${String.format(Locale.US, "%.2f", gBasis)}%")
            }
        }
        return MathAnalysis(
            impliedGold10gInr = impliedGold,
            impliedSilver1kgInr = impliedSilver,
            goldParityRatio = goldRatio,
            silverParityRatio = silverRatio,
            goldSilverRatio = gsRatio,
            goldPhysMcxBasisPct = gBasis,
            silverPhysMcxBasisPct = sBasis,
            goldOpenDiff = gDiff,
            silverOpenDiff = sDiff,
            summaryLine = summary
        )
    }

    /**
     * Full-access 1-second verification & automatic self-healing engine.
     * Detects AND fixes invalid quotes, bid/ask & buy/sell inversions, stale/wrong-day baselines,
     * corrupted session opens, broken High/Low envelopes, and broadcasts repairs immediately
     * to all 4 home-screen widgets when [context] is supplied.
     */
    fun verifyTick(
        feed: VijayBullionFeed,
        sessionDateKey: String,
        sessionOpens: SessionOpenPrices,
        baselines: MarketOpenBaselines,
        dailyHighLow: DailyCommodityHighLow? = null,
        isMarketOpen: Boolean = true,
        lastValidSyncMs: Long = System.currentTimeMillis(),
        nowMs: Long = System.currentTimeMillis(),
        context: Context? = appContextRef,
        allowCloudAudit: Boolean = true
    ): TickVerificationResult {
        lastTickCheckedMs = nowMs
        if (context != null) appContextRef = context.applicationContext

        val issues = mutableListOf<String>()
        val fixesApplied = mutableListOf<String>()
        var healedCount = 0
        val newEvents = mutableListOf<AiMonitorEvent>()
        val timeIst = formatIstNow(nowMs)
        val prev = previousVerifiedFeed

        // 1. Auto-heal non-finite/non-positive core rates from last verified tick
        var fixedFeed = feed
        fun repairPositive(name: String, value: Double, fallback: Double): Double {
            return if (value.isFinite() && value > 0.0) {
                value
            } else if (fallback.isFinite() && fallback > 0.0) {
                healedCount++
                fixesApplied.add("Restored invalid $name to ₹${formatInr(fallback)}")
                issues.add("$name returned invalid value ($value)")
                fallback
            } else {
                issues.add("$name returned invalid value ($value)")
                value
            }
        }
        val safeGold = repairPositive("Gold 999", fixedFeed.goldBarRate10g, prev?.goldBarRate10g ?: 0.0)
        val safeSilver = repairPositive("Silver 1kg", fixedFeed.silverBarRate1kg, prev?.silverBarRate1kg ?: 0.0)
        val safeMcxGoldLtp = if (fixedFeed.mcxGoldLtp > 0.0 || fixedFeed.mcxGoldBid > 0.0) fixedFeed.mcxGoldLtp else (prev?.mcxGoldLtp ?: 0.0)
        val safeMcxSilverLtp = if (fixedFeed.mcxSilverLtp > 0.0 || fixedFeed.mcxSilverBid > 0.0) fixedFeed.mcxSilverLtp else (prev?.mcxSilverLtp ?: 0.0)

        // 2. Auto-heal Bid/Ask & Buy/Sell inversions
        var gBuy = fixedFeed.goldBarBuy10g
        if (gBuy > 0.0 && safeGold > 0.0 && gBuy > safeGold) {
            issues.add("Gold 999 Buy exceeded Sell rate")
            gBuy = safeGold
            healedCount++
            fixesApplied.add("Clamped Gold 999 Buy ≤ Sell (₹${formatInr(safeGold)})")
        }
        var sBuy = fixedFeed.silverBarBuy1kg
        if (sBuy > 0.0 && safeSilver > 0.0 && sBuy > safeSilver) {
            issues.add("Silver 1kg Buy exceeded Sell rate")
            sBuy = safeSilver
            healedCount++
            fixesApplied.add("Clamped Silver 1kg Buy ≤ Sell (₹${formatInr(safeSilver)})")
        }
        var mgBid = fixedFeed.mcxGoldBid
        var mgAsk = fixedFeed.mcxGoldAsk
        if (mgBid > 0.0 && mgAsk > 0.0 && mgBid > mgAsk) {
            issues.add("MCX Gold Bid/Ask inverted")
            val tmp = mgBid; mgBid = mgAsk; mgAsk = tmp
            healedCount++
            fixesApplied.add("Swapped inverted MCX Gold Bid/Ask")
        }
        var msBid = fixedFeed.mcxSilverBid
        var msAsk = fixedFeed.mcxSilverAsk
        if (msBid > 0.0 && msAsk > 0.0 && msBid > msAsk) {
            issues.add("MCX Silver Bid/Ask inverted")
            val tmp = msBid; msBid = msAsk; msAsk = tmp
            healedCount++
            fixesApplied.add("Swapped inverted MCX Silver Bid/Ask")
        }
        var sgBid = fixedFeed.spotGoldBid
        var sgAsk = fixedFeed.spotGoldAsk
        if (sgBid > 0.0 && sgAsk > 0.0 && sgBid > sgAsk) {
            val tmp = sgBid; sgBid = sgAsk; sgAsk = tmp
            healedCount++
            fixesApplied.add("Swapped inverted Spot Gold Bid/Ask")
        }
        var ssBid = fixedFeed.spotSilverBid
        var ssAsk = fixedFeed.spotSilverAsk
        if (ssBid > 0.0 && ssAsk > 0.0 && ssBid > ssAsk) {
            val tmp = ssBid; ssBid = ssAsk; ssAsk = tmp
            healedCount++
            fixesApplied.add("Swapped inverted Spot Silver Bid/Ask")
        }
        var siBid = fixedFeed.spotInrBid
        var siAsk = fixedFeed.spotInrAsk
        if (siBid > 0.0 && siAsk > 0.0 && siBid > siAsk) {
            val tmp = siBid; siBid = siAsk; siAsk = tmp
            healedCount++
            fixesApplied.add("Swapped inverted USD/INR Bid/Ask")
        }

        // Sudden >3% single-tick jump warning (and auto-guard extreme >35% outlier)
        var effectiveGold = safeGold
        var effectiveSilver = safeSilver
        if (prev != null && !VijayBullionApiClient.isColdDefaultFeed(prev)) {
            if (prev.goldBarRate10g > 10000.0 && effectiveGold > 10000.0) {
                val jumpPct = abs(effectiveGold - prev.goldBarRate10g) / prev.goldBarRate10g * 100.0
                if (jumpPct > 35.0) {
                    issues.add("Extreme Gold outlier (+${String.format(Locale.US, "%.1f", jumpPct)}%) rejected")
                    effectiveGold = prev.goldBarRate10g
                    healedCount++
                    fixesApplied.add("Blocked extreme Gold spike; held ₹${formatInr(effectiveGold)}")
                } else if (jumpPct > 3.0) {
                    issues.add("Sudden Gold move of ${String.format(Locale.US, "%.2f", jumpPct)}%")
                }
            }
            if (prev.silverBarRate1kg > 10000.0 && effectiveSilver > 10000.0) {
                val jumpPct = abs(effectiveSilver - prev.silverBarRate1kg) / prev.silverBarRate1kg * 100.0
                if (jumpPct > 35.0) {
                    issues.add("Extreme Silver outlier (+${String.format(Locale.US, "%.1f", jumpPct)}%) rejected")
                    effectiveSilver = prev.silverBarRate1kg
                    healedCount++
                    fixesApplied.add("Blocked extreme Silver spike; held ₹${formatInr(effectiveSilver)}")
                } else if (jumpPct > 3.0) {
                    issues.add("Sudden Silver move of ${String.format(Locale.US, "%.2f", jumpPct)}%")
                }
            }
        }

        if (feed.isAutoCorrected) {
            healedCount++
            fixesApplied.add("Feed sanitizer corrected out-of-range tick")
        }

        fixedFeed = fixedFeed.copy(
            goldBarRate10g = effectiveGold,
            goldBarBuy10g = if (gBuy > effectiveGold) effectiveGold else gBuy,
            silverBarRate1kg = effectiveSilver,
            silverBarBuy1kg = if (sBuy > effectiveSilver) effectiveSilver else sBuy,
            mcxGoldBid = mgBid,
            mcxGoldAsk = mgAsk,
            mcxGoldLtp = safeMcxGoldLtp,
            mcxSilverBid = msBid,
            mcxSilverAsk = msAsk,
            mcxSilverLtp = safeMcxSilverLtp,
            spotGoldBid = sgBid,
            spotGoldAsk = sgAsk,
            spotSilverBid = ssBid,
            spotSilverAsk = ssAsk,
            spotInrBid = siBid,
            spotInrAsk = siAsk,
            isAutoCorrected = feed.isAutoCorrected || (healedCount > 0)
        )

        // 3. Auto-fix corrupted/stale SessionOpenPrices & MarketOpenBaselines
        var healedOpens = sessionOpens
        val opensStale = sessionOpens.sessionDateKey.isNotBlank() && sessionOpens.sessionDateKey != sessionDateKey
        val isAdminPinned = sessionOpens.sessionDateKey == sessionDateKey && sessionOpens.openRecordedAtMs == 1L

        fun healOpen(label: String, openVal: Double, liveVal: Double): Double {
            if (liveVal <= 0.0 || !liveVal.isFinite()) return openVal
            if (isAdminPinned && openVal > 10000.0 && openVal.isFinite()) return openVal
            if (opensStale || openVal <= 0.0 || !openVal.isFinite()) {
                healedCount++
                fixesApplied.add("Reset stale $label Open to ₹${formatInr(liveVal)}")
                return liveVal
            }
            if (liveVal > 10000.0 && openVal > 10000.0) {
                val drift = abs(openVal - liveVal) / liveVal
                if (drift > 0.35) {
                    healedCount++
                    issues.add("Corrupted $label Open (₹${formatInr(openVal)} vs live ₹${formatInr(liveVal)})")
                    fixesApplied.add("Auto-fixed $label Open ₹${formatInr(openVal)} → ₹${formatInr(liveVal)}")
                    return liveVal
                }
            }
            return openVal
        }

        val liveMcxGold = safeMcxGoldLtp.takeIf { it > 0.0 } ?: mgBid
        val liveMcxSilver = safeMcxSilverLtp.takeIf { it > 0.0 } ?: msBid
        val shouldHealOpens = !VijayBullionApiClient.isColdDefaultFeed(fixedFeed) && (opensStale ||
            sessionOpens.sessionDateKey.isBlank() ||
            sessionOpens.gold999 <= 0.0 || sessionOpens.silver1kg <= 0.0 ||
            (!isAdminPinned && (
                (effectiveGold > 10000.0 && sessionOpens.gold999 > 10000.0 && abs(sessionOpens.gold999 - effectiveGold) / effectiveGold > 0.35) ||
                    (effectiveSilver > 10000.0 && sessionOpens.silver1kg > 10000.0 && abs(sessionOpens.silver1kg - effectiveSilver) / effectiveSilver > 0.35)
                )))

        if (shouldHealOpens) {
            healedOpens = SessionOpenPrices(
                sessionDateKey = sessionDateKey,
                gold999 = healOpen("Gold", sessionOpens.gold999, effectiveGold),
                silver1kg = healOpen("Silver", sessionOpens.silver1kg, effectiveSilver),
                mcxGold = healOpen("MCX Gold", sessionOpens.mcxGold, liveMcxGold),
                mcxSilver = healOpen("MCX Silver", sessionOpens.mcxSilver, liveMcxSilver),
                spotGoldCent = if (opensStale || sessionOpens.spotGoldCent <= 0.0) sgBid else sessionOpens.spotGoldCent,
                spotSilverCent = if (opensStale || sessionOpens.spotSilverCent <= 0.0) ssBid else sessionOpens.spotSilverCent,
                spotInr = if (opensStale || sessionOpens.spotInr <= 0.0) siBid else sessionOpens.spotInr,
                openRecordedAtMs = sessionOpens.openRecordedAtMs.takeIf { it > 0L && !opensStale } ?: nowMs
            )
            if (opensStale) {
                issues.add("Stale session opens (${sessionOpens.sessionDateKey}) rolled to $sessionDateKey")
            }
        }

        val resolvedGoldOpen = healedOpens.gold999.takeIf { it > 0.0 } ?: effectiveGold
        val resolvedSilverOpen = healedOpens.silver1kg.takeIf { it > 0.0 } ?: effectiveSilver
        val resolvedMcxGoldOpen = healedOpens.mcxGold.takeIf { it > 0.0 } ?: liveMcxGold
        val resolvedMcxSilverOpen = healedOpens.mcxSilver.takeIf { it > 0.0 } ?: liveMcxSilver

        var healedBaselines = baselines
        val baselinesStale = baselines.sessionDateKey.isNotBlank() && baselines.sessionDateKey != sessionDateKey
        if (baselinesStale) {
            healedCount++
            issues.add("Stale prior-day baseline (${baselines.sessionDateKey}) auto-repaired")
            fixesApplied.add("Replaced stale ${baselines.sessionDateKey} baseline with today's Open (Gold ₹${formatInr(resolvedGoldOpen)}, Silver ₹${formatInr(resolvedSilverOpen)})")
            healedBaselines = MarketOpenBaselines(
                sessionDateKey = sessionDateKey,
                gold999 = resolvedGoldOpen,
                silver1kg = resolvedSilverOpen,
                mcxGold = resolvedMcxGoldOpen,
                mcxSilver = resolvedMcxSilverOpen,
                spotGoldCent = healedOpens.spotGoldCent.takeIf { it > 0.0 } ?: sgBid,
                spotSilverCent = healedOpens.spotSilverCent.takeIf { it > 0.0 } ?: ssBid,
                spotInr = healedOpens.spotInr.takeIf { it > 0.0 } ?: siBid
            )
        } else if (baselines.sessionDateKey == sessionDateKey) {
            val gDriftBad = baselines.gold999 > 10000.0 && resolvedGoldOpen > 10000.0 &&
                abs(baselines.gold999 - resolvedGoldOpen) / resolvedGoldOpen > 0.15
            val sDriftBad = baselines.silver1kg > 10000.0 && resolvedSilverOpen > 10000.0 &&
                abs(baselines.silver1kg - resolvedSilverOpen) / resolvedSilverOpen > 0.15
            if (gDriftBad || sDriftBad || baselines.gold999 <= 0.0 || baselines.silver1kg <= 0.0) {
                healedCount++
                val gFixed = if (gDriftBad || baselines.gold999 <= 0.0) resolvedGoldOpen else baselines.gold999
                val sFixed = if (sDriftBad || baselines.silver1kg <= 0.0) resolvedSilverOpen else baselines.silver1kg
                fixesApplied.add("Aligned outlier baseline to today's Open (Gold ₹${formatInr(gFixed)}, Silver ₹${formatInr(sFixed)})")
                healedBaselines = baselines.copy(
                    gold999 = gFixed,
                    silver1kg = sFixed,
                    mcxGold = baselines.mcxGold.takeIf { it > 0.0 } ?: resolvedMcxGoldOpen,
                    mcxSilver = baselines.mcxSilver.takeIf { it > 0.0 } ?: resolvedMcxSilverOpen
                )
            }
        }

        // 4. Auto-heal DailyCommodityHighLow envelope
        var healedHl = dailyHighLow
        if (dailyHighLow != null && dailyHighLow.sessionDateKey == sessionDateKey) {
            var changedHl = false
            var gH = dailyHighLow.gold999High
            var gL = dailyHighLow.gold999Low
            var sH = dailyHighLow.silver1kgHigh
            var sL = dailyHighLow.silver1kgLow
            if (effectiveGold > 0.0) {
                if (gH > 0.0 && effectiveGold > gH + 0.5) { gH = effectiveGold; changedHl = true }
                if (gL > 0.0 && effectiveGold < gL - 0.5) { gL = effectiveGold; changedHl = true }
                if (gH > 0.0 && gL > 0.0 && gH < gL) { val t = gH; gH = gL; gL = t; changedHl = true }
            }
            if (effectiveSilver > 0.0) {
                if (sH > 0.0 && effectiveSilver > sH + 0.5) { sH = effectiveSilver; changedHl = true }
                if (sL > 0.0 && effectiveSilver < sL - 0.5) { sL = effectiveSilver; changedHl = true }
                if (sH > 0.0 && sL > 0.0 && sH < sL) { val t = sH; sH = sL; sL = t; changedHl = true }
            }
            if (changedHl) {
                healedCount++
                fixesApplied.add("Widened session High/Low envelope to match live rates")
                healedHl = dailyHighLow.copy(
                    gold999High = gH,
                    gold999Low = gL,
                    silver1kgHigh = sH,
                    silver1kgLow = sL
                )
            }
        }

        // 5. Verify exact Open -> Live math invariant + Global Parity & Ratio Math
        val (goldDiff, goldLine) = formatDiffLine("Gold", resolvedGoldOpen, effectiveGold)
        val (silverDiff, silverLine) = formatDiffLine("Silver", resolvedSilverOpen, effectiveSilver)
        val expectedGoldDiff = effectiveGold - resolvedGoldOpen
        val expectedSilverDiff = effectiveSilver - resolvedSilverOpen
        if (abs(goldDiff - expectedGoldDiff) >= 0.01 || abs(silverDiff - expectedSilverDiff) >= 0.01) {
            issues.add("Open-to-live math mismatch detected and recalculated")
            healedCount++
            fixesApplied.add("Recalculated exact Current - Open difference")
        }

        val math = computeMathAnalysis(fixedFeed, resolvedGoldOpen, resolvedSilverOpen)
        // Indian bullion landed price includes customs/AIDC + 3% GST + cash/RTGS carry (~1.00x to 1.25x over raw XAU/XAG*INR).
        if (math.goldParityRatio > 0.0 && (math.goldParityRatio < 0.90 || math.goldParityRatio > 1.38)) {
            issues.add("Gold deviates abnormally from global XAU/INR parity (${String.format(Locale.US, "%.2f", math.goldParityRatio)}x)")
        }
        if (math.silverParityRatio > 0.0 && (math.silverParityRatio < 0.85 || math.silverParityRatio > 1.48)) {
            issues.add("Silver deviates abnormally from global XAG/INR parity (${String.format(Locale.US, "%.2f", math.silverParityRatio)}x)")
        }
        if (math.goldPhysMcxBasisPct > 8.0) {
            issues.add("Physical vs MCX Gold basis wide (${String.format(Locale.US, "%.2f", math.goldPhysMcxBasisPct)}%)")
        }
        if (math.silverPhysMcxBasisPct > 10.0) {
            issues.add("Physical vs MCX Silver basis wide (${String.format(Locale.US, "%.2f", math.silverPhysMcxBasisPct)}%)")
        }

        // 6. Persist repairs & immediately push refreshed rates to all 4 widgets
        val didPersistFeed = fixedFeed != feed
        val didPersistOpens = healedOpens != sessionOpens
        val didPersistBaselines = healedBaselines != baselines
        val didPersistHl = healedHl != null && healedHl != dailyHighLow
        val didAutoFix = healedCount > 0 || didPersistOpens || didPersistBaselines || didPersistHl || didPersistFeed

        if (context != null && (didPersistFeed || didPersistOpens || didPersistBaselines || didPersistHl)) {
            runCatching {
                if (didPersistOpens) WidgetPriceTracker.saveSessionOpenPrices(context, healedOpens)
                if (didPersistBaselines) WidgetPriceTracker.saveSessionBaselines(context, healedBaselines)
                if (didPersistHl) WidgetPriceTracker.saveDailyCommodityHighLow(context, healedHl)
                if (didPersistFeed) {
                    WidgetPriceTracker.updateWithFeed(
                        context = context,
                        newFeed = fixedFeed,
                        markRealApi = true,
                        sessionDateKey = sessionDateKey
                    )
                }
                if (WidgetPriceTracker.hasActiveWidgetsCached(context)) {
                    val dirs = WidgetPriceTracker.getCachedDirections(context)
                    val synced = WidgetPriceTracker.hasReceivedRealResponse(context)
                    BullionAppWidgetProvider.updateAllWidgetsWithDirections(context, fixedFeed, dirs, synced)
                    SilverAppWidgetProvider.updateAllWidgetsWithDirections(context, fixedFeed, dirs, synced)
                    GoldGraphAppWidgetProvider.updateAllWidgetsWithDirections(context, fixedFeed, dirs, synced)
                    SilverGraphAppWidgetProvider.updateAllWidgetsWithDirections(context, fixedFeed, dirs, synced)
                }
            }
        }

        if (!VijayBullionApiClient.isColdDefaultFeed(fixedFeed) && effectiveGold > 10000.0 && effectiveSilver > 10000.0) {
            previousVerifiedFeed = fixedFeed
        }

        if (isMarketOpen && lastValidSyncMs > 0L && (nowMs - lastValidSyncMs) > STALE_FEED_THRESHOLD_MS) {
            issues.add("Feed delayed by ${(nowMs - lastValidSyncMs) / 1000L}s during live market")
        }

        fixesApplied.forEach { fix ->
            newEvents.add(
                AiMonitorEvent(
                    timestampIst = timeIst,
                    title = "Auto-fixed",
                    detail = BrandSanitizer.sanitizeForUserDisplay(fix),
                    isWarning = false
                )
            )
        }

        val goldMetrics = WidgetPriceTracker.computePriceChange(effectiveGold, resolvedGoldOpen)
        val silverMetrics = WidgetPriceTracker.computePriceChange(effectiveSilver, resolvedSilverOpen)
        fun compactAssetSummary(symbol: String, metrics: PriceChangeMetricsToken): String {
            val sign = when {
                metrics.diff > 0.0001 -> "+"
                metrics.diff < -0.0001 -> "-"
                else -> ""
            }
            return "$symbol $sign₹${formatInr(abs(metrics.diff))} ($sign${String.format(Locale.US, "%.1f", abs(metrics.pct))}%)"
        }
        val compactMiniLine = buildString {
            append(compactAssetSummary("Au", PriceChangeMetricsToken(goldMetrics.change, goldMetrics.changePercent)))
            append(" • ")
            append(compactAssetSummary("Ag", PriceChangeMetricsToken(silverMetrics.change, silverMetrics.changePercent)))
        }

        val snapshot = AuditSnapshot(
            feed = fixedFeed,
            sessionDateKey = sessionDateKey,
            sessionOpens = healedOpens,
            baselines = healedBaselines,
            dailyHighLow = healedHl,
            math = math,
            issues = issues.toList(),
            fixesApplied = fixesApplied.toList(),
            isMarketOpen = isMarketOpen
        )
        lastContextSnapshot = snapshot

        val computedStatus = when {
            isAuditInFlight -> AiMonitorStatus.ANALYZING
            didAutoFix && fixesApplied.isNotEmpty() -> AiMonitorStatus.AUTO_HEALED
            issues.isNotEmpty() -> AiMonitorStatus.ALERT
            _state.value.aiError != null && !_state.value.isQuotaCooldown -> AiMonitorStatus.AI_ERROR
            else -> AiMonitorStatus.MONITORING
        }

        val latestFixText = fixesApplied.firstOrNull()?.let { BrandSanitizer.sanitizeForUserDisplay(it) }
        _state.update { prevState ->
            val mergedEvents = if (newEvents.isEmpty()) prevState.recentEvents else (newEvents + prevState.recentEvents).take(MAX_EVENTS)
            prevState.copy(
                status = computedStatus,
                isActive = true,
                autoFixEnabled = true,
                lastCheckedTimeIst = timeIst,
                checksCompleted = prevState.checksCompleted + 1L,
                anomaliesHealed = prevState.anomaliesHealed + healedCount.toLong(),
                lastAutoFixSummary = latestFixText ?: prevState.lastAutoFixSummary,
                activeIssues = issues.toList(),
                goldVerificationLine = goldLine,
                silverVerificationLine = silverLine,
                miniSummaryLine = compactMiniLine,
                paritySummaryLine = math.summaryLine,
                recentEvents = mergedEvents
            )
        }

        // Trigger live internet-verified reasoning audit with strict quota protection
        if (allowCloudAudit && !isRunningUnderRobolectric() && !VijayBullionApiClient.isColdDefaultFeed(fixedFeed)) {
            val inQuotaBackoff = nowMs < quotaBackoffUntilMs
            val movedSignificantly = (lastAuditedGoldPrice > 10000.0 &&
                abs(effectiveGold - lastAuditedGoldPrice) / lastAuditedGoldPrice >= 0.0075) ||
                (lastAuditedSilverPrice > 10000.0 &&
                    abs(effectiveSilver - lastAuditedSilverPrice) / lastAuditedSilverPrice >= 0.0075)
            val cooldownElapsed = (nowMs - lastAiAuditMs) >= AUTO_AUDIT_COOLDOWN_MS
            val periodicElapsed = isMarketOpen &&
                com.example.KrsApplication.isAppInForeground &&
                lastAiAuditMs > 0L &&
                (nowMs - lastAiAuditMs) >= PERIODIC_AUDIT_INTERVAL_MS

            val shouldAutoAudit = when {
                isAuditInFlight || inQuotaBackoff -> false
                !hasRunInitialAutoAudit -> {
                    hasRunInitialAutoAudit = true
                    true
                }
                (issues.isNotEmpty() || didAutoFix || movedSignificantly) && cooldownElapsed -> true
                periodicElapsed -> true
                else -> false
            }
            if (shouldAutoAudit) {
                launchDualSourceReasoningAudit(snapshot = snapshot, isManual = false, nowMs = nowMs)
            }
        }

        return TickVerificationResult(
            issues = issues,
            autoHealedCount = healedCount,
            status = computedStatus,
            didAutoFix = didAutoFix,
            fixesApplied = fixesApplied,
            healedFeed = fixedFeed,
            healedOpens = healedOpens,
            healedBaselines = healedBaselines,
            healedHighLow = healedHl
        )
    }

    private data class PriceChangeMetricsToken(val diff: Double, val pct: Double)

    /**
     * Triggers an immediate full-access dual-feed & internet price cross-check,
     * runs automatic repairs if any discrepancy is found, and executes a real reasoning AI audit.
     */
    fun triggerManualAudit() {
        val snapshot = lastContextSnapshot ?: return
        if (isAuditInFlight) return
        if (isRunningUnderRobolectric()) return
        launchDualSourceReasoningAudit(snapshot = snapshot, isManual = true, nowMs = System.currentTimeMillis())
    }

    private fun launchDualSourceReasoningAudit(
        snapshot: AuditSnapshot,
        isManual: Boolean,
        nowMs: Long
    ) {
        if (isAuditInFlight) return
        isAuditInFlight = true
        lastAiAuditMs = nowMs
        lastAuditedGoldPrice = snapshot.feed.goldBarRate10g
        lastAuditedSilverPrice = snapshot.feed.silverBarRate1kg

        _state.update {
            it.copy(
                status = AiMonitorStatus.ANALYZING,
                isAiAnalyzing = true,
                aiError = null
            )
        }

        monitorScope.launch {
            var dualFeedsConfirmed = false
            try {
                // Independently query BOTH live bullion terminals (Vijay Bullion + Ravindran Jewellers)
                val (vijaySnap, ravindranSnap) = coroutineScope {
                    val vJob = async {
                        withTimeoutOrNull(2_500L) { VijayBullionApiClient.fetchPrimaryVijaySnapshot() }
                    }
                    val rJob = async {
                        withTimeoutOrNull(2_500L) {
                            VijayBullionApiClient.fetchRavindranBackupBroadcast(
                                allowShortCache = !isManual,
                                includeOfflineRates = !snapshot.isMarketOpen
                            )
                        }
                    }
                    vJob.await() to rJob.await()
                }

                // If live feeds agree on a significantly different rate than our snapshot, auto-heal immediately!
                var auditedSnapshot = snapshot
                val ctx = appContextRef
                if (ctx != null && vijaySnap != null && !VijayBullionApiClient.isColdDefaultFeed(vijaySnap)) {
                    val merged = if (ravindranSnap != null) {
                        VijayBullionApiClient.mergeWithRavindranBackup(vijaySnap, ravindranSnap)
                    } else vijaySnap
                    val goldGap = if (snapshot.feed.goldBarRate10g > 10000.0 && merged.goldBarRate10g > 10000.0) {
                        abs(merged.goldBarRate10g - snapshot.feed.goldBarRate10g) / snapshot.feed.goldBarRate10g
                    } else 0.0
                    val silverGap = if (snapshot.feed.silverBarRate1kg > 10000.0 && merged.silverBarRate1kg > 10000.0) {
                        abs(merged.silverBarRate1kg - snapshot.feed.silverBarRate1kg) / snapshot.feed.silverBarRate1kg
                    } else 0.0
                    if (goldGap > 0.004 || silverGap > 0.004) {
                        val healed = verifyTick(
                            feed = merged,
                            sessionDateKey = snapshot.sessionDateKey,
                            sessionOpens = WidgetPriceTracker.loadSessionOpenPrices(ctx),
                            baselines = WidgetPriceTracker.loadSessionBaselines(ctx),
                            dailyHighLow = WidgetPriceTracker.loadDailyCommodityHighLow(ctx, snapshot.sessionDateKey),
                            isMarketOpen = snapshot.isMarketOpen,
                            lastValidSyncMs = System.currentTimeMillis(),
                            context = ctx,
                            allowCloudAudit = false
                        )
                        auditedSnapshot = snapshot.copy(
                            feed = healed.healedFeed,
                            sessionOpens = healed.healedOpens,
                            baselines = healed.healedBaselines,
                            dailyHighLow = healed.healedHighLow,
                            fixesApplied = snapshot.fixesApplied + healed.fixesApplied +
                                "Cross-feed reconciled live rate with primary & extended feeds"
                        )
                    }
                }

                // Fetch strictly price-only live web snippets (quota-free) to verify Gold/Silver rates
                val webPriceContext = fetchPriceOnlyWebContext(force = isManual)
                val hasDirectWebVerification = webPriceContext.isNotBlank() || (vijaySnap != null && ravindranSnap != null)
                dualFeedsConfirmed = hasDirectWebVerification
                val anyCloudTierAvailable = listOf(
                    AiTier.LITE, AiTier.STANDARD_PRO, AiTier.GROUNDED_LITE, AiTier.GROUNDED_PRO
                ).any { JashxAiEngine.isTierAvailable(it) }
                val currentNow = System.currentTimeMillis()

                if (!anyCloudTierAvailable && currentNow < quotaBackoffUntilMs) {
                    val doneTime = formatIstNow(currentNow)
                    val retryTime = formatIstNow(quotaBackoffUntilMs)
                    val cooldownDetail = "AI rate limit active — live 1s price checks, auto-fix & internet feeds verified. Auto-retry at $retryTime."
                    _state.update { prev ->
                        val nextStatus = when {
                            auditedSnapshot.fixesApplied.isNotEmpty() -> AiMonitorStatus.AUTO_HEALED
                            prev.activeIssues.isNotEmpty() -> AiMonitorStatus.ALERT
                            else -> AiMonitorStatus.MONITORING
                        }
                        prev.copy(
                            status = nextStatus,
                            isAiAnalyzing = false,
                            isWebPriceVerified = hasDirectWebVerification,
                            isQuotaCooldown = true,
                            quotaRetryTimeIst = retryTime,
                            aiError = cooldownDetail,
                            lastAiAuditTimeIst = doneTime
                        )
                    }
                    return@launch
                }

                val prompt = buildAuditPrompt(auditedSnapshot, vijaySnap, ravindranSnap, webPriceContext, isManual)
                val (resultText, usedWebSearch) = runAiWithFailover(prompt, isManual)
                val sanitized = BrandSanitizer.sanitizeForUserDisplay(resultText.trim())
                val doneTime = formatIstNow(System.currentTimeMillis())
                val dualFeedsVerified = usedWebSearch || hasDirectWebVerification

                // Clear quota backoff on any successful cloud AI verification
                consecutiveQuotaHits = 0
                quotaBackoffUntilMs = 0L

                _state.update { prev ->
                    val nextStatus = when {
                        auditedSnapshot.fixesApplied.isNotEmpty() -> AiMonitorStatus.AUTO_HEALED
                        prev.activeIssues.isNotEmpty() -> AiMonitorStatus.ALERT
                        else -> AiMonitorStatus.MONITORING
                    }
                    val auditEvent = AiMonitorEvent(
                        timestampIst = doneTime,
                        title = if (dualFeedsVerified) "Live web & dual-feed audit" else "Live dual-feed AI audit",
                        detail = sanitized.take(140),
                        isWarning = prev.activeIssues.isNotEmpty()
                    )
                    prev.copy(
                        status = nextStatus,
                        isAiAnalyzing = false,
                        isWebPriceVerified = dualFeedsVerified,
                        isQuotaCooldown = false,
                        quotaRetryTimeIst = "",
                        aiInsight = sanitized,
                        lastAiAuditTimeIst = doneTime,
                        aiError = null,
                        recentEvents = (listOf(auditEvent) + prev.recentEvents).take(MAX_EVENTS)
                    )
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(isAiAnalyzing = false) }
                throw e
            } catch (t: Throwable) {
                val errNow = System.currentTimeMillis()
                val errTime = formatIstNow(errNow)
                val isQuota = JashxAiEngine.isQuotaOrRateLimitFailure(t)
                if (isQuota) {
                    consecutiveQuotaHits = (consecutiveQuotaHits + 1).coerceAtMost(4)
                    val multiplier = 1L shl (consecutiveQuotaHits - 1)
                    val backoffMs = (BASE_QUOTA_BACKOFF_MS * multiplier).coerceAtMost(MAX_QUOTA_BACKOFF_MS)
                    quotaBackoffUntilMs = errNow + backoffMs
                    val retryTime = formatIstNow(quotaBackoffUntilMs)
                    val cooldownMsg = "AI rate limit reached — 1s auto-fix & live bullion internet feeds remain active. Auto-retry at $retryTime."
                    _state.update { prev ->
                        val nextStatus = when {
                            prev.activeIssues.isNotEmpty() -> AiMonitorStatus.ALERT
                            else -> AiMonitorStatus.MONITORING
                        }
                        val errEvent = AiMonitorEvent(
                            timestampIst = errTime,
                            title = "AI cooldown (feeds live)",
                            detail = "Rate limit paused cloud AI until $retryTime",
                            isWarning = false
                        )
                        prev.copy(
                            status = nextStatus,
                            isAiAnalyzing = false,
                            isWebPriceVerified = prev.isWebPriceVerified || dualFeedsConfirmed,
                            isQuotaCooldown = true,
                            quotaRetryTimeIst = retryTime,
                            aiError = cooldownMsg,
                            recentEvents = (listOf(errEvent) + prev.recentEvents).take(MAX_EVENTS)
                        )
                    }
                } else {
                    val cleanErr = BrandSanitizer.sanitizeForUserDisplay(
                        t.message?.takeIf { it.isNotBlank() } ?: "AI audit temporarily unavailable"
                    )
                    _state.update { prev ->
                        val errEvent = AiMonitorEvent(
                            timestampIst = errTime,
                            title = "AI audit error",
                            detail = cleanErr.take(120),
                            isWarning = true
                        )
                        prev.copy(
                            status = AiMonitorStatus.AI_ERROR,
                            isAiAnalyzing = false,
                            isQuotaCooldown = false,
                            quotaRetryTimeIst = "",
                            aiError = cleanErr,
                            recentEvents = (listOf(errEvent) + prev.recentEvents).take(MAX_EVENTS)
                        )
                    }
                }
            } finally {
                isAuditInFlight = false
            }
        }
    }

    /**
     * Fetches strictly price-only Gold, Silver, and USD/INR snippets from open web search
     * (zero AI quota consumption). Cached for 2 minutes to avoid redundant requests.
     */
    private suspend fun fetchPriceOnlyWebContext(force: Boolean): String {
        val now = System.currentTimeMillis()
        if (!force && cachedPriceWebContext.isNotBlank() && (now - cachedPriceWebContextMs) < WEB_PRICE_CACHE_TTL_MS) {
            return cachedPriceWebContext
        }
        return try {
            val (goldResults, silverResults) = coroutineScope {
                val g = async {
                    withTimeoutOrNull(3_000L) {
                        JashxKnowledgeDatabase.fetchDuckDuckGoWebSearch("gold price India 24k 10g XAU USD today", limit = 2)
                    }.orEmpty()
                }
                val s = async {
                    withTimeoutOrNull(3_000L) {
                        JashxKnowledgeDatabase.fetchDuckDuckGoWebSearch("silver price India 1kg XAG USD today", limit = 2)
                    }.orEmpty()
                }
                g.await() to s.await()
            }
            val lines = buildList {
                goldResults.forEach { add("Gold web quote: ${it.title} — ${it.snippet.take(110)}") }
                silverResults.forEach { add("Silver web quote: ${it.title} — ${it.snippet.take(110)}") }
            }
            val combined = lines.joinToString("\n")
            if (combined.isNotBlank()) {
                cachedPriceWebContext = combined
                cachedPriceWebContextMs = now
            }
            combined
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            ""
        }
    }

    private fun buildAuditPrompt(
        snapshot: AuditSnapshot,
        vijaySnap: VijayBullionFeed?,
        ravindranSnap: VijayBullionFeed?,
        webPriceContext: String,
        isManual: Boolean
    ): String {
        val f = snapshot.feed
        val m = snapshot.math
        val openGold = snapshot.sessionOpens.takeIf { it.sessionDateKey == snapshot.sessionDateKey }?.gold999?.takeIf { it > 0.0 }
            ?: f.goldBarRate10g
        val openSilver = snapshot.sessionOpens.takeIf { it.sessionDateKey == snapshot.sessionDateKey }?.silver1kg?.takeIf { it > 0.0 }
            ?: f.silverBarRate1kg
        val vijayLine = if (vijaySnap != null) {
            "Primary Feed (Vijay Bullion): Gold ₹${formatInr(vijaySnap.goldBarRate10g)}, Silver ₹${formatInr(vijaySnap.silverBarRate1kg)}, MCX Gold ₹${formatInr(vijaySnap.mcxGoldLtp)}, MCX Silver ₹${formatInr(vijaySnap.mcxSilverLtp)}, XAU $${String.format(Locale.US, "%.2f", vijaySnap.spotGoldBid)}, XAG $${String.format(Locale.US, "%.2f", vijaySnap.spotSilverBid)}, INR ₹${String.format(Locale.US, "%.2f", vijaySnap.spotInrBid)}"
        } else "Primary Feed (Vijay Bullion): unavailable this cycle"
        val ravLine = if (ravindranSnap != null) {
            "Extended Feed (Ravindran Jewellers): Gold ₹${formatInr(ravindranSnap.goldBarRate10g)}, Silver ₹${formatInr(ravindranSnap.silverBarRate1kg)}, MCX Gold ₹${formatInr(ravindranSnap.mcxGoldLtp)}, MCX Silver ₹${formatInr(ravindranSnap.mcxSilverLtp)}, XAU $${String.format(Locale.US, "%.2f", ravindranSnap.spotGoldBid)}, XAG $${String.format(Locale.US, "%.2f", ravindranSnap.spotSilverBid)}, INR ₹${String.format(Locale.US, "%.2f", ravindranSnap.spotInrBid)}"
        } else "Extended Feed (Ravindran Jewellers): unavailable this cycle"
        val webLine = if (webPriceContext.isNotBlank()) {
            "Live Price-Only Internet Quotes:\n$webPriceContext"
        } else "Live Price-Only Internet Quotes: unavailable this cycle"
        val issuesSummary = if (snapshot.issues.isEmpty()) "None" else snapshot.issues.joinToString("; ")
        val fixesSummary = if (snapshot.fixesApplied.isEmpty()) "None needed" else snapshot.fixesApplied.joinToString("; ")

        return """
App v1.0 | Audit type: ${if (isManual) "Manual deep live-price check" else "Autonomous live price monitor"}
Session: ${snapshot.sessionDateKey} | Market open: ${snapshot.isMarketOpen}
Active Gold 999 (10g): Open=₹${formatInr(openGold)}, Live=₹${formatInr(f.goldBarRate10g)}, Current-Open=₹${formatInr(m.goldOpenDiff)}, Baseline=₹${formatInr(snapshot.baselines.gold999)} (${snapshot.baselines.sessionDateKey.ifBlank { "none" }})
Active Silver 1kg: Open=₹${formatInr(openSilver)}, Live=₹${formatInr(f.silverBarRate1kg)}, Current-Open=₹${formatInr(m.silverOpenDiff)}, Baseline=₹${formatInr(snapshot.baselines.silver1kg)} (${snapshot.baselines.sessionDateKey.ifBlank { "none" }})
$vijayLine
$ravLine
$webLine
Gold/Silver Knowledge & Parity: Implied raw XAU*INR (10g)=₹${formatInr(m.impliedGold10gInr)} (landed factor ${String.format(Locale.US, "%.2f", m.goldParityRatio)}x), Implied raw XAG*INR (1kg)=₹${formatInr(m.impliedSilver1kgInr)} (landed factor ${String.format(Locale.US, "%.2f", m.silverParityRatio)}x), G/S Ratio=${String.format(Locale.US, "%.2f", m.goldSilverRatio)}, Gold Phys-MCX Basis=${String.format(Locale.US, "%.2f", m.goldPhysMcxBasisPct)}%, Silver Phys-MCX Basis=${String.format(Locale.US, "%.2f", m.silverPhysMcxBasisPct)}%
Detected Issues: $issuesSummary
Auto-Fixes Applied: $fixesSummary
Instruction: Verify ONLY today's live Gold (XAU/USD, India 999 10g/MCX), Silver (XAG/USD, India 999 1kg/MCX), and USD/INR prices. Verify Current-Open math, landed parity, feed consistency, and any auto-fix.
""".trimIndent()
    }

    private suspend fun runAiWithFailover(prompt: String, isManual: Boolean): Pair<String, Boolean> {
        val attempts: List<Triple<AiTier, GenerativeModel, Long>> = if (isManual) {
            listOf(
                Triple(AiTier.GROUNDED_LITE, fallbackSearchModel, FALLBACK_TIMEOUT_MS),
                Triple(AiTier.LITE, fallbackModel, FALLBACK_TIMEOUT_MS),
                Triple(AiTier.GROUNDED_PRO, primarySearchModel, PRIMARY_TIMEOUT_MS),
                Triple(AiTier.STANDARD_PRO, primaryModel, PRIMARY_TIMEOUT_MS)
            )
        } else {
            // Prefer lightweight non-search tier first for background checks because we already inject
            // dual live bullion feeds + price-only web search snippets, avoiding Search tool quota burn.
            listOf(
                Triple(AiTier.LITE, fallbackModel, FALLBACK_TIMEOUT_MS),
                Triple(AiTier.STANDARD_PRO, primaryModel, PRIMARY_TIMEOUT_MS),
                Triple(AiTier.GROUNDED_LITE, fallbackSearchModel, FALLBACK_TIMEOUT_MS)
            )
        }

        var lastError: Throwable? = null
        var anyAttempted = false
        for ((tier, model, timeoutMs) in attempts) {
            if (!JashxAiEngine.isTierAvailable(tier)) continue
            anyAttempted = true
            try {
                currentCoroutineContext().ensureActive()
                return streamFromModel(model, prompt, timeoutMs)
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                lastError = t
                if (JashxAiEngine.isQuotaOrRateLimitFailure(t)) {
                    JashxAiEngine.markTierQuotaCooldown(tier, BASE_QUOTA_BACKOFF_MS)
                    continue
                }
                if (isToolUnsupportedError(t)) {
                    continue
                }
                if (!isTransientFailure(t)) {
                    throw t
                }
            }
        }
        if (!anyAttempted) {
            throw IllegalStateException("HTTP 429 quota exceeded — cloud AI cooling down.")
        }
        throw lastError ?: IllegalStateException("AI audit temporarily unavailable.")
    }

    private suspend fun streamFromModel(
        model: GenerativeModel,
        prompt: String,
        timeoutMs: Long
    ): Pair<String, Boolean> {
        val buffer = StringBuilder()
        var usedWebGrounding = false
        withTimeout(timeoutMs) {
            model.generateContentStream(prompt).collect { chunk ->
                val text = chunk.text.orEmpty()
                if (text.isNotEmpty()) {
                    buffer.append(text)
                    val partial = BrandSanitizer.sanitizeForUserDisplay(buffer.toString())
                    _state.update { it.copy(aiInsight = partial) }
                }
                val grounding = chunk.candidates.firstOrNull()?.groundingMetadata
                if (grounding != null &&
                    (grounding.webSearchQueries.isNotEmpty() || grounding.groundingChunks.isNotEmpty())
                ) {
                    usedWebGrounding = true
                }
            }
        }
        val final = buffer.toString().trim()
        if (final.isEmpty()) {
            throw IllegalStateException("Empty AI audit response received.")
        }
        return final to usedWebGrounding
    }

    private fun isToolUnsupportedError(t: Throwable): Boolean {
        val msg = "${t.message.orEmpty()} ${t.cause?.message.orEmpty()}".lowercase(Locale.ENGLISH)
        return ("search" in msg || "tool" in msg || "grounding" in msg) &&
            ("400" in msg || "unsupported" in msg || "invalid" in msg || "not enabled" in msg)
    }

    private fun isTransientFailure(t: Throwable): Boolean {
        if (t is RequestTimeoutException || t is QuotaExceededException || t is TimeoutCancellationException) {
            return true
        }
        val combined = "${t.message.orEmpty()} ${t.cause?.message.orEmpty()}".lowercase(Locale.ENGLISH)
        if (t is ServerException && TRANSIENT_PHRASES.any { it in combined }) {
            return true
        }
        return TRANSIENT_HTTP_REGEX.containsMatchIn(combined) ||
            TRANSIENT_PHRASES.any { it in combined }
    }

    internal fun resetForTesting() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        appContextRef = null
        lastTickCheckedMs = 0L
        previousVerifiedFeed = null
        lastContextSnapshot = null
        lastAiAuditMs = 0L
        lastAuditedGoldPrice = 0.0
        lastAuditedSilverPrice = 0.0
        hasRunInitialAutoAudit = false
        isAuditInFlight = false
        quotaBackoffUntilMs = 0L
        consecutiveQuotaHits = 0
        cachedPriceWebContext = ""
        cachedPriceWebContextMs = 0L
        _state.value = AiPriceMonitorState()
    }
}
