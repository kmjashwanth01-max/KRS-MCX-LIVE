package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.HistoricalDataPoint
import com.example.model.PeriodSummary
import com.example.ui.theme.*

@Composable
fun HistoricalChartSection(
    periodSummary: PeriodSummary?,
    historicalPoints: List<HistoricalDataPoint>,
    selectedRange: String,
    onSelectRange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val ranges = listOf("1D", "1W", "1M", "1Y", "5Y")

    LiquidGlassCard(
        shape = RoundedCornerShape(20.dp),
        isDarkMode = isDark,
        accentTint = GoldPrimary,
        elevated = true,
        borderWidth = 0.9.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("historical_chart_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Historical Price Trends",
                        color = if (isDark) TextWhitePrimary else TitaniumLightTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Period High: ₹${String.format("%,.0f", periodSummary?.highPrice ?: 146109.0)} | Low: ₹${String.format("%,.0f", periodSummary?.lowPrice ?: 141444.0)}",
                        color = if (isDark) GoldLight else GoldLightMode,
                        style = TabularNumeralStyle,
                        fontSize = 10.5.sp
                    )
                }

                if (periodSummary != null) {
                    val subColor = if (isDark) TextMutedSecondary else TitaniumLightTextSecondary
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "Open: ₹${String.format(java.util.Locale.US, "%,.0f", periodSummary.startPrice)}",
                            color = subColor,
                            style = TabularNumeralStyle,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Close: ₹${String.format(java.util.Locale.US, "%,.0f", periodSummary.endPrice)}",
                            color = subColor,
                            style = TabularNumeralStyle,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Chart area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isDark) Color(0xB8040507) else Color(0xE6F7FAFF))
                    .border(0.75.dp, liquidGlassBorderBrush(isDarkMode = isDark), RoundedCornerShape(14.dp))
                    .padding(8.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height

                    drawLine(if (isDark) Color(0x28FFFFFF) else Color(0x280F172A), Offset(0f, h * 0.33f), Offset(w, h * 0.33f), strokeWidth = 1f)
                    drawLine(if (isDark) Color(0x28FFFFFF) else Color(0x280F172A), Offset(0f, h * 0.66f), Offset(w, h * 0.66f), strokeWidth = 1f)

                    val path = Path()
                    path.moveTo(0f, h * 0.7f)
                    path.cubicTo(w * 0.25f, h * 0.85f, w * 0.45f, h * 0.3f, w * 0.7f, h * 0.45f)
                    path.cubicTo(w * 0.85f, h * 0.55f, w * 0.95f, h * 0.2f, w, h * 0.25f)

                    drawPath(
                        path = path,
                        color = GoldPrimary,
                        style = Stroke(width = 3.dp.toPx())
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Range pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ranges.forEach { range ->
                    val isSel = selectedRange == range
                    LiquidGlassPill(
                        selected = isSel,
                        onClick = { onSelectRange(range) },
                        isDarkMode = isDark,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = range,
                            color = if (isSel) (if (isDark) GoldLight else Color(0xFF1E1B18)) else (if (isDark) TextDimTertiary else TitaniumLightTextSecondary),
                            fontSize = 11.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}
