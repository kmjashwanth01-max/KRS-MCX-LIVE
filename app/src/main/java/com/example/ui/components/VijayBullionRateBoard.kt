package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CommodityContract
import com.example.model.PriceTickDirection
import com.example.ui.theme.*
import com.example.widget.WidgetPriceTracker
import java.util.Locale

enum class BullionBoardCategory(val title: String) {
    ALL("All Products"),
    GOLD("Gold Pure"),
    SILVER("Silver Pure"),
    JEWELRY("RTGS Purity")
}

fun filterRateBoardContracts(
    contracts: List<CommodityContract>,
    selectedCategory: BullionBoardCategory
): List<CommodityContract> {
    val base = when (selectedCategory) {
        BullionBoardCategory.ALL -> contracts.filter { !it.id.startsWith("spot_", ignoreCase = true) }
        BullionBoardCategory.GOLD -> contracts.filter { it.id.contains("gold", ignoreCase = true) && !it.id.startsWith("spot_", ignoreCase = true) }
        BullionBoardCategory.SILVER -> contracts.filter { it.id.contains("silver", ignoreCase = true) && !it.id.startsWith("spot_", ignoreCase = true) }
        BullionBoardCategory.JEWELRY -> contracts.filter {
            it.id.contains("999", ignoreCase = true) ||
                it.id.contains("1kg", ignoreCase = true) ||
                it.id.contains("22k", ignoreCase = true) ||
                it.id.contains("18k", ignoreCase = true)
        }
    }
    return base.take(6)
}

@Composable
fun VijayBullionRateBoardHeader(
    selectedCategory: BullionBoardCategory,
    onSelectCategory: (BullionBoardCategory) -> Unit,
    isMarketOpen: Boolean = true,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BullionBoardCategory.entries.forEach { cat ->
                val isSelected = selectedCategory == cat
                TerminalPill(
                    selected = isSelected,
                    onClick = { onSelectCategory(cat) },
                    isDarkMode = isDark,
                    accentColor = if (isDark) GoldPrimary else Color(0xFFB45309),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.testTag("rate_board_tab_${cat.name.lowercase()}")
                ) {
                    Text(
                        text = cat.title,
                        color = if (isSelected) {
                            if (isDark) GoldLight else Color(0xFF78350F)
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
    }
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
    var selectedCategory by remember { mutableStateOf(BullionBoardCategory.ALL) }
    val filteredList = remember(contracts, selectedCategory) {
        filterRateBoardContracts(contracts, selectedCategory)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        VijayBullionRateBoardHeader(
            selectedCategory = selectedCategory,
            onSelectCategory = { selectedCategory = it },
            isMarketOpen = isMarketOpen
        )

        if (filteredList.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filteredList.forEach { contract ->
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
fun BullionDualRateCard(
    contract: CommodityContract,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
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
    val isBuyDown = buyDir == PriceTickDirection.DOWN
    val isSellDown = sellDir == PriceTickDirection.DOWN

    val buyColors = rememberSmoothRateBoxColors(isDark = isDark, isDown = isBuyDown)
    val sellColors = rememberSmoothRateBoxColors(isDark = isDark, isDown = isSellDown)
    val buyColor = buyColors.textColor
    val sellColor = sellColors.textColor

    val openVal = if (contract.open > 0.0) contract.open else (if (contract.previousClose > 0.0) contract.previousClose else contract.ltp)
    val prevCloseVal = if (contract.previousClose > 0.0) contract.previousClose else openVal
    val curPrice = if (contract.ltp > 0.0) contract.ltp else contract.bidPrice

    val formattedStrings = remember(
        contract.bidPrice,
        contract.askPrice,
        openVal,
        prevCloseVal,
        curPrice
    ) {
        val metrics = WidgetPriceTracker.computePriceChange(curPrice, prevCloseVal)
        RateCardFormattedStrings(
            movementLine = WidgetPriceTracker.formatMovementLine(metrics, twoDecimals = false, currencySymbol = "₹"),
            isPositive = metrics.isPositive,
            isNegative = metrics.isNegative,
            openCloseLine = "Open: ₹${String.format(Locale.US, "%,.0f", openVal)} • Close: ₹${String.format(Locale.US, "%,.0f", prevCloseVal)}",
            buyFormatted = "₹${String.format(Locale.US, "%,.0f", contract.bidPrice)}",
            sellFormatted = "₹${String.format(Locale.US, "%,.0f", contract.askPrice)}"
        )
    }

    val boxShape = remember { RoundedCornerShape(12.dp) }

    TerminalCard(
        shape = RoundedCornerShape(20.dp),
        isDarkMode = isDark,
        accentTint = if (isSelected) accent else null,
        elevated = isSelected,
        borderWidth = if (isSelected) 1.1.dp else 1.dp,
        onClick = onClick,
        modifier = modifier.fillMaxWidth()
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
                val targetMoveColor = when {
                    formattedStrings.isPositive -> if (isDark) MarketGreen else MarketGreenDark
                    formattedStrings.isNegative -> if (isDark) MarketRed else MarketRedDark
                    else -> subColor
                }
                val moveColor = rememberSmoothMarketColor(targetMoveColor).value
                Text(
                    text = formattedStrings.movementLine,
                    color = moveColor,
                    style = TabularNumeralStyle,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formattedStrings.openCloseLine,
                    color = subColor,
                    style = TabularNumeralStyle,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .smoothRateBoxSurface(colors = buyColors, cornerRadius = 12.dp, borderWidth = 0.85.dp)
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
                            text = formattedStrings.buyFormatted,
                            fontSize = 13.sp,
                            style = TabularNumeralStyle,
                            color = buyColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .smoothRateBoxSurface(colors = sellColors, cornerRadius = 12.dp, borderWidth = 0.85.dp)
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
                            text = formattedStrings.sellFormatted,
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

private data class RateCardFormattedStrings(
    val movementLine: String,
    val isPositive: Boolean,
    val isNegative: Boolean,
    val openCloseLine: String,
    val buyFormatted: String,
    val sellFormatted: String
)
