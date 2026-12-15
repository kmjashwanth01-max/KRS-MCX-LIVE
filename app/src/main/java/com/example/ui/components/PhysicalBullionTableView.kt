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
 * Separate Table 1: Physical Bullion Spot Rates
 * Features Yellow Header (PHYSICAL BULLION | BUY | SELL | H|L) on Grey surface,
 * always displaying the latest / last-updated Gold 999 (10g) and Silver 1kg prices
 * including after 12:00 AM IST and during market closures without showing "Market Closed".
 */
@Composable
fun PhysicalBullionTableView(
    physicalGold: CommodityContract?,
    physicalSilver: CommodityContract?,
    isPhysicalBullionOpen: Boolean = true,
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
            .testTag("physical_bullion_table_view")
    ) {
        // Table Header Row (Always Yellow with BUY | SELL | H|L)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerBgColor)
                .padding(vertical = 10.dp, horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "PHYSICAL BULLION",
                color = headerTextColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.4.sp,
                modifier = Modifier.weight(1.3f)
            )
            Text(
                text = "BUY",
                color = headerTextColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1.1f)
            )
            Text(
                text = "SELL",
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

        // Row 1: GOLD 999 (Always shows latest / last-updated rate)
        PhysicalBullionRowItem(
            name = "GOLD 999 (₹)",
            unitLabel = "10g RTGS",
            contract = physicalGold,
            isLiveSession = isPhysicalBullionOpen,
            nameColor = if (isDark) GoldPrimary else GoldLightMode
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.75.dp)
                .background(tableBorderColor)
        )

        // Row 2: SILVER 1KG (Always shows latest / last-updated rate)
        PhysicalBullionRowItem(
            name = "SILVER 1KG (₹)",
            unitLabel = "1kg Bar",
            contract = physicalSilver,
            isLiveSession = isPhysicalBullionOpen,
            nameColor = if (isDark) SilverPrimary else SilverLightMode
        )
    }
}

@Composable
private fun PhysicalBullionRowItem(
    name: String,
    unitLabel: String,
    contract: CommodityContract?,
    isLiveSession: Boolean,
    nameColor: Color
) {
    val isDark = LocalIsDarkTheme.current
    val buyPrice = contract?.bidPrice ?: contract?.ltp ?: 0.0
    val sellPrice = contract?.askPrice ?: buyPrice
    val highPrice = contract?.high ?: buyPrice
    val lowPrice = contract?.low ?: buyPrice

    val dotAlpha = if (isLiveSession) 0.95f else 0.78f

    val primaryTextColor = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary
    val subTextColor = if (isDark) TextDimTertiary else TitaniumLightTextSecondary

    val effectiveBuyDir = WidgetPriceTracker.resolveDisplayDirection(
        tickDir = contract?.bidTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED }
            ?: contract?.lastTickDirection,
        currentPrice = buyPrice,
        previousClosePrice = contract?.previousClose ?: 0.0,
        openPrice = contract?.open ?: 0.0
    )
    val effectiveSellDir = WidgetPriceTracker.resolveDisplayDirection(
        tickDir = contract?.askTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED }
            ?: contract?.lastTickDirection,
        currentPrice = sellPrice,
        previousClosePrice = contract?.previousClose ?: 0.0,
        openPrice = contract?.open ?: 0.0
    )

    val buyLightColor = if (effectiveBuyDir == PriceTickDirection.DOWN) {
        if (isDark) MarketRed else MarketRedDark
    } else {
        if (isDark) MarketGreen else MarketGreenDark
    }

    val sellLightColor = if (effectiveSellDir == PriceTickDirection.DOWN) {
        if (isDark) MarketRed else MarketRedDark
    } else {
        if (isDark) MarketGreen else MarketGreenDark
    }

    val buyBgColor by animateColorAsState(
        targetValue = if (effectiveBuyDir == PriceTickDirection.DOWN) {
            if (isDark) MarketRed.copy(alpha = 0.22f) else Color(0xFFFEE2E2)
        } else {
            if (isDark) MarketGreen.copy(alpha = 0.22f) else Color(0xFFDCFCE7)
        },
        animationSpec = tween(400),
        label = "buyFlash"
    )

    val sellBgColor by animateColorAsState(
        targetValue = if (effectiveSellDir == PriceTickDirection.DOWN) {
            if (isDark) MarketRed.copy(alpha = 0.22f) else Color(0xFFFEE2E2)
        } else {
            if (isDark) MarketGreen.copy(alpha = 0.22f) else Color(0xFFDCFCE7)
        },
        animationSpec = tween(400),
        label = "sellFlash"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1.3f)) {
            Text(
                text = name,
                color = nameColor,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.2.sp
            )
            Text(
                text = unitLabel,
                color = subTextColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium
            )
            val openVal = contract?.open?.takeIf { it > 0.0 } ?: contract?.previousClose?.takeIf { it > 0.0 } ?: buyPrice
            val prevCloseVal = contract?.previousClose?.takeIf { it > 0.0 } ?: openVal
            val metrics = WidgetPriceTracker.computePriceChange(buyPrice, prevCloseVal)
            val moveColor = when {
                metrics.isPositive -> if (isDark) MarketGreen else MarketGreenDark
                metrics.isNegative -> if (isDark) MarketRed else MarketRedDark
                else -> subTextColor
            }
            Text(
                text = WidgetPriceTracker.formatMovementLine(metrics, twoDecimals = false, currencySymbol = "₹"),
                color = moveColor,
                style = TabularNumeralStyle,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Open: ₹${String.format(java.util.Locale.US, "%,.0f", openVal)}",
                color = subTextColor,
                style = TabularNumeralStyle,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Close: ₹${String.format(java.util.Locale.US, "%,.0f", prevCloseVal)}",
                color = subTextColor,
                style = TabularNumeralStyle,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        val buyBorderBrush = remember(isDark, buyLightColor) {
            liquidGlassBorderBrush(isDarkMode = isDark, accentTint = buyLightColor)
        }
        val sellBorderBrush = remember(isDark, sellLightColor) {
            liquidGlassBorderBrush(isDarkMode = isDark, accentTint = sellLightColor)
        }

        // BUY Glass Pill with dynamic Green/Red price tick color
        Box(
            modifier = Modifier
                .weight(1.1f)
                .clip(RoundedCornerShape(12.dp))
                .background(buyBgColor)
                .border(
                    0.85.dp,
                    buyBorderBrush,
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
                        .background(buyLightColor.copy(alpha = dotAlpha))
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = String.format("%,.0f", buyPrice),
                    color = buyLightColor,
                    style = TabularNumeralStyle,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        // SELL Glass Pill with dynamic Green/Red price tick color
        Box(
            modifier = Modifier
                .weight(1.1f)
                .clip(RoundedCornerShape(12.dp))
                .background(sellBgColor)
                .border(
                    0.85.dp,
                    sellBorderBrush,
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
                        .background(sellLightColor.copy(alpha = dotAlpha))
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = String.format("%,.0f", sellPrice),
                    color = sellLightColor,
                    style = TabularNumeralStyle,
                    fontSize = 15.5.sp,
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
                text = "H : ${String.format("%,.0f", highPrice)}",
                color = primaryTextColor,
                style = TabularNumeralStyle,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "L : ${String.format("%,.0f", lowPrice)}",
                color = primaryTextColor,
                style = TabularNumeralStyle,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
