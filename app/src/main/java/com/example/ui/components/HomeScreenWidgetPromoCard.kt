package com.example.ui.components

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.CommodityContract
import com.example.model.PricePoint
import com.example.model.PriceTickDirection
import com.example.ui.theme.*
import com.example.widget.BullionAppWidgetProvider
import com.example.widget.GoldGraphAppWidgetProvider
import com.example.widget.SilverAppWidgetProvider
import com.example.widget.SilverGraphAppWidgetProvider
import com.example.widget.WidgetGraphBitmapRenderer
import com.example.widget.WidgetPriceTracker
import androidx.compose.ui.text.style.TextOverflow

private fun tickColor(
    direction: PriceTickDirection?,
    currentPrice: Double = 0.0,
    prevClosePrice: Double = 0.0,
    openPrice: Double = 0.0
): Color {
    val resolved = WidgetPriceTracker.resolveDisplayDirection(
        tickDir = direction,
        currentPrice = currentPrice,
        previousClosePrice = prevClosePrice,
        openPrice = openPrice
    )
    return if (resolved == PriceTickDirection.DOWN) Color(0xFFFF5252) else MarketGreen
}

private fun tickArrow(direction: PriceTickDirection?): String {
    return when (direction) {
        PriceTickDirection.UP -> "▲"
        PriceTickDirection.DOWN -> "▼"
        PriceTickDirection.UNCHANGED, null -> "•"
    }
}

private fun resolvePreviousClosePrice(
    contract: CommodityContract?,
    baselinePrice: Double,
    fallbackCurrentPrice: Double
): Double {
    return contract?.previousClose?.takeIf { it > 0.0 }
        ?: baselinePrice.takeIf { it > 0.0 }
        ?: fallbackCurrentPrice
}

private fun resolveOpenPrice(
    contract: CommodityContract?,
    openBaselinePrice: Double,
    fallbackCurrentPrice: Double
): Double {
    return contract?.open?.takeIf { it > 0.0 }
        ?: openBaselinePrice.takeIf { it > 0.0 }
        ?: contract?.previousClose?.takeIf { it > 0.0 }
        ?: fallbackCurrentPrice
}

private data class PromoDiskSnapshot(
    val lastFeed: com.example.data.VijayBullionFeed? = null,
    val baselines: com.example.widget.MarketOpenBaselines = com.example.widget.MarketOpenBaselines(),
    val sessionOpens: com.example.widget.SessionOpenPrices = com.example.widget.SessionOpenPrices(),
    val indicative: com.example.model.IndicativeInrRates? = null,
    val syncMs: Long = 0L,
    val goldHistory: List<PricePoint> = emptyList(),
    val silverHistory: List<PricePoint> = emptyList()
)

@Volatile
private var cachedPromoDiskSnapshot: PromoDiskSnapshot? = null

fun prewarmPromoDiskSnapshot(context: Context) {
    if (cachedPromoDiskSnapshot != null) return
    runCatching {
        val appCtx = context.applicationContext
        val currentSessionKey = WidgetPriceTracker.getTradingSessionDateKey()
        cachedPromoDiskSnapshot = PromoDiskSnapshot(
            lastFeed = WidgetPriceTracker.loadLastFeed(appCtx),
            baselines = WidgetPriceTracker.loadSessionBaselines(appCtx)
                .takeIf { it.sessionDateKey == currentSessionKey }
                ?: com.example.widget.MarketOpenBaselines(),
            sessionOpens = WidgetPriceTracker.loadSessionOpenPrices(appCtx)
                .takeIf { it.sessionDateKey == currentSessionKey }
                ?: com.example.widget.SessionOpenPrices(),
            indicative = WidgetPriceTracker.loadIndicativeRates(appCtx),
            syncMs = WidgetPriceTracker.getLastValidSyncMs(appCtx),
            goldHistory = WidgetPriceTracker.loadGraphHistory(appCtx, "gold_999"),
            silverHistory = WidgetPriceTracker.loadGraphHistory(appCtx, "silver_1kg")
        )
    }
}

private data class PromoBadgeAppearance(
    val resolvedMode: com.example.model.MarketStatusMode,
    val badgeBg: Color,
    val badgeTextColor: Color,
    val badgeBorder: Color,
    val scheduleText: String,
    val statusTextColor: Color,
    val validTimeCompact: String
)

