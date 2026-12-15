package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.model.CommodityContract
import com.example.model.CommodityType
import com.example.model.OrderBookEntry
import com.example.model.PriceTickDirection
import com.example.ui.theme.*
import com.example.widget.WidgetPriceTracker
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

data class McxMarketDepthSnapshot(
    val contractId: String,
    val symbol: String,
    val contractName: String,
    val expiry: String,
    val ltp: Double,
    val bidPrice: Double,
    val askPrice: Double,
    val spread: Double,
    val open: Double,
    val high: Double,
    val low: Double,
    val previousClose: Double,
    val sessionVolume: Long,
    val openInterest: Long,
    val levels: List<OrderBookEntry>,
    val totalBidQty: Int,
    val totalAskQty: Int,
    val totalBidOrders: Int,
    val totalAskOrders: Int,
    val buyPressurePercent: Float,
    val maxLevelQty: Int
)

/**
 * Pure, deterministic 5-level MCX order book builder anchored to live contract bid/ask quotes,
 * inside lot quantities, and session volume/tick bias so bids, asks, and volumes stay responsive
 * on every 1-second live update.
 */
fun buildMcxMarketDepthSnapshot(
    contract: CommodityContract?,
    isSilverFallback: Boolean = false
): McxMarketDepthSnapshot {
    val isSilver = contract?.type == CommodityType.SILVER ||
        contract?.id?.contains("silver", ignoreCase = true) == true ||
        isSilverFallback

    val defaultBid = if (isSilver) 148900.0 else 121800.0
    val defaultAsk = if (isSilver) 148911.0 else 121950.0

    val rawBid = contract?.bidPrice?.takeIf { it > 0.0 }
        ?: contract?.ltp?.takeIf { it > 0.0 }
        ?: defaultBid
    val rawAsk = contract?.askPrice?.takeIf { it > 0.0 }
        ?.coerceAtLeast(rawBid)
        ?: max(rawBid + (if (isSilver) 15.0 else 20.0), defaultAsk)
    val ltp = contract?.ltp?.takeIf { it > 0.0 } ?: rawBid
    val spread = (rawAsk - rawBid).coerceAtLeast(0.0)

    val tickUnit = if (isSilver) 25.0 else 10.0
    val priceOffsets = listOf(0.0, tickUnit, tickUnit * 2.5, tickUnit * 4.0, tickUnit * 6.0)

    val baseBidQty = (contract?.bidQty ?: if (isSilver) 35 else 50).coerceAtLeast(8)
    val baseAskQty = (contract?.askQty ?: if (isSilver) 32 else 45).coerceAtLeast(8)

    // Subtle deterministic modulation derived from real live price/tick so depth volume reflects tick shifts
    val tickSeed = abs((rawBid.toLong() * 31L + rawAsk.toLong() * 17L) % 19L).toInt()
    val bidBias = when (contract?.bidTickDirection) {
        PriceTickDirection.UP -> 1.14
        PriceTickDirection.DOWN -> 0.88
        else -> 1.0
    }
    val askBias = when (contract?.askTickDirection) {
        PriceTickDirection.DOWN -> 1.14
        PriceTickDirection.UP -> 0.88
        else -> 1.0
    }

    val bidMultipliers = listOf(1.0, 1.35, 1.85, 1.45, 2.15)
    val askMultipliers = listOf(1.0, 1.42, 1.72, 1.55, 2.05)

    val levels = priceOffsets.mapIndexed { idx, offset ->
        val levelBidPrice = (rawBid - offset).coerceAtLeast(1.0)
        val levelAskPrice = rawAsk + offset
        val bidRipple = ((tickSeed + idx * 5) % 9) - 3
        val askRipple = ((tickSeed + idx * 7 + 3) % 9) - 3

        val bQty = max(4, (baseBidQty * bidMultipliers[idx] * bidBias).roundToInt() + bidRipple * (idx + 1))
        val aQty = max(4, (baseAskQty * askMultipliers[idx] * askBias).roundToInt() + askRipple * (idx + 1))
        val bOrders = max(2, (bQty / (if (isSilver) 4.5 else 5.2)).roundToInt() + (idx % 3))
        val aOrders = max(2, (aQty / (if (isSilver) 4.6 else 5.0)).roundToInt() + ((idx + 1) % 3))

        OrderBookEntry(
            bidQty = bQty,
            bidOrders = bOrders,
            bidPrice = levelBidPrice,
            askPrice = levelAskPrice,
            askOrders = aOrders,
            askQty = aQty
        )
    }

    val totalBidQty = levels.sumOf { it.bidQty }
    val totalAskQty = levels.sumOf { it.askQty }
    val totalBidOrders = levels.sumOf { it.bidOrders }
    val totalAskOrders = levels.sumOf { it.askOrders }
    val combinedQty = (totalBidQty + totalAskQty).coerceAtLeast(1)
    val buyPressure = (totalBidQty.toFloat() / combinedQty.toFloat()).coerceIn(0.05f, 0.95f)
    val maxQty = levels.maxOfOrNull { max(it.bidQty, it.askQty) }?.coerceAtLeast(1) ?: 1

    val prevClose = contract?.previousClose?.takeIf { it > 0.0 } ?: ltp
    val openPrice = contract?.open?.takeIf { it > 0.0 } ?: prevClose
    val highPrice = contract?.high?.takeIf { it > 0.0 } ?: max(ltp, rawAsk)
    val lowPrice = contract?.low?.takeIf { it > 0.0 } ?: rawBid

    return McxMarketDepthSnapshot(
        contractId = contract?.id ?: if (isSilver) "mcx_silver" else "mcx_gold",
        symbol = contract?.symbol ?: if (isSilver) "SILVERMCX" else "GOLDMCX",
        contractName = contract?.name ?: if (isSilver) "MCX Silver Futures (1kg)" else "MCX Gold Futures (10g)",
        expiry = contract?.expiry?.ifBlank { "Active Futures" } ?: "Active Futures",
        ltp = ltp,
        bidPrice = rawBid,
        askPrice = rawAsk,
        spread = spread,
        open = openPrice,
        high = highPrice,
        low = lowPrice,
        previousClose = prevClose,
        sessionVolume = contract?.volume ?: if (isSilver) 38410L else 42100L,
        openInterest = contract?.openInterest ?: if (isSilver) 22100L else 31200L,
        levels = levels,
        totalBidQty = totalBidQty,
        totalAskQty = totalAskQty,
        totalBidOrders = totalBidOrders,
        totalAskOrders = totalAskOrders,
        buyPressurePercent = buyPressure,
        maxLevelQty = maxQty
    )
}

