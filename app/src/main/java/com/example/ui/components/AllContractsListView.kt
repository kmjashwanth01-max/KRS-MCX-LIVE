package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CommodityContract
import com.example.model.PriceTickDirection
import com.example.ui.theme.*
import com.example.widget.WidgetPriceTracker

@Composable
fun AllContractsListView(
    contracts: List<CommodityContract>,
    selectedContractId: String,
    onSelectContract: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    LiquidGlassCard(
        shape = RoundedCornerShape(20.dp),
        isDarkMode = isDark,
        elevated = true,
        borderWidth = 0.9.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("all_contracts_list_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "All MCX Contracts & Derivatives",
                color = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))

            contracts.filter { !it.id.startsWith("spot_", ignoreCase = true) }.forEach { contract ->
                val isSelected = contract.id == selectedContractId
                val isSilver = contract.id.contains("silver", ignoreCase = true)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectContract(contract.id) }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val openVal = if (contract.open > 0.0) contract.open else (if (contract.previousClose > 0.0) contract.previousClose else contract.ltp)
                    val closeVal = if (contract.previousClose > 0.0) contract.previousClose else openVal
                    val subColor = if (isDark) TextDimTertiary else TitaniumLightTextSecondary
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = contract.symbol,
                            color = when {
                                isSelected -> if (isDark) GoldPrimary else GoldLightMode
                                isSilver -> if (isDark) SilverPrimary else SilverLightMode
                                else -> if (isDark) TextWhitePrimary else TitaniumLightTextPrimary
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${contract.name} • ${contract.expiry}",
                            color = subColor,
                            fontSize = 10.sp
                        )
                        Text(
                            text = "Open: ₹${String.format(java.util.Locale.US, "%,.0f", openVal)} • Close: ₹${String.format(java.util.Locale.US, "%,.0f", closeVal)}",
                            color = subColor,
                            style = TabularNumeralStyle,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        val ltpDir = WidgetPriceTracker.resolveDisplayDirection(
                            tickDir = contract.lastTickDirection,
                            currentPrice = contract.ltp,
                            previousClosePrice = contract.previousClose,
                            openPrice = contract.open
                        )
                        val ltpColor = if (ltpDir == PriceTickDirection.DOWN) {
                            if (isDark) MarketRed else MarketRedDark
                        } else {
                            if (isDark) MarketGreen else MarketGreenDark
                        }
                        Text(
                            text = "₹${String.format(java.util.Locale.US, "%,.0f", contract.ltp)}",
                            color = ltpColor,
                            style = TabularNumeralStyle,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                HorizontalDivider(color = if (isDark) Color(0x22FFFFFF) else TitaniumLightBorder.copy(alpha = 0.4f))
            }
        }
    }
}
