package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AiMonitorStatus
import com.example.data.AiPriceMonitorState
import com.example.ui.theme.GoldLight
import com.example.ui.theme.GoldLightMode
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.MarketGreen
import com.example.ui.theme.MarketRed
import com.example.ui.theme.TabularNumeralStyle

@Composable
fun AiPriceMonitorBanner(
    state: AiPriceMonitorState,
    onAuditNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    var expanded by remember { mutableStateOf(false) }

    val statusColor = when (state.status) {
        AiMonitorStatus.MONITORING -> MarketGreen
        AiMonitorStatus.ANALYZING -> if (isDark) GoldPrimary else GoldLightMode
        AiMonitorStatus.AUTO_HEALED -> Color(0xFF38BDF8)
        AiMonitorStatus.ALERT -> Color(0xFFF59E0B)
        AiMonitorStatus.AI_ERROR -> MarketRed
    }

    val pulseTransition = rememberInfiniteTransition(label = "ai_monitor_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ai_monitor_alpha"
    )

    val pillShape = remember { RoundedCornerShape(12.dp) }
    val bgBrush = remember(isDark) {
        if (isDark) {
            Brush.horizontalGradient(listOf(Color(0xE60F172A), Color(0xE6142038)))
        } else {
            Brush.horizontalGradient(listOf(Color(0xFFF8FAFC), Color(0xFFEFF6FF)))
        }
    }
    val borderColor = statusColor.copy(alpha = if (isDark) 0.5f else 0.55f)
    val titleColor = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface
    val subColor = if (isDark) Color(0xFFCBD5E1) else MaterialTheme.colorScheme.onSurfaceVariant

    val miniSubLine = when {
        state.activeIssues.isNotEmpty() -> state.activeIssues.first()
        state.status == AiMonitorStatus.AUTO_HEALED && state.lastAutoFixSummary.isNotBlank() ->
            "Fixed: ${state.lastAutoFixSummary}"
        state.miniSummaryLine.isNotBlank() -> state.miniSummaryLine
        else -> "Monitoring Gold & Silver live rates"
    }
    val miniSubColor = when {
        state.activeIssues.isNotEmpty() -> if (isDark) Color(0xFFFDE68A) else Color(0xFF92400E)
        state.status == AiMonitorStatus.AUTO_HEALED && state.lastAutoFixSummary.isNotBlank() ->
            if (isDark) Color(0xFFBAE6FD) else Color(0xFF0369A1)
        else -> subColor
    }

    val compactTimeLabel = remember(state.lastCheckedTimeIst, state.checksCompleted) {
        val trimmedTime = state.lastCheckedTimeIst.replace(Regex(":\\d{2}(\\s)"), "$1")
        if (state.checksCompleted > 0L && trimmedTime.equals("Live", ignoreCase = true)) {
            "${state.checksCompleted}t"
        } else {
            trimmedTime
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 1.dp)
            .clip(pillShape)
            .background(bgBrush)
            .border(0.9.dp, borderColor, pillShape)
            .testTag("ai_price_monitor_banner")
    ) {
        // Mini compact top bar (~38dp visual height, 48dp accessible touch target)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { expanded = !expanded }
                .padding(horizontal = 8.dp, vertical = 5.dp)
                .semantics {
                    contentDescription =
                        "JASHX AI Price Monitor ${state.status.label}. Tap to ${if (expanded) "collapse" else "expand"} details."
                }
                .testTag("ai_monitor_toggle_row"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .alpha(if (state.isActive) pulseAlpha else 0.4f)
                    .clip(CircleShape)
                    .background(statusColor)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = "JASHX AI Monitor",
                tint = if (isDark) GoldLight else GoldLightMode,
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "JASHX AI • ${state.status.label}",
                            color = titleColor,
                            fontSize = 10.5.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .testTag("ai_monitor_status_text")
                        )
                        if (state.isWebPriceVerified) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(MarketGreen.copy(alpha = if (isDark) 0.18f else 0.14f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "Web",
                                    color = if (isDark) Color(0xFF86EFAC) else Color(0xFF15803D),
                                    fontSize = 8.sp,
                                    lineHeight = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        if (state.isQuotaCooldown) {
                            Spacer(modifier = Modifier.width(3.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color(0xFFF59E0B).copy(alpha = if (isDark) 0.2f else 0.14f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                    .testTag("ai_monitor_cooldown_badge")
                            ) {
                                Text(
                                    text = "AI Wait",
                                    color = if (isDark) Color(0xFFFDE68A) else Color(0xFF92400E),
                                    fontSize = 8.sp,
                                    lineHeight = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        } else if (state.anomaliesHealed > 0L) {
                            Spacer(modifier = Modifier.width(3.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color(0xFF38BDF8).copy(alpha = if (isDark) 0.18f else 0.14f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "${state.anomaliesHealed} fix",
                                    color = if (isDark) Color(0xFFBAE6FD) else Color(0xFF0369A1),
                                    fontSize = 8.sp,
                                    lineHeight = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = compactTimeLabel,
                        color = subColor.copy(alpha = 0.85f),
                        style = TabularNumeralStyle,
                        fontSize = 8.5.sp,
                        lineHeight = 10.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Text(
                    text = miniSubLine,
                    color = miniSubColor,
                    style = TabularNumeralStyle,
                    fontSize = 9.5.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_monitor_mini_summary")
                )
            }

            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse AI Monitor" else "Expand AI Monitor",
                tint = subColor,
                modifier = Modifier.size(16.dp)
            )
        }

        // Expandable details drawer (collapsed by default to keep top chrome mini)
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 10.dp, end = 10.dp, bottom = 9.dp, top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (state.goldVerificationLine.isNotBlank()) {
                    Text(
                        text = state.goldVerificationLine,
                        color = if (isDark) GoldLight else GoldLightMode,
                        style = TabularNumeralStyle,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("ai_monitor_gold_line")
                    )
                }
                if (state.silverVerificationLine.isNotBlank()) {
                    Text(
                        text = state.silverVerificationLine,
                        color = subColor,
                        style = TabularNumeralStyle,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("ai_monitor_silver_line")
                    )
                }
                if (state.paritySummaryLine.isNotBlank()) {
                    Text(
                        text = state.paritySummaryLine,
                        color = if (isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8),
                        style = TabularNumeralStyle,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("ai_monitor_parity_line")
                    )
                }

                if (state.isWebPriceVerified) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = "Internet price verified",
                            tint = MarketGreen,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Internet Access: Price-Only Verification Active",
                            color = if (isDark) Color(0xFF86EFAC) else Color(0xFF15803D),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (state.lastAutoFixSummary.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF38BDF8).copy(alpha = if (isDark) 0.16f else 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Auto-fix applied",
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Auto-Fixed: ${state.lastAutoFixSummary}",
                                color = if (isDark) Color(0xFFBAE6FD) else Color(0xFF0C4A6E),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("ai_monitor_autofix_text")
                            )
                        }
                    }
                }

                if (state.activeIssues.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFFF59E0B).copy(alpha = if (isDark) 0.16f else 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = "Active price alert",
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = state.activeIssues.first(),
                                color = if (isDark) Color(0xFFFDE68A) else Color(0xFF92400E),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("ai_monitor_issue_text")
                            )
                        }
                    }
                }

                when {
                    state.isQuotaCooldown && state.aiError != null -> {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFFF59E0B).copy(alpha = if (isDark) 0.14f else 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = state.aiError,
                                color = if (isDark) Color(0xFFFDE68A) else Color(0xFF92400E),
                                fontSize = 10.sp,
                                lineHeight = 13.5.sp,
                                modifier = Modifier
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                    .testTag("ai_monitor_cooldown_text")
                            )
                        }
                    }
                    state.aiError != null -> {
                        Text(
                            text = "AI Check Error: ${state.aiError}",
                            color = MarketRed,
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            modifier = Modifier.testTag("ai_monitor_error_text")
                        )
                    }
                    state.aiInsight.isNotBlank() -> {
                        Text(
                            text = state.aiInsight,
                            color = titleColor.copy(alpha = 0.92f),
                            fontSize = 10.5.sp,
                            lineHeight = 14.5.sp,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("ai_monitor_insight_text")
                        )
                        if (state.lastAiAuditTimeIst.isNotBlank()) {
                            Text(
                                text = "Last JASHX AI price check: ${state.lastAiAuditTimeIst}",
                                color = subColor.copy(alpha = 0.8f),
                                fontSize = 9.sp
                            )
                        }
                    }
                    state.activeIssues.isEmpty() -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Price math verified",
                                tint = MarketGreen,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Open, live rate, and difference match across app & widgets.",
                                color = subColor,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                if (state.recentEvents.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Recent Auto-Fix & Audit Log",
                        color = if (isDark) GoldLight else GoldLightMode,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    state.recentEvents.take(4).forEach { ev ->
                        Text(
                            text = "${ev.timestampIst} • ${ev.title}: ${ev.detail}",
                            color = if (ev.isWarning) Color(0xFFF59E0B) else subColor,
                            fontSize = 9.sp,
                            lineHeight = 12.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "v1.0 • Auto-Fix ON",
                        color = subColor.copy(alpha = 0.85f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedButton(
                        onClick = onAuditNow,
                        enabled = !state.isAiAnalyzing,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(0.9.dp, statusColor.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("ai_monitor_audit_now_button")
                    ) {
                        if (state.isAiAnalyzing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 2.dp,
                                color = statusColor
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Checking...", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Verify Gold & Silver prices now",
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Check Price", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
