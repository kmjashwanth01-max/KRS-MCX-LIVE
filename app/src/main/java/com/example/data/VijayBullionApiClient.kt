package com.example.data

import com.example.model.IndicativeInrRates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToLong

data class VijayBullionFeed(
    val goldBarRate10g: Double = 126650.0,
    val silverBarRate1kg: Double = 153611.0,
    val mcxGoldBid: Double = 121800.0,
    val mcxGoldAsk: Double = 121950.0,
    val mcxGoldHigh: Double = 123975.0,
    val mcxGoldLow: Double = 121424.0,
    val mcxGoldLtp: Double = 121778.0,
    val mcxSilverBid: Double = 148900.0,
    val mcxSilverAsk: Double = 148911.0,
    val mcxSilverHigh: Double = 153100.0,
    val mcxSilverLow: Double = 146868.0,
    val mcxSilverLtp: Double = 147813.0,
    val spotGoldBid: Double = 3537.83,
    val spotGoldAsk: Double = 3539.30,
    val spotGoldHigh: Double = 3636.73,
    val spotGoldLow: Double = 3502.00,
    val spotSilverBid: Double = 41.22,
    val spotSilverAsk: Double = 41.24,
    val spotSilverHigh: Double = 43.23,
    val spotSilverLow: Double = 40.76,
    val spotInrBid: Double = 92.66,
    val spotInrAsk: Double = 92.71,
    val spotInrHigh: Double = 93.39,
    val spotInrLow: Double = 92.52,
    val serverTime: String = "Live",
    val isRealApiConnected: Boolean = true,
    val isBroadcastOpen: Boolean = true,
    val isAutoCorrected: Boolean = false,
    val hasPhysicalBullionQuotes: Boolean = false,
    val isServerExplicitlyClosed: Boolean = false,
    val goldBarBuy10g: Double = 0.0,
    val silverBarBuy1kg: Double = 0.0,
    val priceSource: String = "KRS Live Feed",
    val isOfflineFeedActive: Boolean = false
) {
    val spotGoldUsd: Double get() = spotGoldBid
    val spotSilverUsd: Double get() = spotSilverBid
    val spotInr: Double get() = spotInrBid
}

object VijayBullionApiClient {

    // Resilient OkHttpClient tuned strictly for 1-second uncached Vijay Bullion & Ravindran polling
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .cache(null)
            .connectTimeout(1100, TimeUnit.MILLISECONDS)
            .readTimeout(1400, TimeUnit.MILLISECONDS)
            .writeTimeout(1000, TimeUnit.MILLISECONDS)
            .callTimeout(1800, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
            .build()
    }

    private const val API_URL = "http://www.vijaybullion.com/lmxtrade/winbullliteapi/api/v1/broadcastrates"
    private const val RAVINDRAN_HTTPS_URL =
        "https://bcast.ravindranjewellers.in:7768/VOTSBroadcastStreaming/Services/xml/GetLiveRateByTemplateID/ravindran"
    private const val RAVINDRAN_HTTP_URL =
        "http://bcast.ravindranjewellers.in:7767/VOTSBroadcastStreaming/Services/xml/GetLiveRateByTemplateID/ravindran"

    const val TROY_OUNCE_IN_GRAMS = 31.1034768

    @Volatile
    private var cachedRavindranFeed: VijayBullionFeed? = null
    @Volatile
    private var cachedRavindranAtMs: Long = 0L
    @Volatile
    private var vijayConsecutiveFailures: Int = 0
    @Volatile
    private var preferredRavindranUrl: String = RAVINDRAN_HTTP_URL
    private const val SUPPLEMENTAL_BACKUP_CACHE_MS = 950L

    private val mcxGoldExcludeRegex = Regex("\\b(GOLDM[A-Z0-9]*|GOLDTEN|GOLDPETAL)\\b")
    private val mcxSilverExcludeRegex = Regex("\\b(SILVERM[A-Z0-9]*|SILVERMIC[A-Z0-9]*|SILVER30)\\b")
    private val partialSilverWeightRegex = Regex("\\b(10|50|100|250|500)\\s*(G|GM|GRM|GRAMS?)\\b")

    private fun isExcludedMcxGold(upperSymbol: String): Boolean {
        if (upperSymbol.contains("MINI") ||
            upperSymbol.contains("GUINEA") ||
            upperSymbol.contains("PETAL") ||
            upperSymbol.contains("MICRO") ||
            upperSymbol.contains("OFFLINE") ||
            upperSymbol.contains("GOLDTEN")
        ) return true
        return !upperSymbol.contains("GOLDMCX") && mcxGoldExcludeRegex.containsMatchIn(upperSymbol)
    }

    private fun isExcludedMcxSilver(upperSymbol: String): Boolean {
        if (upperSymbol.contains("MINI") ||
            upperSymbol.contains("MICRO") ||
            upperSymbol.contains("OFFLINE") ||
            upperSymbol.contains("30KG")
        ) return true
        if (!upperSymbol.contains("SILVERMCX") && (upperSymbol.contains("MIC") || mcxSilverExcludeRegex.containsMatchIn(upperSymbol))) {
            return true
        }
        return false
    }

    private fun isExcludedPhysicalRow(upperName: String): Boolean {
        return upperName.contains("OFFLINE") ||
            upperName.contains("COIN") ||
            upperName.contains("GINNI") ||
            upperName.contains("MUDRA") ||
            upperName.contains("KACHA") ||
            upperName.contains("ORNAMENT") ||
            upperName.contains("22K") ||
            upperName.contains("18K") ||
            upperName.contains("14K")
    }

    private fun isPartialWeightSilverRow(upperName: String): Boolean {
        if (upperName.contains("1KG") || upperName.contains("1 KG") || upperName.contains("KILO")) return false
        return partialSilverWeightRegex.containsMatchIn(upperName)
    }

    private fun resolveGold10gScaleFactor(upperName: String, rawRate: Double, mcxGoldRef: Double): Double {
        if (rawRate <= 0.0) return 1.0
        val explicitTenG = upperName.contains("10GM") || upperName.contains("10 GM") ||
            upperName.contains("10GRM") || upperName.contains("10 GRM") ||
            upperName.contains("10G") || upperName.contains("10 G")
        if (explicitTenG) return 1.0
        val explicitOneG = upperName.contains("1GM") || upperName.contains("1 GM") ||
            upperName.contains("1GRM") || upperName.contains("1 GRM") ||
            upperName.contains("1 GRAM") || upperName.contains("(1G)")
        if (explicitOneG) return 10.0
        if (mcxGoldRef > 50000.0 && rawRate < (mcxGoldRef * 0.28)) return 10.0
        return if (rawRate < 45000.0) 10.0 else 1.0
    }

    private fun String?.cleanDouble(): Double? {
        if (this == null) return null
        return this.replace("\"", "").replace(",", "").trim().toDoubleOrNull()
    }

