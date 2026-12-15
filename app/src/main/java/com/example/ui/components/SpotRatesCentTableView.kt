package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CommodityContract
import com.example.model.PriceTickDirection
import com.example.ui.theme.*
import com.example.widget.WidgetPriceTracker
import androidx.compose.ui.text.style.TextOverflow

/**
 * Separate Table 3: International Spot Rates & Currency
 * Features Yellow Header (SPOT CENT (1s) | BID | ASK | H|L) on Grey surface,
 * always displaying the latest / last-updated Gold Cent ($), Silver Cent ($), and USD/INR rates
 * even when the market is closed or after 12:00 AM IST.
 */
@Composable
fun SpotRatesCentTableView(
    spotGold: CommodityContract?,
    spotSilver: CommodityContract?,
    spotInr: CommodityContract?,
    isMarketOpen: Boolean = true,
    marketSessionDetail: String = "",
    liveIstClock: String = "",
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val tableBorderColor = if (isDark) {
        BullionYellow.copy(alpha = 0.28f)
    } else {
        Color(0xFFD97706).copy(alpha = 0.35f)
    }
    val headerBgColor = BullionYellow
    val headerTextColor = Color(0xFF0B0F17)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassSurface(
                shape = RoundedCornerShape(20.dp),
                isDarkMode = isDark,
                accentTint = BullionYellow,
                elevated = true,
                borderWidth = 0.9.dp
            )
            .testTag("spot_rates_cent_table_view")
    ) {
        // Table Header (Always Yellow with SPOT CENT (1s) | BID | ASK | H|L)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerBgColor)
                .padding(vertical = 10.dp, horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SPOT CENT (1s)",
                color = headerTextColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.4.sp,
                modifier = Modifier.weight(1.3f)
            )
            Text(
                text = "BID",
                color = headerTextColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1.1f)
            )
            Text(
                text = "ASK",
                color = headerTextColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1.1f)
            )
            Text(
                text = "H|L",
                color = headerTextColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(0.9f)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.75.dp)
                .background(tableBorderColor)
        )

        // Row 1: GOLD CENT ($) (Always shows latest / last-updated rate)
        SpotRateCentRowItem(
            name = "GOLD CENT ($)",
            symbol = "XAU/USD • 1s",
            contract = spotGold,
            defaultBid = 3537.83,
            defaultAsk = 3539.30,
            defaultHigh = 3636.73,
            defaultLow = 3502.00,
            isDollar = true,
            isLiveSession = isMarketOpen,
            isSilverAccent = false
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.75.dp)
                .background(tableBorderColor)
        )

        // Row 2: SILVER CENT ($) (Always shows latest / last-updated rate)
        SpotRateCentRowItem(
            name = "SILVER CENT ($)",
            symbol = "XAG/USD • 1s",
            contract = spotSilver,
            defaultBid = 41.22,
            defaultAsk = 41.24,
            defaultHigh = 43.23,
            defaultLow = 40.76,
            isDollar = true,
            isLiveSession = isMarketOpen,
            isSilverAccent = true
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.75.dp)
                .background(tableBorderColor)
        )

        // Row 3: INR(₹) (Always shows latest / last-updated rate)
        SpotRateCentRowItem(
            name = "INR(₹)",
            symbol = "USD/INR • 1s",
            contract = spotInr,
            defaultBid = 92.66,
            defaultAsk = 92.71,
            defaultHigh = 93.39,
            defaultLow = 92.52,
            isDollar = false,
            isLiveSession = isMarketOpen,
            isSilverAccent = false
        )
    }
}

