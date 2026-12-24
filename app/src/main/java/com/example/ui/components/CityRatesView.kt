package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.BullionCityRate
import com.example.ui.theme.*
import java.text.DecimalFormat

private val sharedRupeeDecimalFormat = object : ThreadLocal<DecimalFormat>() {
    override fun initialValue(): DecimalFormat = DecimalFormat("##,##,##0")
}

private fun formatIndianRupee(value: Double): String {
    val fmt = sharedRupeeDecimalFormat.get() ?: DecimalFormat("##,##,##0")
    return "₹${fmt.format(value)}"
}

@Composable
fun CityRatesSectionHeader(
    isMarketOpen: Boolean = true,
    marketSessionDetail: String = "",
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val reopenNote = marketSessionDetail.ifBlank { "Reopens Today at 09:00 AM IST" }
    val dimText = if (isDark) TextDimTertiary else Color(0xFF64748B)
    val greenAccent = if (isDark) MarketGreen else MarketGreenDark
    val redAccent = if (isDark) Color(0xFFFF8A80) else Color(0xFFDC2626)
    val headerStatusColor = if (isMarketOpen) greenAccent else redAccent

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .testTag("city_rates_container"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.LocationOn,
            contentDescription = "Cities",
            tint = headerStatusColor,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(
                text = "INDIA MAJOR BULLION MARKETS",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = headerStatusColor,
                fontSize = 14.sp
            )
            Text(
                text = if (isMarketOpen) {
                    "Spot benchmark with local octroi & logistical premium"
                } else {
                    "Closed at 12:00 AM IST • $reopenNote"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (isMarketOpen) dimText else redAccent.copy(alpha = 0.85f),
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun CityRatesClosedCard(
    marketSessionDetail: String = "",
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val reopenNote = marketSessionDetail.ifBlank { "Reopens Today at 09:00 AM IST" }
    val goldAccent = if (isDark) GoldPrimary else Color(0xFFB45309)
    val redAccent = if (isDark) Color(0xFFFF8A80) else Color(0xFFDC2626)

    TerminalCard(
        shape = RoundedCornerShape(20.dp),
        isDarkMode = isDark,
        accentTint = MarketRed,
        elevated = true,
        borderWidth = 1.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (isDark) TerminalSurfaceTokens.DarkRedBoxBg else TerminalSurfaceTokens.LightRedBoxBg
                )
                .padding(horizontal = 14.dp, vertical = 16.dp)
                .testTag("city_rates_closed_notice"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "CITY BULLION DESKS CLOSED",
                color = redAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "Closed at 12:00 AM IST • City prices hidden until market opens.",
                color = if (isDark) Color(0xFFFCA5A5) else Color(0xFF991B1B),
                fontSize = 11.sp
            )
            Text(
                text = reopenNote,
                color = if (isDark) GoldLight else goldAccent,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun CityRatesTableHeaderCard(
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val primaryText = if (isDark) Color.White else Color(0xFF0F172A)
    val secondaryText = if (isDark) TextMutedSecondary else Color(0xFF475569)
    val goldAccent = if (isDark) GoldPrimary else Color(0xFFB45309)
    val silverAccent = if (isDark) SilverPrimary else Color(0xFF334155)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .terminalSurface(
                shape = RoundedCornerShape(14.dp),
                isDarkMode = isDark,
                accentTint = SilverPrimary,
                elevated = true,
                borderWidth = 1.dp
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "CITY / HUB",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = secondaryText,
            modifier = Modifier.weight(1.3f)
        )
        Text(
            text = "24K (10g)",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = goldAccent,
            modifier = Modifier.weight(1.2f)
        )
        Text(
            text = "22K (10g)",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = primaryText,
            modifier = Modifier.weight(1.2f)
        )
        Text(
            text = "SILVER (1kg)",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = silverAccent,
            modifier = Modifier.weight(1.2f)
        )
    }
}

@Composable
fun CityRateLazyRowCard(
    cityRate: BullionCityRate,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val primaryText = if (isDark) Color.White else Color(0xFF0F172A)
    val secondaryText = if (isDark) TextMutedSecondary else Color(0xFF475569)
    val dimText = if (isDark) TextDimTertiary else Color(0xFF64748B)
    val goldAccent = if (isDark) GoldPrimary else Color(0xFFB45309)
    val silverAccent = if (isDark) SilverPrimary else Color(0xFF334155)

    val formatted = remember(cityRate.gold24k, cityRate.gold22k, cityRate.silver1kg) {
        Triple(
            formatIndianRupee(cityRate.gold24k),
            formatIndianRupee(cityRate.gold22k),
            formatIndianRupee(cityRate.silver1kg)
        )
    }

    TerminalCard(
        shape = RoundedCornerShape(16.dp),
        isDarkMode = isDark,
        accentTint = GoldPrimary,
        elevated = false,
        borderWidth = 1.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1.3f)) {
                Text(
                    text = cityRate.city,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = primaryText,
                    fontSize = 13.sp
                )
                Text(
                    text = cityRate.state,
                    style = MaterialTheme.typography.labelSmall,
                    color = dimText,
                    fontSize = 10.sp
                )
            }

            Text(
                text = formatted.first,
                style = TabularNumeralStyle,
                fontWeight = FontWeight.Bold,
                color = goldAccent,
                fontSize = 12.sp,
                modifier = Modifier.weight(1.2f)
            )

            Text(
                text = formatted.second,
                style = TabularNumeralStyle,
                fontWeight = FontWeight.Medium,
                color = secondaryText,
                fontSize = 12.sp,
                modifier = Modifier.weight(1.2f)
            )

            Text(
                text = formatted.third,
                style = TabularNumeralStyle,
                fontWeight = FontWeight.Bold,
                color = silverAccent,
                fontSize = 12.sp,
                modifier = Modifier.weight(1.2f)
            )
        }
    }
}

@Composable
fun CityRatesView(
    cityRates: List<BullionCityRate>,
    isMarketOpen: Boolean = true,
    marketSessionDetail: String = "",
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val primaryText = if (isDark) Color.White else Color(0xFF0F172A)
    val secondaryText = if (isDark) TextMutedSecondary else Color(0xFF475569)
    val dimText = if (isDark) TextDimTertiary else Color(0xFF64748B)
    val goldAccent = if (isDark) GoldPrimary else Color(0xFFB45309)
    val silverAccent = if (isDark) SilverPrimary else Color(0xFF334155)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("city_rates_container")
    ) {
        CityRatesSectionHeader(
            isMarketOpen = isMarketOpen,
            marketSessionDetail = marketSessionDetail
        )

        Spacer(modifier = Modifier.height(6.dp))

        if (!isMarketOpen) {
            CityRatesClosedCard(marketSessionDetail = marketSessionDetail)
        } else {
            TerminalCard(
                shape = RoundedCornerShape(20.dp),
                isDarkMode = isDark,
                accentTint = GoldPrimary,
                elevated = true,
                borderWidth = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .terminalSurface(
                                shape = RoundedCornerShape(10.dp),
                                isDarkMode = isDark,
                                accentTint = SilverPrimary,
                                elevated = false,
                                borderWidth = 1.dp
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "CITY / HUB",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = secondaryText,
                            modifier = Modifier.weight(1.3f)
                        )
                        Text(
                            text = "24K (10g)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = goldAccent,
                            modifier = Modifier.weight(1.2f)
                        )
                        Text(
                            text = "22K (10g)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = primaryText,
                            modifier = Modifier.weight(1.2f)
                        )
                        Text(
                            text = "SILVER (1kg)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = silverAccent,
                            modifier = Modifier.weight(1.2f)
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    cityRates.forEachIndexed { index, cityRate ->
                        val formatted = remember(cityRate.gold24k, cityRate.gold22k, cityRate.silver1kg) {
                            Triple(
                                formatIndianRupee(cityRate.gold24k),
                                formatIndianRupee(cityRate.gold22k),
                                formatIndianRupee(cityRate.silver1kg)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1.3f)) {
                                Text(
                                    text = cityRate.city,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = primaryText,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = cityRate.state,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = dimText,
                                    fontSize = 10.sp
                                )
                            }

                            Text(
                                text = formatted.first,
                                style = TabularNumeralStyle,
                                fontWeight = FontWeight.Bold,
                                color = goldAccent,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1.2f)
                            )

                            Text(
                                text = formatted.second,
                                style = TabularNumeralStyle,
                                fontWeight = FontWeight.Medium,
                                color = secondaryText,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1.2f)
                            )

                            Text(
                                text = formatted.third,
                                style = TabularNumeralStyle,
                                fontWeight = FontWeight.Bold,
                                color = silverAccent,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1.2f)
                            )
                        }

                        if (index < cityRates.size - 1) {
                            HorizontalDivider(
                                color = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFF0F172A).copy(alpha = 0.08f),
                                thickness = 0.75.dp
                            )
                        }
                    }
                }
            }
        }
    }
}
