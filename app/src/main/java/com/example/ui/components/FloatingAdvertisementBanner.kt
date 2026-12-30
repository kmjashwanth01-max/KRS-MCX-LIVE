package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*
import java.util.Locale

/**
 * Two-tier continuous live market status and marquee advertisement banner.
 * Uses solid high-contrast fills and in-place marquee text updates so 1-second ticks
 * never restart layout or steal scroll frames.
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
    isOfflineFeedActive: Boolean = false,
    liveIstClockProvider: (@Composable () -> String)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val contactEmail = "krsmcxofficial@gmail.com"
    val sourceShort = if (priceSource.contains("Extended", ignoreCase = true)) {
        "KRS Extended Feed"
    } else {
        "KRS Live Feed"
    }

    val isDark = LocalIsDarkTheme.current
    val topBarBg = when (marketStatusMode) {
        com.example.model.MarketStatusMode.LIVE_MARKET ->
            if (isDark) Color(0x960A2818) else Color(0xC8D1FAE5)
        com.example.model.MarketStatusMode.DATA_DELAYED ->
            if (isDark) Color(0x962B1A08) else Color(0xC8FEF3C7)
        com.example.model.MarketStatusMode.MARKET_CLOSED ->
            if (isDark) Color(0x962E0B12) else Color(0xC8FEE2E2)
    }

    val accentColor = when (marketStatusMode) {
        com.example.model.MarketStatusMode.LIVE_MARKET -> MarketGreen
        com.example.model.MarketStatusMode.DATA_DELAYED -> Color(0xFFFF9800)
        com.example.model.MarketStatusMode.MARKET_CLOSED -> MarketRed
    }

    val pillBgColor = when (marketStatusMode) {
        com.example.model.MarketStatusMode.LIVE_MARKET -> Color(0xDF0D5426)
        com.example.model.MarketStatusMode.DATA_DELAYED -> Color(0xDF66330A)
        com.example.model.MarketStatusMode.MARKET_CLOSED -> Color(0xDF8B1212)
    }

    val marqueeBg = when (marketStatusMode) {
        com.example.model.MarketStatusMode.LIVE_MARKET ->
            if (isDark) Color(0x88071E12) else Color(0xB8BBF7D0)
        else ->
            if (isDark) Color(0x8824090E) else Color(0xB8FECACA)
    }

    val marqueeAccentColor = when (marketStatusMode) {
        com.example.model.MarketStatusMode.LIVE_MARKET -> if (isDark) MarketGreen else MarketGreenDark
        com.example.model.MarketStatusMode.DATA_DELAYED -> if (isDark) Color(0xFFFFB74D) else Color(0xFFB45309)
        com.example.model.MarketStatusMode.MARKET_CLOSED -> if (isDark) Color(0xFFFF8A96) else Color(0xFFB91C1C)
    }

    val closedNote = marketSessionDetail.ifBlank { "Reopens at 09:00 AM IST" }
    val validTimeNote = remember(lastValidSyncMs / 60_000L) {
        com.example.widget.WidgetPriceTracker.formatCompactIstTime(lastValidSyncMs)
    }
    val marqueeContent = remember(
        marketStatusMode,
        sourceShort,
        isOfflineFeedActive,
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
        val goldStr = if (goldRate10g > 0) "Gold 999 (10g): ₹${String.format(Locale.US, "%,.0f", goldRate10g)}" else "Gold 999 (10g): --"
        val silverStr = if (silverRate1kg > 0) "Silver 1kg: ₹${String.format(Locale.US, "%,.0f", silverRate1kg)}" else "Silver 1kg: --"
        val mcxGoldStr = if (mcxGoldLtp > 0) "GoldMCX: ₹${String.format(Locale.US, "%,.0f", mcxGoldLtp)}" else "GoldMCX: --"
        val mcxSilverStr = if (mcxSilverLtp > 0) "SilverMCX: ₹${String.format(Locale.US, "%,.0f", mcxSilverLtp)}" else "SilverMCX: --"
        val spotStr = if (spotGoldUsd > 0) {
            "Spot Gold: $${String.format(Locale.US, "%.2f", spotGoldUsd)} | Spot Silver: $${String.format(Locale.US, "%.2f", spotSilverUsd)} | USD/INR: ₹${String.format(Locale.US, "%.2f", spotInr)}"
        } else {
            "Spot Rates: --"
        }
        val singleMarqueeLoop = when (marketStatusMode) {
            com.example.model.MarketStatusMode.LIVE_MARKET ->
                if (isOfflineFeedActive) {
                    "Offline Price 1sec • $goldStr • $silverStr • $mcxGoldStr • $mcxSilverStr • $spotStr • Support: $contactEmail   •   "
                } else {
                    "$sourceShort 1s • $goldStr • $silverStr • $mcxGoldStr • $mcxSilverStr • $spotStr • Support: $contactEmail   •   "
                }
            com.example.model.MarketStatusMode.DATA_DELAYED ->
                if (isOfflineFeedActive) {
                    "Offline Price 1sec • Last Valid ${validTimeNote.ifBlank { "pending" }} • $goldStr • $silverStr • $spotStr • Support: $contactEmail   •   "
                } else {
                    "Last Valid ${validTimeNote.ifBlank { "pending" }} • $goldStr • $silverStr • $spotStr • Support: $contactEmail   •   "
                }
            com.example.model.MarketStatusMode.MARKET_CLOSED ->
                if (isOfflineFeedActive) {
                    "Offline Price 1sec • $goldStr • $silverStr • $mcxGoldStr • $mcxSilverStr • $spotStr • $closedNote • Support: $contactEmail   •   "
                } else {
                    "Market Closed (Last MCX Session) • $goldStr • $silverStr • $mcxGoldStr • $mcxSilverStr • $spotStr • $closedNote • Support: $contactEmail   •   "
                }
        }
        singleMarqueeLoop + singleMarqueeLoop
    }
    val sessionDetailLineText = when {
        marketStatusMode == com.example.model.MarketStatusMode.DATA_DELAYED && validTimeNote.isNotBlank() ->
            "Last valid $validTimeNote • ${marketSessionDetail.ifBlank { marketStatusText }}"
        marketSessionDetail.isNotBlank() -> marketSessionDetail
        else -> marketStatusText
    }

    val bannerShape = remember { RoundedCornerShape(16.dp) }
    val pillShape = remember { RoundedCornerShape(10.dp) }
    val badgeShape = remember { RoundedCornerShape(8.dp) }
    val liveChipShape = remember { RoundedCornerShape(5.dp) }
    val bannerBorderBrush = remember(isDark, accentColor) {
        androidx.compose.ui.graphics.Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.30f else 0.90f),
                accentColor.copy(alpha = 0.45f)
            )
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(bannerShape)
            .background(topBarBg, bannerShape)
            .border(0.9.dp, bannerBorderBrush, bannerShape)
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
        // Row 1: Status Pill (Left) + Active 1s Source Badge (Right) — zero BoxWithConstraints subcomposition
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(pillShape)
                        .background(pillBgColor, pillShape)
                        .border(0.7.dp, Color.White.copy(alpha = 0.35f), pillShape)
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

                Spacer(modifier = Modifier.width(6.dp))

                val currentClock = if (marketStatusMode == com.example.model.MarketStatusMode.MARKET_CLOSED && !isOfflineFeedActive) {
                    liveIstClockProvider?.invoke() ?: liveIstClock
                } else {
                    ""
                }
                val rightSourceBadgeText = when {
                    isOfflineFeedActive -> "Offline Price 1sec"
                    marketStatusMode == com.example.model.MarketStatusMode.LIVE_MARKET -> "1s $sourceShort"
                    marketStatusMode == com.example.model.MarketStatusMode.DATA_DELAYED ->
                        if (validTimeNote.isNotBlank()) "Sync $validTimeNote" else sourceShort
                    else -> currentClock.ifBlank { sourceShort }
                }
                val badgeBorderColor = if (isOfflineFeedActive) GoldPrimary else accentColor.copy(alpha = 0.45f)
                val badgeContentColor = if (isOfflineFeedActive) GoldPrimary else Color.White.copy(alpha = 0.94f)
                val badgeIconColor = if (isOfflineFeedActive) GoldPrimary else accentColor
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(badgeShape)
                        .background(if (isDark) Color(0xFF0A0D10) else Color(0xFF0F172A), badgeShape)
                        .border(if (isOfflineFeedActive) 0.9.dp else 0.6.dp, badgeBorderColor, badgeShape)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                        .testTag(if (isOfflineFeedActive) "banner_offline_price_1sec_badge" else "banner_source_badge")
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = if (isOfflineFeedActive) "Offline Price 1sec Active" else "Live Feed Source",
                        tint = badgeIconColor,
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = rightSourceBadgeText,
                        color = badgeContentColor,
                        style = TabularNumeralStyle,
                        fontSize = 10.sp,
                        fontWeight = if (isOfflineFeedActive) FontWeight.ExtraBold else FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                text = sessionDetailLineText,
                color = when (marketStatusMode) {
                    com.example.model.MarketStatusMode.LIVE_MARKET ->
                        if (isDark) Color(0xFF69F0AE) else Color(0xFF15803D)
                    else -> marqueeAccentColor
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
                .border(width = 0.6.dp, color = accentColor.copy(alpha = 0.35f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(liveChipShape)
                    .background(accentColor.copy(alpha = 0.16f), liveChipShape)
                    .border(0.8.dp, accentColor, liveChipShape)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = when (marketStatusMode) {
                        com.example.model.MarketStatusMode.LIVE_MARKET -> "LIVE"
                        com.example.model.MarketStatusMode.DATA_DELAYED -> "DELAYED"
                        com.example.model.MarketStatusMode.MARKET_CLOSED -> "CLOSED"
                    },
                    color = marqueeAccentColor,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            // Continuous marquee updates text in place WITHOUT key() destruction on 1s price ticks
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
                    .clipToBounds(),
                contentAlignment = Alignment.CenterStart
            ) {
                IsolatedBannerMarquee(
                    marqueeContent = marqueeContent,
                    marqueeAccentColor = marqueeAccentColor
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

@Composable
private fun IsolatedBannerMarquee(
    marqueeContent: String,
    marqueeAccentColor: Color
) {
    // Strip duplicated loop suffix if caller passed doubled text so we control seamless 2-copy looping cleanly
    val singleSegment = remember(marqueeContent) {
        val half = marqueeContent.length / 2
        if (half > 10 && marqueeContent.length % 2 == 0 && marqueeContent.substring(0, half) == marqueeContent.substring(half)) {
            marqueeContent.substring(0, half)
        } else {
            marqueeContent
        }
    }

    val density = LocalDensity.current
    val gapPx = remember(density) { with(density) { 36.dp.toPx() } }

    // CRITICAL: InfiniteTransition duration is constant and NEVER keyed on marqueeContent,
    // so 1-second price ticks update digits in-place WITHOUT restarting the marquee!
    // Keeping it as State<Float> and reading .value strictly inside placeWithLayer gives
    // zero recompositions per frame and avoids snapshot writes during measure.
    val infiniteTransition = rememberInfiniteTransition(label = "banner_marquee")
    val progressState = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 30_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "banner_marquee_progress"
    )

    Layout(
        content = {
            Text(
                text = singleSegment,
                color = marqueeAccentColor,
                style = TabularNumeralStyle,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible
            )
            Text(
                text = singleSegment,
                color = marqueeAccentColor,
                style = TabularNumeralStyle,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible
            )
        },
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds()
    ) { measurables, constraints ->
        val unbounded = Constraints(
            minWidth = 0,
            maxWidth = Constraints.Infinity,
            minHeight = 0,
            maxHeight = constraints.maxHeight
        )
        val first = measurables[0].measure(unbounded)
        val second = measurables[1].measure(unbounded)
        val singleLoop = first.width.toFloat() + gapPx
        val height = maxOf(first.height, second.height).coerceAtLeast(constraints.minHeight)
        layout(constraints.maxWidth, height) {
            val y1 = (height - first.height) / 2
            val y2 = (height - second.height) / 2
            val secondX = singleLoop.toInt()
            first.placeWithLayer(x = 0, y = y1) {
                translationX = -(progressState.value * singleLoop)
            }
            second.placeWithLayer(x = secondX, y = y2) {
                translationX = -(progressState.value * singleLoop)
            }
        }
    }
}