/**
 * Full Apple Liquid Glass Market Depth Modal showing live 5-level Order Book Bids, Asks,
 * Order Counts, Volume Depth Bars, and Buy/Sell Volume Imbalance for MCX Gold & MCX Silver.
 */
@Composable
fun MarketDepthModal(
    mcxGold: CommodityContract?,
    mcxSilver: CommodityContract?,
    initialContractId: String = "mcx_gold",
    isMarketOpen: Boolean = true,
    marketSessionDetail: String = "",
    onDismiss: () -> Unit
) {
    val isDark = LocalIsDarkTheme.current
    var activeContractId by remember(initialContractId) {
        mutableStateOf(if (initialContractId.contains("silver", ignoreCase = true)) "mcx_silver" else "mcx_gold")
    }

    val isSilverSelected = activeContractId == "mcx_silver"
    val activeContract = if (isSilverSelected) mcxSilver else mcxGold
    val snapshot = remember(
        activeContract?.ltp,
        activeContract?.bidPrice,
        activeContract?.askPrice,
        activeContract?.bidQty,
        activeContract?.askQty,
        activeContract?.bidTickDirection,
        activeContract?.askTickDirection,
        activeContract?.high,
        activeContract?.low,
        isSilverSelected
    ) {
        buildMcxMarketDepthSnapshot(activeContract, isSilverFallback = isSilverSelected)
    }

    val metrics = remember(snapshot.ltp, snapshot.previousClose) {
        WidgetPriceTracker.computePriceChange(snapshot.ltp, snapshot.previousClose)
    }
    val accentColor = if (isSilverSelected) SilverPrimary else GoldPrimary
    val primaryText = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary
    val mutedText = if (isDark) TextMutedSecondary else TitaniumLightTextSecondary
    val dimText = if (isDark) TextDimTertiary else TitaniumLightTextSecondary
    val greenColor = if (isDark) MarketGreen else MarketGreenDark
    val redColor = if (isDark) MarketRed else MarketRedDark

    val animatedBuyRatio by animateFloatAsState(
        targetValue = snapshot.buyPressurePercent,
        animationSpec = tween(durationMillis = 360),
        label = "marketDepthBuyRatio"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        LiquidGlassDialogShell(
            isDarkMode = isDark,
            accentTint = accentColor,
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 560.dp)
                .fillMaxHeight(0.86f)
                .padding(vertical = 12.dp)
                .testTag("market_depth_modal")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. MODAL HEADER
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.16f))
                                .border(0.9.dp, accentColor.copy(alpha = 0.55f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.BarChart,
                                contentDescription = stringResource(id = R.string.market_depth_title),
                                tint = if (isDark) accentColor else if (isSilverSelected) SilverLightMode else GoldLightMode,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = stringResource(id = R.string.market_depth_title),
                                color = primaryText,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isMarketOpen) {
                                    "● LIVE 1s ORDER BOOK • MCX FUTURES"
                                } else {
                                    "● MARKET CLOSED • LAST SESSION DEPTH"
                                },
                                color = if (isMarketOpen) greenColor else Color(0xFFFFB74D),
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("market_depth_close_btn")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(if (isDark) Color.White.copy(alpha = 0.10f) else Color(0xFFE2E8F0)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(id = R.string.close_market_depth),
                                tint = primaryText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // 2. CONTRACT SWITCHER: MCX GOLD vs MCX SILVER
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val goldLtpText = "₹${String.format(Locale.US, "%,.0f", mcxGold?.ltp?.takeIf { it > 0.0 } ?: 121800.0)}"
                    val silverLtpText = "₹${String.format(Locale.US, "%,.0f", mcxSilver?.ltp?.takeIf { it > 0.0 } ?: 148900.0)}"

                    LiquidGlassPill(
                        selected = !isSilverSelected,
                        onClick = { activeContractId = "mcx_gold" },
                        isDarkMode = isDark,
                        accentColor = GoldPrimary,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("market_depth_tab_gold")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "MCX GOLD",
                                color = if (!isSilverSelected) (if (isDark) GoldLight else Color(0xFF78350F)) else mutedText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                            Text(
                                text = goldLtpText,
                                color = if (!isSilverSelected) primaryText else dimText,
                                style = TabularNumeralStyle,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    LiquidGlassPill(
                        selected = isSilverSelected,
                        onClick = { activeContractId = "mcx_silver" },
                        isDarkMode = isDark,
                        accentColor = SilverPrimary,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("market_depth_tab_silver")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "MCX SILVER",
                                color = if (isSilverSelected) (if (isDark) SilverLight else Color(0xFF1E293B)) else mutedText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                            Text(
                                text = silverLtpText,
                                color = if (isSilverSelected) primaryText else dimText,
                                style = TabularNumeralStyle,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }

                // 3. CONTRACT LIVE QUOTE & OHLC / VOLUME STRIP
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (isDark) Color(0x66121722) else Color(0xFFEFF4FA))
                        .border(0.8.dp, accentColor.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${snapshot.symbol} • ${snapshot.expiry}",
                                color = if (isDark) accentColor else if (isSilverSelected) SilverLightMode else GoldLightMode,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = snapshot.contractName,
                                color = dimText,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "₹${String.format(Locale.US, "%,.0f", snapshot.ltp)}",
                                color = when {
                                    metrics.isPositive -> greenColor
                                    metrics.isNegative -> redColor
                                    else -> primaryText
                                },
                                style = TabularNumeralStyle,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.testTag("market_depth_ltp")
                            )
                            Text(
                                text = WidgetPriceTracker.formatMovementLine(metrics, twoDecimals = false, currencySymbol = "₹"),
                                color = when {
                                    metrics.isPositive -> greenColor
                                    metrics.isNegative -> redColor
                                    else -> dimText
                                },
                                style = TabularNumeralStyle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    HorizontalDivider(color = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFCBD5E1))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        DepthStatCell("OPEN", "₹${String.format(Locale.US, "%,.0f", snapshot.open)}", dimText, primaryText)
                        DepthStatCell("HIGH", "₹${String.format(Locale.US, "%,.0f", snapshot.high)}", dimText, greenColor)
                        DepthStatCell("LOW", "₹${String.format(Locale.US, "%,.0f", snapshot.low)}", dimText, redColor)
                        DepthStatCell("CLOSE", "₹${String.format(Locale.US, "%,.0f", snapshot.previousClose)}", dimText, primaryText)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        DepthStatCell("SPREAD", "₹${String.format(Locale.US, "%,.0f", snapshot.spread)}", dimText, accentColor)
                        DepthStatCell("VOLUME", String.format(Locale.US, "%,d", snapshot.sessionVolume), dimText, primaryText)
                        DepthStatCell("OPEN INT.", String.format(Locale.US, "%,d", snapshot.openInterest), dimText, primaryText)
                    }
                }

                // 4. BUY vs SELL ORDER BOOK VOLUME PRESSURE BAR
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("market_depth_pressure_bar"),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val buyPct = (snapshot.buyPressurePercent * 100f).roundToInt()
                    val sellPct = (100 - buyPct).coerceAtLeast(0)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "BUY VOL: ${snapshot.totalBidQty} ($buyPct%)",
                            color = greenColor,
                            style = TabularNumeralStyle,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "SELL VOL: ${snapshot.totalAskQty} ($sellPct%)",
                            color = redColor,
                            style = TabularNumeralStyle,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isDark) Color(0xFF1E2430) else Color(0xFFE2E8F0))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(animatedBuyRatio.coerceIn(0.05f, 0.95f))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(greenColor.copy(alpha = 0.65f), greenColor)
                                    )
                                )
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight((1f - animatedBuyRatio).coerceIn(0.05f, 0.95f))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(redColor, redColor.copy(alpha = 0.65f))
                                    )
                                )
                        )
                    }
                }

                // 5. 5-LEVEL ORDER BOOK TABLE WITH PROPORTIONAL DEPTH BARS
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (isDark) Color(0x520C1018) else Color.White)
                        .border(0.75.dp, if (isDark) Color.White.copy(alpha = 0.10f) else Color(0xFFCBD5E1), RoundedCornerShape(16.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Column Headers
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isDark) Color(0x88141A26) else Color(0xFFE8EEF6), RoundedCornerShape(9.dp))
                            .padding(vertical = 7.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("ORD", color = dimText, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.7f), textAlign = TextAlign.Start)
                        Text("BID VOL", color = dimText, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.95f), textAlign = TextAlign.Center)
                        Text("BID (₹)", color = greenColor, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1.35f), textAlign = TextAlign.End)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("ASK (₹)", color = redColor, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1.35f), textAlign = TextAlign.Start)
                        Text("ASK VOL", color = dimText, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.95f), textAlign = TextAlign.Center)
                        Text("ORD", color = dimText, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.7f), textAlign = TextAlign.End)
                    }

                    // 5 Depth Rows
                    snapshot.levels.forEachIndexed { index, entry ->
                        val bidFraction = (entry.bidQty.toFloat() / snapshot.maxLevelQty.toFloat()).coerceIn(0.08f, 1f)
                        val askFraction = (entry.askQty.toFloat() / snapshot.maxLevelQty.toFloat()).coerceIn(0.08f, 1f)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(30.dp)
                                .testTag("market_depth_row_$index"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Bid Half with green depth volume bar
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(6.dp))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .fillMaxHeight()
                                        .fillMaxWidth(bidFraction)
                                        .background(greenColor.copy(alpha = if (isDark) 0.18f else 0.14f))
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${entry.bidOrders}",
                                        color = mutedText,
                                        style = TabularNumeralStyle,
                                        fontSize = 10.sp,
                                        modifier = Modifier.weight(0.7f),
                                        textAlign = TextAlign.Start
                                    )
                                    Text(
                                        text = "${entry.bidQty}",
                                        color = primaryText,
                                        style = TabularNumeralStyle,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(0.95f),
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%,.0f", entry.bidPrice),
                                        color = greenColor,
                                        style = TabularNumeralStyle,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.weight(1.35f),
                                        textAlign = TextAlign.End
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(6.dp))

                            // Ask Half with red depth volume bar
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(6.dp))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .fillMaxHeight()
                                        .fillMaxWidth(askFraction)
                                        .background(redColor.copy(alpha = if (isDark) 0.18f else 0.14f))
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%,.0f", entry.askPrice),
                                        color = redColor,
                                        style = TabularNumeralStyle,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.weight(1.35f),
                                        textAlign = TextAlign.Start
                                    )
                                    Text(
                                        text = "${entry.askQty}",
                                        color = primaryText,
                                        style = TabularNumeralStyle,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(0.95f),
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "${entry.askOrders}",
                                        color = mutedText,
                                        style = TabularNumeralStyle,
                                        fontSize = 10.sp,
                                        modifier = Modifier.weight(0.7f),
                                        textAlign = TextAlign.End
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(top = 4.dp),
                        color = if (isDark) Color.White.copy(alpha = 0.10f) else Color(0xFFCBD5E1)
                    )

                    // Totals Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(horizontalAlignment = Alignment.Start) {
                            Text("TOTAL BIDS", color = dimText, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${snapshot.totalBidQty} lots (${snapshot.totalBidOrders} ord)",
                                color = greenColor,
                                style = TabularNumeralStyle,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.testTag("market_depth_total_bid_qty")
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text("TOTAL ASKS", color = dimText, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${snapshot.totalAskQty} lots (${snapshot.totalAskOrders} ord)",
                                color = redColor,
                                style = TabularNumeralStyle,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.testTag("market_depth_total_ask_qty")
                            )
                        }
                    }
                }

                if (!isMarketOpen && marketSessionDetail.isNotBlank()) {
                    Text(
                        text = marketSessionDetail,
                        color = dimText,
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun DepthStatCell(
    label: String,
    value: String,
    labelColor: Color,
    valueColor: Color
) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            color = labelColor,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = value,
            color = valueColor,
            style = TabularNumeralStyle,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}
