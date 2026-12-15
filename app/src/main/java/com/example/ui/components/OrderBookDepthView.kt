package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.example.ui.theme.*
import java.util.Locale

@Composable
fun OrderBookDepthView(
    contract: CommodityContract?,
    isMarketOpen: Boolean = true,
    marketSessionDetail: String = "",
    onOpenMarketDepthModal: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val primaryText = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary
    val mutedText = if (isDark) TextMutedSecondary else TitaniumLightTextSecondary
    val dimText = if (isDark) TextDimTertiary else TitaniumLightTextSecondary
    val greenColor = if (isDark) MarketGreen else MarketGreenDark
    val redColor = if (isDark) MarketRed else MarketRedDark

    val isSilver = contract?.id?.contains("silver", ignoreCase = true) == true
    val targetDepthId = if (isSilver) "mcx_silver" else "mcx_gold"
    val snapshot = remember(
        contract?.ltp,
        contract?.bidPrice,
        contract?.askPrice,
        contract?.bidQty,
        contract?.askQty,
        contract?.bidTickDirection,
        contract?.askTickDirection,
        isSilver
    ) {
        buildMcxMarketDepthSnapshot(contract, isSilverFallback = isSilver)
    }

    LiquidGlassCard(
        shape = RoundedCornerShape(20.dp),
        isDarkMode = isDark,
        accentTint = if (isMarketOpen) GoldPrimary else MarketRed,
        elevated = true,
        borderWidth = 0.9.dp,
        onClick = if (onOpenMarketDepthModal != null) {
            { onOpenMarketDepthModal(targetDepthId) }
        } else null,
        modifier = modifier
            .fillMaxWidth()
            .testTag("order_book_depth_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "5-Depth Market Order Book",
                        color = primaryText,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isMarketOpen) {
                            "${snapshot.symbol} Real-Time Bids & Asks"
                        } else {
                            "● Market Closed • Last Session Depth"
                        },
                        color = if (isMarketOpen) greenColor else Color(0xFFFFB74D),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (onOpenMarketDepthModal != null) {
                    LiquidGlassPill(
                        selected = true,
                        onClick = { onOpenMarketDepthModal(targetDepthId) },
                        isDarkMode = isDark,
                        accentColor = GoldPrimary,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .testTag("btn_open_market_depth")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BarChart,
                                contentDescription = "Open Full Market Depth",
                                tint = if (isDark) GoldLight else Color(0xFF78350F),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Full Depth",
                                color = if (isDark) GoldLight else Color(0xFF78350F),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Order Book Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isDark) Color(0x6612141A) else Color(0xCCE8EEF6), RoundedCornerShape(10.dp))
                    .padding(vertical = 7.dp, horizontal = 8.dp)
            ) {
                Text("ORD", color = dimText, fontSize = 9.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.Start)
                Text("BID VOL", color = dimText, fontSize = 9.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                Text("BID (₹)", color = greenColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.3f), textAlign = TextAlign.End)
                Spacer(modifier = Modifier.width(10.dp))
                Text("ASK (₹)", color = redColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.3f), textAlign = TextAlign.Start)
                Text("ASK VOL", color = dimText, fontSize = 9.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                Text("ORD", color = dimText, fontSize = 9.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End)
            }

            Spacer(modifier = Modifier.height(4.dp))

            snapshot.levels.forEach { entry ->
                val bidFrac = (entry.bidQty.toFloat() / snapshot.maxLevelQty.toFloat()).coerceIn(0.08f, 1f)
                val askFrac = (entry.askQty.toFloat() / snapshot.maxLevelQty.toFloat()).coerceIn(0.08f, 1f)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(5.dp))
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .fillMaxWidth(bidFrac)
                                .background(greenColor.copy(alpha = if (isDark) 0.16f else 0.12f))
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${entry.bidOrders}", color = mutedText, style = TabularNumeralStyle, fontSize = 10.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.Start)
                            Text("${entry.bidQty}", color = primaryText, style = TabularNumeralStyle, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                            Text(String.format(Locale.US, "%,.0f", entry.bidPrice), color = greenColor, style = TabularNumeralStyle, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.3f), textAlign = TextAlign.End)
                        }
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(5.dp))
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .fillMaxHeight()
                                .fillMaxWidth(askFrac)
                                .background(redColor.copy(alpha = if (isDark) 0.16f else 0.12f))
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(String.format(Locale.US, "%,.0f", entry.askPrice), color = redColor, style = TabularNumeralStyle, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.3f), textAlign = TextAlign.Start)
                            Text("${entry.askQty}", color = primaryText, style = TabularNumeralStyle, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                            Text("${entry.askOrders}", color = mutedText, style = TabularNumeralStyle, fontSize = 10.sp, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Total Bid Vol: ${snapshot.totalBidQty}",
                    color = greenColor,
                    style = TabularNumeralStyle,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Total Ask Vol: ${snapshot.totalAskQty}",
                    color = redColor,
                    style = TabularNumeralStyle,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