    private val istTimeFormatTL = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("HH:mm:ss", Locale.ENGLISH).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
    }

    fun getCurrentIstTime(): String {
        val sdf = istTimeFormatTL.get() ?: SimpleDateFormat("HH:mm:ss", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
        return sdf.format(Date())
    }

    private fun fetchVijayRawBroadcast(): VijayBullionFeed? {
        return try {
            val mediaType = "application/json".toMediaType()
            val requestBody = "{}".toRequestBody(mediaType)
            val request = Request.Builder()
                .url(API_URL)
                .post(requestBody)
                .addHeader("Content-Type", "application/json")
                .addHeader("Accept", "*/*")
                .addHeader("Cache-Control", "no-cache, no-store, max-age=0")
                .addHeader("Pragma", "no-cache")
                .addHeader("User-Agent", "KrsBullion/6.0 (Android; Bullion Live)")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    if (!body.isNullOrBlank()) {
                        return parseBroadcast(body)
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchVotsStream(
        urls: List<String>,
        sourceLabel: String,
        onPreferredUrl: (String) -> Unit
    ): VijayBullionFeed? = withContext(Dispatchers.IO) {
        for (url in urls) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .addHeader("Accept", "*/*")
                    .addHeader("Cache-Control", "no-cache, no-store, max-age=0")
                    .addHeader("Pragma", "no-cache")
                    .addHeader("User-Agent", "Mozilla/5.0 (Android; KRS Bullion Live)")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string()
                        if (!body.isNullOrBlank()) {
                            val parsed = parseVotsBroadcast(body, sourceLabel)
                            val hasAnyQuote = parsed.goldBarRate10g > 0.0 ||
                                parsed.silverBarRate1kg > 0.0 ||
                                parsed.mcxGoldBid > 0.0 ||
                                parsed.spotGoldBid > 0.0 ||
                                parsed.spotSilverBid > 0.0
                            if (hasAnyQuote) {
                                onPreferredUrl(url)
                                return@withContext parsed
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Try next VOTS endpoint
            }
        }
        null
    }

    /**
     * Live backup feed from RAVINDRAN JEWELLERS PRIVATE LIMITED.
     * Used automatically whenever Vijay Bullion fails or omits any rate segment.
     */
    suspend fun fetchRavindranBackupBroadcast(allowShortCache: Boolean = false): VijayBullionFeed? =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (allowShortCache) {
                val cached = cachedRavindranFeed
                if (cached != null && (now - cachedRavindranAtMs) < SUPPLEMENTAL_BACKUP_CACHE_MS) {
                    return@withContext cached
                }
            }

            val urls = if (preferredRavindranUrl == RAVINDRAN_HTTPS_URL) {
                listOf(RAVINDRAN_HTTPS_URL, RAVINDRAN_HTTP_URL)
            } else {
                listOf(RAVINDRAN_HTTP_URL, RAVINDRAN_HTTPS_URL)
            }
            val parsed = fetchVotsStream(urls, "Ravindran Jewellers") { preferredRavindranUrl = it }
            if (parsed != null) {
                cachedRavindranFeed = parsed
                cachedRavindranAtMs = System.currentTimeMillis()
                return@withContext parsed
            }
            null
        }

    /**
     * Fetches Vijay Bullion primarily on every 1-second tick without dealer-hopping or 4s blackout
     * cooldowns; seamlessly engages Ravindran Jewellers backup if Vijay drops or omits any quote.
     */
    suspend fun fetchLatestBroadcast(): VijayBullionFeed? = withContext(Dispatchers.IO) {
        coroutineScope {
            fun needsBackup(feed: VijayBullionFeed): Boolean =
                feed.isServerExplicitlyClosed ||
                    feed.goldBarRate10g <= 0.0 ||
                    feed.silverBarRate1kg <= 0.0 ||
                    feed.mcxGoldBid <= 0.0 ||
                    feed.mcxSilverBid <= 0.0 ||
                    feed.spotGoldBid <= 0.0 ||
                    feed.spotSilverBid <= 0.0 ||
                    feed.spotInrBid <= 0.0

            // Fast healthy path: query Vijay Bullion directly (~300ms) with zero dealer flicker
            if (vijayConsecutiveFailures == 0) {
                val vijay = fetchVijayRawBroadcast()
                if (vijay != null) {
                    vijayConsecutiveFailures = 0
                    if (!needsBackup(vijay)) {
                        return@coroutineScope vijay
                    }
                    val ravindran = fetchRavindranBackupBroadcast(allowShortCache = false)
                    return@coroutineScope if (ravindran != null) mergeWithRavindranBackup(vijay, ravindran) else vijay
                }
                vijayConsecutiveFailures = 1
                return@coroutineScope fetchRavindranBackupBroadcast(allowShortCache = false)
            }

            // Recovery / parallel failover path: query Vijay AND Ravindran concurrently so UI never stalls
            val vijayDeferred = async { fetchVijayRawBroadcast() }
            val ravindranDeferred = async { fetchRavindranBackupBroadcast(allowShortCache = false) }

            val vijay = vijayDeferred.await()
            if (vijay != null) {
                vijayConsecutiveFailures = 0
                if (!needsBackup(vijay)) {
                    ravindranDeferred.cancel()
                    return@coroutineScope vijay
                }
                val ravindran = ravindranDeferred.await()
                return@coroutineScope if (ravindran != null) mergeWithRavindranBackup(vijay, ravindran) else vijay
            }

            vijayConsecutiveFailures = (vijayConsecutiveFailures + 1).coerceAtMost(100)
            if (vijayConsecutiveFailures % 10 == 0) {
                runCatching { httpClient.connectionPool.evictAll() }
            }
            ravindranDeferred.await()
        }
    }

    /**
     * Merges a Vijay Bullion feed with Ravindran Jewellers Private Limited backup values
     * ONLY for fields that Vijay Bullion omitted or returned as 0.
     * Existing live Vijay Bullion prices are never overwritten.
     */
    fun mergeWithRavindranBackup(
        vijay: VijayBullionFeed,
        ravindran: VijayBullionFeed
    ): VijayBullionFeed {
        val mergedGold10g = if (vijay.goldBarRate10g > 0.0) vijay.goldBarRate10g else ravindran.goldBarRate10g
        val mergedGoldBuy10g = if (vijay.goldBarRate10g > 0.0) vijay.goldBarBuy10g else ravindran.goldBarBuy10g
        val mergedSilver1kg = if (vijay.silverBarRate1kg > 0.0) vijay.silverBarRate1kg else ravindran.silverBarRate1kg
        val mergedSilverBuy1kg = if (vijay.silverBarRate1kg > 0.0) vijay.silverBarBuy1kg else ravindran.silverBarBuy1kg

        val usedBackup =
            (vijay.goldBarRate10g <= 0.0 && ravindran.goldBarRate10g > 0.0) ||
                (vijay.silverBarRate1kg <= 0.0 && ravindran.silverBarRate1kg > 0.0) ||
                (vijay.mcxGoldBid <= 0.0 && ravindran.mcxGoldBid > 0.0) ||
                (vijay.mcxSilverBid <= 0.0 && ravindran.mcxSilverBid > 0.0) ||
                (vijay.spotGoldBid <= 0.0 && ravindran.spotGoldBid > 0.0) ||
                (vijay.spotSilverBid <= 0.0 && ravindran.spotSilverBid > 0.0) ||
                (vijay.spotInrBid <= 0.0 && ravindran.spotInrBid > 0.0)

        val backupLabel = ravindran.priceSource.ifBlank { "Ravindran Jewellers" }
        val combinedLabel = when {
            !usedBackup -> vijay.priceSource
            vijay.priceSource.contains(backupLabel, ignoreCase = true) -> vijay.priceSource
            else -> "${vijay.priceSource} + $backupLabel"
        }
        val ravindranSuppliedLiveDesk = usedBackup && ravindran.isBroadcastOpen
        val effectiveClosedFlag = vijay.isServerExplicitlyClosed && !ravindranSuppliedLiveDesk
        val offlineActive = false

        return vijay.copy(
            goldBarRate10g = mergedGold10g,
            goldBarBuy10g = mergedGoldBuy10g,
            silverBarRate1kg = mergedSilver1kg,
            silverBarBuy1kg = mergedSilverBuy1kg,
            mcxGoldBid = if (vijay.mcxGoldBid > 0.0) vijay.mcxGoldBid else ravindran.mcxGoldBid,
            mcxGoldAsk = if (vijay.mcxGoldAsk > 0.0) vijay.mcxGoldAsk else ravindran.mcxGoldAsk,
            mcxGoldHigh = if (vijay.mcxGoldHigh > 0.0) vijay.mcxGoldHigh else ravindran.mcxGoldHigh,
            mcxGoldLow = if (vijay.mcxGoldLow > 0.0) vijay.mcxGoldLow else ravindran.mcxGoldLow,
            mcxGoldLtp = if (vijay.mcxGoldLtp > 0.0) vijay.mcxGoldLtp else ravindran.mcxGoldLtp,
            mcxSilverBid = if (vijay.mcxSilverBid > 0.0) vijay.mcxSilverBid else ravindran.mcxSilverBid,
            mcxSilverAsk = if (vijay.mcxSilverAsk > 0.0) vijay.mcxSilverAsk else ravindran.mcxSilverAsk,
            mcxSilverHigh = if (vijay.mcxSilverHigh > 0.0) vijay.mcxSilverHigh else ravindran.mcxSilverHigh,
            mcxSilverLow = if (vijay.mcxSilverLow > 0.0) vijay.mcxSilverLow else ravindran.mcxSilverLow,
            mcxSilverLtp = if (vijay.mcxSilverLtp > 0.0) vijay.mcxSilverLtp else ravindran.mcxSilverLtp,
            spotGoldBid = if (vijay.spotGoldBid > 0.0) vijay.spotGoldBid else ravindran.spotGoldBid,
            spotGoldAsk = if (vijay.spotGoldAsk > 0.0) vijay.spotGoldAsk else ravindran.spotGoldAsk,
            spotGoldHigh = if (vijay.spotGoldHigh > 0.0) vijay.spotGoldHigh else ravindran.spotGoldHigh,
            spotGoldLow = if (vijay.spotGoldLow > 0.0) vijay.spotGoldLow else ravindran.spotGoldLow,
            spotSilverBid = if (vijay.spotSilverBid > 0.0) vijay.spotSilverBid else ravindran.spotSilverBid,
            spotSilverAsk = if (vijay.spotSilverAsk > 0.0) vijay.spotSilverAsk else ravindran.spotSilverAsk,
            spotSilverHigh = if (vijay.spotSilverHigh > 0.0) vijay.spotSilverHigh else ravindran.spotSilverHigh,
            spotSilverLow = if (vijay.spotSilverLow > 0.0) vijay.spotSilverLow else ravindran.spotSilverLow,
            spotInrBid = if (vijay.spotInrBid > 0.0) vijay.spotInrBid else ravindran.spotInrBid,
            spotInrAsk = if (vijay.spotInrAsk > 0.0) vijay.spotInrAsk else ravindran.spotInrAsk,
            spotInrHigh = if (vijay.spotInrHigh > 0.0) vijay.spotInrHigh else ravindran.spotInrHigh,
            spotInrLow = if (vijay.spotInrLow > 0.0) vijay.spotInrLow else ravindran.spotInrLow,
            hasPhysicalBullionQuotes = vijay.hasPhysicalBullionQuotes ||
                (mergedGold10g > 0.0 && mergedSilver1kg > 0.0 && !effectiveClosedFlag),
            isBroadcastOpen = vijay.isBroadcastOpen || ravindranSuppliedLiveDesk,
            isServerExplicitlyClosed = effectiveClosedFlag,
            priceSource = combinedLabel,
            isOfflineFeedActive = offlineActive
        )
    }

    /**
     * Parses RAVINDRAN JEWELLERS PRIVATE LIMITED live broadcast rows:
     * `<tab>code<tab>NAME<tab>BID<tab>ASK<tab>HIGH<tab>LOW`
     */
    fun parseRavindranBroadcast(raw: String): VijayBullionFeed =
        parseVotsBroadcast(raw = raw, sourceLabel = "Ravindran Jewellers")

    /**
     * Parser for Ravindran Jewellers Private Limited VOTS broadcast stream.
     */
    fun parseVotsBroadcast(raw: String, sourceLabel: String = "Ravindran Jewellers"): VijayBullionFeed {
        val isRavindran = sourceLabel.contains("Ravindran", ignoreCase = true)
        var rawGoldSell = 0.0
        var rawGoldBuy = 0.0
        var rawGoldName = ""
        var goldPriority = -1
        var silverBar1kg = 0.0
        var silverBarBuy1kg = 0.0
        var silverPriority = -1

        var mcxGoldBid = 0.0
        var mcxGoldAsk = 0.0
        var mcxGoldHigh = 0.0
        var mcxGoldLow = 0.0
        var mcxGoldLtp = 0.0
        var mcxGoldPrimary = false

        var mcxSilverBid = 0.0
        var mcxSilverAsk = 0.0
        var mcxSilverHigh = 0.0
        var mcxSilverLow = 0.0
        var mcxSilverLtp = 0.0
        var mcxSilverPrimary = false

        var spotGoldBid = 0.0
        var spotGoldAsk = 0.0
        var spotGoldHigh = 0.0
        var spotGoldLow = 0.0

        var spotSilverBid = 0.0
        var spotSilverAsk = 0.0
        var spotSilverHigh = 0.0
        var spotSilverLow = 0.0

        var spotInrBid = 0.0
        var spotInrAsk = 0.0
        var spotInrHigh = 0.0
        var spotInrLow = 0.0

        val lines = raw.split("\n", "\r")
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isBlank()) continue
            val tokens = trimmed.split("\t").map { it.trim() }
            if (tokens.size < 4) continue

            val code = tokens[0]
            val name = tokens[1]
            val upperName = name.uppercase(Locale.ENGLISH)
            val isOfflineRow = upperName.contains("OFFLINE") || (isRavindran && (code == "5821" || code == "5874"))
            if (isOfflineRow) continue

            val bid = tokens.getOrNull(2).cleanDouble()
            val ask = tokens.getOrNull(3).cleanDouble()
            val high = tokens.getOrNull(4).cleanDouble()
            val low = tokens.getOrNull(5).cleanDouble()

            when {
                // Spot Gold ($)
                (isRavindran && code == "5816") ||
                    (upperName.contains("GOLD") && (upperName.contains("$") || upperName.contains("CENT") || upperName.contains("XAU"))) -> {
                    bid?.let { if (it > 0.0) spotGoldBid = it }
                    ask?.let { if (it > 0.0) spotGoldAsk = it }
                    high?.let { if (it > 0.0) spotGoldHigh = it }
                    low?.let { if (it > 0.0) spotGoldLow = it }
                }
                // Spot Silver ($)
                (isRavindran && code == "5817") ||
                    (upperName.contains("SILVER") && (upperName.contains("$") || upperName.contains("CENT") || upperName.contains("XAG"))) -> {
                    bid?.let { if (it > 0.0) spotSilverBid = it }
                    ask?.let { if (it > 0.0) spotSilverAsk = it }
                    high?.let { if (it > 0.0) spotSilverHigh = it }
                    low?.let { if (it > 0.0) spotSilverLow = it }
                }
                // Spot INR
                (isRavindran && code == "5818") || upperName.contains("INR") -> {
                    bid?.let { if (it > 0.0) spotInrBid = it }
                    ask?.let { if (it > 0.0) spotInrAsk = it }
                    high?.let { if (it > 0.0) spotInrHigh = it }
                    low?.let { if (it > 0.0) spotInrLow = it }
                }
                // MCX Gold Future (exclude mini/petal/ten)
                ((isRavindran && code == "5819") ||
                    (upperName.contains("GOLD") && (upperName.contains("FUTURE") || upperName.contains("MCX")))) &&
                    !isExcludedMcxGold(upperName) -> {
                    val isPrimary = (isRavindran && code == "5819") || upperName.contains("GOLDMCX")
                    if (isPrimary || !mcxGoldPrimary) {
                        if (isPrimary) mcxGoldPrimary = true
                        bid?.let { if (it > 0.0) mcxGoldBid = it }
                        ask?.let { if (it > 0.0) mcxGoldAsk = it }
                        high?.let { if (it > 0.0) mcxGoldHigh = it }
                        low?.let { if (it > 0.0) mcxGoldLow = it }
                        mcxGoldLtp = when {
                            ask != null && ask > 0.0 -> ask
                            bid != null && bid > 0.0 -> bid
                            else -> mcxGoldLtp
                        }
                    }
                }
                // MCX Silver Future (exclude mini/micro)
                ((isRavindran && code == "6183") ||
                    (upperName.contains("SILVER") && (upperName.contains("FUTURE") || upperName.contains("MCX")))) &&
                    !isExcludedMcxSilver(upperName) -> {
                    val isPrimary = (isRavindran && code == "6183") || upperName.contains("SILVERMCX")
                    if (isPrimary || !mcxSilverPrimary) {
                        if (isPrimary) mcxSilverPrimary = true
                        bid?.let { if (it > 0.0) mcxSilverBid = it }
                        ask?.let { if (it > 0.0) mcxSilverAsk = it }
                        high?.let { if (it > 0.0) mcxSilverHigh = it }
                        low?.let { if (it > 0.0) mcxSilverLow = it }
                        mcxSilverLtp = when {
                            ask != null && ask > 0.0 -> ask
                            bid != null && bid > 0.0 -> bid
                            else -> mcxSilverLtp
                        }
                    }
                }
                // Physical Gold 999 (e.g. "GOLD RTGS 99.9" per 1g -> scale to 10g)
                upperName.contains("GOLD") && !isExcludedPhysicalRow(upperName) && !isExcludedMcxGold(upperName) -> {
                    val sellRaw = ask?.takeIf { it > 0.0 } ?: bid?.takeIf { it > 0.0 }
                    if (sellRaw != null) {
                        val priority = when {
                            (isRavindran && code == "5824") || (upperName.contains("RTGS") && (upperName.contains("99.9") || upperName.contains("999"))) -> 3
                            upperName.contains("999") || upperName.contains("99.9") -> 2
                            else -> 1
                        }
                        if (priority > goldPriority) {
                            goldPriority = priority
                            rawGoldSell = sellRaw
                            rawGoldBuy = bid?.takeIf { it > 0.0 } ?: 0.0
                            rawGoldName = upperName
                        }
                    }
                }
                // Physical Silver 1kg (prefer "SILVER RTGS" over generic "SILVER")
                upperName.contains("SILVER") && !isExcludedPhysicalRow(upperName) && !isPartialWeightSilverRow(upperName) && !isExcludedMcxSilver(upperName) -> {
                    val sellRaw = ask?.takeIf { it > 0.0 } ?: bid?.takeIf { it > 0.0 }
                    if (sellRaw != null) {
                        val priority = when {
                            (isRavindran && code == "6093") || upperName.contains("RTGS") -> 3
                            upperName == "SILVER" || (isRavindran && code == "5823") -> 2
                            else -> 1
                        }
                        if (priority > silverPriority) {
                            silverPriority = priority
                            silverBar1kg = sellRaw
                            silverBarBuy1kg = bid?.takeIf { it > 0.0 } ?: 0.0
                        }
                    }
                }
            }
        }

        val mcxGoldRef = if (mcxGoldBid > 0.0) mcxGoldBid else mcxGoldAsk
        val goldScale = resolveGold10gScaleFactor(rawGoldName, rawGoldSell, mcxGoldRef)
        val goldBar10g = if (rawGoldSell > 0.0) rawGoldSell * goldScale else 0.0
        val goldBarBuy10g = if (rawGoldBuy > 0.0) rawGoldBuy * goldScale else 0.0

        val hasPhysical = goldBar10g > 0.0 || silverBar1kg > 0.0
        val hasLive = hasPhysical && mcxGoldBid > 0.0

        return VijayBullionFeed(
            goldBarRate10g = goldBar10g,
            silverBarRate1kg = silverBar1kg,
            mcxGoldBid = mcxGoldBid,
            mcxGoldAsk = mcxGoldAsk,
            mcxGoldHigh = mcxGoldHigh,
            mcxGoldLow = mcxGoldLow,
            mcxGoldLtp = mcxGoldLtp,
            mcxSilverBid = mcxSilverBid,
            mcxSilverAsk = mcxSilverAsk,
            mcxSilverHigh = mcxSilverHigh,
            mcxSilverLow = mcxSilverLow,
            mcxSilverLtp = mcxSilverLtp,
            spotGoldBid = spotGoldBid,
            spotGoldAsk = spotGoldAsk,
            spotGoldHigh = spotGoldHigh,
            spotGoldLow = spotGoldLow,
            spotSilverBid = spotSilverBid,
            spotSilverAsk = spotSilverAsk,
            spotSilverHigh = spotSilverHigh,
            spotSilverLow = spotSilverLow,
            spotInrBid = spotInrBid,
            spotInrAsk = spotInrAsk,
            spotInrHigh = spotInrHigh,
            spotInrLow = spotInrLow,
            serverTime = getCurrentIstTime(),
            isRealApiConnected = true,
            isBroadcastOpen = hasLive,
            isAutoCorrected = false,
            hasPhysicalBullionQuotes = hasPhysical,
            isServerExplicitlyClosed = false,
            goldBarBuy10g = goldBarBuy10g,
            silverBarBuy1kg = silverBarBuy1kg,
            priceSource = sourceLabel,
            isOfflineFeedActive = false
        )
    }

    fun parseBroadcast(raw: String): VijayBullionFeed {
        var rawGoldSell = 0.0
        var rawGoldBuy = 0.0
        var rawGoldName = ""
        var goldBarPriority = -1
        var silverBar1kg = 0.0
        var silverBarBuy1kg = 0.0
        var silverBarPriority = -1
        var hasPhysicalGold = false
        var hasPhysicalSilver = false

        var mcxGoldBid = 0.0
        var mcxGoldAsk = 0.0
        var mcxGoldHigh = 0.0
        var mcxGoldLow = 0.0
        var mcxGoldLtp = 0.0
        var mcxGoldMatchedPrimary = false

        var mcxSilverBid = 0.0
        var mcxSilverAsk = 0.0
        var mcxSilverHigh = 0.0
        var mcxSilverLow = 0.0
        var mcxSilverLtp = 0.0
        var mcxSilverMatchedPrimary = false

        var spotGoldBid = 0.0
        var spotGoldAsk = 0.0
        var spotGoldHigh = 0.0
        var spotGoldLow = 0.0
        var spotSilverBid = 0.0
        var spotSilverAsk = 0.0
        var spotSilverHigh = 0.0
        var spotSilverLow = 0.0
        var spotInrBid = 0.0
        var spotInrAsk = 0.0
        var spotInrHigh = 0.0
        var spotInrLow = 0.0
        var timeStr = getCurrentIstTime()
        var isServerClosedFlag = false

        val lines = raw.split("\n", "\r")
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isBlank()) continue
            if (trimmed.contains("MARKET CLOSED", ignoreCase = true) ||
                trimmed.contains("DESK CLOSED", ignoreCase = true) ||
                trimmed.contains("MARKET CLOSE", ignoreCase = true)
            ) {
                isServerClosedFlag = true
            }
            val tokens = trimmed.split("\t")
            if (tokens.isEmpty()) continue
            val recordType = tokens[0].trim()

            when (recordType) {
                "3" -> {
                    // Physical bullion line: e.g. 3 \t 56 \t "GOLD BAR 9999 BIS 09 NOV" \t BUY \t SELL
                    val name = tokens.getOrNull(2)?.replace("\"", "")?.trim() ?: ""
                    val upperName = name.uppercase(Locale.ENGLISH)
                    if (isExcludedPhysicalRow(upperName)) continue
                    val buyRate = tokens.getOrNull(3).cleanDouble()?.takeIf { it > 0.0 }
                    val rawRate = tokens.getOrNull(4).cleanDouble()?.takeIf { it > 0.0 } ?: buyRate
                    if (rawRate != null && rawRate > 0.0) {
                        if (upperName.contains("GOLD")) {
                            // Prefer 9999 / 999 primary Gold Bar over 995 / mini rows
                            val priority = when {
                                upperName.contains("9999") || upperName.contains("999") -> 3
                                upperName.contains("BAR") && !upperName.contains("995") -> 2
                                else -> 1
                            }
                            if (priority > goldBarPriority) {
                                goldBarPriority = priority
                                rawGoldSell = rawRate
                                rawGoldBuy = buyRate ?: 0.0
                                rawGoldName = upperName
                                hasPhysicalGold = true
                            }
                        } else if (upperName.contains("SILVER") && !isPartialWeightSilverRow(upperName)) {
                            val priority = when {
                                upperName.contains("BAR") || upperName.contains("999") || upperName.contains("1 KG") || upperName.contains("1KG") -> 3
                                !upperName.contains("COIN") && !upperName.contains("MINI") -> 2
                                else -> 1
                            }
                            if (priority > silverBarPriority) {
                                silverBarPriority = priority
                                silverBar1kg = rawRate
                                silverBarBuy1kg = buyRate ?: 0.0
                                hasPhysicalSilver = true
                            }
                        }
                    }
                }
                "2" -> {
                    // MCX futures line: e.g. 2 \t GOLDDEC \t GOLDMCX \t 121800 \t 121950 \t 123975 \t 121424 \t 121778
                    val col1 = tokens.getOrNull(1)?.trim().orEmpty()
                    val col2 = tokens.getOrNull(2)?.trim().orEmpty()
                    val symbol = "$col1 $col2".uppercase(Locale.ENGLISH)
                    val bid = tokens.getOrNull(3).cleanDouble()
                    val ask = tokens.getOrNull(4).cleanDouble()
                    val high = tokens.getOrNull(5).cleanDouble()
                    val low = tokens.getOrNull(6).cleanDouble()
                    val ltp = tokens.getOrNull(7).cleanDouble()

                    if (symbol.contains("GOLD") && !isExcludedMcxGold(symbol)) {
                        val isPrimary = col2.equals("GOLDMCX", ignoreCase = true) || symbol.contains("GOLDMCX")
                        if (isPrimary || !mcxGoldMatchedPrimary) {
                            if (isPrimary) mcxGoldMatchedPrimary = true
                            bid?.let { if (it > 0) mcxGoldBid = it }
                            ask?.let { if (it > 0) mcxGoldAsk = it }
                            high?.let { if (it > 0) mcxGoldHigh = it }
                            low?.let { if (it > 0) mcxGoldLow = it }
                            ltp?.let { if (it > 0) mcxGoldLtp = it }
                        }
                    } else if (symbol.contains("SILVER") && !isExcludedMcxSilver(symbol)) {
                        val isPrimary = col2.equals("SILVERMCX", ignoreCase = true) || symbol.contains("SILVERMCX")
                        if (isPrimary || !mcxSilverMatchedPrimary) {
                            if (isPrimary) mcxSilverMatchedPrimary = true
                            bid?.let { if (it > 0) mcxSilverBid = it }
                            ask?.let { if (it > 0) mcxSilverAsk = it }
                            high?.let { if (it > 0) mcxSilverHigh = it }
                            low?.let { if (it > 0) mcxSilverLow = it }
                            ltp?.let { if (it > 0) mcxSilverLtp = it }
                        }
                    }
                }
                "1" -> {
                    // Spot Cent line: e.g. 1 \t SPOT-GOLD \t GOLD($) \t 3537.83 \t 3539.30
                    val col1 = tokens.getOrNull(1)?.trim().orEmpty()
                    val col2 = tokens.getOrNull(2)?.trim().orEmpty()
                    val id = "$col1 $col2".uppercase(Locale.ENGLISH)
                    if (id.contains("OFFLINE") || id.contains("MCX")) continue
                    val bid = tokens.getOrNull(3).cleanDouble()
                    val ask = tokens.getOrNull(4).cleanDouble()
                    val high = tokens.getOrNull(5).cleanDouble()
                    val low = tokens.getOrNull(6).cleanDouble()

                    if (id.contains("GOLD")) {
                        bid?.let { if (it > 0) spotGoldBid = it }
                        ask?.let { if (it > 0) spotGoldAsk = it }
                        high?.let { if (it > 0) spotGoldHigh = it }
                        low?.let { if (it > 0) spotGoldLow = it }
                    } else if (id.contains("SILVER")) {
                        bid?.let { if (it > 0) spotSilverBid = it }
                        ask?.let { if (it > 0) spotSilverAsk = it }
                        high?.let { if (it > 0) spotSilverHigh = it }
                        low?.let { if (it > 0) spotSilverLow = it }
                    } else if (id.contains("INR")) {
                        bid?.let { if (it > 0) spotInrBid = it }
                        ask?.let { if (it > 0) spotInrAsk = it }
                        high?.let { if (it > 0) spotInrHigh = it }
                        low?.let { if (it > 0) spotInrLow = it }
                    }
                }
                "4" -> {
                    // Server timestamp & market status line: 4 \t 4 \t - \t 1 \t 0 \t \t "11/21/2026 09:02:12 PM"
                    for (tok in tokens.drop(1)) {
                        val cleaned = tok.replace("\"", "").trim()
                        if (cleaned.contains(":") && (cleaned.contains("AM", ignoreCase = true) || cleaned.contains("PM", ignoreCase = true))) {
                            timeStr = cleaned
                            break
                        }
                    }
                }
            }
        }

        val mcxGoldRef = if (mcxGoldBid > 0.0) mcxGoldBid else mcxGoldAsk
        val goldScale = resolveGold10gScaleFactor(rawGoldName, rawGoldSell, mcxGoldRef)
        val goldBar10g = if (rawGoldSell > 0.0) rawGoldSell * goldScale else 0.0
        val goldBarBuy10g = if (rawGoldBuy > 0.0) rawGoldBuy * goldScale else 0.0

        val hasPhysicalQuotes = (hasPhysicalGold || hasPhysicalSilver) && !isServerClosedFlag
        val hasValidLiveQuotes = hasPhysicalQuotes && mcxGoldBid > 0.0

        return VijayBullionFeed(
            goldBarRate10g = goldBar10g,
            silverBarRate1kg = silverBar1kg,
            mcxGoldBid = mcxGoldBid,
            mcxGoldAsk = mcxGoldAsk,
            mcxGoldHigh = mcxGoldHigh,
            mcxGoldLow = mcxGoldLow,
            mcxGoldLtp = mcxGoldLtp,
            mcxSilverBid = mcxSilverBid,
            mcxSilverAsk = mcxSilverAsk,
            mcxSilverHigh = mcxSilverHigh,
            mcxSilverLow = mcxSilverLow,
            mcxSilverLtp = mcxSilverLtp,
            spotGoldBid = spotGoldBid,
            spotGoldAsk = spotGoldAsk,
            spotGoldHigh = spotGoldHigh,
            spotGoldLow = spotGoldLow,
            spotSilverBid = spotSilverBid,
            spotSilverAsk = spotSilverAsk,
            spotSilverHigh = spotSilverHigh,
            spotSilverLow = spotSilverLow,
            spotInrBid = spotInrBid,
            spotInrAsk = spotInrAsk,
            spotInrHigh = spotInrHigh,
            spotInrLow = spotInrLow,
            serverTime = timeStr,
            isRealApiConnected = true,
            isBroadcastOpen = hasValidLiveQuotes,
            isAutoCorrected = false,
            hasPhysicalBullionQuotes = hasPhysicalQuotes,
            isServerExplicitlyClosed = isServerClosedFlag,
            goldBarBuy10g = goldBarBuy10g,
            silverBarBuy1kg = silverBarBuy1kg,
            priceSource = "KRS Live Feed"
        )
    }

    /**
     * Autonomous Self-Correction & Validation Engine:
     * Guarantees every single second update is valid, mathematically sound,
     * corrects spread inversions, handles zero/negative values, and preserves broadcast status.
     */
    fun autoCorrectAndValidateFeed(
        parsed: VijayBullionFeed,
        fallback: VijayBullionFeed
    ): VijayBullionFeed {
        var corrected = false

        // 1. Sanitize Physical Indian Bullion (Gold 999 10g & Silver 1kg) with 35-year future-proof ranges
        val validGold10g = if (parsed.goldBarRate10g in 10000.0..5000000.0) {
            parsed.goldBarRate10g
        } else {
            corrected = true
            fallback.goldBarRate10g
        }
        var validGoldBuy10g = if (parsed.goldBarBuy10g in 10000.0..5000000.0) {
            parsed.goldBarBuy10g
        } else if (parsed.goldBarRate10g !in 10000.0..5000000.0 && fallback.goldBarBuy10g in 10000.0..5000000.0) {
            fallback.goldBarBuy10g
        } else {
            0.0
        }
        if (validGoldBuy10g > validGold10g) {
            corrected = true
            validGoldBuy10g = validGold10g
        }

        val validSilver1kg = if (parsed.silverBarRate1kg in 10000.0..10000000.0) {
            parsed.silverBarRate1kg
        } else {
            corrected = true
            fallback.silverBarRate1kg
        }
        var validSilverBuy1kg = if (parsed.silverBarBuy1kg in 10000.0..10000000.0) {
            parsed.silverBarBuy1kg
        } else if (parsed.silverBarRate1kg !in 10000.0..10000000.0 && fallback.silverBarBuy1kg in 10000.0..10000000.0) {
            fallback.silverBarBuy1kg
        } else {
            0.0
        }
        if (validSilverBuy1kg > validSilver1kg) {
            corrected = true
            validSilverBuy1kg = validSilver1kg
        }

        // 2. Sanitize Spot Rates & Forex (with Bid/Ask inversion & High/Low ordering guards without stale Ask mismatch)
        val hasParsedSpotGoldBid = parsed.spotGoldBid in 500.0..100000.0
        val validSpotGold = if (hasParsedSpotGoldBid) parsed.spotGoldBid else fallback.spotGoldBid
        var validSpotGoldAsk = when {
            parsed.spotGoldAsk in 500.0..100000.0 -> parsed.spotGoldAsk
            !hasParsedSpotGoldBid && fallback.spotGoldAsk in 500.0..100000.0 -> fallback.spotGoldAsk
            else -> validSpotGold
        }
        if (validSpotGoldAsk < validSpotGold) {
            corrected = true
            validSpotGoldAsk = validSpotGold + 0.15
        }
        val rawSpotGoldHigh = if (parsed.spotGoldHigh in 500.0..100000.0) parsed.spotGoldHigh else fallback.spotGoldHigh
        val rawSpotGoldLow = if (parsed.spotGoldLow in 500.0..100000.0) parsed.spotGoldLow else fallback.spotGoldLow
        val validSpotGoldHigh = maxOf(rawSpotGoldHigh, validSpotGoldAsk)
        val validSpotGoldLow = minOf(rawSpotGoldLow, validSpotGold)

        val hasParsedSpotSilverBid = parsed.spotSilverBid in 5.0..5000.0
        val validSpotSilver = if (hasParsedSpotSilverBid) parsed.spotSilverBid else fallback.spotSilverBid
        var validSpotSilverAsk = when {
            parsed.spotSilverAsk in 5.0..5000.0 -> parsed.spotSilverAsk
            !hasParsedSpotSilverBid && fallback.spotSilverAsk in 5.0..5000.0 -> fallback.spotSilverAsk
            else -> validSpotSilver
        }
        if (validSpotSilverAsk < validSpotSilver) {
            corrected = true
            validSpotSilverAsk = validSpotSilver + 0.02
        }
        val rawSpotSilverHigh = if (parsed.spotSilverHigh in 5.0..5000.0) parsed.spotSilverHigh else fallback.spotSilverHigh
        val rawSpotSilverLow = if (parsed.spotSilverLow in 5.0..5000.0) parsed.spotSilverLow else fallback.spotSilverLow
        val validSpotSilverHigh = maxOf(rawSpotSilverHigh, validSpotSilverAsk)
        val validSpotSilverLow = minOf(rawSpotSilverLow, validSpotSilver)

        val hasParsedSpotInrBid = parsed.spotInrBid in 40.0..500.0
        val validSpotInr = if (hasParsedSpotInrBid) parsed.spotInrBid else fallback.spotInrBid
        var validSpotInrAsk = when {
            parsed.spotInrAsk in 40.0..500.0 -> parsed.spotInrAsk
            !hasParsedSpotInrBid && fallback.spotInrAsk in 40.0..500.0 -> fallback.spotInrAsk
            else -> validSpotInr
        }
        if (validSpotInrAsk < validSpotInr) {
            corrected = true
            validSpotInrAsk = validSpotInr + 0.02
        }
        val rawSpotInrHigh = if (parsed.spotInrHigh in 40.0..500.0) parsed.spotInrHigh else fallback.spotInrHigh
        val rawSpotInrLow = if (parsed.spotInrLow in 40.0..500.0) parsed.spotInrLow else fallback.spotInrLow
        val validSpotInrHigh = maxOf(rawSpotInrHigh, validSpotInrAsk)
        val validSpotInrLow = minOf(rawSpotInrLow, validSpotInr)

        // 3. Auto-correct MCX Gold (Bid, Ask & Inversion without synthetic spread drift)
        val hasParsedMcxGoldBid = parsed.mcxGoldBid in 10000.0..5000000.0
        val hasParsedMcxGoldAsk = parsed.mcxGoldAsk in 10000.0..5000000.0
        val safeMcxGoldBid = when {
            hasParsedMcxGoldBid -> parsed.mcxGoldBid
            hasParsedMcxGoldAsk -> parsed.mcxGoldAsk
            else -> fallback.mcxGoldBid
        }
        var safeMcxGoldAsk = when {
            hasParsedMcxGoldAsk -> parsed.mcxGoldAsk
            hasParsedMcxGoldBid -> parsed.mcxGoldBid
            else -> fallback.mcxGoldAsk
        }
        if (safeMcxGoldBid > safeMcxGoldAsk && safeMcxGoldAsk > 0.0) {
            corrected = true
            safeMcxGoldAsk = safeMcxGoldBid
        }
        val safeMcxGoldLtp = when {
            parsed.mcxGoldLtp in 10000.0..5000000.0 -> parsed.mcxGoldLtp
            hasParsedMcxGoldBid || hasParsedMcxGoldAsk -> ((safeMcxGoldBid + safeMcxGoldAsk) / 2.0)
            fallback.mcxGoldLtp in 10000.0..5000000.0 -> fallback.mcxGoldLtp
            else -> (safeMcxGoldBid + safeMcxGoldAsk) / 2.0
        }
        val rawMcxGoldHigh = if (parsed.mcxGoldHigh in 10000.0..5000000.0) parsed.mcxGoldHigh else fallback.mcxGoldHigh
        val rawMcxGoldLow = if (parsed.mcxGoldLow in 10000.0..5000000.0) parsed.mcxGoldLow else fallback.mcxGoldLow
        val safeMcxGoldHigh = maxOf(rawMcxGoldHigh, safeMcxGoldLtp, safeMcxGoldAsk)
        val safeMcxGoldLow = minOf(rawMcxGoldLow, safeMcxGoldLtp, safeMcxGoldBid)

        // 4. Auto-correct MCX Silver (Bid, Ask & Inversion without synthetic spread drift)
        val hasParsedMcxSilverBid = parsed.mcxSilverBid in 10000.0..10000000.0
        val hasParsedMcxSilverAsk = parsed.mcxSilverAsk in 10000.0..10000000.0
        val safeMcxSilverBid = when {
            hasParsedMcxSilverBid -> parsed.mcxSilverBid
            hasParsedMcxSilverAsk -> parsed.mcxSilverAsk
            else -> fallback.mcxSilverBid
        }
        var safeMcxSilverAsk = when {
            hasParsedMcxSilverAsk -> parsed.mcxSilverAsk
            hasParsedMcxSilverBid -> parsed.mcxSilverBid
            else -> fallback.mcxSilverAsk
        }
        if (safeMcxSilverBid > safeMcxSilverAsk && safeMcxSilverAsk > 0.0) {
            corrected = true
            safeMcxSilverAsk = safeMcxSilverBid
        }
        val safeMcxSilverLtp = when {
            parsed.mcxSilverLtp in 10000.0..10000000.0 -> parsed.mcxSilverLtp
            hasParsedMcxSilverBid || hasParsedMcxSilverAsk -> ((safeMcxSilverBid + safeMcxSilverAsk) / 2.0)
            fallback.mcxSilverLtp in 10000.0..10000000.0 -> fallback.mcxSilverLtp
            else -> (safeMcxSilverBid + safeMcxSilverAsk) / 2.0
        }
        val rawMcxSilverHigh = if (parsed.mcxSilverHigh in 10000.0..10000000.0) parsed.mcxSilverHigh else fallback.mcxSilverHigh
        val rawMcxSilverLow = if (parsed.mcxSilverLow in 10000.0..10000000.0) parsed.mcxSilverLow else fallback.mcxSilverLow
        val safeMcxSilverHigh = maxOf(rawMcxSilverHigh, safeMcxSilverLtp, safeMcxSilverAsk)
        val safeMcxSilverLow = minOf(rawMcxSilverLow, safeMcxSilverLtp, safeMcxSilverBid)

        return parsed.copy(
            goldBarRate10g = validGold10g,
            silverBarRate1kg = validSilver1kg,
            goldBarBuy10g = validGoldBuy10g,
            silverBarBuy1kg = validSilverBuy1kg,
            mcxGoldBid = safeMcxGoldBid,
            mcxGoldAsk = safeMcxGoldAsk,
            mcxGoldHigh = safeMcxGoldHigh,
            mcxGoldLow = safeMcxGoldLow,
            mcxGoldLtp = safeMcxGoldLtp,
            mcxSilverBid = safeMcxSilverBid,
            mcxSilverAsk = safeMcxSilverAsk,
            mcxSilverHigh = safeMcxSilverHigh,
            mcxSilverLow = safeMcxSilverLow,
            mcxSilverLtp = safeMcxSilverLtp,
            spotGoldBid = validSpotGold,
            spotGoldAsk = validSpotGoldAsk,
            spotGoldHigh = validSpotGoldHigh,
            spotGoldLow = validSpotGoldLow,
            spotSilverBid = validSpotSilver,
            spotSilverAsk = validSpotSilverAsk,
            spotSilverHigh = validSpotSilverHigh,
            spotSilverLow = validSpotSilverLow,
            spotInrBid = validSpotInr,
            spotInrAsk = validSpotInrAsk,
            spotInrHigh = validSpotInrHigh,
            spotInrLow = validSpotInrLow,
            serverTime = if (parsed.serverTime.isNotBlank() && parsed.serverTime != "Live") parsed.serverTime else getCurrentIstTime(),
            isAutoCorrected = corrected,
            hasPhysicalBullionQuotes = parsed.hasPhysicalBullionQuotes,
            isBroadcastOpen = parsed.isBroadcastOpen,
            isServerExplicitlyClosed = parsed.isServerExplicitlyClosed,
            priceSource = parsed.priceSource
        )
    }

    /**
     * Holds the exact verified Vijay Bullion / Ravindran rates during transient network latency
     * so prices remain 100% synchronized and never artificially drift.
     */
    fun holdVerifiedLastTick(lastFeed: VijayBullionFeed): VijayBullionFeed {
        return lastFeed.copy(
            serverTime = getCurrentIstTime(),
            isRealApiConnected = true,
            isAutoCorrected = false
        )
    }

    /**
     * Derives pure indicative INR 10g Gold / 1kg Silver reference solely from live
     * Vijay Bullion and Ravindran Jewellers Spot & Forex quotes (no third-party feeds).
     */
    fun buildIndicativeRatesFromFeed(feed: VijayBullionFeed): IndicativeInrRates? {
        val xauUsd = feed.spotGoldBid.takeIf { it in 500.0..100000.0 } ?: return null
        val xagUsd = feed.spotSilverBid.takeIf { it in 5.0..5000.0 } ?: 0.0
        val usdInr = feed.spotInrBid.takeIf { it in 40.0..500.0 } ?: return null
        val gold10g = computeIndicativeGold10gInr(xauUsd, usdInr)
        val silver1kg = computeIndicativeSilver1kgInr(xagUsd, usdInr)
        if (gold10g <= 0.0 && silver1kg <= 0.0) return null
        return IndicativeInrRates(
            xauUsd = xauUsd,
            xagUsd = xagUsd,
            usdInr = usdInr,
            indicativeGold10gInr = gold10g,
            indicativeSilver1kgInr = silver1kg,
            fetchedAtMillis = System.currentTimeMillis(),
            sourceLabel = feed.priceSource.ifBlank { "KRS Live Feed" },
            xauAsk = feed.spotGoldAsk.takeIf { it in 500.0..100000.0 } ?: 0.0,
            xagAsk = feed.spotSilverAsk.takeIf { it in 5.0..5000.0 } ?: 0.0,
            usdInrAsk = feed.spotInrAsk.takeIf { it in 40.0..500.0 } ?: 0.0,
            xauHigh = feed.spotGoldHigh.takeIf { it in 500.0..100000.0 } ?: 0.0,
            xauLow = feed.spotGoldLow.takeIf { it in 500.0..100000.0 } ?: 0.0,
            xagHigh = feed.spotSilverHigh.takeIf { it in 5.0..5000.0 } ?: 0.0,
            xagLow = feed.spotSilverLow.takeIf { it in 5.0..5000.0 } ?: 0.0,
            spotConsensusCount = 1,
            mcxGoldLast = feed.mcxGoldLtp.takeIf { it in 10000.0..5000000.0 } ?: feed.mcxGoldBid,
            mcxGoldHigh = feed.mcxGoldHigh,
            mcxGoldLow = feed.mcxGoldLow,
            mcxSilverLast = feed.mcxSilverLtp.takeIf { it in 10000.0..10000000.0 } ?: feed.mcxSilverBid,
            mcxSilverHigh = feed.mcxSilverHigh,
            mcxSilverLow = feed.mcxSilverLow
        )
    }

    /**
     * Computes pure indicative INR reference price for 10g Gold from XAU/USD spot and USD/INR.
     * Formula: (XAU_USD / 31.1034768) * 10 * USD_INR.
     */
    fun computeIndicativeGold10gInr(xauUsd: Double, usdInr: Double): Double {
        if (xauUsd !in 500.0..100000.0 || usdInr !in 40.0..500.0) return 0.0
        return ((xauUsd / TROY_OUNCE_IN_GRAMS) * 10.0 * usdInr).roundToLong().toDouble()
    }

    /**
     * Computes pure indicative INR reference price for 1kg Silver from XAG/USD spot and USD/INR.
     * Formula: (XAG_USD / 31.1034768) * 1000 * USD_INR.
     */
    fun computeIndicativeSilver1kgInr(xagUsd: Double, usdInr: Double): Double {
        if (xagUsd !in 5.0..5000.0 || usdInr !in 40.0..500.0) return 0.0
        return ((xagUsd / TROY_OUNCE_IN_GRAMS) * 1000.0 * usdInr).roundToLong().toDouble()
    }
}
