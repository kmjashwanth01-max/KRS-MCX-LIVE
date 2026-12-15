package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CommodityContract
import com.example.model.ContractUnit
import com.example.model.PricePoint
import com.example.model.PriceTickDirection
import com.example.ui.theme.*
import com.example.widget.WidgetPriceTracker
import java.util.Locale

private val CHART_RANGES = listOf("1s LIVE", "1D", "1W", "1M", "1Y", "5Y")

@Composable
fun LiveTickChart(
    contract: CommodityContract?,
    selectedRange: String,
    onSelectRange: (String) -> Unit,
    isMarketOpen: Boolean = true,
    marketSessionDetail: String = "",
    historyPoints: List<PricePoint> = emptyList(),
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val ranges = CHART_RANGES
    val isTwoDec = contract?.unit == ContractUnit.TROY_OUNCE || contract?.unit == ContractUnit.CURRENCY
    val currencySym = if (contract?.unit == ContractUnit.TROY_OUNCE) "$" else "₹"
    val latestLtp = contract?.ltp?.takeIf { it > 0.0 } ?: historyPoints.lastOrNull()?.price ?: 0.0
    val openVal = contract?.open?.takeIf { it > 0.0 } ?: contract?.previousClose?.takeIf { it > 0.0 } ?: latestLtp
    val closeVal = contract?.previousClose?.takeIf { it > 0.0 } ?: openVal
    val metrics = WidgetPriceTracker.computePriceChange(latestLtp, closeVal)
    val displayDir = WidgetPriceTracker.resolveDisplayDirection(
        tickDir = contract?.bidTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED } ?: contract?.lastTickDirection,
        currentPrice = latestLtp,
        previousClosePrice = closeVal,
        openPrice = openVal
    )
    val headerPriceColor = if (displayDir == PriceTickDirection.DOWN) {
        if (isDark) MarketRed else MarketRedDark
    } else {
        if (isDark) MarketGreen else MarketGreenDark
    }
    val headerMoveColor = when {
        metrics.isPositive -> if (isDark) MarketGreen else MarketGreenDark
        metrics.isNegative -> if (isDark) MarketRed else MarketRedDark
        else -> if (isDark) TextDimTertiary else TitaniumLightTextSecondary
    }
    fun fmtVal(v: Double): String = if (isTwoDec) {
        "$currencySym${String.format(Locale.US, "%,.2f", v)}"
    } else {
        "$currencySym${String.format(Locale.US, "%,.0f", v)}"
    }

    LiquidGlassCard(
        shape = RoundedCornerShape(20.dp),
        isDarkMode = isDark,
        accentTint = if (isMarketOpen) GoldPrimary else MarketRed,
        elevated = true,
        borderWidth = 0.9.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("live_tick_chart_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${contract?.symbol ?: "MCX GOLD"} Intraday Chart",
                        color = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isMarketOpen) {
                            "1-Second Real-Time Price Movement"
                        } else {
                            "Last Session Curve • ${marketSessionDetail.ifBlank { "Closed at 12:00 AM IST" }}"
                        },
                        color = if (isMarketOpen) {
                            if (isDark) TextDimTertiary else TitaniumLightTextSecondary
                        } else {
                            Color(0xFFFF8A96)
                        },
                        fontSize = 10.sp
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isMarketOpen) MarketGreenGlow else Color(0x4D7F1D1D)
                ) {
                    Text(
                        text = if (isMarketOpen) "• 1s STREAM" else "🔴 CLOSED",
                        color = if (isMarketOpen) {
                            if (isDark) MarketGreen else MarketGreenDark
                        } else {
                            Color(0xFFFF8A96)
                        },
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            if (latestLtp > 0.0) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = fmtVal(latestLtp),
                            color = headerPriceColor,
                            style = TabularNumeralStyle,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = WidgetPriceTracker.formatMovementLine(metrics, twoDecimals = isTwoDec, currencySymbol = currencySym),
                            color = headerMoveColor,
                            style = TabularNumeralStyle,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "Open: ${fmtVal(openVal)} • Close: ${fmtVal(closeVal)}",
                        color = if (isDark) TextDimTertiary else TitaniumLightTextSecondary,
                        style = TabularNumeralStyle,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Chart Canvas (Always Open 24/7, including during market closure)
            val chartBorderBrush = remember(isDark) { liquidGlassBorderBrush(isDarkMode = isDark) }
            val currentHistory by rememberUpdatedState(historyPoints)
            val currentContract by rememberUpdatedState(contract)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(130.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isDark) Color(0xB8040507) else Color(0xE6F7FAFF))
                    .border(0.75.dp, chartBorderBrush, RoundedCornerShape(14.dp))
                    .padding(8.dp)
                    .testTag("live_tick_chart_canvas")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val w = size.width
                            val h = size.height
                            val pts = currentHistory
                            val ctr = currentContract
                            val gridColor = Color(0xFF1E222D)
                            val y25 = h * 0.25f
                            val y50 = h * 0.5f
                            val y75 = h * 0.75f

                            if (pts.size >= 2) {
                                var minPrice = Double.MAX_VALUE
                                var maxPrice = -Double.MAX_VALUE
                                for (pt in pts) {
                                    if (pt.price < minPrice) minPrice = pt.price
                                    if (pt.price > maxPrice) maxPrice = pt.price
                                }
                                val firstPrice = pts.first().price
                                val lastPrice = ctr?.ltp?.takeIf { it > 0.0 } ?: pts.last().price
                                val spread = (maxPrice - minPrice).takeIf { it > 0.0001 } ?: 0.0
                                val padTop = h * 0.12f
                                val usableH = (h * 0.76f).coerceAtLeast(1f)

                                val resolvedTrend = WidgetPriceTracker.resolveDisplayDirection(
                                    tickDir = ctr?.bidTickDirection?.takeIf { it != PriceTickDirection.UNCHANGED }
                                        ?: ctr?.lastTickDirection,
                                    currentPrice = lastPrice,
                                    previousClosePrice = ctr?.previousClose ?: firstPrice,
                                    openPrice = ctr?.open ?: firstPrice
                                )
                                val trendColor = if (resolvedTrend == PriceTickDirection.DOWN) MarketRed else MarketGreen

                                val stepX = w / (pts.size - 1).coerceAtLeast(1)
                                val linePath = Path()
                                val fillPath = Path()
                                var lastPt = Offset(0f, y50)

                                pts.forEachIndexed { index, ptData ->
                                    val x = index * stepX
                                    val y = if (spread > 0.0) {
                                        val ratio = ((ptData.price - minPrice) / spread).toFloat().coerceIn(0f, 1f)
                                        padTop + usableH * (1f - ratio)
                                    } else {
                                        y50
                                    }
                                    val pt = Offset(x, y)
                                    if (index == 0) {
                                        linePath.moveTo(pt.x, pt.y)
                                    } else {
                                        linePath.lineTo(pt.x, pt.y)
                                    }
                                    lastPt = pt
                                }

                                fillPath.addPath(linePath)
                                fillPath.lineTo(lastPt.x, h)
                                fillPath.lineTo(0f, h)
                                fillPath.close()

                                val fillTint = trendColor.copy(alpha = 0.14f)
                                val glowTint = trendColor.copy(alpha = 0.28f)
                                val lineStroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                                val outerR = 7.dp.toPx()
                                val innerR = 3.8.dp.toPx()

                                onDrawBehind {
                                    drawLine(gridColor, Offset(0f, y25), Offset(w, y25), strokeWidth = 1f)
                                    drawLine(gridColor, Offset(0f, y50), Offset(w, y50), strokeWidth = 1f)
                                    drawLine(gridColor, Offset(0f, y75), Offset(w, y75), strokeWidth = 1f)
                                    drawPath(path = fillPath, color = fillTint)
                                    drawPath(path = linePath, color = trendColor, style = lineStroke)
                                    drawCircle(color = glowTint, radius = outerR, center = lastPt)
                                    drawCircle(color = trendColor, radius = innerR, center = lastPt)
                                }
                            } else {
                                val fallbackDir = com.example.widget.WidgetPriceTracker.resolveDisplayDirection(
                                    tickDir = ctr?.lastTickDirection,
                                    currentPrice = ctr?.ltp ?: 0.0,
                                    previousClosePrice = ctr?.previousClose ?: 0.0,
                                    openPrice = ctr?.open ?: 0.0
                                )
                                val fallbackColor = if (fallbackDir == com.example.model.PriceTickDirection.DOWN) MarketRed else MarketGreen
                                val startY = if (fallbackDir == com.example.model.PriceTickDirection.DOWN) h * 0.35f else h * 0.65f
                                val endY = if (fallbackDir == com.example.model.PriceTickDirection.DOWN) h * 0.65f else h * 0.35f
                                val fallbackPath = Path().apply {
                                    moveTo(0f, startY)
                                    cubicTo(w * 0.25f, h * 0.52f, w * 0.55f, h * 0.48f, w, endY)
                                }
                                val fallbackStroke = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round)
                                val endRadius = 4.dp.toPx()
                                val endPt = Offset(w, endY)

                                onDrawBehind {
                                    drawLine(gridColor, Offset(0f, y25), Offset(w, y25), strokeWidth = 1f)
                                    drawLine(gridColor, Offset(0f, y50), Offset(w, y50), strokeWidth = 1f)
                                    drawLine(gridColor, Offset(0f, y75), Offset(w, y75), strokeWidth = 1f)
                                    drawPath(path = fallbackPath, color = fallbackColor, style = fallbackStroke)
                                    drawCircle(color = fallbackColor, radius = endRadius, center = endPt)
                                }
                            }
                        }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Range Selectors
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ranges.forEach { range ->
                    val isSel = selectedRange == range
                    LiquidGlassPill(
                        selected = isSel,
                        onClick = { onSelectRange(range) },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = range,
                            color = if (isSel) GoldLight else TextDimTertiary,
                            fontSize = 10.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
