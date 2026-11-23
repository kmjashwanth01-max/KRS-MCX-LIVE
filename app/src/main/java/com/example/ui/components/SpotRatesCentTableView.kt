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
        BullionYellow.copy(alpha = 0.65f)
    } else {
        Color(0xFFD97706)
    }
    val headerBgColor = if (isDark) {
        BullionYellow
    } else {
        Color(0xFFFACC15)
    }
    val headerTextColor = Color(0xFF111827)
    val bodyBgColor = if (isDark) {
        TitaniumDarkSurface
    } else {
        Color(0xFFE5E7EB)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .border(1.5.dp, tableBorderColor, RoundedCornerShape(8.dp))
            .background(bodyBgColor)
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
                letterSpacing = 0.5.sp,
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
                .height(1.dp)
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
            isLiveSession = isMarketOpen
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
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
            isLiveSession = isMarketOpen
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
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
            isLiveSession = isMarketOpen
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
    isLiveSession: Boolean
) {
    val isDark = LocalIsDarkTheme.current
    val bidVal = contract?.bidPrice ?: defaultBid
    val askVal = contract?.askPrice ?: defaultAsk
    val highVal = contract?.high ?: defaultHigh
    val lowVal = contract?.low ?: defaultLow

    val infiniteTransition = rememberInfiniteTransition(label = "spotRowPulse")
    val animatedAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )
    val dotAlpha = if (isLiveSession) animatedAlpha else 0.9f

    val bidIsUp = (contract?.bidTickDirection ?: PriceTickDirection.UP) != PriceTickDirection.DOWN
    val bidLightColor = if (bidIsUp) (if (isDark) MarketGreen else MarketGreenDark) else (if (isDark) MarketRed else MarketRedDark)
    val bidArrow = if (bidIsUp) "▲" else "▼"

    val askIsUp = (contract?.askTickDirection ?: PriceTickDirection.UP) != PriceTickDirection.DOWN
    val askLightColor = if (askIsUp) (if (isDark) MarketGreen else MarketGreenDark) else (if (isDark) MarketRed else MarketRedDark)
    val askArrow = if (askIsUp) "▲" else "▼"

    val bidBgColor by animateColorAsState(
        targetValue = when (contract?.bidTickDirection) {
            PriceTickDirection.UP -> if (isDark) MarketGreen.copy(alpha = 0.28f) else Color(0xFFDCFCE7)
            PriceTickDirection.DOWN -> if (isDark) MarketRed.copy(alpha = 0.28f) else Color(0xFFFEE2E2)
            else -> if (isDark) MarketGreen.copy(alpha = 0.22f) else Color(0xFFDCFCE7)
        },
        animationSpec = tween(350),
        label = "spotBidFlash"
    )

    val askBgColor by animateColorAsState(
        targetValue = when (contract?.askTickDirection) {
            PriceTickDirection.UP -> if (isDark) MarketGreen.copy(alpha = 0.28f) else Color(0xFFDCFCE7)
            PriceTickDirection.DOWN -> if (isDark) MarketRed.copy(alpha = 0.28f) else Color(0xFFFEE2E2)
            else -> if (isDark) MarketGreen.copy(alpha = 0.22f) else Color(0xFFDCFCE7)
        },
        animationSpec = tween(350),
        label = "spotAskFlash"
    )

    val primaryTextColor = if (isDark) Color.White else Color(0xFF0F172A)
    val labelColor = if (isDark) BullionYellow else Color(0xFFB45309)
    val symbolColor = if (isDark) TextDimTertiary else Color(0xFF4B5563)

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
        }

        // BID box with dynamic Green/Red price tick color
        Box(
            modifier = Modifier
                .weight(1.1f)
                .clip(RoundedCornerShape(6.dp))
                .background(bidBgColor)
                .border(
                    1.dp,
                    bidLightColor.copy(alpha = 0.65f),
                    RoundedCornerShape(6.dp)
                )
                .padding(vertical = 5.dp, horizontal = 2.dp),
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
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        // ASK box with dynamic Green/Red price tick color
        Box(
            modifier = Modifier
                .weight(1.1f)
                .clip(RoundedCornerShape(6.dp))
                .background(askBgColor)
                .border(
                    1.dp,
                    askLightColor.copy(alpha = 0.65f),
                    RoundedCornerShape(6.dp)
                )
                .padding(vertical = 5.dp, horizontal = 2.dp),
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
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "L : ${String.format("%.2f", lowVal)}",
                color = primaryTextColor,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