@Composable
private fun rememberPromoBadgeAppearance(
    isMarketOpen: Boolean,
    marketStatusMode: com.example.model.MarketStatusMode,
    effectiveSyncMs: Long
): PromoBadgeAppearance {
    val syncMinuteBucket = effectiveSyncMs / 60_000L
    val widgetMarketStatus = remember(isMarketOpen, syncMinuteBucket, marketStatusMode) {
        com.example.data.McxRatesRepository.getWidgetMarketStatusInfo(
            serverExplicitlyClosed = !isMarketOpen && com.example.data.McxRatesRepository.isMcxMarketOpenForCalendar(
                com.example.data.McxRatesRepository.getIstCalendar()
            ),
            lastValidSyncMs = effectiveSyncMs,
            isLastFetchFailed = (marketStatusMode == com.example.model.MarketStatusMode.DATA_DELAYED)
        )
    }
    val resolvedMode = when {
        marketStatusMode == com.example.model.MarketStatusMode.DATA_DELAYED -> com.example.model.MarketStatusMode.DATA_DELAYED
        isMarketOpen -> com.example.model.MarketStatusMode.LIVE_MARKET
        else -> com.example.model.MarketStatusMode.MARKET_CLOSED
    }
    val badgeBg = when (resolvedMode) {
        com.example.model.MarketStatusMode.LIVE_MARKET -> Color(0xFF0E3B22)
        com.example.model.MarketStatusMode.DATA_DELAYED -> Color(0xFF422209)
        com.example.model.MarketStatusMode.MARKET_CLOSED -> Color(0xFF450A0A)
    }
    val badgeTextColor = when (resolvedMode) {
        com.example.model.MarketStatusMode.LIVE_MARKET -> MarketGreen
        com.example.model.MarketStatusMode.DATA_DELAYED -> Color(0xFFFF9800)
        com.example.model.MarketStatusMode.MARKET_CLOSED -> Color(0xFFFF5252)
    }
    val statusTextColor = when (resolvedMode) {
        com.example.model.MarketStatusMode.LIVE_MARKET -> Color(0xFF69F0AE)
        com.example.model.MarketStatusMode.DATA_DELAYED -> Color(0xFFFFB74D)
        com.example.model.MarketStatusMode.MARKET_CLOSED -> Color(0xFFFF8A80)
    }
    val validTimeCompact = remember(syncMinuteBucket) {
        WidgetPriceTracker.formatCompactIstTime(effectiveSyncMs)
    }
    return remember(resolvedMode, badgeBg, badgeTextColor, widgetMarketStatus.nextTransitionShort, statusTextColor, validTimeCompact) {
        PromoBadgeAppearance(
            resolvedMode = resolvedMode,
            badgeBg = badgeBg,
            badgeTextColor = badgeTextColor,
            badgeBorder = badgeTextColor.copy(alpha = 0.65f),
            scheduleText = widgetMarketStatus.nextTransitionShort,
            statusTextColor = statusTextColor,
            validTimeCompact = validTimeCompact
        )
    }
}

@Composable
private fun rememberPromoDiskSnapshot(
    isMarketOpen: Boolean,
    needGoldHistory: Boolean,
    needSilverHistory: Boolean,
    hasIndicative: Boolean
): PromoDiskSnapshot {
    val context = LocalContext.current
    val currentSessionKey = WidgetPriceTracker.getTradingSessionDateKey()
    val liveOpens = WidgetPriceTracker.loadSessionOpenPrices(context)
        .takeIf { it.sessionDateKey == currentSessionKey }
        ?: com.example.widget.SessionOpenPrices()
    val liveBaselines = WidgetPriceTracker.loadSessionBaselines(context)
        .takeIf { it.sessionDateKey == currentSessionKey }
        ?: com.example.widget.MarketOpenBaselines()
    val liveSyncMs = WidgetPriceTracker.getLastValidSyncMs(context)
    val initial = cachedPromoDiskSnapshot
    val sessionStale = initial != null && (
        initial.sessionOpens != liveOpens ||
            initial.baselines != liveBaselines ||
            liveSyncMs > initial.syncMs
        )
    val shouldLoad = initial == null ||
        sessionStale ||
        (needGoldHistory && initial.goldHistory.isEmpty()) ||
        (needSilverHistory && initial.silverHistory.isEmpty()) ||
        (!hasIndicative && initial.indicative == null)

    if (!shouldLoad && initial != null) {
        return initial
    }

    val snapshot by produceState(
        initialValue = (initial ?: PromoDiskSnapshot()).copy(
            baselines = liveBaselines,
            sessionOpens = liveOpens,
            syncMs = maxOf(initial?.syncMs ?: 0L, liveSyncMs)
        ),
        key1 = shouldLoad,
        key2 = currentSessionKey,
        key3 = liveOpens
    ) {
        if (!shouldLoad) return@produceState
        val loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            PromoDiskSnapshot(
                lastFeed = WidgetPriceTracker.loadLastFeed(context),
                baselines = WidgetPriceTracker.loadSessionBaselines(context)
                    .takeIf { it.sessionDateKey == currentSessionKey }
                    ?: com.example.widget.MarketOpenBaselines(),
                sessionOpens = WidgetPriceTracker.loadSessionOpenPrices(context)
                    .takeIf { it.sessionDateKey == currentSessionKey }
                    ?: com.example.widget.SessionOpenPrices(),
                indicative = if (!hasIndicative) WidgetPriceTracker.loadIndicativeRates(context) else initial?.indicative,
                syncMs = WidgetPriceTracker.getLastValidSyncMs(context),
                goldHistory = if (needGoldHistory) WidgetPriceTracker.loadGraphHistory(context, "gold_999") else initial?.goldHistory.orEmpty(),
                silverHistory = if (needSilverHistory) WidgetPriceTracker.loadGraphHistory(context, "silver_1kg") else initial?.silverHistory.orEmpty()
            )
        }
        cachedPromoDiskSnapshot = loaded
        value = loaded
    }
    return snapshot
}

@Composable
fun HomeScreenWidgetPromoCard(
    goldContract: CommodityContract?,
    silverContract: CommodityContract?,
    mcxSilverContract: CommodityContract? = null,
    spotGoldContract: CommodityContract? = null,
    spotSilverContract: CommodityContract? = null,
    spotInrContract: CommodityContract? = null,
    isMarketOpen: Boolean = true,
    isPhysicalBullionOpen: Boolean = true,
    liveIstClock: String = "",
    marketSessionDetail: String = "",
    marketStatusMode: com.example.model.MarketStatusMode = if (isMarketOpen) {
        com.example.model.MarketStatusMode.LIVE_MARKET
    } else {
        com.example.model.MarketStatusMode.MARKET_CLOSED
    },
    indicativeRates: com.example.model.IndicativeInrRates? = null,
    lastValidSyncMs: Long = 0L,
    goldHistory: List<PricePoint> = emptyList(),
    silverHistory: List<PricePoint> = emptyList(),
    liveIstClockProvider: (@Composable () -> String)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BullionRatesWidgetPromoCard(
            goldContract = goldContract,
            silverContract = silverContract,
            mcxSilverContract = mcxSilverContract,
            spotGoldContract = spotGoldContract,
            spotSilverContract = spotSilverContract,
            spotInrContract = spotInrContract,
            isMarketOpen = isMarketOpen,
            isPhysicalBullionOpen = isPhysicalBullionOpen,
            liveIstClock = liveIstClock,
            marketSessionDetail = marketSessionDetail,
            marketStatusMode = marketStatusMode,
            indicativeRates = indicativeRates,
            lastValidSyncMs = lastValidSyncMs,
            liveIstClockProvider = liveIstClockProvider
        )
        GoldGraphWidgetPromoCard(
            goldContract = goldContract,
            goldHistory = goldHistory,
            isMarketOpen = isMarketOpen,
            marketStatusMode = marketStatusMode,
            lastValidSyncMs = lastValidSyncMs
        )
        SilverGraphWidgetPromoCard(
            silverContract = silverContract,
            silverHistory = silverHistory,
            isMarketOpen = isMarketOpen,
            marketStatusMode = marketStatusMode,
            lastValidSyncMs = lastValidSyncMs
        )
    }
}

