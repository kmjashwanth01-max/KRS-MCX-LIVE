package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.Icon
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
 * Separate Table 2: MCX Futures (DESC | BUY | SELL | H|L)
 * Features Yellow Header bar on Grey surface, always displaying the latest / last-updated
 * GOLDMCX and SILVERMCX BUY/SELL & H|L rates even when the market is closed or after 12:00 AM IST.
 * Tapping either contract row or the Market Depth action opens the full MCX Order Book Modal.
 */
@Composable
fun McxFuturesTableView(
    mcxGold: CommodityContract?,
    mcxSilver: CommodityContract?,
    isMarketOpen: Boolean = true,
    marketSessionDetail: String = "",
    liveIstClock: String = "",
    onOpenMarketDepth: ((String) -> Unit)? = null,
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
            .testTag("mcx_futures_table_view")
    ) {
        // Table Header (Always Yellow with DESC | BUY | SELL | H|L)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerBgColor)
                .padding(vertical = 10.dp, horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "DESC",
                color = headerTextColor,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Start,
                letterSpacing = 0.4.sp,
                modifier = Modifier.weight(1.3f)
            )
            Text(
                text = "BUY",
                color = headerTextColor,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                letterSpacing = 0.4.sp,
                modifier = Modifier.weight(1.1f)
            )
            Text(
                text = "SELL",
                color = headerTextColor,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                letterSpacing = 0.4.sp,
                modifier = Modifier.weight(1.1f)
            )
            Text(
                text = "H|L",
                color = headerTextColor,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.End,
                letterSpacing = 0.4.sp,
                modifier = Modifier.weight(0.9f)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.75.dp)
                .background(tableBorderColor)
        )

        // Row 1: GOLDMCX (₹) (Always shows latest / last-updated rate; tap for Market Depth)
        McxFuturesRowItem(
            desc = "GOLDMCX (₹)",
            contract = mcxGold,
            isLiveSession = isMarketOpen,
            nameColor = if (isDark) GoldPrimary else GoldLightMode,
            onClick = if (onOpenMarketDepth != null) {
                { onOpenMarketDepth("mcx_gold") }
            } else null,
            rowTag = "mcx_row_gold_depth"
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.75.dp)
                .background(tableBorderColor)
        )

        // Row 2: SILVERMCX (₹) (Always shows latest / last-updated rate; tap for Market Depth)
        McxFuturesRowItem(
            desc = "SILVERMCX (₹)",
            contract = mcxSilver,
            isLiveSession = isMarketOpen,
            nameColor = if (isDark) SilverPrimary else SilverLightMode,
            onClick = if (onOpenMarketDepth != null) {
                { onOpenMarketDepth("mcx_silver") }
            } else null,
            rowTag = "mcx_row_silver_depth"
        )

        if (onOpenMarketDepth != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.75.dp)
                    .background(tableBorderColor)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenMarketDepth("mcx_gold") }
                    .padding(horizontal = 12.dp, vertical = 9.dp)
                    .testTag("btn_mcx_table_market_depth"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.BarChart,
                        contentDescription = "Open MCX Market Depth",
                        tint = if (isDark) GoldPrimary else Color(0xFFB45309),
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "View MCX Gold & Silver Market Depth (Order Book)",
                        color = if (isDark) GoldLight else Color(0xFF78350F),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "5-Depth >",
                    color = if (isDark) GoldPrimary else Color(0xFFB45309),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

@Composable
private fun McxFuturesRowItem(
    desc: String,
    contract: CommodityContract?,
    isLiveSession: Boolean,
    nameColor: Color,
    onClick: (() -> Unit)? = null,
    rowTag: String = ""
) {
    val isDark = LocalIsDarkTheme.current
    val isSilverRow = desc.contains("SILVER", ignoreCase = true)
    val buyPrice = contract?.bidPrice ?: if (isSilverRow) 148900.0 else 121800.0
    val sellPrice = contract?.askPrice ?: if (isSilverRow) 148911.0 else 121950.0
    val highPrice = contract?.high?.takeIf { it > 0.0 } ?: buyPrice
    val lowPrice = contract?.low?.takeIf { it > 0.0 } ?: buyPrice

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
        label = "mcxBuyFlash"
    )

    val sellBgColor by animateColorAsState(
        targetValue = if (effectiveSellDir == PriceTickDirection.DOWN) {
            if (isDark) MarketRed.copy(alpha = 0.22f) else Color(0xFFFEE2E2)
        } else {
            if (isDark) MarketGreen.copy(alpha = 0.22f) else Color(0xFFDCFCE7)
        },
        animationSpec = tween(400),
        label = "mcxSellFlash"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .then(if (rowTag.isNotBlank()) Modifier.testTag(rowTag) else Modifier)
            .padding(vertical = 14.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // DESC Column
        Column(modifier = Modifier.weight(1.3f)) {
            Text(
                text = desc,
                color = nameColor,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.2.sp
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

        // BUY Column with optical Liquid Glass pill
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
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("mcx_buy_${contract?.id ?: (if (isSilverRow) "mcx_silver" else "mcx_gold")}")
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        // SELL Column with optical Liquid Glass pill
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
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("mcx_sell_${contract?.id ?: (if (isSilverRow) "mcx_silver" else "mcx_gold")}")
                )
            }
        }

        // H|L Column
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
            Spacer(modifier = Modifier.height(3.dp))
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
