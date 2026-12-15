package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*

/**
 * Two-tier continuous live market status and floating marquee advertisement banner.
 * Synchronized in real time with the KRS live 1-second bullion data feed and backup detector.
 */
@Composable
fun FloatingAdvertisementBanner(
    isMarketOpen: Boolean,
    marketStatusText: String,
    liveIstClock: String = "",
    marketSessionDetail: String = "",
    goldRate10g: Double = 0.0,
    silverRate1kg: Double = 0.0,
    mcxGoldLtp: Double = 0.0,
    mcxSilverLtp: Double = 0.0,
    spotGoldUsd: Double = 0.0,
    spotSilverUsd: Double = 0.0,
    spotInr: Double = 0.0,
    isPhysicalBullionOpen: Boolean = isMarketOpen,
    marketStatusMode: com.example.model.MarketStatusMode = if (isMarketOpen) com.example.model.MarketStatusMode.LIVE_MARKET else com.example.model.MarketStatusMode.MARKET_CLOSED,
    indicativeRates: com.example.model.IndicativeInrRates? = null,
    lastValidSyncMs: Long = 0L,
    priceSource: String = "KRS Live Feed",
    liveIstClockProvider: (@Composable () -> String)? = null,
    hazeState: dev.chrisbanes.haze.HazeState? = com.example.ui.theme.LocalLiquidHazeState.current,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val contactEmail = "krsmcxofficial@gmail.com"
    val isRavindranBackup = priceSource.contains("Ravindran", ignoreCase = true)
    val sourceShort = if (isRavindranBackup) "Ravindran Backup" else "KRS Live Feed"

    val isDark = LocalIsDarkTheme.current
    val topBarBg = remember(marketStatusMode, isDark) {
        when (marketStatusMode) {
            com.example.model.MarketStatusMode.LIVE_MARKET -> Brush.horizontalGradient(
                if (isDark) listOf(Color(0x52082816), Color(0x660D3B21), Color(0x52082816))
                else listOf(Color(0x88ECFDF5), Color(0x99D1FAE5), Color(0x88ECFDF5))
            )
            com.example.model.MarketStatusMode.DATA_DELAYED -> Brush.horizontalGradient(
                if (isDark) listOf(Color(0x522E1806), Color(0x6644240B), Color(0x522E1806))
                else listOf(Color(0x88FFFBEB), Color(0x99FEF3C7), Color(0x88FFFBEB))
            )
            com.example.model.MarketStatusMode.MARKET_CLOSED -> Brush.horizontalGradient(
                if (isDark) listOf(Color(0x5232090D), Color(0x664B0E14), Color(0x5232090D))
                else listOf(Color(0x88FEF2F2), Color(0x99FEE2E2), Color(0x88FEF2F2))
            )
        }
    }

    val accentColor = when (marketStatusMode) {
        com.example.model.MarketStatusMode.LIVE_MARKET -> MarketGreen
        com.example.model.MarketStatusMode.DATA_DELAYED -> Color(0xFFFF9800)
        com.example.model.MarketStatusMode.MARKET_CLOSED -> MarketRed
    }

    val pillBgColor = when (marketStatusMode) {
        com.example.model.MarketStatusMode.LIVE_MARKET -> Color(0xCC0D5426)
        com.example.model.MarketStatusMode.DATA_DELAYED -> Color(0xCC66330A)
        com.example.model.MarketStatusMode.MARKET_CLOSED -> Color(0xCC8B1212)
    }

    val marqueeBg = remember(marketStatusMode, isDark) {
        when (marketStatusMode) {
            com.example.model.MarketStatusMode.LIVE_MARKET -> Brush.horizontalGradient(
                if (isDark) listOf(Color(0x4D072112), Color(0x5E0B311B), Color(0x4D072112))
                else listOf(Color(0x78DCFCE7), Color(0x8ABBF7D0), Color(0x78DCFCE7))
            )
            else -> Brush.horizontalGradient(
                if (isDark) listOf(Color(0x4D26070B), Color(0x5E3B0B11), Color(0x4D26070B))
                else listOf(Color(0x78FEE2E2), Color(0x8AFECACA), Color(0x78FEE2E2))
            )
        }
    }

    val marqueeAccentColor = when (marketStatusMode) {
        com.example.model.MarketStatusMode.LIVE_MARKET -> MarketGreen
        com.example.model.MarketStatusMode.DATA_DELAYED -> Color(0xFFFFB74D)
        com.example.model.MarketStatusMode.MARKET_CLOSED -> Color(0xFFFF8A96)
    }

    val closedNote = marketSessionDetail.ifBlank { "Reopens at 09:00 AM IST" }
    val validTimeNote = remember(lastValidSyncMs / 60_000L) {
        com.example.widget.WidgetPriceTracker.formatCompactIstTime(lastValidSyncMs)
    }
    val marqueeContent = remember(
        marketStatusMode,
        sourceShort,
        goldRate10g,
        silverRate1kg,
        mcxGoldLtp,
        mcxSilverLtp,
        spotGoldUsd,
        spotSilverUsd,
        spotInr,
        closedNote,
        validTimeNote
    ) {
        val goldStr = if (goldRate10g > 0) "Gold 999 (10g): ₹${String.format("%,.0f", goldRate10g)}" else "Gold 999 (10g): --"
        val silverStr = if (silverRate1kg > 0) "Silver 1kg: ₹${String.format("%,.0f", silverRate1kg)}" else "Silver 1kg: --"
        val mcxGoldStr = if (mcxGoldLtp > 0) "GoldMCX: ₹${String.format("%,.0f", mcxGoldLtp)}" else "GoldMCX: --"
        val mcxSilverStr = if (mcxSilverLtp > 0) "SilverMCX: ₹${String.format("%,.0f", mcxSilverLtp)}" else "SilverMCX: --"
        val spotStr = if (spotGoldUsd > 0) "Spot Gold: $${String.format("%.2f", spotGoldUsd)} | Spot Silver: $${String.format("%.2f", spotSilverUsd)} | USD/INR: ₹${String.format("%.2f", spotInr)}" else "Spot Rates: --"
        val singleMarqueeLoop = when (marketStatusMode) {
            com.example.model.MarketStatusMode.LIVE_MARKET ->
                "$sourceShort 1s • $goldStr • $silverStr • $mcxGoldStr • $mcxSilverStr • $spotStr • Support: $contactEmail   •   "
            com.example.model.MarketStatusMode.DATA_DELAYED ->
                "Last Valid ${validTimeNote.ifBlank { "pending" }} • $goldStr • $silverStr • $spotStr • Support: $contactEmail   •   "
            com.example.model.MarketStatusMode.MARKET_CLOSED ->
                "Market Closed (Last MCX Session) • $goldStr • $silverStr • $mcxGoldStr • $mcxSilverStr • $spotStr • $closedNote • Support: $contactEmail   •   "
        }
        singleMarqueeLoop + singleMarqueeLoop
    }
    val sessionDetailLineText = when {
        marketStatusMode == com.example.model.MarketStatusMode.DATA_DELAYED && validTimeNote.isNotBlank() ->
            "Last valid $validTimeNote • ${marketSessionDetail.ifBlank { marketStatusText }}"
        marketSessionDetail.isNotBlank() -> marketSessionDetail
        else -> marketStatusText
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .liquidGlassSurface(
                shape = RoundedCornerShape(16.dp),
                isDarkMode = isDark,
                accentTint = accentColor,
                elevated = true,
                borderWidth = 0.85.dp,
                hazeState = hazeState
            )
            .clickable {
                try {
                    val intent = Intent(Intent.ACTION_SENDTO).apply {
                        data = Uri.parse("mailto:$contactEmail")
                        putExtra(Intent.EXTRA_SUBJECT, "KRS Gold & Silver MCX App Support")
                    }
                    context.startActivity(intent)
                } catch (_: Exception) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Support Email", contactEmail))
                    Toast.makeText(context, "Support email copied: $contactEmail", Toast.LENGTH_SHORT).show()
                }
            }
            .testTag("floating_advertisement_ticker")
    ) {
        // Row 1: Status Pill (Left) + Active 1s Source Badge (Right)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(topBarBg)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val stackHeader = maxWidth < 260.dp
                val statusPill: @Composable () -> Unit = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(pillBgColor)
                            .border(0.7.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = marketStatusMode.label,
                            color = Color.White,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.3.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                val sourceBadgePill: @Composable () -> Unit = {
                    val currentClock = if (marketStatusMode == com.example.model.MarketStatusMode.MARKET_CLOSED) {
                        liveIstClockProvider?.invoke() ?: liveIstClock
                    } else {
                        ""
                    }
                    val rightSourceBadgeText = when (marketStatusMode) {
                        com.example.model.MarketStatusMode.LIVE_MARKET -> "1s $sourceShort"
                        com.example.model.MarketStatusMode.DATA_DELAYED ->
                            if (validTimeNote.isNotBlank()) "Sync $validTimeNote" else sourceShort
                        com.example.model.MarketStatusMode.MARKET_CLOSED ->
                            currentClock.ifBlank { sourceShort }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.28f))
                            .border(0.6.dp, accentColor.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = "Live Feed Source",
                            tint = accentColor,
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = rightSourceBadgeText,
                            color = Color.White.copy(alpha = 0.94f),
                            style = TabularNumeralStyle,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (stackHeader) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        statusPill()
                        sourceBadgePill()
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        statusPill()
                        sourceBadgePill()
                    }
                }
            }

            // Row 2: Dedicated full-width wrapping line so closing countdown & session status never truncate
            Text(
                text = sessionDetailLineText,
                color = when (marketStatusMode) {
                    com.example.model.MarketStatusMode.LIVE_MARKET -> Color(0xFF69F0AE)
                    else -> accentColor.copy(alpha = 0.96f)
                },
                fontSize = 10.5.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("banner_session_detail_text")
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(marqueeBg)
                .border(width = 0.6.dp, color = accentColor.copy(alpha = 0.38f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(accentColor.copy(alpha = 0.18f))
                    .border(0.8.dp, accentColor, RoundedCornerShape(5.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = when (marketStatusMode) {
                        com.example.model.MarketStatusMode.LIVE_MARKET -> "LIVE"
                        com.example.model.MarketStatusMode.DATA_DELAYED -> "DELAYED"
                        com.example.model.MarketStatusMode.MARKET_CLOSED -> "CLOSED"
                    },
                    color = accentColor,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            // Clipped viewport keeps scrolling marquee glyphs from ever colliding with side badge/icon
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
                    .clipToBounds(),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = marqueeContent,
                    color = marqueeAccentColor,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier
                        .fillMaxWidth()
                        .basicMarquee(
                            iterations = Int.MAX_VALUE,
                            velocity = 42.dp,
                            repeatDelayMillis = 0,
                            initialDelayMillis = 450
                        )
                )
            }

            Icon(
                imageVector = Icons.Default.Email,
                contentDescription = "Contact krsmcxofficial@gmail.com",
                tint = marqueeAccentColor,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}
