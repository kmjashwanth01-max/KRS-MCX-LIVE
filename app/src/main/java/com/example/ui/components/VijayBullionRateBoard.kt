package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CommodityContract
import com.example.model.PriceTickDirection
import com.example.ui.theme.*
import com.example.widget.WidgetPriceTracker
import androidx.compose.ui.text.style.TextOverflow

enum class BullionBoardCategory(val title: String) {
    ALL("All Products"),
    GOLD("Gold Pure"),
    SILVER("Silver Pure"),
    JEWELRY("RTGS Purity")
}

@Composable
fun VijayBullionRateBoard(
    contracts: List<CommodityContract>,
    selectedContractId: String,
    onSelectContract: (String) -> Unit,
    isMarketOpen: Boolean = true,
    isPhysicalBullionOpen: Boolean = true,
    marketSessionDetail: String = "",
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    var selectedCategory by remember { mutableStateOf(BullionBoardCategory.ALL) }

    val filteredList = remember(contracts, selectedCategory) {
        when (selectedCategory) {
            BullionBoardCategory.ALL -> contracts.filter { !it.id.startsWith("spot_", ignoreCase = true) }
            BullionBoardCategory.GOLD -> contracts.filter { it.id.contains("gold", ignoreCase = true) && !it.id.startsWith("spot_", ignoreCase = true) }
            BullionBoardCategory.SILVER -> contracts.filter { it.id.contains("silver", ignoreCase = true) && !it.id.startsWith("spot_", ignoreCase = true) }
            BullionBoardCategory.JEWELRY -> contracts.filter { it.id.contains("999", ignoreCase = true) || it.id.contains("1kg", ignoreCase = true) || it.id.contains("22k", ignoreCase = true) || it.id.contains("18k", ignoreCase = true) }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Section Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "KRS Real-Time Rate Board",
                color = if (isDark) TextWhitePrimary else Color(0xFF0F172A),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (isMarketOpen) "🟢 Live 1s Updates" else "🔴 Last Updated Rates",
                color = if (isMarketOpen) {
                    if (isDark) MarketGreen else MarketGreenDark
                } else {
                    if (isDark) MarketRed else MarketRedDark
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }

        // Category Filter Chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BullionBoardCategory.entries.forEach { cat ->
                val isSelected = selectedCategory == cat
                LiquidGlassPill(
                    selected = isSelected,
                    onClick = { selectedCategory = cat },
                    isDarkMode = isDark,
                    accentColor = if (isDark) GoldPrimary else Color(0xFFB45309),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.testTag("rate_board_tab_${cat.name.lowercase()}")
                ) {
                    Text(
                        text = cat.title,
                        color = if (isSelected) {
                            if (isDark) GoldLight else Color.White
                        } else {
                            if (isDark) TextMutedSecondary else Color(0xFF475569)
                        },
                        fontSize = 10.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Rate Cards (Always show latest updated prices)
        if (filteredList.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filteredList.take(6).forEach { contract ->
                    BullionDualRateCard(
                        contract = contract,
                        isSelected = contract.id == selectedContractId,
                        onClick = { onSelectContract(contract.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun BullionDualRateCard(
    contract: CommodityContract,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val isDark = LocalIsDarkTheme.current
    val isSilver = contract.id.contains("silver", ignoreCase = true)
    val accent = if (isSilver) SilverPrimary else GoldPrimary
    val buyDir = WidgetPriceTracker.resolveDisplayDirection(
        tickDir = contract.bidTickDirection.takeIf { it != PriceTickDirection.UNCHANGED } ?: contract.lastTickDirection,
        currentPrice = contract.bidPrice,
        previousClosePrice = contract.previousClose,
        openPrice = contract.open
    )
    val sellDir = WidgetPriceTracker.resolveDisplayDirection(
        tickDir = contract.askTickDirection.takeIf { it != PriceTickDirection.UNCHANGED } ?: contract.lastTickDirection,
        currentPrice = contract.askPrice,
        previousClosePrice = contract.previousClose,
        openPrice = contract.open
    )
    val buyColor = if (buyDir == PriceTickDirection.DOWN) {
        if (isDark) MarketRed else MarketRedDark
    } else {
        if (isDark) MarketGreen else MarketGreenDark
    }
    val sellColor = if (sellDir == PriceTickDirection.DOWN) {
        if (isDark) MarketRed else MarketRedDark
    } else {
        if (isDark) MarketGreen else MarketGreenDark
    }
    val buyFlash by animateColorAsState(
        targetValue = if (buyDir == PriceTickDirection.DOWN) {
            if (isDark) MarketRed.copy(alpha = 0.22f) else Color(0xFFFEE2E2)
        } else {
            if (isDark) MarketGreen.copy(alpha = 0.22f) else Color(0xFFDCFCE7)
        },
        animationSpec = tween(350),
        label = "buyBoxFlash"
    )

    val sellFlash by animateColorAsState(
        targetValue = if (sellDir == PriceTickDirection.DOWN) {
            if (isDark) MarketRed.copy(alpha = 0.22f) else Color(0xFFFEE2E2)
        } else {
            if (isDark) MarketGreen.copy(alpha = 0.22f) else Color(0xFFDCFCE7)
        },
        animationSpec = tween(350),
        label = "sellBoxFlash"
    )

    LiquidGlassCard(
        shape = RoundedCornerShape(20.dp),
        isDarkMode = isDark,
        accentTint = if (isSelected) accent else null,
        elevated = isSelected,
        borderWidth = if (isSelected) 1.05.dp else 0.85.dp,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val subColor = if (isDark) TextDimTertiary else TitaniumLightTextSecondary
            Column(modifier = Modifier.weight(1.1f)) {
                Text(
                    text = contract.symbol,
                    color = when {
                        isSilver && isDark -> SilverLight
                        isSilver && !isDark -> SilverLightMode
                        isDark -> GoldLight
                        else -> GoldLightMode
                    },
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${contract.name} • ${contract.unit.displayName}",
                    color = subColor,
                    fontSize = 10.sp
                )
                val openVal = if (contract.open > 0.0) contract.open else (if (contract.previousClose > 0.0) contract.previousClose else contract.ltp)
                val prevCloseVal = if (contract.previousClose > 0.0) contract.previousClose else openVal
                val curPrice = if (contract.ltp > 0.0) contract.ltp else contract.bidPrice
                val metrics = WidgetPriceTracker.computePriceChange(curPrice, prevCloseVal)
                val moveColor = when {
                    metrics.isPositive -> if (isDark) MarketGreen else MarketGreenDark
                    metrics.isNegative -> if (isDark) MarketRed else MarketRedDark
                    else -> subColor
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
                    text = "Open: ₹${String.format(java.util.Locale.US, "%,.0f", openVal)} • Close: ₹${String.format(java.util.Locale.US, "%,.0f", prevCloseVal)}",
                    color = subColor,
                    style = TabularNumeralStyle,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val buyBorderBrush = remember(isDark, buyColor) {
                liquidGlassBorderBrush(isDarkMode = isDark, accentTint = buyColor)
            }
            val sellBorderBrush = remember(isDark, sellColor) {
                liquidGlassBorderBrush(isDarkMode = isDark, accentTint = sellColor)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(buyFlash)
                        .border(
                            0.85.dp,
                            buyBorderBrush,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "BUY",
                            fontSize = 9.sp,
                            color = buyColor,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "₹${String.format("%,.0f", contract.bidPrice)}",
                            fontSize = 13.sp,
                            style = TabularNumeralStyle,
                            color = buyColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(sellFlash)
                        .border(
                            0.85.dp,
                            sellBorderBrush,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "SELL",
                            fontSize = 9.sp,
                            color = sellColor,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "₹${String.format("%,.0f", contract.askPrice)}",
                            fontSize = 13.sp,
                            style = TabularNumeralStyle,
                            color = sellColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
