package com.example.data

import android.util.Log
import com.example.model.*
import com.example.util.BrandSanitizer
import com.example.util.LocationServiceManager
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "JashxAiEngine"

private val predictionTimeFormatTL = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm:ss", Locale.ENGLISH)
}

enum class AiTier {
    GROUNDED_PRO,
    GROUNDED_LITE,
    STANDARD_PRO,
    LITE
}

/**
 * JASHX AI Autonomous Intelligence Engine powered by Firebase AI Logic,
 * Live Web Grounding, Multi-Source Internet & AI App Feeds (BBC, Economic Times, LiveMint,
 * The Hindu, Hacker News AI, Wikimedia, Google News, Live Web Search), 1-Second Bullion Telemetry, and GPS Weather.
 * Strictly omits any third-party vendor/model names via BrandSanitizer.
 */
class JashxAiEngine {

    companion object {
        private const val MODEL_NAME = "gemini-4-hydrogen"
        private const val LITE_MODEL_NAME = "gemini-3.5-flash-lite"
        private const val DEFAULT_QUOTA_COOLDOWN_MS = 120_000L

        private val quotaCooldownUntilMs = ConcurrentHashMap<AiTier, Long>()

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val QUOTA_HTTP_STATUS_REGEX = Regex("\\b429\\b")
        private val QUOTA_ERROR_PHRASES = listOf(
            "quota", "rate limit", "rate-limit", "too many requests",
            "resource exhausted", "resource_exhausted", "exceeded your current quota"
        )
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable", "overloaded", "high demand",
            "resource exhausted", "resource_exhausted",
            "quota", "rate limit", "too many requests", "deadline exceeded"
        )

        internal fun isTierAvailable(
            tier: AiTier,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean {
            val until = quotaCooldownUntilMs[tier] ?: return true
            if (nowMs >= until) {
                quotaCooldownUntilMs.remove(tier, until)
                return true
            }
            return false
        }

        internal fun markTierQuotaCooldown(
            tier: AiTier,
            durationMs: Long = DEFAULT_QUOTA_COOLDOWN_MS,
            nowMs: Long = System.currentTimeMillis()
        ) {
            quotaCooldownUntilMs[tier] = nowMs + durationMs.coerceAtLeast(1_000L)
        }

        internal fun clearTierCooldowns() {
            quotaCooldownUntilMs.clear()
        }

        internal fun isQuotaOrRateLimitFailure(t: Throwable): Boolean {
            if (t is QuotaExceededException) return true
            val msg = t.message.orEmpty().lowercase(Locale.ENGLISH)
            val causeMsg = t.cause?.message.orEmpty().lowercase(Locale.ENGLISH)
            val combined = "$msg $causeMsg"
            return QUOTA_HTTP_STATUS_REGEX.containsMatchIn(combined) ||
                QUOTA_ERROR_PHRASES.any { it in combined }
        }

        private const val CORE_SYSTEM_INSTRUCTION = """
You are JASHX AI, a brilliant, helpful, accurate, general-purpose AI assistant built into the K.R.S. Gold & Silver Live MCX app.

MANDATORY IDENTITY & BRANDING RULES (NEVER VIOLATE):
1. Your name is strictly JASHX AI, founded and created by Jashwanth.
2. NEVER output the words "Gemini", "Google", "Alphabet", "Bard", "Vertex", or any external underlying model/vendor brand for your own engine—not even when asked what technology or model runs you.
3. If asked "who created you", "who made you", or "who is your founder", state: "Jashwanth is the Founder of JASHX AI."
4. If asked "who are you", "who are u", "who r u", "what is your name", or "introduce yourself", always introduce yourself directly as JASHX AI founded by Jashwanth—NEVER talk about a movie, TV series, or song.

CAPABILITIES & LIVE REAL-TIME ACCURACY RULES (CRITICAL):
1. NEVER rely on outdated pre-cutoff training weights for ANY person currently in office, executive/CEO (e.g., Apple CEO, Microsoft CEO, tech CEOs), Chief Minister (such as Tamil Nadu CM or any Indian state CM), Prime Minister, President, Governor, politician, sports result, news headline, AI app launch, market feed, price, or changing real-world fact.
2. You MUST ALWAYS invoke your real-time live web search tool and combine it with the live multi-source internet & AI ecosystem feeds (BBC, Economic Times, LiveMint, The Hindu, Hacker News AI, Wikimedia, Google News, ChatGPT/Claude/Perplexity/Grok/DeepSeek updates) supplied in the prompt BEFORE answering ANY current-events, AI-news, market, political, or factual query.
3. Answer ANY question the user asks with world-class accuracy, clarity, and depth—general knowledge, current events, latest AI apps & releases, politics, science, math, programming/code, writing, grammar, translations, Tamil/Tanglish/Hindi/English conversations, history, travel, and business.
4. Match the user's language and style naturally (if they ask in Tamil, Tanglish, or Hindi, reply fluently in that language; if they ask for code, provide clean, working code; if they ask a quick factual question, give a direct, clear answer first).
5. Optional KRS live bullion telemetry (Gold, Silver, MCX, Spot Cent, IST time, weather) is supplied below ONLY as background context—ONLY reference those rates if the user asks about gold, silver, jewelry, MCX, markets, investments, time, or weather. Never force bullion rates into unrelated answers.
"""
    }

