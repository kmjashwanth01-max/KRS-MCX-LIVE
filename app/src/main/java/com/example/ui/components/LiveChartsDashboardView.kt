package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CommodityContract
import com.example.model.ContractUnit
import com.example.model.PricePoint
import com.example.model.PriceTickDirection
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private enum class ChartFilter(val label: String) {
    ALL("All Live (7)"),
    SILVER("Silver"),
    GOLD("Gold"),
    MCX("MCX Futures"),
    SPOT_CENT("Spot Cent ($)")
}

private val chartTimeFormatTL: ThreadLocal<SimpleDateFormat> = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat =
        SimpleDateFormat("HH:mm:ss", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
}

private fun formatChartTimeIst(timestamp: Long): String {
    return (chartTimeFormatTL.get() ?: SimpleDateFormat("HH:mm:ss", Locale.ENGLISH).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }).format(Date(timestamp))
}

private val ORDERED_CHART_IDS = listOf(
    "silver_1kg",
    "mcx_silver",
    "spot_silver",
    "gold_999",
    "mcx_gold",
    "spot_gold",
    "spot_inr"
)

@Composable
fun LiveChartsDashboardView(
    contracts: List<CommodityContract>,
    historyMap: Map<String, List<PricePoint>>,
    isMarketOpen: Boolean,
    isPhysicalBullionOpen: Boolean,
    liveIstClock: String = "",
    marketSessionDetail: String = "",
    isActiveTab: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(12.dp),
    liveIstClockProvider: (@Composable () -> String)? = null,
    modifier: Modifier = Modifier
) {
    var activeFilter by remember { mutableStateOf(ChartFilter.ALL) }
    val reopenNote = marketSessionDetail.ifBlank { "Reopens Today at 09:00 AM IST" }
    val chartsLiveActive = isMarketOpen
    val listState = rememberLazyListState()
    val isDark = LocalIsDarkTheme.current
    val runPulse = isActiveTab && chartsLiveActive
    val pulseRadiusProvider: () -> Float = if (runPulse) {
        val pulseTransition = rememberInfiniteTransition(label = "charts_shared_pulse")
        val animRadiusState = pulseTransition.animateFloat(
            initialValue = 4.5f,
            targetValue = 9.5f,
            animationSpec = infiniteRepeatable(
                animation = tween(700, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "shared_pulse_r"
        )
        val reader: () -> Float = { if (listState.isScrollInProgress) 6.5f else animRadiusState.value }
        reader
    } else {
        val staticReader: () -> Float = { 6.5f }
        staticReader
    }

    val orderedContracts = remember(contracts) {
        val byId = contracts.associateBy { it.id }
        val primary = ORDERED_CHART_IDS.mapNotNull { byId[it] }
        val remaining = contracts.filter { it.id !in ORDERED_CHART_IDS }
        primary + remaining
    }

    val filteredContracts = remember(orderedContracts, activeFilter) {
        when (activeFilter) {
            ChartFilter.ALL -> orderedContracts
            ChartFilter.SILVER -> orderedContracts.filter {
                it.id == "silver_1kg" || it.id == "mcx_silver" || it.id == "spot_silver"
            }
            ChartFilter.GOLD -> orderedContracts.filter {
                it.id == "gold_999" || it.id == "mcx_gold" || it.id == "spot_gold"
            }
            ChartFilter.MCX -> orderedContracts.filter {
                it.id == "mcx_gold" || it.id == "mcx_silver"
            }
            ChartFilter.SPOT_CENT -> orderedContracts.filter {
                it.id == "spot_gold" || it.id == "spot_silver" || it.id == "spot_inr"
            }
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag("live_1s_charts_dashboard"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "charts_header", contentType = "charts_header") {
            // Live 1s Charts Header Card
            TerminalCard(
                shape = RoundedCornerShape(22.dp),
                isDarkMode = isDark,
                accentTint = GoldPrimary,
                elevated = true,
                borderWidth = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(GoldPrimary.copy(alpha = 0.16f))
                                .border(0.9.dp, GoldPrimary, CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ShowChart,
                                contentDescription = "Live 1s Charts",
                                tint = if (isDark) GoldPrimary else GoldLightMode,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Live 1-Second Bullion Graphs",
                                color = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Silver 1kg • Gold 999 • MCX • Spot Cent ($) • Forex",
                                color = if (isDark) GoldLight else GoldLightMode,
                                fontSize = 10.sp
                            )
                        }
                    }

                    val badgeSurfaceBg = if (isMarketOpen) MarketGreenGlow else Color(0x4D7F1D1D)
                    val badgeBorderColor = if (isMarketOpen) MarketGreen else MarketRed
                    val badgeLabelStr = if (isMarketOpen) "1s LIVE" else "CLOSED"
                    val badgeTextCol = if (isMarketOpen) {
                        if (isDark) MarketGreen else MarketGreenDark
                    } else {
                        Color(0xFFFF8A96)
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = badgeSurfaceBg,
                        border = androidx.compose.foundation.BorderStroke(0.8.dp, badgeBorderColor)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(badgeBorderColor)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = badgeLabelStr,
                                color = badgeTextCol,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                // Filter Chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(
                        items = ChartFilter.entries,
                        key = { it.name }
                    ) { filter ->
                        val selected = activeFilter == filter
                        TerminalPill(
                            selected = selected,
                            onClick = { activeFilter = filter },
                            isDarkMode = isDark,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .testTag("chart_filter_${filter.name.lowercase()}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = filter.label,
                                    color = when {
                                        selected && isDark -> GoldLight
                                        selected && !isDark -> Color(0xFF1E1B18)
                                        isDark -> TextWhitePrimary
                                        else -> TitaniumLightTextPrimary
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                ChartsStreamingClockLine(
                    isMarketOpen = isMarketOpen,
                    reopenNote = reopenNote,
                    isDark = isDark,
                    fallbackClock = liveIstClock,
                    liveIstClockProvider = liveIstClockProvider
                )

                val chartsCtx = LocalContext.current
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("charts_separate_graph_widgets_row"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            com.example.util.AndroidOemCompatibility.pinWidgetSafely(
                                context = chartsCtx,
                                providerClass = com.example.widget.GoldGraphAppWidgetProvider::class.java,
                                widgetTitle = "KRS Gold 999 1s Live Graph"
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(0.9.dp, GoldPrimary.copy(alpha = 0.8f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (isDark) GoldLight else GoldLightMode
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("charts_pin_gold_graph_widget")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add Gold Graph Widget",
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Gold Graph Widget",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            com.example.util.AndroidOemCompatibility.pinWidgetSafely(
                                context = chartsCtx,
                                providerClass = com.example.widget.SilverGraphAppWidgetProvider::class.java,
                                widgetTitle = "KRS Silver 1kg 1s Live Graph"
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(0.9.dp, SilverPrimary.copy(alpha = 0.8f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (isDark) SilverLight else SilverLightMode
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("charts_pin_silver_graph_widget")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add Silver Graph Widget",
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Silver Graph Widget",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        }

        item(key = "charts_disclaimer", contentType = "charts_disclaimer") {
            RatesDisclaimerBanner(tag = "charts_rates_disclaimer_card")
        }

        // Individual Live 1s Graph Card for Each Contract (virtualized via LazyColumn items)
        items(
            items = filteredContracts,
            key = { it.id },
            contentType = { "chart_card" }
        ) { contract ->
            val points = historyMap[contract.id].orEmpty()
            val isPhysicalContract = contract.id == "gold_999" || contract.id == "silver_1kg"
            val isContractClosed = !chartsLiveActive || (isPhysicalContract && !isPhysicalBullionOpen)

            LiveOneSecondGraphCard(
                contract = contract,
                points = points,
                isClosed = isContractClosed,
                reopenNote = reopenNote,
                pulseRadiusProvider = pulseRadiusProvider,
                modifier = Modifier.testTag("live_chart_${contract.id}")
            )
        }

        item(key = "charts_bottom_spacer", contentType = "charts_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ChartsStreamingClockLine(
    isMarketOpen: Boolean,
    reopenNote: String,
    isDark: Boolean,
    fallbackClock: String,
    liveIstClockProvider: (@Composable () -> String)?
) {
    val clockText = if (isMarketOpen) {
        liveIstClockProvider?.invoke() ?: fallbackClock
    } else {
        ""
    }
    Text(
        text = if (isMarketOpen) {
            "Streaming 1s IST Clock: $clockText • Drag any graph to inspect second-by-second prices"
        } else {
            "Closed at 12:00 AM IST • $reopenNote • Graphs stay open with last session ticks"
        },
        color = if (isMarketOpen) {
            if (isDark) TextMutedSecondary else TitaniumLightTextSecondary
        } else {
            Color(0xFFFF8A96)
        },
        fontSize = 9.5.sp
    )
}

@Composable
private fun LiveOneSecondGraphCard(
    contract: CommodityContract,
    points: List<PricePoint>,
    isClosed: Boolean,
    reopenNote: String,
    pulseRadiusProvider: () -> Float = { 6.5f },
    modifier: Modifier = Modifier
) {
    var inspectedIndex by remember(contract.id) { mutableStateOf<Int?>(null) }

    val effectivePoints = remember(points, contract.ltp, contract.lastUpdatedMillis) {
        val liveLtp = contract.ltp
        when {
            points.isEmpty() -> listOf(PricePoint(contract.lastUpdatedMillis, liveLtp))
            liveLtp > 0.0 && kotlin.math.abs(points.last().price - liveLtp) > 0.0001 ->
                points + PricePoint(
                    timestamp = maxOf(contract.lastUpdatedMillis, points.last().timestamp + 1L),
                    price = liveLtp
                )
            else -> points
        }
    }

    val startPrice = effectivePoints.firstOrNull()?.price ?: contract.ltp
    val latestPrice = contract.ltp.takeIf { it > 0.0 } ?: effectivePoints.lastOrNull()?.price ?: 0.0
    val windowDelta = latestPrice - startPrice
    val openVal = contract.open.takeIf { it > 0.0 } ?: contract.previousClose.takeIf { it > 0.0 } ?: latestPrice
    val closeVal = contract.previousClose.takeIf { it > 0.0 } ?: openVal
    val dayHighVal = maxOf(contract.high.takeIf { it > 0.0 } ?: latestPrice, latestPrice, openVal)
    val dayLowVal = minOf(
        contract.low.takeIf { it > 0.0 } ?: latestPrice,
        latestPrice.takeIf { it > 0.0 } ?: Double.MAX_VALUE,
        openVal.takeIf { it > 0.0 } ?: Double.MAX_VALUE
    ).takeIf { it < Double.MAX_VALUE } ?: latestPrice

    val trendDirection = when {
        contract.bidTickDirection != PriceTickDirection.UNCHANGED -> contract.bidTickDirection
        windowDelta > 0.0001 -> PriceTickDirection.UP
        windowDelta < -0.0001 -> PriceTickDirection.DOWN
        else -> contract.lastTickDirection
    }
    val resolvedDir = com.example.widget.WidgetPriceTracker.resolveDisplayDirection(
        tickDir = trendDirection,
        currentPrice = latestPrice,
        previousClosePrice = contract.previousClose,
        openPrice = contract.open
    )
    val lineColor = if (resolvedDir == PriceTickDirection.DOWN) Color(0xFFFF5252) else MarketGreen

    val minPrice = remember(effectivePoints, contract.ltp) {
        effectivePoints.minOfOrNull { it.price } ?: contract.ltp
    }
    val maxPrice = remember(effectivePoints, contract.ltp) {
        effectivePoints.maxOfOrNull { it.price } ?: contract.ltp
    }
    val midPrice = (minPrice + maxPrice) / 2.0

    val inspectedPoint = inspectedIndex?.let { idx ->
        effectivePoints.getOrNull(idx.coerceIn(0, effectivePoints.lastIndex))
    }

    val badgeLabel = when (contract.id) {
        "gold_999", "silver_1kg" -> "PHYSICAL 1s"
        "mcx_gold", "mcx_silver" -> "MCX FUTURES 1s"
        "spot_gold", "spot_silver" -> "SPOT CENT ($) 1s"
        else -> "FOREX 1s"
    }

    val isDark = LocalIsDarkTheme.current
    TerminalCard(
        shape = RoundedCornerShape(20.dp),
        isDarkMode = isDark,
        accentTint = lineColor,
        elevated = true,
        borderWidth = 1.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Card Header: Symbol + Live Price + Red/Green Delta
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = when (contract.id) {
                                "spot_gold" -> "GOLD CENT ($/oz)"
                                "spot_silver" -> "SILVER CENT ($/oz)"
                                "mcx_gold" -> "MCX GOLD (10g)"
                                "mcx_silver" -> "MCX SILVER (1kg)"
                                "gold_999" -> "GOLD 999 (10g)"
                                "silver_1kg" -> "SILVER 1KG"
                                else -> contract.symbol
                            },
                            color = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isClosed) Color(0x4D7F1D1D) else (if (isDark) Color(0x42242832) else Color(0xFFE2E8F0))
                        ) {
                            Text(
                                text = if (isClosed) "CLOSED • LAST" else badgeLabel,
                                color = if (isClosed) Color(0xFFFF8A96) else (if (isDark) GoldLight else GoldLightMode),
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = if (isClosed) "${contract.name} • $reopenNote" else contract.name,
                        color = if (isDark) TextMutedSecondary else TitaniumLightTextSecondary,
                        fontSize = 10.sp
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    val isTwoDec = contract.unit == ContractUnit.TROY_OUNCE || contract.unit == ContractUnit.CURRENCY
                    val currSym = if (contract.unit == ContractUnit.TROY_OUNCE) "$" else "₹"
                    val moveMetrics = com.example.widget.WidgetPriceTracker.computePriceChange(latestPrice, closeVal)
                    val moveColor = when {
                        moveMetrics.isPositive -> if (isDark) MarketGreen else MarketGreenDark
                        moveMetrics.isNegative -> if (isDark) MarketRed else MarketRedDark
                        else -> if (isDark) TextMutedSecondary else TitaniumLightTextSecondary
                    }
                    Text(
                        text = formatChartPrice(latestPrice, contract.unit),
                        color = lineColor,
                        style = TabularNumeralStyle,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = com.example.widget.WidgetPriceTracker.formatMovementLine(
                            metrics = moveMetrics,
                            twoDecimals = isTwoDec,
                            currencySymbol = currSym
                        ),
                        color = moveColor,
                        style = TabularNumeralStyle,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Open: ${formatChartPrice(openVal, contract.unit)}",
                        color = if (isDark) TextMutedSecondary else TitaniumLightTextSecondary,
                        style = TabularNumeralStyle,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Close: ${formatChartPrice(closeVal, contract.unit)}",
                        color = if (isDark) TextDimTertiary else TitaniumLightTextSecondary,
                        style = TabularNumeralStyle,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "H: ${formatChartPrice(dayHighVal, contract.unit)} • L: ${formatChartPrice(dayLowVal, contract.unit)}",
                        color = if (isDark) TextDimTertiary else TitaniumLightTextSecondary,
                        style = TabularNumeralStyle,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Crosshair Inspection Bar (when dragging/tapping)
            if (inspectedPoint != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isDark) TerminalSecondaryBg else TerminalLightBg)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Tick Time: ${formatChartTimeIst(inspectedPoint.timestamp)}",
                        color = if (isDark) GoldLight else GoldLightMode,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Price: ${formatChartPrice(inspectedPoint.price, contract.unit)}",
                        color = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary,
                        style = TabularNumeralStyle,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Live 1-Second Canvas Plot + Right Y-Axis Price Scale
            val plotBorderColor = terminalSurfaceBorderColor(isDarkMode = isDark)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(146.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isDark) TerminalDarkBg else TerminalLightBg)
                    .border(1.dp, plotBorderColor, RoundedCornerShape(14.dp))
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val currentPoints by rememberUpdatedState(effectivePoints)
                val currentLineColor by rememberUpdatedState(lineColor)
                val currentInspectedIndex by rememberUpdatedState(inspectedIndex)
                val currentMinPrice by rememberUpdatedState(minPrice)
                val currentMaxPrice by rememberUpdatedState(maxPrice)
                val currentLatestPrice by rememberUpdatedState(latestPrice)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pointerInput(contract.id) {
                            detectDragGestures(
                                onDragEnd = { inspectedIndex = null },
                                onDragCancel = { inspectedIndex = null },
                                onDrag = { change, _ ->
                                    val pts = currentPoints
                                    if (pts.size > 1 && size.width > 0) {
                                        val ratio = (change.position.x / size.width).coerceIn(0f, 1f)
                                        inspectedIndex = (ratio * (pts.size - 1)).toInt()
                                    }
                                }
                            )
                        }
                        .pointerInput(contract.id) {
                            detectTapGestures { offset ->
                                val pts = currentPoints
                                if (pts.size > 1 && size.width > 0) {
                                    val ratio = (offset.x / size.width).coerceIn(0f, 1f)
                                    inspectedIndex = (ratio * (pts.size - 1)).toInt()
                                }
                            }
                        }
                ) {

                    // Cached plot geometry layer (rebuilt only when ticks, size, or crosshair index change)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val w = size.width
                                val h = size.height
                                val pts = currentPoints
                                val col = currentLineColor
                                val minP = currentMinPrice
                                val maxP = currentMaxPrice
                                val latestP = currentLatestPrice
                                val idx = currentInspectedIndex

                                if (w <= 0f || h <= 0f || pts.isEmpty()) {
                                    onDrawBehind {}
                                } else {
                                    val rawRange = maxP - minP
                                    val pad = if (rawRange > 0.0001) rawRange * 0.15 else (latestP * 0.0005).coerceAtLeast(0.05)
                                    val plotMin = minP - pad
                                    val plotMax = maxP + pad
                                    val plotSpan = (plotMax - plotMin).coerceAtLeast(0.001)

                                    fun yForPrice(price: Double): Float {
                                        return (h - ((price - plotMin) / plotSpan * h)).toFloat().coerceIn(4f, h - 4f)
                                    }

                                    val gridColor = Color(0xFF1D2430)
                                    val gy1 = h * 0.25f
                                    val gy2 = h * 0.50f
                                    val gy3 = h * 0.75f

                                    val linePath = Path()
                                    val fillPath = Path()

                                    if (pts.size == 1) {
                                        val y = h / 2f
                                        linePath.moveTo(0f, y)
                                        linePath.lineTo(w, y)
                                        fillPath.moveTo(0f, h)
                                        fillPath.lineTo(0f, y)
                                        fillPath.lineTo(w, y)
                                        fillPath.lineTo(w, h)
                                        fillPath.close()
                                    } else {
                                        val stepX = w / (pts.size - 1).toFloat()
                                        pts.forEachIndexed { i, pt ->
                                            val x = i * stepX
                                            val y = yForPrice(pt.price)
                                            if (i == 0) {
                                                linePath.moveTo(x, y)
                                                fillPath.moveTo(x, h)
                                                fillPath.lineTo(x, y)
                                            } else {
                                                linePath.lineTo(x, y)
                                                fillPath.lineTo(x, y)
                                            }
                                            if (i == pts.lastIndex) {
                                                fillPath.lineTo(x, h)
                                                fillPath.close()
                                            }
                                        }
                                    }

                                    val fillBrush = Brush.verticalGradient(
                                        colors = listOf(col.copy(alpha = 0.28f), Color.Transparent)
                                    )
                                    val lineStroke = Stroke(
                                        width = 2.4.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                    val lastY = if (pts.size == 1) h / 2f else yForPrice(latestP)
                                    val dashColor = col.copy(alpha = 0.45f)
                                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

                                    val safeIdx = idx?.coerceIn(0, pts.lastIndex)
                                    val hasCrosshair = safeIdx != null && pts.size > 1
                                    val crosshairCx = if (hasCrosshair) {
                                        (safeIdx.toFloat() / (pts.size - 1).toFloat()) * w
                                    } else 0f
                                    val crosshairCy = if (hasCrosshair) {
                                        yForPrice(pts[safeIdx].price)
                                    } else 0f
                                    val crosshairColor = Color.White.copy(alpha = 0.55f)
                                    val crosshairRadius = 4.dp.toPx()

                                    onDrawBehind {
                                        drawLine(gridColor, Offset(0f, gy1), Offset(w, gy1), strokeWidth = 1f)
                                        drawLine(gridColor, Offset(0f, gy2), Offset(w, gy2), strokeWidth = 1f)
                                        drawLine(gridColor, Offset(0f, gy3), Offset(w, gy3), strokeWidth = 1f)
                                        drawPath(path = fillPath, brush = fillBrush)
                                        drawPath(path = linePath, color = col, style = lineStroke)
                                        drawLine(
                                            color = dashColor,
                                            start = Offset(0f, lastY),
                                            end = Offset(w, lastY),
                                            strokeWidth = 1f,
                                            pathEffect = dashEffect
                                        )
                                        if (hasCrosshair) {
                                            drawLine(
                                                color = crosshairColor,
                                                start = Offset(crosshairCx, 0f),
                                                end = Offset(crosshairCx, h),
                                                strokeWidth = 1f
                                            )
                                            drawCircle(
                                                color = GoldPrimary,
                                                radius = crosshairRadius,
                                                center = Offset(crosshairCx, crosshairCy)
                                            )
                                        }
                                    }
                                }
                            }
                    )

                    // Tiny 60fps overlay that ONLY draws the 2 pulsing endpoint circles
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        if (w <= 0f || h <= 0f || currentPoints.isEmpty()) return@Canvas
                        val rawRange = currentMaxPrice - currentMinPrice
                        val pad = if (rawRange > 0.0001) rawRange * 0.15 else (currentLatestPrice * 0.0005).coerceAtLeast(0.05)
                        val plotMin = currentMinPrice - pad
                        val plotMax = currentMaxPrice + pad
                        val plotSpan = (plotMax - plotMin).coerceAtLeast(0.001)
                        val lastY = if (currentPoints.size == 1) h / 2f else {
                            (h - ((currentLatestPrice - plotMin) / plotSpan * h)).toFloat().coerceIn(4f, h - 4f)
                        }
                        val lastCenter = Offset(w - 2f, lastY)
                        val col = currentLineColor
                        drawCircle(
                            color = col.copy(alpha = 0.28f),
                            radius = pulseRadiusProvider().dp.toPx(),
                            center = lastCenter
                        )
                        drawCircle(
                            color = col,
                            radius = 3.5.dp.toPx(),
                            center = lastCenter
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Y-Axis Price Scale (High / Mid / Low)
                Column(
                    modifier = Modifier.fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = formatCompactAxisPrice(maxPrice, contract.unit),
                        color = MarketGreen.copy(alpha = 0.85f),
                        fontSize = 8.5.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = formatCompactAxisPrice(midPrice, contract.unit),
                        color = TextMutedSecondary,
                        fontSize = 8.5.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = formatCompactAxisPrice(minPrice, contract.unit),
                        color = Color(0xFFFF8A80),
                        fontSize = 8.5.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Bottom X-Axis IST Timestamps & Bid/Ask Footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val firstTime = formatChartTimeIst(effectivePoints.first().timestamp)
                val midTime = formatChartTimeIst(effectivePoints[effectivePoints.size / 2].timestamp)
                val lastTime = formatChartTimeIst(effectivePoints.last().timestamp)
                Text(text = firstTime, color = TextDimTertiary, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
                Text(text = midTime, color = TextDimTertiary, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
                Text(text = "$lastTime IST", color = GoldLight, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isDark) TerminalSecondaryBg else TerminalLightBg)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Bid: ${formatChartPrice(contract.bidPrice, contract.unit)}",
                    color = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary,
                    style = TabularNumeralStyle,
                    fontSize = 9.5.sp
                )
                Text(
                    text = "Ask: ${formatChartPrice(contract.askPrice, contract.unit)}",
                    color = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary,
                    style = TabularNumeralStyle,
                    fontSize = 9.5.sp
                )
                Text(
                    text = "1s Ticks: ${effectivePoints.size}",
                    color = if (isDark) GoldPrimary else GoldLightMode,
                    style = TabularNumeralStyle,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private fun formatChartPrice(value: Double, unit: ContractUnit): String {
    return when (unit) {
        ContractUnit.TROY_OUNCE -> "$${String.format(Locale.ENGLISH, "%.2f", value)}"
        ContractUnit.CURRENCY -> "₹${String.format(Locale.ENGLISH, "%.2f", value)}"
        else -> "₹${String.format(Locale.ENGLISH, "%,.0f", value)}"
    }
}

private fun formatCompactAxisPrice(value: Double, unit: ContractUnit): String {
    return when (unit) {
        ContractUnit.TROY_OUNCE -> "$${String.format(Locale.ENGLISH, "%.2f", value)}"
        ContractUnit.CURRENCY -> "₹${String.format(Locale.ENGLISH, "%.2f", value)}"
        else -> "₹${String.format(Locale.ENGLISH, "%,.0f", value)}"
    }
}