@Composable
private fun SpotRateCentRowItem(
    name: String,
    symbol: String,
    contract: CommodityContract?,
    defaultBid: Double,
    defaultAsk: Double,
    defaultHigh: Double,
    defaultLow: Double,
    isDollar: Boolean,
    isLiveSession: Boolean,
    isSilverAccent: Boolean = false
) {
    val isDark = LocalIsDarkTheme.current
    val bidVal = contract?.bidPrice ?: defaultBid
    val askVal = contract?.askPrice ?: defaultAsk
    val rawHigh = contract?.high?.takeIf { it > 0.0 } ?: defaultHigh
    val rawLow = contract?.low?.takeIf { it > 0.0 } ?: defaultLow
    val highVal = maxOf(rawHigh, bidVal, askVal)
    val lowVal = minOf(rawLow, bidVal, askVal)

    val dotAlpha = if (isLiveSession || (contract?.ltp ?: 0.0) > 0.0) 0.95f else 0.78f

    val primaryTextColor = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary
    val labelColor = when {
        isSilverAccent && isDark -> SilverPrimary
        isSilverAccent && !isDark -> SilverLightMode
        isDark -> GoldPrimary
        else -> GoldLightMode
    }
    val symbolColor = if (isDark) TextDimTertiary else TitaniumLightTextSecondary
    val openRate = contract?.open?.takeIf { it > 0.0 }
        ?: contract?.previousClose?.takeIf { it > 0.0 }
        ?: bidVal
    val prevCloseRate = contract?.previousClose?.takeIf { it > 0.0 } ?: openRate

    val effectiveBidDir = WidgetPriceTracker.resolveDisplayDirection(
        tickDir = contract?.bidTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED }
            ?: contract?.lastTickDirection,
        currentPrice = bidVal,
        previousClosePrice = prevCloseRate,
        openPrice = openRate
    )
    val effectiveAskDir = WidgetPriceTracker.resolveDisplayDirection(
        tickDir = contract?.askTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED }
            ?: contract?.lastTickDirection,
        currentPrice = askVal,
        previousClosePrice = prevCloseRate,
        openPrice = openRate
    )

    val bidLightColor = if (effectiveBidDir == PriceTickDirection.DOWN) {
        if (isDark) MarketRed else MarketRedDark
    } else {
        if (isDark) MarketGreen else MarketGreenDark
    }
    val bidArrow = if (effectiveBidDir == PriceTickDirection.DOWN) "▼" else "▲"

    val askLightColor = if (effectiveAskDir == PriceTickDirection.DOWN) {
        if (isDark) MarketRed else MarketRedDark
    } else {
        if (isDark) MarketGreen else MarketGreenDark
    }
    val askArrow = if (effectiveAskDir == PriceTickDirection.DOWN) "▼" else "▲"

    val bidBgColor by animateColorAsState(
        targetValue = if (effectiveBidDir == PriceTickDirection.DOWN) {
            if (isDark) MarketRed.copy(alpha = 0.22f) else Color(0xFFFEE2E2)
        } else {
            if (isDark) MarketGreen.copy(alpha = 0.22f) else Color(0xFFDCFCE7)
        },
        animationSpec = tween(350),
        label = "spotBidFlash"
    )

    val askBgColor by animateColorAsState(
        targetValue = if (effectiveAskDir == PriceTickDirection.DOWN) {
            if (isDark) MarketRed.copy(alpha = 0.22f) else Color(0xFFFEE2E2)
        } else {
            if (isDark) MarketGreen.copy(alpha = 0.22f) else Color(0xFFDCFCE7)
        },
        animationSpec = tween(350),
        label = "spotAskFlash"
    )

    val openPrefix = if (isDollar) "$" else "₹"
    val openText = "Open: $openPrefix${String.format(java.util.Locale.US, "%,.2f", openRate)}"
    val closeText = "Close: $openPrefix${String.format(java.util.Locale.US, "%,.2f", prevCloseRate)}"
    val metrics = WidgetPriceTracker.computePriceChange(bidVal, prevCloseRate)
    val moveColor = when {
        metrics.isPositive -> if (isDark) MarketGreen else MarketGreenDark
        metrics.isNegative -> if (isDark) MarketRed else MarketRedDark
        else -> symbolColor
    }
    val openLabelColor = symbolColor

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1.3f)) {
            Text(
                text = name,
                color = labelColor,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = symbol,
                color = symbolColor,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = WidgetPriceTracker.formatMovementLine(metrics, twoDecimals = true, currencySymbol = openPrefix),
                color = moveColor,
                style = TabularNumeralStyle,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = openText,
                color = openLabelColor,
                style = TabularNumeralStyle,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = closeText,
                color = openLabelColor,
                style = TabularNumeralStyle,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        val bidBorderBrush = remember(isDark, bidLightColor) {
            liquidGlassBorderBrush(isDarkMode = isDark, accentTint = bidLightColor)
        }
        val askBorderBrush = remember(isDark, askLightColor) {
            liquidGlassBorderBrush(isDarkMode = isDark, accentTint = askLightColor)
        }

        // BID Glass Pill
        Box(
            modifier = Modifier
                .weight(1.1f)
                .clip(RoundedCornerShape(12.dp))
                .background(bidBgColor)
                .border(
                    0.85.dp,
                    bidBorderBrush,
                    RoundedCornerShape(12.dp)
                )
                .padding(vertical = 6.dp, horizontal = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(bidLightColor.copy(alpha = dotAlpha))
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = "${if (isDollar) "$" else "₹"}${String.format("%.2f", bidVal)} $bidArrow",
                    color = bidLightColor,
                    style = TabularNumeralStyle,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        // ASK Glass Pill
        Box(
            modifier = Modifier
                .weight(1.1f)
                .clip(RoundedCornerShape(12.dp))
                .background(askBgColor)
                .border(
                    0.85.dp,
                    askBorderBrush,
                    RoundedCornerShape(12.dp)
                )
                .padding(vertical = 6.dp, horizontal = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(askLightColor.copy(alpha = dotAlpha))
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = "${if (isDollar) "$" else "₹"}${String.format("%.2f", askVal)} $askArrow",
                    color = askLightColor,
                    style = TabularNumeralStyle,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
            }
        }

        Column(
            modifier = Modifier.weight(0.9f),
            horizontalAlignment = Alignment.End
        ) {
            Text(
                text = "H : ${String.format("%.2f", highVal)}",
                color = primaryTextColor,
                style = TabularNumeralStyle,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "L : ${String.format("%.2f", lowVal)}",
                color = primaryTextColor,
                style = TabularNumeralStyle,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