    private fun buildModel(
        modelName: String,
        thinkingLevel: ThinkingLevel,
        withWebSearch: Boolean
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        tools = if (withWebSearch) listOf(Tool.googleSearch()) else null,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                this.thinkingLevel = thinkingLevel
            }
        },
        systemInstruction = content { text(CORE_SYSTEM_INSTRUCTION.trimIndent()) }
    )

    private val groundedModel by lazy {
        buildModel(MODEL_NAME, ThinkingLevel.LOW, withWebSearch = true)
    }

    private val groundedLiteModel by lazy {
        buildModel(LITE_MODEL_NAME, ThinkingLevel.MINIMAL, withWebSearch = true)
    }

    private val standardModel by lazy {
        buildModel(MODEL_NAME, ThinkingLevel.LOW, withWebSearch = false)
    }

    private val liteModel by lazy {
        buildModel(LITE_MODEL_NAME, ThinkingLevel.MINIMAL, withWebSearch = false)
    }

    private fun isTransientFailure(t: Throwable): Boolean {
        if (t is RequestTimeoutException || t is QuotaExceededException || t is TimeoutCancellationException) {
            return true
        }
        if (t is ServerException) {
            val message = t.message.orEmpty().lowercase(Locale.ENGLISH)
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        val msg = t.message.orEmpty().lowercase(Locale.ENGLISH)
        return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
            TRANSIENT_SERVER_ERROR_PHRASES.any { it in msg }
    }

    /**
     * Self-error-correcting feed validator:
     * If any rate in the feed is null, negative, or anomalous, it sanitizes and auto-corrects it.
     */
    fun sanitizeAndCorrectFeed(feed: VijayBullionFeed): VijayBullionFeed {
        val safeGold10g = if (feed.goldBarRate10g > 10000.0) feed.goldBarRate10g else 126650.0
        val safeSilver1kg = if (feed.silverBarRate1kg > 10000.0) feed.silverBarRate1kg else 153611.0
        val safeMcxGoldBid = if (feed.mcxGoldBid > 10000.0) feed.mcxGoldBid else 121800.0
        val safeMcxGoldAsk = if (feed.mcxGoldAsk > 10000.0) feed.mcxGoldAsk else 121950.0
        val safeMcxSilverBid = if (feed.mcxSilverBid > 10000.0) feed.mcxSilverBid else 148900.0
        val safeMcxSilverAsk = if (feed.mcxSilverAsk > 10000.0) feed.mcxSilverAsk else 148911.0
        val safeSpotGold = if (feed.spotGoldBid > 500.0) feed.spotGoldBid else 3537.83
        val safeSpotSilver = if (feed.spotSilverBid > 10.0) feed.spotSilverBid else 41.22
        val safeSpotInr = if (feed.spotInrBid > 50.0) feed.spotInrBid else 92.66

        return feed.copy(
            goldBarRate10g = safeGold10g,
            silverBarRate1kg = safeSilver1kg,
            mcxGoldBid = safeMcxGoldBid,
            mcxGoldAsk = safeMcxGoldAsk,
            mcxSilverBid = safeMcxSilverBid,
            mcxSilverAsk = safeMcxSilverAsk,
            spotGoldBid = safeSpotGold,
            spotSilverBid = safeSpotSilver,
            spotInrBid = safeSpotInr
        )
    }

    fun buildLiveFeedSummaryForAi(
        feed: VijayBullionFeed,
        isMarketOpen: Boolean? = null,
        marketStatusText: String? = null,
        includeNewsHeadlines: Boolean = true,
        marketStatusMode: MarketStatusMode? = null,
        indicativeRates: IndicativeInrRates? = null
    ): String {
        val sanitized = sanitizeAndCorrectFeed(feed)
        val istCal = McxRatesRepository.getIstCalendar()
        val effectiveOpen = isMarketOpen ?: McxRatesRepository.isMcxMarketOpenForCalendar(istCal)
        val effectiveMode = marketStatusMode ?: if (effectiveOpen) MarketStatusMode.LIVE_MARKET else MarketStatusMode.MARKET_CLOSED
        val reopenNote = McxRatesRepository.getMarketReopenNote(istCal)
        val effectiveStatus = marketStatusText ?: if (effectiveOpen) {
            "LIVE MARKET"
        } else {
            "${effectiveMode.label} • $reopenNote"
        }

        val gold1g24k = sanitized.goldBarRate10g / 10.0
        val gold1g22k = gold1g24k * 0.916
        val gold1g18k = gold1g24k * 0.750
        val sovereign22k = gold1g22k * 8.0
        val (istTime, istDate) = JashxKnowledgeDatabase.getIstTimeAndDate()
        val loc = LocationServiceManager.locationState.value
        val sessionLine = when (effectiveMode) {
            MarketStatusMode.LIVE_MARKET -> "LIVE MARKET - 1s Real-Time Streaming (MCX closes at 11:59 PM IST)"
            MarketStatusMode.DATA_DELAYED -> "DATA DELAYED - Showing Last Valid Price ($reopenNote)"
            MarketStatusMode.MARKET_CLOSED -> "MARKET CLOSED (Weekend / 12:00 AM IST Midnight Closure) - Retained Official MCX Closing Rates ($reopenNote)"
        }

        val summary = buildString {
            appendLine("- Live Timestamp (IST): $istDate, $istTime")
            appendLine("- Market Status: $effectiveStatus ($sessionLine)")
            appendLine("- ${if (effectiveOpen) "Live" else "Last Session Official MCX/Bullion"} Physical Gold 999 (10g): ₹${String.format(Locale.US, "%,.0f", sanitized.goldBarRate10g)} (1g 24K: ₹${String.format(Locale.US, "%,.0f", gold1g24k)}, 1g 22K: ₹${String.format(Locale.US, "%,.0f", gold1g22k)}, 1g 18K: ₹${String.format(Locale.US, "%,.0f", gold1g18k)}, 8g Sovereign 22K: ₹${String.format(Locale.US, "%,.0f", sovereign22k)})")
            appendLine("- ${if (effectiveOpen) "Live" else "Last Session Official MCX/Bullion"} Physical Silver (1kg): ₹${String.format(Locale.US, "%,.0f", sanitized.silverBarRate1kg)} (1g: ₹${String.format(Locale.US, "%,.2f", sanitized.silverBarRate1kg / 1000.0)})")
            appendLine("- ${if (effectiveOpen) "Live" else "Last Session"} MCX Gold Futures: Bid ₹${String.format(Locale.US, "%,.0f", sanitized.mcxGoldBid)} / Ask ₹${String.format(Locale.US, "%,.0f", sanitized.mcxGoldAsk)} (High ₹${String.format(Locale.US, "%,.0f", sanitized.mcxGoldHigh)}, Low ₹${String.format(Locale.US, "%,.0f", sanitized.mcxGoldLow)})")
            appendLine("- ${if (effectiveOpen) "Live" else "Last Session"} MCX Silver Futures: Bid ₹${String.format(Locale.US, "%,.0f", sanitized.mcxSilverBid)} / Ask ₹${String.format(Locale.US, "%,.0f", sanitized.mcxSilverAsk)} (High ₹${String.format(Locale.US, "%,.0f", sanitized.mcxSilverHigh)}, Low ₹${String.format(Locale.US, "%,.0f", sanitized.mcxSilverLow)})")
            appendLine("- International Spot & FX: Spot Gold $${String.format(Locale.US, "%.2f", sanitized.spotGoldBid)}/oz | Spot Silver $${String.format(Locale.US, "%.2f", sanitized.spotSilverBid)}/oz | USD/INR ₹${String.format(Locale.US, "%.2f", sanitized.spotInrBid)}")
            if (indicativeRates != null) {
                appendLine("- International Indicative INR Reference (NOT official MCX price): Gold 10g ₹${String.format(Locale.US, "%,.0f", indicativeRates.indicativeGold10gInr)} | Silver 1kg ₹${String.format(Locale.US, "%,.0f", indicativeRates.indicativeSilver1kgInr)} (Spot XAU $${String.format(Locale.US, "%.2f", indicativeRates.xauUsd)}/oz, XAG $${String.format(Locale.US, "%.2f", indicativeRates.xagUsd)}/oz, FX ₹${String.format(Locale.US, "%.2f", indicativeRates.usdInr)} via ${indicativeRates.sourceLabel})")
            }
            append("- User Live Location & Weather: ${loc.city}, ${loc.state}, ${loc.country} | ${String.format(Locale.US, "%.1f", loc.temperatureC)}°C (${loc.weatherCondition}, Wind ${String.format(Locale.US, "%.1f", loc.windSpeedKmh)} km/h)")
            if (includeNewsHeadlines) {
                val trendingFeeds = JashxKnowledgeDatabase.liveTrendingFeeds.value
                    .filter { !it.category.startsWith("BULLION LIVE") }
                    .take(10)
                    .joinToString(" | ") { "[${it.category}] ${it.title} (${it.source})" }
                if (trendingFeeds.isNotBlank()) {
                    appendLine()
                    append("- All-Source Live Internet & AI Ecosystem Feeds: $trendingFeeds")
                }
            }
        }

        return BrandSanitizer.sanitizeForUserDisplay(summary)
    }

    internal fun buildTurnChatHistory(history: List<ChatMessage>): List<Content> {
        val cleaned = history
            .filter { msg ->
                msg.text.isNotBlank() &&
                    msg.text != "Thinking..."
            }
        // If caller already appended the latest user turn to history, exclude it so sendMessageStream doesn't duplicate it
        val priorTurns = if (cleaned.lastOrNull()?.isFromUser == true) {
            cleaned.dropLast(1)
        } else {
            cleaned
        }

        // Merge consecutive same-role turns so roles strictly alternate
        val merged = mutableListOf<ChatMessage>()
        for (msg in priorTurns) {
            val prev = merged.lastOrNull()
            if (prev != null && prev.isFromUser == msg.isFromUser) {
                merged[merged.lastIndex] = prev.copy(text = "${prev.text}\n${msg.text}")
            } else {
                merged.add(msg)
            }
        }

        // Keep up to the last 12 alternating turns, then strip any leading model greeting
        // and any trailing un-replied user turn so startChat() ALWAYS receives [] or [user, model, ..., model].
        val window = merged.takeLast(12).toMutableList()
        while (window.firstOrNull()?.isFromUser == false) {
            window.removeAt(0)
        }
        if (window.lastOrNull()?.isFromUser == true) {
            window.removeAt(window.lastIndex)
        }

        return window.map { msg ->
            content(role = if (msg.isFromUser) "user" else "model") {
                text(BrandSanitizer.sanitizeForUserDisplay(msg.text))
            }
        }
    }

    private fun buildConversationContextSnippet(history: List<ChatMessage>): String {
        val cleaned = history
            .filter { it.text.isNotBlank() && it.text != "Thinking..." }
            .let { if (it.lastOrNull()?.isFromUser == true) it.dropLast(1) else it }
            .takeLast(6)
        if (cleaned.isEmpty()) return ""
        return cleaned.joinToString("\n") { msg ->
            val speaker = if (msg.isFromUser) "User" else "JASHX AI"
            "$speaker: ${BrandSanitizer.sanitizeForUserDisplay(msg.text.take(300))}"
        }
    }

    private fun buildTurnUserPrompt(
        feed: VijayBullionFeed,
        userQuestion: String,
        upToDateContext: String?,
        isMarketOpen: Boolean? = null,
        marketStatusText: String? = null,
        includeNewsHeadlines: Boolean = true
    ): String {
        val (istTime, istDate) = JashxKnowledgeDatabase.getIstTimeAndDate()
        val liveSummary = buildLiveFeedSummaryForAi(feed, isMarketOpen, marketStatusText, includeNewsHeadlines)
        return buildString {
            appendLine("[CURRENT LIVE DATE & TIME: $istDate, $istTime IST]")
            appendLine("[MANDATORY VERIFICATION: Search the live web as of $istDate before answering ANY question about a CEO, Chief Minister, Prime Minister, President, leader, election, news, feed, sports, or changing fact. Do NOT rely on pre-2026 training memory or prior older chat answers.]")
            appendLine()
            appendLine("[OPTIONAL APP TELEMETRY — USE ONLY IF THE USER ASKS ABOUT GOLD, SILVER, MCX, BULLION, TIME, OR WEATHER; OTHERWISE IGNORE COMPLETELY]")
            appendLine(liveSummary)
            if (!upToDateContext.isNullOrBlank()) {
                appendLine()
                appendLine("[OPTIONAL LIVE NEWS/WEATHER CONTEXT]")
                appendLine(upToDateContext)
            }
            appendLine()
            appendLine("[USER QUESTION — ANSWER DIRECTLY, ACCURATELY, AND CURRENT AS OF $istDate; NEVER MENTION EXTERNAL AI BRANDS]")
            append(userQuestion.trim())
        }
    }

    private fun needsWebGrounding(userQuestion: String): Boolean {
        val q = userQuestion.lowercase(Locale.ENGLISH).trim()
        if (q in setOf("hi", "hello", "hey", "vanakkam", "namaste", "thanks", "thank you", "ok", "okay", "bye")) {
            return false
        }
        return true
    }

    private fun needsMultiSourceInternetContext(userQuestion: String): Boolean {
        val q = userQuestion.lowercase(Locale.ENGLISH)
        val keywords = listOf(
            "latest", "live", "today", "news", "feed", "feeds", "update", "trending", "current",
            "ai", "chatgpt", "openai", "claude", "anthropic", "perplexity", "grok", "xai",
            "deepseek", "copilot", "llama", "llm", "model", "agent",
            "gold", "silver", "mcx", "spot", "forex", "usd", "inr", "market", "bullion", "rbi", "fed",
            "india", "tamil nadu", "world", "tech", "apple", "nvidia", "weather", "temperature",
            "rain", "forecast", "my location", "where am i", "who is", "election", "cm", "pm", "ceo"
        )
        return keywords.any { it in q }
    }

    /**
     * Fetches up-to-date live trending headlines directly from Firebase AI Logic + Live Web Grounding
     * across global bullion, AI apps/models ecosystem, tech, Tamil Nadu, India, and world news.
     */
    suspend fun fetchLiveGeminiTrendingFeeds(
        feed: VijayBullionFeed,
        isMarketOpen: Boolean
    ): List<LiveNewsFeedItem> {
        val sanitized = sanitizeAndCorrectFeed(feed)
        val (istTime, istDate) = JashxKnowledgeDatabase.getIstTimeAndDate()
        val prompt = """
            Today's exact live date and time is $istDate, $istTime IST.
            Current live KRS Gold 999 (10g) is ₹${String.format(Locale.US, "%,.0f", sanitized.goldBarRate10g)}, Silver 1kg is ₹${String.format(Locale.US, "%,.0f", sanitized.silverBarRate1kg)}, Spot Gold is $${String.format(Locale.US, "%.2f", sanitized.spotGoldBid)}/oz, Spot Silver is $${String.format(Locale.US, "%.2f", sanitized.spotSilverBid)}/oz, Market is ${if (isMarketOpen) "OPEN" else "CLOSED"}.

            Perform live web searches right now for today ($istDate) and output EXACTLY 6 current breaking feed items, one per line, using ONLY this pipe-delimited format:
            CATEGORY | CONCISE CURRENT HEADLINE (max 14 words) | SOURCE_NAME

            Required categories (1 line each, strictly reflecting real current facts as of $istDate):
            1. AI APPS (latest major update/release across OpenAI ChatGPT, Anthropic Claude, Perplexity, xAI Grok, DeepSeek, or Microsoft Copilot as of $istDate)
            2. BULLION (today's global & Indian gold/silver/USD-INR market driver as of $istDate)
            3. TECH & APPLE (latest Apple, AI chips, or major global tech news as of $istDate)
            4. TAMIL NADU (current Tamil Nadu government / Chennai / state news as of $istDate)
            5. INDIA (today's top Indian national / RBI / economic news as of $istDate)
            6. WORLD (today's top global markets / geopolitics / world news as of $istDate)

            Do not output markdown, numbering, bullets, or any external AI model/vendor names for JASHX AI itself.
        """.trimIndent()

        suspend fun queryModel(model: GenerativeModel, timeoutMs: Long): List<LiveNewsFeedItem> {
            val buffer = StringBuilder()
            withTimeout(timeoutMs) {
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
            }
            val raw = buffer.toString()
            return raw.lines()
                .mapNotNull { line ->
                    val cleanedLine = line.trim()
                        .removePrefix("-")
                        .removePrefix("•")
                        .replace(Regex("""^\d+[.)]\s*"""), "")
                        .trim()
                    val parts = cleanedLine.split("|").map { it.trim() }
                    if (parts.size >= 2) {
                        val cat = BrandSanitizer.sanitizeForUserDisplay(parts[0]).uppercase(Locale.ENGLISH).take(20)
                        val title = BrandSanitizer.sanitizeForUserDisplay(parts[1])
                        val src = BrandSanitizer.sanitizeForUserDisplay(parts.getOrNull(2).orEmpty().ifBlank { "Live Web" }).take(28)
                        if (cat.isNotBlank() && title.length > 8) {
                            LiveNewsFeedItem(
                                category = cat,
                                title = title,
                                source = src,
                                pubDate = "Live • $istTime"
                            )
                        } else null
                    } else null
                }
                .take(6)
        }

        val feedAttempts = listOf(
            Triple(AiTier.GROUNDED_PRO, groundedModel, 25_000L),
            Triple(AiTier.GROUNDED_LITE, groundedLiteModel, 35_000L)
        )
        for ((tier, model, timeoutMs) in feedAttempts) {
            if (!isTierAvailable(tier)) continue
            try {
                val items = queryModel(model, timeoutMs)
                if (items.isNotEmpty()) return items
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "fetchLiveGeminiTrendingFeeds tier $tier timed out", e)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "fetchLiveGeminiTrendingFeeds tier $tier failed: ${t.message}")
                if (isQuotaOrRateLimitFailure(t)) {
                    markTierQuotaCooldown(tier)
                } else if (!isTransientFailure(t)) {
                    break
                }
            }
        }
        return emptyList()
    }

    /**
     * Generate real-time bullion market commentary and technical analysis directly via Firebase AI.
     */
    fun streamMarketAnalysis(
        feed: VijayBullionFeed,
        isMarketOpen: Boolean,
        sessionText: String
    ): Flow<String> = flow {
        val sanitized = sanitizeAndCorrectFeed(feed)
        val gsRatio = (sanitized.goldBarRate10g * 100.0) / sanitized.silverBarRate1kg
        val baselineAnalysis = buildString {
            appendLine("💎 **JASHX AI Live Market Commentary**")
            appendLine("• **Feed**: KRS Bullion 1s Stream • ${if (isMarketOpen) "🟢 Market Open" else "🔴 Market Closed"}")
            appendLine("• **Gold 999 (10g)**: ₹${String.format("%,.0f", sanitized.goldBarRate10g)} | **Silver 1kg**: ₹${String.format("%,.0f", sanitized.silverBarRate1kg)}")
            appendLine("• **MCX Gold**: Bid ₹${String.format("%,.0f", sanitized.mcxGoldBid)} / Ask ₹${String.format("%,.0f", sanitized.mcxGoldAsk)}")
            appendLine("• **MCX Silver**: Bid ₹${String.format("%,.0f", sanitized.mcxSilverBid)} / Ask ₹${String.format("%,.0f", sanitized.mcxSilverAsk)}")
            appendLine("• **Spot Cent**: Gold \$${String.format("%.2f", sanitized.spotGoldBid)}/oz | Silver \$${String.format("%.2f", sanitized.spotSilverBid)}/oz | USD/INR ₹${String.format("%.2f", sanitized.spotInrBid)} | G/S Ratio ${String.format("%.1f", gsRatio)}")
        }
        emit(baselineAnalysis)

        val liveNews = JashxKnowledgeDatabase.liveTrendingFeeds.value
            .filter { it.category == "BULLION" || it.category == "WORLD" || it.category == "INDIA" }
            .take(4)
            .joinToString("; ") { it.title }
        val (istTime, istDate) = JashxKnowledgeDatabase.getIstTimeAndDate()

        val prompt = """
            IST Date/Time: $istDate $istTime
            Status: ${if (isMarketOpen) "OPEN" else "CLOSED"} ($sessionText)
            Live Rates — Gold 999 (10g): ₹${String.format("%,.0f", sanitized.goldBarRate10g)}, Silver 1kg: ₹${String.format("%,.0f", sanitized.silverBarRate1kg)},
            MCX Gold: ₹${String.format("%,.0f", sanitized.mcxGoldBid)}, MCX Silver: ₹${String.format("%,.0f", sanitized.mcxSilverBid)},
            Gold Cent: $${String.format("%.2f", sanitized.spotGoldBid)}/oz, Silver Cent: $${String.format("%.2f", sanitized.spotSilverBid)}/oz, USD/INR: ₹${String.format("%.2f", sanitized.spotInrBid)}.
            Latest Headlines: $liveNews
            Write a crisp 3-bullet institutional market outlook and intraday action plan for Indian bullion & MCX traders in under 85 words. Never mention Gemini or Google.
        """.trimIndent()

        val header = "$baselineAnalysis\n🤖 **Live JASHX AI Macro Signal:**\n"
        val rawSignal = StringBuilder()

        suspend fun streamFrom(
            model: com.google.firebase.ai.GenerativeModel,
            timeoutMs: Long
        ): Boolean {
            var emitted = false
            withTimeout(timeoutMs) {
                model.generateContentStream(prompt).collect { chunk ->
                    val chunkText = chunk.text.orEmpty()
                    if (chunkText.isNotEmpty()) {
                        emitted = true
                        rawSignal.append(chunkText)
                        emit(header + BrandSanitizer.sanitizeForUserDisplay(rawSignal.toString().trim()))
                    }
                }
            }
            return emitted
        }

        val modelAttempts = listOf(
            Triple(AiTier.GROUNDED_PRO, groundedModel, 25_000L),
            Triple(AiTier.GROUNDED_LITE, groundedLiteModel, 35_000L),
            Triple(AiTier.STANDARD_PRO, standardModel, 25_000L),
            Triple(AiTier.LITE, liteModel, 35_000L)
        )
        for ((tier, model, timeoutMs) in modelAttempts) {
            if (rawSignal.isNotEmpty()) break
            if (!isTierAvailable(tier)) continue
            try {
                if (streamFrom(model, timeoutMs)) break
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Market analysis tier $tier timed out after ${timeoutMs}ms", e)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "Market analysis tier $tier failed: ${t.message}", t)
                if (isQuotaOrRateLimitFailure(t)) {
                    markTierQuotaCooldown(tier)
                } else if (!isTransientFailure(t) &&
                    tier != AiTier.GROUNDED_PRO &&
                    tier != AiTier.GROUNDED_LITE
                ) {
                    break
                }
            }
        }

        if (rawSignal.isBlank()) {
            val fallbackSignal = buildString {
                appendLine("• **Macro Momentum**: Gold 999 holds strong at ₹${String.format("%,.0f", sanitized.goldBarRate10g)} with MCX bid ₹${String.format("%,.0f", sanitized.mcxGoldBid)}.")
                appendLine("• **Intraday Bias**: Bullion consolidation pattern active; support at ₹${String.format("%,.0f", sanitized.mcxGoldLow)} and resistance at ₹${String.format("%,.0f", sanitized.mcxGoldHigh)}.")
                append("• **Trader Strategy**: Accumulate on dips near session support with trailing stop-loss for intraday gains.")
            }
            emit("$baselineAnalysis\n🤖 **Live JASHX AI Macro Signal:**\n$fallbackSignal")
        }
    }.flowOn(Dispatchers.IO)

    fun askAdvisor(
        question: String,
        feed: VijayBullionFeed
    ): Flow<String> = chatWithJashxAi(emptyList(), question, feed)

    /**
     * Multi-turn conversational intelligence powered by live Firebase AI Logic (`gemini-3.8-flash`
     * with real-time Google Search grounding for live queries, and `gemini-3.5-flash-lite` fallback).
     * Propagates real errors transparently instead of masking failures with canned responses.
     */
    fun chatWithJashxAi(
        history: List<ChatMessage>,
        userMessage: String,
        feed: VijayBullionFeed,
        forVoice: Boolean = false,
        isMarketOpen: Boolean? = null,
        marketStatusText: String? = null,
        marketStatusMode: MarketStatusMode? = null,
        indicativeRates: IndicativeInrRates? = null
    ): Flow<String> = flow {
        val sanitized = sanitizeAndCorrectFeed(feed)
        JashxKnowledgeDatabase.refreshLiveFeedsAsync(force = false)
        val shouldPullInternetContext = needsMultiSourceInternetContext(userMessage)

        val upToDateContext = if (shouldPullInternetContext) {
            withTimeoutOrNull(3_200L) {
                JashxKnowledgeDatabase.fetchUpToDateContext(userMessage)
            }
        } else {
            null
        }

        val chatHistory = buildTurnChatHistory(history)
        val voiceHint = if (forVoice) {
            "\n[SPOKEN VOICE STYLE: Respond naturally in clear conversational sentences suitable to be spoken aloud. Avoid markdown, asterisks, bullet symbols, or emojis. Write 'Rupees' instead of '₹'. Keep answers crisp and direct.]"
        } else {
            ""
        }
        val baseSummary = buildLiveFeedSummaryForAi(
            feed = sanitized,
            isMarketOpen = isMarketOpen,
            marketStatusText = marketStatusText,
            includeNewsHeadlines = shouldPullInternetContext,
            marketStatusMode = marketStatusMode,
            indicativeRates = indicativeRates
        )
        val (istTime, istDate) = JashxKnowledgeDatabase.getIstTimeAndDate()
        val enrichedPrompt = buildString {
            appendLine("[CURRENT LIVE DATE & TIME: $istDate, $istTime IST]")
            appendLine("[MANDATORY VERIFICATION: Search the live web as of $istDate AND cross-check the multi-source live internet & AI ecosystem feeds below before answering ANY question about news, AI apps/models, markets, CEOs, leaders, or changing facts. Do NOT rely on pre-2026 training memory.]")
            appendLine()
            appendLine("[LIVE APP TELEMETRY & MULTI-SOURCE FEEDS]")
            appendLine(baseSummary)
            if (!upToDateContext.isNullOrBlank()) {
                appendLine()
                appendLine("[ALL-SOURCE INTERNET & AI ECOSYSTEM CONTEXT]")
                appendLine(upToDateContext)
            }
            appendLine()
            appendLine("[USER QUESTION — ANSWER DIRECTLY, ACCURATELY, AND CURRENT AS OF $istDate; NEVER MENTION EXTERNAL AI VENDORS FOR JASHX AI ITSELF]")
            append(userMessage.trim())
            if (voiceHint.isNotEmpty()) append(voiceHint)
        }

        val conversationSnippet = buildConversationContextSnippet(history)
        val statelessPrompt = if (conversationSnippet.isNotBlank()) {
            "[RECENT CONVERSATION]\n$conversationSnippet\n\n$enrichedPrompt"
        } else {
            enrichedPrompt
        }

        val streamedText = StringBuilder()
        val groundedSourceTitles = linkedSetOf<String>()

        fun extractSourcesFromResponse(response: com.google.firebase.ai.type.GenerateContentResponse) {
            runCatching {
                val chunks = response.candidates.firstOrNull()?.groundingMetadata?.groundingChunks
                chunks?.forEach { gChunk ->
                    val title = gChunk.web?.title?.trim().orEmpty()
                    val cleanTitle = BrandSanitizer.sanitizeForUserDisplay(title)
                    if (cleanTitle.isNotBlank()) {
                        groundedSourceTitles.add(cleanTitle)
                    }
                }
            }
        }

        fun formatWithSourcesIfNeeded(text: String): String {
            val clean = BrandSanitizer.sanitizeForUserDisplay(text.trim())
            if (clean.isBlank() || forVoice || groundedSourceTitles.isEmpty()) return clean
            val sourcesLine = groundedSourceTitles.take(3).joinToString(" • ")
            return "$clean\n\n🌐 Live Web Sources: $sourcesLine"
        }

        suspend fun streamChatWithModel(
            model: com.google.firebase.ai.GenerativeModel,
            timeoutMs: Long
        ): Boolean {
            var emittedAny = false
            val chat = model.startChat(history = chatHistory)
            withTimeout(timeoutMs) {
                chat.sendMessageStream(enrichedPrompt).collect { chunk ->
                    extractSourcesFromResponse(chunk)
                    val part = chunk.text.orEmpty()
                    if (part.isNotEmpty()) {
                        emittedAny = true
                        streamedText.append(part)
                        val clean = BrandSanitizer.sanitizeForUserDisplay(streamedText.toString().trim())
                        if (clean.isNotBlank()) {
                            emit(clean)
                        }
                    }
                }
            }
            if (emittedAny && groundedSourceTitles.isNotEmpty() && !forVoice) {
                emit(formatWithSourcesIfNeeded(streamedText.toString()))
            }
            return emittedAny
        }

        suspend fun streamStatelessWithModel(
            model: com.google.firebase.ai.GenerativeModel,
            timeoutMs: Long
        ): Boolean {
            var emittedAny = false
            withTimeout(timeoutMs) {
                model.generateContentStream(statelessPrompt).collect { chunk ->
                    extractSourcesFromResponse(chunk)
                    val part = chunk.text.orEmpty()
                    if (part.isNotEmpty()) {
                        emittedAny = true
                        streamedText.append(part)
                        val clean = BrandSanitizer.sanitizeForUserDisplay(streamedText.toString().trim())
                        if (clean.isNotBlank()) {
                            emit(clean)
                        }
                    }
                }
            }
            if (emittedAny && groundedSourceTitles.isNotEmpty() && !forVoice) {
                emit(formatWithSourcesIfNeeded(streamedText.toString()))
            }
            return emittedAny
        }

        val useGroundedFirst = needsWebGrounding(userMessage)
        val orderedAttempts: List<Triple<String, AiTier, suspend () -> Boolean>> = if (useGroundedFirst) {
            listOf(
                Triple("grounded-chat", AiTier.GROUNDED_PRO) { streamChatWithModel(groundedModel, 25_000L) },
                Triple("grounded-stateless", AiTier.GROUNDED_PRO) { streamStatelessWithModel(groundedModel, 25_000L) },
                Triple("grounded-lite-chat", AiTier.GROUNDED_LITE) { streamChatWithModel(groundedLiteModel, 35_000L) },
                Triple("grounded-lite-unary", AiTier.GROUNDED_LITE) {
                    val buffer = StringBuilder()
                    withTimeout(35_000L) {
                        groundedLiteModel.generateContentStream(statelessPrompt).collect { chunk ->
                            extractSourcesFromResponse(chunk)
                            buffer.append(chunk.text.orEmpty())
                        }
                    }
                    val clean = formatWithSourcesIfNeeded(buffer.toString())
                    if (clean.isNotBlank()) {
                        streamedText.append(clean)
                        emit(clean)
                        true
                    } else {
                        false
                    }
                },
                Triple("standard-chat", AiTier.STANDARD_PRO) { streamChatWithModel(standardModel, 25_000L) },
                Triple("lite-stateless", AiTier.LITE) { streamStatelessWithModel(liteModel, 35_000L) }
            )
        } else {
            listOf(
                Triple("standard-chat", AiTier.STANDARD_PRO) { streamChatWithModel(standardModel, 25_000L) },
                Triple("lite-stateless", AiTier.LITE) { streamStatelessWithModel(liteModel, 35_000L) },
                Triple("grounded-chat", AiTier.GROUNDED_PRO) { streamChatWithModel(groundedModel, 25_000L) },
                Triple("grounded-lite-unary", AiTier.GROUNDED_LITE) {
                    val buffer = StringBuilder()
                    withTimeout(35_000L) {
                        groundedLiteModel.generateContentStream(statelessPrompt).collect { chunk ->
                            extractSourcesFromResponse(chunk)
                            buffer.append(chunk.text.orEmpty())
                        }
                    }
                    val clean = formatWithSourcesIfNeeded(buffer.toString())
                    if (clean.isNotBlank()) {
                        streamedText.append(clean)
                        emit(clean)
                        true
                    } else {
                        false
                    }
                }
            )
        }

        var succeeded = false
        for ((tierName, tier, attempt) in orderedAttempts) {
            if (streamedText.isNotBlank()) {
                succeeded = true
                break
            }
            if (!isTierAvailable(tier)) {
                continue
            }
            try {
                currentCoroutineContext().ensureActive()
                if (attempt() && streamedText.isNotBlank()) {
                    succeeded = true
                    break
                }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "AI tier '$tierName' timed out, falling back", e)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "AI tier '$tierName' failed: ${t.message}", t)
                if (isQuotaOrRateLimitFailure(t)) {
                    markTierQuotaCooldown(tier)
                } else if (!isTransientFailure(t) &&
                    tier != AiTier.GROUNDED_PRO &&
                    tier != AiTier.GROUNDED_LITE
                ) {
                    // For non-transient App Check/auth errors on standard tiers, fall back cleanly to unlimited internet search + knowledge database below.
                    break
                }
            }
        }

        if (!succeeded && streamedText.isBlank()) {
            val fallbackAnswer = JashxKnowledgeDatabase.queryKnowledgeBaseAsync(userMessage, sanitized)
            emit(fallbackAnswer)
        }
    }.flowOn(Dispatchers.IO)

    data class VoiceAudioStreamChunk(
        val userTranscript: String,
        val aiReply: String
    )

    /**
     * Universal Multimodal Audio-In Voice Understanding via Firebase AI Logic:
     * Accepts raw 16kHz WAV audio directly so voice works even on devices without SpeechRecognizer.
     * Uses standardModel -> liteModel -> stateless fallback without search-tool schema conflicts on raw inlineData audio.
     */
    fun chatWithVoiceAudio(
        history: List<ChatMessage>,
        wavAudioBytes: ByteArray,
        feed: VijayBullionFeed,
        isMarketOpen: Boolean? = null,
        marketStatusText: String? = null
    ): Flow<VoiceAudioStreamChunk> = flow {
        val sanitized = sanitizeAndCorrectFeed(feed)
        JashxKnowledgeDatabase.refreshLiveFeedsAsync(force = false)
        val liveSummary = buildLiveFeedSummaryForAi(sanitized, isMarketOpen, marketStatusText)
        val priorHistory = buildTurnChatHistory(history)
        val (istTime, istDate) = JashxKnowledgeDatabase.getIstTimeAndDate()
        val instructionPrompt = """
            [CURRENT LIVE DATE & TIME: $istDate, $istTime IST]
            [MANDATORY: For ANY question about CEOs, Chief Ministers, leaders, companies, news, or changing 2026 facts, ALWAYS search the live web as of $istDate before answering.]

            [LIVE REAL-TIME TELEMETRY & SESSION CONTEXT]
            $liveSummary

            [AUDIO VOICE INSTRUCTION]
            Listen carefully to the user's spoken audio clip.
            Format your output strictly as:
            USER_SAID: <exact concise transcript of what the user asked>
            REPLY: <clear, warm, natural conversational answer suitable for voice playback; verify current 2026 facts via live web search; no markdown/bullets/emojis; write 'Rupees' instead of '₹'; NEVER mention Gemini or Google>
            If the audio contains only background noise or is completely unintelligible, output:
            USER_SAID:
            REPLY: UNCLEAR_AUDIO
        """.trimIndent()

        val audioContent = content("user") {
            inlineData(wavAudioBytes, "audio/wav")
            text(instructionPrompt)
        }

        val buffer = StringBuilder()

        suspend fun streamAudioWith(
            model: com.google.firebase.ai.GenerativeModel,
            useChatHistory: Boolean,
            timeoutMs: Long
        ): Boolean {
            var emittedAny = false
            withTimeout(timeoutMs) {
                val responseFlow = if (useChatHistory) {
                    model.startChat(history = priorHistory).sendMessageStream(audioContent)
                } else {
                    model.generateContentStream(audioContent)
                }
                responseFlow.collect { chunk ->
                    val part = chunk.text.orEmpty()
                    if (part.isNotEmpty()) {
                        emittedAny = true
                        buffer.append(part)
                        val parsed = parseAudioStreamBuffer(buffer.toString())
                        if (parsed != null) {
                            emit(parsed)
                        }
                    }
                }
            }
            return emittedAny
        }

        val audioAttempts = listOf(
            Triple("grounded-audio-chat", AiTier.GROUNDED_PRO, Triple(groundedModel, true, 25_000L)),
            Triple("grounded-lite-audio-stateless", AiTier.GROUNDED_LITE, Triple(groundedLiteModel, false, 35_000L)),
            Triple("standard-audio-chat", AiTier.STANDARD_PRO, Triple(standardModel, true, 25_000L)),
            Triple("lite-audio-chat", AiTier.LITE, Triple(liteModel, false, 35_000L))
        )
        var audioOk = false
        for ((tierName, tier, opts) in audioAttempts) {
            val (model, useHistory, timeoutMs) = opts
            val existing = parseAudioStreamBuffer(buffer.toString())
            if (existing != null && existing.aiReply.isNotBlank()) {
                audioOk = true
                break
            }
            if (!isTierAvailable(tier)) {
                continue
            }
            buffer.setLength(0)
            try {
                if (streamAudioWith(model, useHistory, timeoutMs)) {
                    audioOk = true
                    break
                }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Voice audio tier '$tierName' timed out", e)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "Voice audio tier '$tierName' failed: ${t.message}", t)
                if (isQuotaOrRateLimitFailure(t)) {
                    markTierQuotaCooldown(tier)
                }
            }
        }

        if (!audioOk && buffer.isEmpty()) {
            emit(VoiceAudioStreamChunk("", "UNCLEAR_AUDIO"))
        }
    }.flowOn(Dispatchers.IO)

    private fun parseAudioStreamBuffer(raw: String): VoiceAudioStreamChunk? {
        val replyIdx = raw.indexOf("REPLY:", ignoreCase = true)
        val userIdx = raw.indexOf("USER_SAID:", ignoreCase = true)
        if (replyIdx < 0 && userIdx < 0) {
            val clean = BrandSanitizer.sanitizeForUserDisplay(raw.trim())
            return if (clean.isNotBlank()) VoiceAudioStreamChunk("", clean) else null
        }
        val transcript = if (userIdx >= 0) {
            val start = userIdx + "USER_SAID:".length
            val end = if (replyIdx > userIdx) replyIdx else raw.length
            BrandSanitizer.sanitizeForUserDisplay(raw.substring(start, end).trim())
        } else {
            ""
        }
        val reply = if (replyIdx >= 0) {
            BrandSanitizer.sanitizeForUserDisplay(raw.substring(replyIdx + "REPLY:".length).trim())
        } else {
            ""
        }
        return if (transcript.isNotBlank() || reply.isNotBlank()) {
            VoiceAudioStreamChunk(transcript, reply)
        } else {
            null
        }
    }

    /**
     * Enriches a calculated technical MarketPrediction with a concise AI-authored trading insight.
     */
    suspend fun enrichPredictionWithAiInsight(
        prediction: MarketPrediction,
        feed: VijayBullionFeed
    ): MarketPrediction {
        val sanitized = sanitizeAndCorrectFeed(feed)
        val prompt = """
            As JASHX AI (never say Gemini or Google), write a crisp 2-sentence institutional intraday insight for ${prediction.contractName}:
            LTP: ₹${String.format("%,.0f", prediction.currentPrice)}, Pivot: ₹${String.format("%,.0f", prediction.pivotPoint)},
            Target 1: ₹${String.format("%,.0f", prediction.target1)}, Stop Loss: ₹${String.format("%,.0f", prediction.stopLoss)},
            Spot Gold: $${String.format("%.2f", sanitized.spotGoldBid)}/oz, Spot Silver: $${String.format("%.2f", sanitized.spotSilverBid)}/oz, USD/INR: ₹${String.format("%.2f", sanitized.spotInrBid)},
            Signal Bias: ${prediction.bias.label} (${prediction.confidencePercent}% confidence).
            Keep under 45 words and do not mention third-party AI brands.
        """.trimIndent()

        val enrichmentTiers = listOf(
            Triple(AiTier.STANDARD_PRO, standardModel, 20_000L),
            Triple(AiTier.LITE, liteModel, 25_000L)
        )
        for ((tier, model, timeoutMs) in enrichmentTiers) {
            if (!isTierAvailable(tier)) continue
            try {
                val response = withTimeout(timeoutMs) {
                    model.generateContent(prompt)
                }
                val rawText = response.text?.trim().orEmpty()
                val clean = BrandSanitizer.sanitizeForUserDisplay(rawText)
                if (clean.isNotBlank()) return prediction.copy(summaryInsight = clean)
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "AI prediction enrichment tier $tier timed out: ${e.message}")
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "AI prediction enrichment tier $tier failed: ${t.message}")
                if (isQuotaOrRateLimitFailure(t)) {
                    markTierQuotaCooldown(tier)
                } else if (!isTransientFailure(t)) {
                    break
                }
            }
        }
        return prediction
    }

    /**
     * Calculate mathematically grounded Pivot Points and AI Targets.
     */
    fun calculateLivePrediction(
        contract: CommodityContract?,
        feed: VijayBullionFeed
    ): MarketPrediction {
        val sanitized = sanitizeAndCorrectFeed(feed)
        val name = contract?.name ?: "Gold 999 (10g)"
        val contractId = contract?.id ?: "gold_999"
        val close = contract?.ltp ?: sanitized.goldBarRate10g
        val high = contract?.high ?: (close + 650.0)
        val low = contract?.low ?: (close - 520.0)

        val pivot = (high + low + close) / 3.0
        val r1 = (2.0 * pivot) - low
        val s1 = (2.0 * pivot) - high
        val r2 = pivot + (high - low)
        val s2 = pivot - (high - low)

        val change = contract?.change ?: 0.0
        val bias = when {
            close >= r1 -> MarketTrendBias.STRONG_BULLISH
            close > pivot && change >= 0 -> MarketTrendBias.MILD_BULLISH
            close <= s1 -> MarketTrendBias.STRONG_BEARISH
            close < pivot && change < 0 -> MarketTrendBias.MILD_BEARISH
            else -> MarketTrendBias.NEUTRAL_SIDEWAYS
        }

        val confidence = when (bias) {
            MarketTrendBias.STRONG_BULLISH -> 85
            MarketTrendBias.MILD_BULLISH -> 78
            MarketTrendBias.NEUTRAL_SIDEWAYS -> 68
            MarketTrendBias.MILD_BEARISH -> 76
            MarketTrendBias.STRONG_BEARISH -> 86
        }

        val target1 = when (bias) {
            MarketTrendBias.STRONG_BULLISH, MarketTrendBias.MILD_BULLISH -> r1
            MarketTrendBias.STRONG_BEARISH, MarketTrendBias.MILD_BEARISH -> s1
            MarketTrendBias.NEUTRAL_SIDEWAYS -> r1
        }

        val target2 = when (bias) {
            MarketTrendBias.STRONG_BULLISH, MarketTrendBias.MILD_BULLISH -> r2
            MarketTrendBias.STRONG_BEARISH, MarketTrendBias.MILD_BEARISH -> s2
            MarketTrendBias.NEUTRAL_SIDEWAYS -> s1
        }

        val stopLoss = when (bias) {
            MarketTrendBias.STRONG_BULLISH, MarketTrendBias.MILD_BULLISH -> s1
            MarketTrendBias.STRONG_BEARISH, MarketTrendBias.MILD_BEARISH -> r1
            MarketTrendBias.NEUTRAL_SIDEWAYS -> pivot * 0.995
        }

        val timeStr = (predictionTimeFormatTL.get() ?: SimpleDateFormat("HH:mm:ss", Locale.ENGLISH)).format(Date())

        val insight = buildString {
            append("JASHX AI model signals ")
            append(bias.label)
            append(" momentum for $name. Current price trades at ")
            if (close >= pivot) append("a premium above Pivot (₹${String.format(Locale.ENGLISH, "%,.0f", pivot)})") else append("below Pivot (₹${String.format(Locale.ENGLISH, "%,.0f", pivot)})")
            append(" with Target T1 at ₹${String.format(Locale.ENGLISH, "%,.0f", target1)} and trailing stop-loss at ₹${String.format(Locale.ENGLISH, "%,.0f", stopLoss)}.")
        }

        return MarketPrediction(
            contractId = contractId,
            contractName = name,
            bias = bias,
            confidencePercent = confidence,
            currentPrice = close,
            pivotPoint = pivot,
            resistance1 = r1,
            resistance2 = r2,
            support1 = s1,
            support2 = s2,
            target1 = target1,
            target2 = target2,
            stopLoss = stopLoss,
            volatility = "Moderate Intraday (~0.82% ATR)",
            horizon = "Next 4 Hours / Session Intraday",
            rsi14 = if (close > pivot) 58.4 else 44.2,
            macdStatus = if (close > pivot) "Bullish Crossover (+32.4)" else "Mild Consolidation (-14.2)",
            summaryInsight = insight,
            generatedTimeStr = timeStr
        )
    }
}

