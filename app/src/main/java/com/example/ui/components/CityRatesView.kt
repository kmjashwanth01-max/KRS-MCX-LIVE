package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.BullionCityRate
import com.example.ui.theme.*
import java.text.DecimalFormat

@Composable
fun CityRatesView(
    cityRates: List<BullionCityRate>,
    isMarketOpen: Boolean = true,
    marketSessionDetail: String = "",
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val rupeeFormat = remember { DecimalFormat("##,##,##0") }
    val reopenNote = marketSessionDetail.ifBlank { "Reopens Today at 09:00 AM IST" }
    val primaryText = if (isDark) Color.White else Color(0xFF0F172A)
    val secondaryText = if (isDark) TextMutedSecondary else Color(0xFF475569)
    val dimText = if (isDark) TextDimTertiary else Color(0xFF64748B)
    val goldAccent = if (isDark) GoldPrimary else Color(0xFFB45309)
    val silverAccent = if (isDark) SilverPrimary else Color(0xFF334155)
    val greenAccent = if (isDark) MarketGreen else MarketGreenDark
    val redAccent = if (isDark) Color(0xFFFF8A80) else Color(0xFFDC2626)
    val citiesLiveActive = isMarketOpen
    val headerStatusColor = if (isMarketOpen) greenAccent else redAccent

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("city_rates_container")
    ) {
        // Section Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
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

        Spacer(modifier = Modifier.height(6.dp))

        LiquidGlassCard(
            shape = RoundedCornerShape(20.dp),
            isDarkMode = isDark,
            accentTint = if (isMarketOpen) GoldPrimary else MarketRed,
            elevated = true,
            borderWidth = 0.9.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (!citiesLiveActive) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isDark) MarketRed.copy(alpha = 0.14f) else Color(0xFFFEE2E2).copy(alpha = 0.72f)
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
            } else {
                Column(modifier = Modifier.padding(12.dp)) {
                    // Optical Glass Table Header Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlassSurface(
                                shape = RoundedCornerShape(10.dp),
                                isDarkMode = isDark,
                                accentTint = SilverPrimary,
                                elevated = false,
                                borderWidth = 0.75.dp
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
                                text = "₹${rupeeFormat.format(cityRate.gold24k)}",
                                style = TabularNumeralStyle,
                                fontWeight = FontWeight.Bold,
                                color = goldAccent,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1.2f)
                            )

                            Text(
                                text = "₹${rupeeFormat.format(cityRate.gold22k)}",
                                style = TabularNumeralStyle,
                                fontWeight = FontWeight.Medium,
                                color = secondaryText,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1.2f)
                            )

                            Text(
                                text = "₹${rupeeFormat.format(cityRate.silver1kg)}",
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