@Composable
fun BullionRatesWidgetPromoCard(
    goldContract: CommodityContract?,
    silverContract: CommodityContract?,
    mcxSilverContract: CommodityContract? = null,
    spotGoldContract: CommodityContract? = null,
    spotSilverContract: CommodityContract? = null,
    spotInrContract: CommodityContract? = null,
    isMarketOpen: Boolean = true,
    isPhysicalBullionOpen: Boolean = true,
    liveIstClock: String = "",
    marketSessionDetail: String = "",
    marketStatusMode: com.example.model.MarketStatusMode = if (isMarketOpen) {
        com.example.model.MarketStatusMode.LIVE_MARKET
    } else {
        com.example.model.MarketStatusMode.MARKET_CLOSED
    },
    indicativeRates: com.example.model.IndicativeInrRates? = null,
    lastValidSyncMs: Long = 0L,
    liveIstClockProvider: (@Composable () -> String)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val diskSnapshot = rememberPromoDiskSnapshot(
        isMarketOpen = isMarketOpen,
        needGoldHistory = false,
        needSilverHistory = false,
        hasIndicative = indicativeRates != null
    )
    val persistedFeed = diskSnapshot.lastFeed
    val baselines = diskSnapshot.baselines
    val sessionOpens = diskSnapshot.sessionOpens
    val effectiveSyncMs = if (lastValidSyncMs > 0L) lastValidSyncMs else diskSnapshot.syncMs

    val badge = rememberPromoBadgeAppearance(
        isMarketOpen = isMarketOpen,
        marketStatusMode = marketStatusMode,
        effectiveSyncMs = effectiveSyncMs
    )
    val resolvedMode = badge.resolvedMode
    val badgeBg = badge.badgeBg
    val badgeTextColor = badge.badgeTextColor
    val badgeBorder = badge.badgeBorder
    val scheduleText = badge.scheduleText
    val statusTextColor = badge.statusTextColor
    val validTimeCompact = badge.validTimeCompact
    val innerTileShape = remember { RoundedCornerShape(10.dp) }

    val isDark = LocalIsDarkTheme.current
    TerminalCard(
        shape = RoundedCornerShape(22.dp),
        isDarkMode = isDark,
        accentTint = GoldPrimary,
        elevated = true,
        borderWidth = 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_screen_widget_promo_card")
    ) {
            Column(modifier = Modifier.padding(14.dp)) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(GoldPrimary.copy(alpha = 0.14f))
                            .border(0.85.dp, GoldPrimary.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Widgets,
                            contentDescription = "Widget",
                            tint = if (isDark) GoldPrimary else GoldLightMode,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Home Screen Widget (4 Rates)",
                            color = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Gold 999, Silver 1kg, Gold Cent ($) & Silver Cent ($)",
                            color = if (isDark) GoldLight else GoldLightMode,
                            fontSize = 10.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeBg,
                    border = androidx.compose.foundation.BorderStroke(0.8.dp, badgeBorder)
                ) {
                    Text(
                        text = "● ${resolvedMode.label}",
                        color = badgeTextColor,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("promo_market_status_badge")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Mini Widget Visual Preview Box (4 rates 2x2 grid)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .terminalSurface(
                        shape = RoundedCornerShape(16.dp),
                        isDarkMode = true,
                        accentTint = GoldPrimary,
                        elevated = false,
                        borderWidth = 1.dp
                    )
                    .padding(10.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_krs_app_logo),
                                contentDescription = "K.R.S. Gold & Silver Logo",
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "K.R.S. Live MCX",
                                        color = TextWhitePrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = badgeBg,
                                        border = androidx.compose.foundation.BorderStroke(0.7.dp, badgeBorder)
                                    ) {
                                        Text(
                                            text = "● ${resolvedMode.label}",
                                            color = badgeTextColor,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                                .testTag("promo_bullion_badge")
                                        )
                                    }
                                }
                                PromoHeaderStatusText(
                                    resolvedMode = resolvedMode,
                                    scheduleText = scheduleText,
                                    validTimeCompact = validTimeCompact,
                                    fallbackClock = liveIstClock,
                                    liveIstClockProvider = liveIstClockProvider,
                                    statusTextColor = statusTextColor,
                                    modifier = Modifier.testTag("promo_bullion_status")
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Row 1: GOLD 999 (10g) & SILVER 1KG (Live Price + Market Open Only)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val goldTick = goldContract?.bidTickDirection
                        val goldVal = goldContract?.ltp ?: persistedFeed?.goldBarRate10g ?: 126650.0
                        val goldPrevClose = resolvePreviousClosePrice(goldContract, baselines.gold999, goldVal)
                        val goldOpenVal = resolveOpenPrice(goldContract, sessionOpens.gold999, goldVal)
                        val goldColor = tickColor(goldTick, goldVal, goldOpenVal, goldOpenVal)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(innerTileShape)
                                .background(Color(0xFF0E131D))
                                .border(0.7.dp, Color(0xFF332D1B), innerTileShape)
                                .padding(vertical = 6.dp, horizontal = 7.dp)
                        ) {
                            Text("GOLD 999 (10g)", color = GoldLight, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            Text(
                                text = "₹${String.format(java.util.Locale.US, "%,.0f", goldVal)}",
                                color = goldColor,
                                style = TabularNumeralStyle,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.testTag("promo_gold_price")
                            )
                            val goldMetrics = WidgetPriceTracker.computePriceChange(goldVal, goldOpenVal)
                            Text(
                                text = WidgetPriceTracker.formatMovementLine(goldMetrics, twoDecimals = false, currencySymbol = "₹"),
                                color = Color(WidgetPriceTracker.colorForTickDelta(goldMetrics.change)),
                                style = TabularNumeralStyle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_gold_move")
                            )
                            Text(
                                text = "Open: ₹${String.format(java.util.Locale.US, "%,.0f", goldOpenVal)}",
                                color = Color(0xFFCBD5E1),
                                style = TabularNumeralStyle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_gold_open")
                            )
                        }

                        val silverTick = silverContract?.bidTickDirection
                        val silverVal = silverContract?.ltp ?: persistedFeed?.silverBarRate1kg ?: 153611.0
                        val silverPrevClose = resolvePreviousClosePrice(silverContract, baselines.silver1kg, silverVal)
                        val silverOpenVal = resolveOpenPrice(silverContract, sessionOpens.silver1kg, silverVal)
                        val silverColor = tickColor(silverTick, silverVal, silverOpenVal, silverOpenVal)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(innerTileShape)
                                .background(Color(0xFF0E131D))
                                .border(0.7.dp, Color(0xFF283448), innerTileShape)
                                .padding(vertical = 6.dp, horizontal = 7.dp)
                        ) {
                            Text("SILVER 1KG", color = SilverLight, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            Text(
                                text = "₹${String.format(java.util.Locale.US, "%,.0f", silverVal)}",
                                color = silverColor,
                                style = TabularNumeralStyle,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.testTag("promo_silver_price")
                            )
                            val silverMetrics = WidgetPriceTracker.computePriceChange(silverVal, silverOpenVal)
                            Text(
                                text = WidgetPriceTracker.formatMovementLine(silverMetrics, twoDecimals = false, currencySymbol = "₹"),
                                color = Color(WidgetPriceTracker.colorForTickDelta(silverMetrics.change)),
                                style = TabularNumeralStyle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_silver_move")
                            )
                            Text(
                                text = "Open: ₹${String.format(java.util.Locale.US, "%,.0f", silverOpenVal)}",
                                color = Color(0xFFCBD5E1),
                                style = TabularNumeralStyle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_silver_open")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(5.dp))

                    // Row 2: GOLD CENT ($) & SILVER CENT ($) (Live Price + Market Open Only)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val spotGoldTick = spotGoldContract?.bidTickDirection
                        val spotGoldVal = spotGoldContract?.ltp ?: persistedFeed?.spotGoldBid ?: 3537.83
                        val spotGoldPrevClose = resolvePreviousClosePrice(spotGoldContract, baselines.spotGoldCent, spotGoldVal)
                        val spotGoldOpenVal = resolveOpenPrice(spotGoldContract, sessionOpens.spotGoldCent, spotGoldVal)
                        val spotGoldColor = tickColor(spotGoldTick, spotGoldVal, spotGoldOpenVal, spotGoldOpenVal)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(innerTileShape)
                                .background(Color(0xFF0E131D))
                                .border(0.7.dp, Color(0xFF332D1B), innerTileShape)
                                .padding(vertical = 6.dp, horizontal = 7.dp)
                        ) {
                            Text("GOLD CENT ($)", color = GoldLight, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            Text(
                                text = "$${String.format(java.util.Locale.US, "%,.2f", spotGoldVal)}",
                                color = spotGoldColor,
                                style = TabularNumeralStyle,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.testTag("promo_gold_cent_price")
                            )
                            val spotGoldMetrics = WidgetPriceTracker.computePriceChange(spotGoldVal, spotGoldOpenVal)
                            Text(
                                text = WidgetPriceTracker.formatMovementLine(spotGoldMetrics, twoDecimals = true, currencySymbol = "$"),
                                color = Color(WidgetPriceTracker.colorForTickDelta(spotGoldMetrics.change)),
                                style = TabularNumeralStyle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_gold_cent_move")
                            )
                            Text(
                                text = "Open: \$${String.format(java.util.Locale.US, "%,.2f", spotGoldOpenVal)}",
                                color = Color(0xFFCBD5E1),
                                style = TabularNumeralStyle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_gold_cent_open")
                            )
                        }

                        val spotSilverTick = spotSilverContract?.bidTickDirection
                        val spotSilverVal = spotSilverContract?.ltp ?: persistedFeed?.spotSilverBid ?: 41.22
                        val spotSilverPrevClose = resolvePreviousClosePrice(spotSilverContract, baselines.spotSilverCent, spotSilverVal)
                        val spotSilverOpenVal = resolveOpenPrice(spotSilverContract, sessionOpens.spotSilverCent, spotSilverVal)
                        val spotSilverColor = tickColor(spotSilverTick, spotSilverVal, spotSilverOpenVal, spotSilverOpenVal)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(innerTileShape)
                                .background(Color(0xFF0E131D))
                                .border(0.7.dp, Color(0xFF283448), innerTileShape)
                                .padding(vertical = 6.dp, horizontal = 7.dp)
                        ) {
                            Text("SILVER CENT ($)", color = SilverLight, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            Text(
                                text = "$${String.format(java.util.Locale.US, "%,.2f", spotSilverVal)}",
                                color = spotSilverColor,
                                style = TabularNumeralStyle,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.testTag("promo_silver_cent_price")
                            )
                            val spotSilverMetrics = WidgetPriceTracker.computePriceChange(spotSilverVal, spotSilverOpenVal)
                            Text(
                                text = WidgetPriceTracker.formatMovementLine(spotSilverMetrics, twoDecimals = true, currencySymbol = "$"),
                                color = Color(WidgetPriceTracker.colorForTickDelta(spotSilverMetrics.change)),
                                style = TabularNumeralStyle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_silver_cent_move")
                            )
                            Text(
                                text = "Open: \$${String.format(java.util.Locale.US, "%,.2f", spotSilverOpenVal)}",
                                color = Color(0xFFCBD5E1),
                                style = TabularNumeralStyle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_silver_cent_open")
                            )
                        }
                    }

                    if (spotInrContract != null) {
                        val inrOpen = resolveOpenPrice(spotInrContract, sessionOpens.spotInr, spotInrContract.ltp)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "USD/INR ₹${String.format(java.util.Locale.US, "%.2f", spotInrContract.ltp)} • Open: ₹${String.format(java.util.Locale.US, "%.2f", inrOpen)}",
                            color = Color(0xFFCBD5E1),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Action: 1-Tap Pin to Home Screen Button (Universal Android OEM compatible)
            Button(
                onClick = {
                    com.example.util.AndroidOemCompatibility.pinWidgetSafely(
                        context = context,
                        providerClass = BullionAppWidgetProvider::class.java,
                        widgetTitle = "KRS Gold & Silver"
                    )
                },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = GoldPrimary,
                    contentColor = TitaniumBlack
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("pin_widget_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Pin Widget",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Add Widget to Home Screen (All 4 Rates)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            HorizontalDivider(color = TitaniumBorder.copy(alpha = 0.7f))

            Spacer(modifier = Modifier.height(12.dp))

            // Dedicated Silver Widget (Silver MCX + 1kg Silver + Silver Cent $)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Silver Widget (MCX, 1kg & Cent $)",
                        color = if (isDark) SilverLight else SilverLightMode,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Shows Silver MCX (1kg), Physical Silver 1kg & Silver Cent ($)",
                        color = if (isDark) GoldLight else GoldLightMode,
                        fontSize = 10.sp
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isDark) Color(0x42D4DCE8) else Color(0xFFE2E8F0)
                ) {
                    Text(
                        text = "SILVER 3-IN-1",
                        color = if (isDark) SilverLight else SilverLightMode,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .terminalSurface(
                        shape = RoundedCornerShape(16.dp),
                        isDarkMode = true,
                        accentTint = SilverPrimary,
                        elevated = false,
                        borderWidth = 1.dp
                    )
                    .padding(10.dp)
                    .testTag("silver_only_widget_preview")
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_krs_app_logo),
                                contentDescription = "K.R.S. Silver Live Logo",
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "K.R.S. Silver Live",
                                        color = Color(0xFFE2E8F0),
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(5.dp),
                                        color = badgeBg,
                                        border = androidx.compose.foundation.BorderStroke(0.7.dp, badgeBorder)
                                    ) {
                                        Text(
                                            text = "● ${resolvedMode.label}",
                                            color = badgeTextColor,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                PromoHeaderStatusText(
                                    resolvedMode = resolvedMode,
                                    scheduleText = scheduleText,
                                    validTimeCompact = validTimeCompact,
                                    fallbackClock = liveIstClock,
                                    liveIstClockProvider = liveIstClockProvider,
                                    statusTextColor = statusTextColor
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    val mcxSilverTick = mcxSilverContract?.bidTickDirection
                    val mcxSilverVal = mcxSilverContract?.ltp ?: persistedFeed?.mcxSilverLtp ?: 147813.0
                    val mcxSilverPrevClose = resolvePreviousClosePrice(mcxSilverContract, baselines.mcxSilver, mcxSilverVal)
                    val mcxSilverOpenVal = resolveOpenPrice(mcxSilverContract, sessionOpens.mcxSilver, mcxSilverVal)
                    val mcxSilverColor = tickColor(mcxSilverTick, mcxSilverVal, mcxSilverOpenVal, mcxSilverOpenVal)

                    val physSilverTick = silverContract?.bidTickDirection
                    val physSilverVal = silverContract?.ltp ?: persistedFeed?.silverBarRate1kg ?: 153611.0
                    val physSilverPrevClose = resolvePreviousClosePrice(silverContract, baselines.silver1kg, physSilverVal)
                    val physSilverOpenVal = resolveOpenPrice(silverContract, sessionOpens.silver1kg, physSilverVal)
                    val physSilverColor = tickColor(physSilverTick, physSilverVal, physSilverOpenVal, physSilverOpenVal)

                    val silverCentTick = spotSilverContract?.bidTickDirection
                    val silverCentVal = spotSilverContract?.ltp ?: persistedFeed?.spotSilverBid ?: 41.22
                    val silverCentPrevClose = resolvePreviousClosePrice(spotSilverContract, baselines.spotSilverCent, silverCentVal)
                    val silverCentOpenVal = resolveOpenPrice(spotSilverContract, sessionOpens.spotSilverCent, silverCentVal)
                    val silverCentColor = tickColor(silverCentTick, silverCentVal, silverCentOpenVal, silverCentOpenVal)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(innerTileShape)
                                .background(Color(0xFF0E131D))
                                .border(0.7.dp, Color(0xFF253752), innerTileShape)
                                .padding(vertical = 6.dp, horizontal = 8.dp)
                        ) {
                            Text(
                                text = "SILVER MCX (1kg)",
                                color = Color(0xFF93C5FD),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "₹${String.format(java.util.Locale.US, "%,.0f", mcxSilverVal)}",
                                color = mcxSilverColor,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            val mcxSilverMetrics = WidgetPriceTracker.computePriceChange(mcxSilverVal, mcxSilverOpenVal)
                            Text(
                                text = WidgetPriceTracker.formatMovementLine(mcxSilverMetrics, twoDecimals = false, currencySymbol = "₹"),
                                color = Color(WidgetPriceTracker.colorForTickDelta(mcxSilverMetrics.change)),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_mcx_silver_move")
                            )
                            Text(
                                text = "Open: ₹${String.format(java.util.Locale.US, "%,.0f", mcxSilverOpenVal)}",
                                color = Color(0xFFCBD5E1),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_mcx_silver_open")
                            )
                            Text(
                                text = "B:₹${String.format(java.util.Locale.US, "%,.0f", mcxSilverContract?.bidPrice ?: persistedFeed?.mcxSilverBid ?: 148900.0)} • A:₹${String.format(java.util.Locale.US, "%,.0f", mcxSilverContract?.askPrice ?: persistedFeed?.mcxSilverAsk ?: 148911.0)}",
                                color = Color(0xFF94A3B8),
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(innerTileShape)
                                .background(Color(0xFF0E131D))
                                .border(0.7.dp, Color(0xFF283448), innerTileShape)
                                .padding(vertical = 6.dp, horizontal = 8.dp)
                        ) {
                            Text(
                                text = "SILVER 1KG",
                                color = Color(0xFFE2E8F0),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "₹${String.format(java.util.Locale.US, "%,.0f", physSilverVal)}",
                                color = physSilverColor,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            val physSilverMetrics = WidgetPriceTracker.computePriceChange(physSilverVal, physSilverOpenVal)
                            Text(
                                text = WidgetPriceTracker.formatMovementLine(physSilverMetrics, twoDecimals = false, currencySymbol = "₹"),
                                color = Color(WidgetPriceTracker.colorForTickDelta(physSilverMetrics.change)),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_phys_silver_move")
                            )
                            Text(
                                text = "Open: ₹${String.format(java.util.Locale.US, "%,.0f", physSilverOpenVal)}",
                                color = Color(0xFFCBD5E1),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_phys_silver_open")
                            )
                            Text(
                                text = if (isMarketOpen) "Physical Bar" else "Last Session Close",
                                color = Color(0xFF94A3B8),
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(innerTileShape)
                            .background(Color(0xFF0E131D))
                            .border(0.7.dp, Color(0xFF283448), innerTileShape)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SILVER CENT ($)",
                                color = Color(0xFFE2E8F0),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Spot Cent/Oz",
                                color = Color(0xFF94A3B8),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Open: \$${String.format(java.util.Locale.US, "%,.2f", silverCentOpenVal)}",
                                color = Color(0xFFCBD5E1),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_cent_silver_open")
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "$${String.format(java.util.Locale.US, "%,.2f", silverCentVal)}",
                                color = silverCentColor,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            val silverCentMetrics = WidgetPriceTracker.computePriceChange(silverCentVal, silverCentOpenVal)
                            Text(
                                text = WidgetPriceTracker.formatMovementLine(silverCentMetrics, twoDecimals = true, currencySymbol = "$"),
                                color = Color(WidgetPriceTracker.colorForTickDelta(silverCentMetrics.change)),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("promo_cent_silver_move")
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedButton(
                onClick = {
                    com.example.util.AndroidOemCompatibility.pinWidgetSafely(
                        context = context,
                        providerClass = SilverAppWidgetProvider::class.java,
                        widgetTitle = "KRS Silver Live (MCX, 1kg & Cent $)"
                    )
                },
                shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(0.9.dp, if (isDark) SilverPrimary.copy(alpha = 0.7f) else SilverLightMode),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = if (isDark) SilverLight else SilverLightMode),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("pin_silver_widget_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Pin Silver Widget",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Add Silver Widget (MCX, 1kg & Cent $)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
fun GoldGraphWidgetPromoCard(
    goldContract: CommodityContract?,
    goldHistory: List<PricePoint> = emptyList(),
    isMarketOpen: Boolean = true,
    marketStatusMode: com.example.model.MarketStatusMode = if (isMarketOpen) {
        com.example.model.MarketStatusMode.LIVE_MARKET
    } else {
        com.example.model.MarketStatusMode.MARKET_CLOSED
    },
    lastValidSyncMs: Long = 0L,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDark = LocalIsDarkTheme.current
    val diskSnapshot = rememberPromoDiskSnapshot(
        isMarketOpen = isMarketOpen,
        needGoldHistory = goldHistory.isEmpty(),
        needSilverHistory = false,
        hasIndicative = true
    )
    val effectiveSyncMs = if (lastValidSyncMs > 0L) lastValidSyncMs else diskSnapshot.syncMs
    val badge = rememberPromoBadgeAppearance(
        isMarketOpen = isMarketOpen,
        marketStatusMode = marketStatusMode,
        effectiveSyncMs = effectiveSyncMs
    )
    val effectiveGoldGraph = goldHistory.ifEmpty { diskSnapshot.goldHistory }

    TerminalCard(
        shape = RoundedCornerShape(22.dp),
        isDarkMode = isDark,
        accentTint = GoldPrimary,
        elevated = true,
        borderWidth = 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("gold_graph_widget_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            LiveGraphWidgetPromoSection(
                title = "Gold 999 (10g) 1s Graph Widget",
                subtitle = "Separate Gold trend curve on Home Screen (1s Live)",
                badgeLabel = "GOLD 1s GRAPH",
                accentTint = GoldPrimary,
                titleColor = if (isDark) GoldLight else GoldLightMode,
                contract = goldContract,
                fallbackPrice = diskSnapshot.lastFeed?.goldBarRate10g ?: 126650.0,
                baselinePrice = diskSnapshot.baselines.gold999,
                openBaseline = diskSnapshot.sessionOpens.gold999,
                historyPoints = effectiveGoldGraph,
                resolvedMode = badge.resolvedMode,
                badgeBg = badge.badgeBg,
                badgeTextColor = badge.badgeTextColor,
                badgeBorder = badge.badgeBorder,
                previewTestTag = "gold_graph_widget_preview",
                buttonTestTag = "pin_gold_graph_widget_button",
                buttonLabel = "Add Gold 999 1s Graph Widget",
                onPinClick = {
                    com.example.util.AndroidOemCompatibility.pinWidgetSafely(
                        context = context,
                        providerClass = GoldGraphAppWidgetProvider::class.java,
                        widgetTitle = "KRS Gold 999 1s Live Graph"
                    )
                }
            )
        }
    }
}

@Composable
fun SilverGraphWidgetPromoCard(
    silverContract: CommodityContract?,
    silverHistory: List<PricePoint> = emptyList(),
    isMarketOpen: Boolean = true,
    marketStatusMode: com.example.model.MarketStatusMode = if (isMarketOpen) {
        com.example.model.MarketStatusMode.LIVE_MARKET
    } else {
        com.example.model.MarketStatusMode.MARKET_CLOSED
    },
    lastValidSyncMs: Long = 0L,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDark = LocalIsDarkTheme.current
    val diskSnapshot = rememberPromoDiskSnapshot(
        isMarketOpen = isMarketOpen,
        needGoldHistory = false,
        needSilverHistory = silverHistory.isEmpty(),
        hasIndicative = true
    )
    val effectiveSyncMs = if (lastValidSyncMs > 0L) lastValidSyncMs else diskSnapshot.syncMs
    val badge = rememberPromoBadgeAppearance(
        isMarketOpen = isMarketOpen,
        marketStatusMode = marketStatusMode,
        effectiveSyncMs = effectiveSyncMs
    )
    val effectiveSilverGraph = silverHistory.ifEmpty { diskSnapshot.silverHistory }

    TerminalCard(
        shape = RoundedCornerShape(22.dp),
        isDarkMode = isDark,
        accentTint = SilverPrimary,
        elevated = true,
        borderWidth = 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("silver_graph_widget_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            LiveGraphWidgetPromoSection(
                title = "Silver 1kg 1s Graph Widget",
                subtitle = "Separate Silver trend curve on Home Screen (1s Live)",
                badgeLabel = "SILVER 1s GRAPH",
                accentTint = SilverPrimary,
                titleColor = if (isDark) SilverLight else SilverLightMode,
                contract = silverContract,
                fallbackPrice = diskSnapshot.lastFeed?.silverBarRate1kg ?: 153611.0,
                baselinePrice = diskSnapshot.baselines.silver1kg,
                openBaseline = diskSnapshot.sessionOpens.silver1kg,
                historyPoints = effectiveSilverGraph,
                resolvedMode = badge.resolvedMode,
                badgeBg = badge.badgeBg,
                badgeTextColor = badge.badgeTextColor,
                badgeBorder = badge.badgeBorder,
                previewTestTag = "silver_graph_widget_preview",
                buttonTestTag = "pin_silver_graph_widget_button",
                buttonLabel = "Add Silver 1kg 1s Graph Widget",
                onPinClick = {
                    com.example.util.AndroidOemCompatibility.pinWidgetSafely(
                        context = context,
                        providerClass = SilverGraphAppWidgetProvider::class.java,
                        widgetTitle = "KRS Silver 1kg 1s Live Graph"
                    )
                }
            )
        }
    }
}

@Composable
private fun PromoHeaderStatusText(
    resolvedMode: com.example.model.MarketStatusMode,
    scheduleText: String,
    validTimeCompact: String,
    fallbackClock: String,
    liveIstClockProvider: (@Composable () -> String)?,
    statusTextColor: Color,
    modifier: Modifier = Modifier
) {
    val clockStr = if (resolvedMode == com.example.model.MarketStatusMode.LIVE_MARKET) {
        liveIstClockProvider?.invoke() ?: fallbackClock
    } else {
        ""
    }
    val lineText = when (resolvedMode) {
        com.example.model.MarketStatusMode.DATA_DELAYED ->
            "Last valid ${validTimeCompact.ifBlank { "pending" }} • $scheduleText"
        com.example.model.MarketStatusMode.MARKET_CLOSED ->
            "MCX Last Session • $scheduleText${if (validTimeCompact.isNotBlank()) " • $validTimeCompact" else ""}"
        com.example.model.MarketStatusMode.LIVE_MARKET ->
            "$scheduleText${if (clockStr.isNotBlank()) " • $clockStr" else ""}"
    }
    Text(
        text = lineText,
        color = statusTextColor,
        fontSize = 10.sp,
        lineHeight = 12.5.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 2,
        modifier = modifier
    )
}

@Composable
private fun LiveGraphWidgetPromoSection(
    title: String,
    subtitle: String,
    badgeLabel: String,
    accentTint: Color,
    titleColor: Color,
    contract: CommodityContract?,
    fallbackPrice: Double,
    baselinePrice: Double,
    openBaseline: Double,
    historyPoints: List<PricePoint>,
    resolvedMode: com.example.model.MarketStatusMode,
    badgeBg: Color,
    badgeTextColor: Color,
    badgeBorder: Color,
    previewTestTag: String,
    buttonTestTag: String,
    buttonLabel: String,
    onPinClick: () -> Unit
) {
    val isDark = LocalIsDarkTheme.current
    val currentVal = contract?.ltp ?: fallbackPrice
    val prevClose = resolvePreviousClosePrice(contract, baselinePrice, currentVal)
    val openVal = resolveOpenPrice(contract, openBaseline, currentVal)
    val changeMetrics = WidgetPriceTracker.computePriceChange(currentVal, openVal)
    val displayDir = WidgetPriceTracker.resolveDisplayDirection(
        tickDir = contract?.bidTickDirection,
        currentPrice = currentVal,
        previousClosePrice = openVal,
        openPrice = openVal
    )
    val targetPriceColor = if (displayDir == PriceTickDirection.DOWN) Color(0xFFFF5252) else MarketGreen
    val priceColorState = rememberSmoothMarketColor(targetPriceColor)
    val priceColor by priceColorState
    val changeColor by rememberSmoothMarketColor(Color(WidgetPriceTracker.colorForTickDelta(changeMetrics.change)))
    val series = remember(historyPoints, currentVal, openVal) {
        WidgetGraphBitmapRenderer.buildEffectiveSeries(historyPoints, currentVal, openVal, openVal)
    }
    val highVal = remember(series, currentVal, openVal, contract?.high) {
        maxOf(currentVal, openVal, series.maxOfOrNull { it.price } ?: currentVal, contract?.high ?: currentVal)
    }
    val lowVal = remember(series, currentVal, openVal, contract?.low) {
        minOf(currentVal, openVal, series.minOfOrNull { it.price } ?: currentVal, (contract?.low ?: currentVal).takeIf { it > 0.0 } ?: currentVal)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = titleColor,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                color = if (isDark) GoldLight else GoldLightMode,
                fontSize = 10.sp
            )
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = accentTint.copy(alpha = 0.22f)
        ) {
            Text(
                text = badgeLabel,
                color = titleColor,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
            )
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .terminalSurface(
                shape = RoundedCornerShape(16.dp),
                isDarkMode = true,
                accentTint = accentTint,
                elevated = false,
                borderWidth = 1.dp
            )
            .padding(10.dp)
            .testTag(previewTestTag)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "₹${String.format(java.util.Locale.US, "%,.0f", currentVal)}",
                        color = priceColor,
                        style = TabularNumeralStyle,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = WidgetPriceTracker.formatMovementLine(changeMetrics, twoDecimals = false, currencySymbol = "₹"),
                        color = changeColor,
                        style = TabularNumeralStyle,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("${previewTestTag}_move")
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = badgeBg,
                        border = androidx.compose.foundation.BorderStroke(0.7.dp, badgeBorder)
                    ) {
                        Text(
                            text = "● ${resolvedMode.label}",
                            color = badgeTextColor,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "Open: ₹${String.format(java.util.Locale.US, "%,.0f", openVal)}",
                        color = Color(0xFFCBD5E1),
                        style = TabularNumeralStyle,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "H: ₹${String.format(java.util.Locale.US, "%,.0f", highVal)} • L: ₹${String.format(java.util.Locale.US, "%,.0f", lowVal)}",
                        color = Color(0xFF94A3B8),
                        style = TabularNumeralStyle,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            val shape10 = remember { RoundedCornerShape(10.dp) }
            val linePath = remember { Path() }
            val fillPath = remember { Path() }
            val xsScratch = remember { FloatArray(128) }
            val ysScratch = remember { FloatArray(128) }
            val currentSeriesState by rememberUpdatedState(series)
            val currentValState by rememberUpdatedState(currentVal)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(shape10)
                    .background(Color(0xFF080C14))
                    .border(0.7.dp, Color(0xFF243045), shape10)
                    .padding(6.dp)
                    .drawWithCache {
                        val lineStroke = Stroke(
                            width = 2.6.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                        val dotRadius = 3.8.dp.toPx()

                        onDrawBehind {
                            val s = currentSeriesState
                            val count = s.size
                            if (count <= 0) return@onDrawBehind
                            val col = priceColorState.value
                            val cur = currentValState
                            var minP = s[0].price
                            var maxP = s[0].price
                            for (i in 1 until count) {
                                val p = s[i].price
                                if (p < minP) minP = p
                                if (p > maxP) maxP = p
                            }
                            val span = (maxP - minP).coerceAtLeast(maxOf(1.0, maxP * 0.00035))
                            val padMin = minP - span * 0.12
                            val padMax = maxP + span * 0.12
                            val range = (padMax - padMin).coerceAtLeast(1e-4)

                            val xs = if (xsScratch.size >= count) xsScratch else FloatArray(count)
                            val ys = if (ysScratch.size >= count) ysScratch else FloatArray(count)
                            for (i in 0 until count) {
                                xs[i] = if (count > 1) (i.toFloat() / (count - 1).toFloat()) * size.width else size.width
                                val norm = ((s[i].price - padMin) / range).toFloat().coerceIn(0f, 1f)
                                ys[i] = size.height - norm * size.height
                            }
                            linePath.reset()
                            fillPath.reset()
                            linePath.moveTo(xs[0], ys[0])
                            fillPath.moveTo(xs[0], size.height)
                            fillPath.lineTo(xs[0], ys[0])
                            for (i in 1 until count) {
                                val midX = (xs[i - 1] + xs[i]) * 0.5f
                                linePath.cubicTo(midX, ys[i - 1], midX, ys[i], xs[i], ys[i])
                                fillPath.cubicTo(midX, ys[i - 1], midX, ys[i], xs[i], ys[i])
                            }
                            fillPath.lineTo(xs[count - 1], size.height)
                            fillPath.close()
                            val endOffset = Offset(xs[count - 1], ys[count - 1])

                            drawPath(path = fillPath, color = col.copy(alpha = 0.16f))
                            drawPath(path = linePath, color = col, style = lineStroke)
                            drawCircle(color = col, radius = dotRadius, center = endOffset)
                        }
                    }
            )
        }
    }

    Spacer(modifier = Modifier.height(6.dp))

    OutlinedButton(
        onClick = onPinClick,
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(0.9.dp, accentTint.copy(alpha = 0.75f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = titleColor),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(buttonTestTag)
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = buttonLabel,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = buttonLabel,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
    }
}
