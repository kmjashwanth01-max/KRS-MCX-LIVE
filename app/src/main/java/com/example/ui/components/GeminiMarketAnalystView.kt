package com.example.ui.components

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.JashxKnowledgeDatabase
import com.example.data.JashxVoicePersona
import com.example.data.LiveVoiceStatus
import com.example.data.LiveVoiceUiState
import com.example.model.ChatMessage
import com.example.model.CommodityContract
import com.example.model.MarketPrediction
import com.example.ui.theme.*
import com.example.util.BrandSanitizer
import java.util.Locale

private var lastAutoFeedRefreshMs: Long = 0L

@Composable
fun JashxAiMarketAnalystView(
    gold999: CommodityContract?,
    silver1kg: CommodityContract?,
    mcxGold: CommodityContract?,
    mcxSilver: CommodityContract?,
    spotGold: CommodityContract?,
    spotInr: CommodityContract?,
    isMarketOpen: Boolean,
    aiAnalysisText: String,
    isGenerating: Boolean,
    errorMessage: String?,
    prediction: MarketPrediction? = null,
    chatMessages: List<ChatMessage> = emptyList(),
    liveVoiceState: LiveVoiceUiState = LiveVoiceUiState(),
    onStartLiveVoice: () -> Unit = {},
    onStopLiveVoice: () -> Unit = {},
    onSelectVoicePersona: (JashxVoicePersona) -> Unit = {},
    onClearVoiceError: () -> Unit = {},
    onGenerateAnalysis: () -> Unit,
    onRefreshPrediction: () -> Unit = {},
    onRefreshLiveFeeds: () -> Unit = { JashxKnowledgeDatabase.refreshLiveFeedsAsync(force = true) },
    onAskQuestion: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(12.dp),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDarkMode = LocalIsDarkTheme.current
    val primaryText = if (isDarkMode) TextWhitePrimary else TerminalLightTextPrimary
    val secondaryText = if (isDarkMode) TextMutedSecondary else TerminalLightTextSecondary
    val subtleText = if (isDarkMode) TextDimTertiary else Color(0xFF64748B)
    val goldAccent = if (isDarkMode) GoldPrimary else GoldDark
    val goldSubtle = if (isDarkMode) GoldLight else GoldLightModeDark
    val greenAccent = if (isDarkMode) MarketGreen else MarketGreenDark
    val redAccent = if (isDarkMode) MarketRed else MarketRedDark
    var customQuery by remember { mutableStateOf("") }
    val locationState by com.example.util.LocationServiceManager.locationState.collectAsState()
    val liveTrendingFeeds by JashxKnowledgeDatabase.liveTrendingFeeds.collectAsState()
    val liveFeedSyncTime by JashxKnowledgeDatabase.lastFeedSyncTimestamp.collectAsState()
    val isSyncingGeminiFeeds by JashxKnowledgeDatabase.isSyncingGeminiFeeds.collectAsState()

    // Human Voice Speaking State (Manual-only & lazily initialized when clicking "Speak aloud")
    var isSpeakingNow by remember { mutableStateOf(false) }
    var ttsEngine by remember { mutableStateOf<TextToSpeech?>(null) }

    DisposableEffect(context) {
        onDispose {
            try {
                ttsEngine?.stop()
                ttsEngine?.shutdown()
            } catch (_: Throwable) {}
        }
    }

    fun formatCleanDisplay(rawText: String): String {
        val cleaned = rawText
            .replace("(`kmjashwanth01@gmail.com`)", "")
            .replace("(kmjashwanth01@gmail.com)", "")
            .replace("kmjashwanth01@gmail.com", "")
            .replace("**", "")
            .replace("`", "")
            .replace(Regex("""\s+\."""), ".")
            .replace(Regex("""\s+,"""), ",")
            .trim()
        return BrandSanitizer.sanitizeForUserDisplay(cleaned)
    }

    fun speakTextLikeHuman(rawText: String) {
        try {
            val cleanSpeech = JashxKnowledgeDatabase.toNaturalSpeechText(formatCleanDisplay(rawText))
            if (cleanSpeech.isBlank()) return
            isSpeakingNow = true
            val existing = ttsEngine
            if (existing != null) {
                existing.speak(cleanSpeech, TextToSpeech.QUEUE_FLUSH, null, "jashx_human_voice")
            } else {
                var created: TextToSpeech? = null
                created = TextToSpeech(context.applicationContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        val res = created?.setLanguage(Locale("en", "IN"))
                        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                            created?.setLanguage(Locale.US)
                        }
                        created?.setSpeechRate(1.0f)
                        created?.setPitch(1.0f)
                        created?.speak(cleanSpeech, TextToSpeech.QUEUE_FLUSH, null, "jashx_human_voice")
                    }
                }
                ttsEngine = created
            }
        } catch (_: Throwable) {}
    }

    fun stopSpeaking() {
        try {
            ttsEngine?.stop()
            isSpeakingNow = false
        } catch (_: Throwable) {}
    }

    // Automatically trigger live Gemini web-grounded feeds refresh when opening the JASHX AI tab (throttled across rapid tab switches; never auto-speaks)
    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        if (liveTrendingFeeds.isEmpty() || (now - lastAutoFeedRefreshMs) >= 45_000L) {
            lastAutoFeedRefreshMs = now
            onRefreshLiveFeeds()
        }
    }

    var micPermissionDeniedHint by remember { mutableStateOf(false) }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micPermissionDeniedHint = false
            stopSpeaking()
            onStartLiveVoice()
        } else {
            micPermissionDeniedHint = true
            Toast.makeText(
                context,
                "Microphone permission is required for JASHX AI live voice.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun launchLiveVoiceWithMicCheck() {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            micPermissionDeniedHint = false
            stopSpeaking()
            onStartLiveVoice()
        } else {
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val promptSuggestions = remember {
        listOf(
            "📰 Latest Live Feeds",
            "🤖 Latest AI Apps Feed",
            "🌐 Global Markets & Gold News",
            "✨ Who created you?",
            "📍 My Location & Weather",
            "🏛️ Who is the CM of Tamil Nadu?",
            "🌤️ What is the weather today?",
            "🇮🇳 Indian Politics Feed",
            "🌍 World Politics Feed",
            "🪙 How many grams in 1 Sovereign?",
            "🔮 1h Live Bullion Prediction",
            "🎯 MCX Buy/Sell Targets",
            "💍 Is today good for 22K jewelry?"
        )
    }

    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag("jashx_ai_list"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 0. JASHX AI Hero Brand Showcase Banner
        item(key = "jashx_hero_banner", contentType = "hero_banner") {
            TerminalCard(
                shape = RoundedCornerShape(20.dp),
                isDarkMode = isDarkMode,
                accentTint = GoldPrimary,
                elevated = true,
                borderWidth = 1.4.dp,
                modifier = Modifier.fillMaxWidth().testTag("jashx_ai_hero_banner")
            ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_jashx_ai_logo),
                        contentDescription = "JASHX AI Logo",
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.5.dp, goldAccent, RoundedCornerShape(12.dp))
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "JashX AI",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = goldAccent,
                                    fontSize = 18.sp,
                                    letterSpacing = 0.5.sp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = GoldPrimary.copy(alpha = 0.2f),
                                    border = androidx.compose.foundation.BorderStroke(0.5.dp, goldAccent)
                                ) {
                                    Text(
                                        text = "HUMAN AI",
                                        color = goldSubtle,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = "Human-Speaking AI • All-Source Internet & AI Feeds",
                            color = primaryText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Jashwanth is the Founder of JASHX AI",
                            color = goldSubtle,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .terminalSurface(
                                    shape = RoundedCornerShape(10.dp),
                                    isDarkMode = isDarkMode,
                                    accentTint = MarketGreen,
                                    elevated = false,
                                    borderWidth = 0.85.dp
                                )
                                .clickable {
                                    com.example.util.LocationServiceManager.refreshLocation(context)
                                    onAskQuestion("What is my location and weather?")
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("jashx_live_location_weather_pill")
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = "Detected Location",
                                tint = greenAccent,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "${locationState.city}: ${String.format("%.1f", locationState.temperatureC)}°C • ${locationState.weatherCondition}",
                                style = TabularNumeralStyle,
                                color = primaryText,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Live Trending Feeds Strip (Bullion 1s • TN Politics • Tech • India • World)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isSyncingGeminiFeeds) GoldPrimary else MarketGreen)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "ALL-SOURCE LIVE + AI FEEDS (${liveTrendingFeeds.size}) • $liveFeedSyncTime",
                            color = goldSubtle,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("jashx_live_feeds_header")
                        )
                    }
                    Text(
                        text = if (isSyncingGeminiFeeds) "↻ Syncing..." else "↻ Refresh All Feeds",
                        color = goldAccent,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable {
                                onRefreshLiveFeeds()
                                onAskQuestion("Give me the latest live feeds")
                            }
                            .padding(2.dp)
                            .testTag("jashx_refresh_feeds_btn")
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(
                        items = liveTrendingFeeds,
                        key = { "${it.category}|${it.title}|${it.source}" }
                    ) { item ->
                        Box(
                            modifier = Modifier
                                .width(245.dp)
                                .terminalSurface(
                                    shape = RoundedCornerShape(14.dp),
                                    isDarkMode = isDarkMode,
                                    accentTint = GoldPrimary,
                                    elevated = false,
                                    borderWidth = 0.9.dp
                                )
                                .clickable {
                                    onAskQuestion("Tell me the latest live update about: ${item.title}")
                                }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = item.category,
                                        color = goldAccent,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = item.pubDate.ifBlank { item.source },
                                        color = greenAccent,
                                        fontSize = 7.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = item.title,
                                    color = primaryText,
                                    fontSize = 10.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 13.sp
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = item.source,
                                    color = subtleText,
                                    fontSize = 8.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
        }

        // 0.5 JASHX AI Real-Time Bidirectional Live Voice Console
        item(key = "jashx_voice_console", contentType = "voice_console") {
            JashxLiveVoiceConsoleCard(
                liveVoiceState = liveVoiceState,
                gold999 = gold999,
                silver1kg = silver1kg,
                isMarketOpen = isMarketOpen,
                micPermissionDeniedHint = micPermissionDeniedHint,
                onToggleLiveVoice = {
                    val active = liveVoiceState.status == LiveVoiceStatus.CONNECTING ||
                        liveVoiceState.status == LiveVoiceStatus.LISTENING ||
                        liveVoiceState.status == LiveVoiceStatus.THINKING ||
                        liveVoiceState.status == LiveVoiceStatus.SPEAKING
                    if (active && liveVoiceState.isVoiceModalOpen) {
                        onStopLiveVoice()
                    } else {
                        launchLiveVoiceWithMicCheck()
                    }
                },
                onSelectVoicePersona = onSelectVoicePersona,
                onClearVoiceError = {
                    micPermissionDeniedHint = false
                    onClearVoiceError()
                }
            )
        }

        // 1. Live Market Predictions Card
        item(key = "jashx_prediction_card", contentType = "prediction_card") {
            TerminalCard(
                shape = RoundedCornerShape(18.dp),
                isDarkMode = isDarkMode,
                accentTint = GoldPrimary,
                elevated = true,
                borderWidth = 1.1.dp,
                modifier = Modifier.fillMaxWidth().testTag("jashx_prediction_card")
            ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // Header Row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_jashx_ai_logo),
                            contentDescription = "JASHX AI Logo",
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .border(1.dp, goldAccent, CircleShape)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "JASHX AI Market Predictions",
                                color = primaryText,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Autonomous Trend Bias • Pivot Points • Targets • Stop-Loss",
                                color = goldSubtle,
                                fontSize = 10.sp
                            )
                        }
                    }

                    IconButton(
                        onClick = onRefreshPrediction,
                        modifier = Modifier.size(48.dp).testTag("refresh_prediction_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh",
                            tint = goldAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                val pred = prediction
                if (pred != null) {
                    // Bias & Confidence Row
                    val biasColor = Color(pred.bias.signalColorHex)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(biasColor.copy(alpha = 0.12f))
                            .border(1.dp, biasColor.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = CircleShape,
                                color = biasColor,
                                modifier = Modifier.size(10.dp)
                            ) {}
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = pred.bias.label,
                                    color = biasColor,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = "Confidence: ${pred.confidencePercent}% • ${pred.horizon}",
                                    color = primaryText.copy(alpha = 0.8f),
                                    fontSize = 10.sp
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Current LTP",
                                color = secondaryText,
                                fontSize = 9.sp
                            )
                            Text(
                                text = "₹${String.format("%,.0f", pred.currentPrice)}",
                                style = TabularNumeralStyle,
                                color = primaryText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Targets & Stop Loss Grid
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .terminalSurface(
                                    shape = RoundedCornerShape(12.dp),
                                    isDarkMode = isDarkMode,
                                    accentTint = GoldLight,
                                    elevated = false,
                                    borderWidth = 0.9.dp
                                )
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("TARGET 1", color = goldSubtle, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "₹${String.format("%,.0f", pred.target1)}",
                                    style = TabularNumeralStyle,
                                    color = primaryText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .terminalSurface(
                                    shape = RoundedCornerShape(12.dp),
                                    isDarkMode = isDarkMode,
                                    accentTint = MarketGreen,
                                    elevated = false,
                                    borderWidth = 0.9.dp
                                )
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("TARGET 2", color = greenAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "₹${String.format("%,.0f", pred.target2)}",
                                    style = TabularNumeralStyle,
                                    color = primaryText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .terminalSurface(
                                    shape = RoundedCornerShape(12.dp),
                                    isDarkMode = isDarkMode,
                                    accentTint = MarketRed,
                                    elevated = false,
                                    borderWidth = 0.9.dp
                                )
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("STOP LOSS", color = redAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "₹${String.format("%,.0f", pred.stopLoss)}",
                                    style = TabularNumeralStyle,
                                    color = primaryText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Floor Trader Pivot Levels (P, R1, S1, R2, S2)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .terminalSurface(
                                shape = RoundedCornerShape(12.dp),
                                isDarkMode = isDarkMode,
                                accentTint = SilverPrimary,
                                elevated = false,
                                borderWidth = 0.9.dp
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("S2", color = redAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text("₹${String.format("%,.0f", pred.support2)}", style = TabularNumeralStyle, color = primaryText, fontSize = 10.5.sp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("S1", color = redAccent.copy(alpha = 0.85f), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text("₹${String.format("%,.0f", pred.support1)}", style = TabularNumeralStyle, color = primaryText, fontSize = 10.5.sp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("PIVOT (P)", color = goldAccent, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                                Text("₹${String.format("%,.0f", pred.pivotPoint)}", style = TabularNumeralStyle, color = goldSubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("R1", color = greenAccent.copy(alpha = 0.85f), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text("₹${String.format("%,.0f", pred.resistance1)}", style = TabularNumeralStyle, color = primaryText, fontSize = 10.5.sp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("R2", color = greenAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text("₹${String.format("%,.0f", pred.resistance2)}", style = TabularNumeralStyle, color = primaryText, fontSize = 10.5.sp)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "RSI(14): ${pred.rsi14} • ${pred.macdStatus}",
                            color = subtleText,
                            fontSize = 9.5.sp
                        )
                        Text(
                            text = "Sync: ${pred.generatedTimeStr}",
                            color = goldSubtle,
                            fontSize = 9.5.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = pred.summaryInsight,
                        color = if (isDarkMode) Color.LightGray else TerminalLightTextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Action Button: Request Comprehensive Commentary
                Button(
                    onClick = onGenerateAnalysis,
                    enabled = !isGenerating,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GoldPrimary,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .testTag("jashx_generate_analysis_button")
                ) {
                    if (isGenerating) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = TitaniumBlack,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("JASHX AI is thinking & speaking...", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    } else {
                        Icon(
                            imageVector = Icons.Default.Analytics,
                            contentDescription = "Analyze",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Generate Comprehensive Market Commentary", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                }
            }
        }
        }

        // 2. Multi-Turn Conversational Human-Speaking JASHX AI Assistant
        item(key = "jashx_chat_card", contentType = "chat_card") {
            TerminalCard(
                shape = RoundedCornerShape(18.dp),
                isDarkMode = isDarkMode,
                elevated = true,
                modifier = Modifier.fillMaxWidth().testTag("jashx_chat_card")
            ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_jashx_ai_logo),
                            contentDescription = "JASHX AI Logo",
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .border(1.dp, goldAccent, CircleShape)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "JASHX AI Human-Speaking Assistant",
                                color = primaryText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Real-Time Voice & Chat • Live 1s Feed • Up-to-Date Web",
                                color = goldSubtle,
                                fontSize = 9.sp
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isSpeakingNow) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MarketRed.copy(alpha = 0.2f),
                                border = androidx.compose.foundation.BorderStroke(0.8.dp, MarketRed),
                                modifier = Modifier.clickable { stopSpeaking() }
                            ) {
                                Text(
                                    text = "⏹ Stop Voice",
                                    color = redAccent,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Text(
                            text = "jashx-ai-v2.0",
                            color = goldSubtle,
                            fontSize = 9.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Chat Messages Window
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .terminalSurface(
                            shape = RoundedCornerShape(14.dp),
                            isDarkMode = isDarkMode,
                            elevated = false,
                            borderWidth = 0.9.dp
                        )
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    chatMessages.takeLast(20).forEach { msg ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (msg.isFromUser) Arrangement.End else Arrangement.Start,
                            verticalAlignment = Alignment.Top
                        ) {
                            if (!msg.isFromUser) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_jashx_ai_logo),
                                    contentDescription = "JASHX AI",
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .border(0.5.dp, goldAccent, CircleShape)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = when {
                                    msg.isFromUser -> GoldPrimary
                                    isDarkMode -> TerminalCardElevated
                                    else -> TerminalLightBg
                                },
                                border = androidx.compose.foundation.BorderStroke(
                                    0.8.dp,
                                    when {
                                        msg.isFromUser -> GoldLight.copy(alpha = 0.85f)
                                        isDarkMode -> TerminalDivider
                                        else -> TerminalLightDivider
                                    }
                                ),
                                modifier = Modifier.widthIn(max = 285.dp)
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                    Text(
                                        text = if (msg.isFromUser) msg.text else formatCleanDisplay(msg.text),
                                        color = if (msg.isFromUser) Color.Black else primaryText,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp
                                    )
                                    if (!msg.isFromUser && msg.text != "Thinking...") {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { speakTextLikeHuman(msg.text) }
                                                .padding(vertical = 2.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.VolumeUp,
                                                contentDescription = "Speak answer aloud",
                                                tint = goldAccent,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Speak aloud",
                                                color = goldSubtle,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isGenerating) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_jashx_ai_logo),
                                contentDescription = "Loading",
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = goldAccent,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("JASHX AI is responding...", color = goldSubtle, fontSize = 10.sp)
                        }
                    }

                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFFFF5252).copy(alpha = 0.12f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF5252).copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("jashx_ai_error_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = errorMessage,
                                    color = Color(0xFFFF8A80),
                                    fontSize = 10.5.sp,
                                    lineHeight = 14.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                val lastUserQuestion = chatMessages.lastOrNull { it.isFromUser }?.text
                                if (!lastUserQuestion.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    TextButton(
                                        onClick = { onAskQuestion(lastUserQuestion) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "Retry",
                                            color = GoldPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Suggestion Chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(
                        items = promptSuggestions,
                        key = { it }
                    ) { suggestion ->
                        TerminalPill(
                            selected = false,
                            onClick = { onAskQuestion(suggestion) },
                            isDarkMode = isDarkMode,
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Text(
                                text = suggestion,
                                color = goldSubtle,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Input Bar (Voice Mic + Instant non-blocking submission + Keyboard Send support)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .terminalSurface(
                            shape = RoundedCornerShape(14.dp),
                            isDarkMode = isDarkMode,
                            accentTint = GoldPrimary,
                            elevated = false,
                            borderWidth = 1.dp
                        )
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextField(
                        value = customQuery,
                        onValueChange = { customQuery = it },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            imeAction = androidx.compose.ui.text.input.ImeAction.Send
                        ),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                            onSend = {
                                if (customQuery.isNotBlank()) {
                                    onAskQuestion(customQuery.trim())
                                    customQuery = ""
                                }
                            }
                        ),
                        placeholder = {
                            Text("Talk or ask JASHX AI anything (feeds, rates, politics...)", fontSize = 11.sp, color = subtleText)
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = primaryText,
                            unfocusedTextColor = primaryText
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("jashx_chat_input")
                    )

                    // Real-Time Voice Toggle Button (Bidirectional JASHX AI Voice)
                    val isVoiceChannelActive = liveVoiceState.status == LiveVoiceStatus.CONNECTING ||
                        liveVoiceState.status == LiveVoiceStatus.LISTENING ||
                        liveVoiceState.status == LiveVoiceStatus.THINKING ||
                        liveVoiceState.status == LiveVoiceStatus.SPEAKING
                    IconButton(
                        onClick = {
                            if (isVoiceChannelActive && liveVoiceState.isVoiceModalOpen) {
                                onStopLiveVoice()
                            } else {
                                launchLiveVoiceWithMicCheck()
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("jashx_voice_mic_button")
                    ) {
                        Icon(
                            imageVector = if (isVoiceChannelActive) Icons.Default.StopCircle else Icons.Default.Mic,
                            contentDescription = if (isVoiceChannelActive) "End Live Voice" else "Talk Live to JASHX AI",
                            tint = if (isVoiceChannelActive) MarketRed else GoldPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            if (customQuery.isNotBlank()) {
                                onAskQuestion(customQuery.trim())
                                customQuery = ""
                            }
                        },
                        enabled = customQuery.isNotBlank(),
                        modifier = Modifier.testTag("jashx_send_chat_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Send,
                            contentDescription = "Send",
                            tint = if (customQuery.isNotBlank()) GoldPrimary else TextDimTertiary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        }

        // 3. Full Commentary & Insights Card
        item(key = "jashx_response_card", contentType = "response_card") {
            AnimatedVisibility(visible = aiAnalysisText.isNotBlank() || errorMessage != null) {
                TerminalCard(
                    shape = RoundedCornerShape(18.dp),
                    isDarkMode = isDarkMode,
                    accentTint = if (errorMessage != null) MarketRed else GoldPrimary,
                    elevated = true,
                    borderWidth = 1.1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("jashx_response_card")
                ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Psychology,
                                contentDescription = "JASHX AI Output",
                                tint = goldAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "JASHX AI Live Commentary",
                                color = primaryText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (aiAnalysisText.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { speakTextLikeHuman(aiAnalysisText) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VolumeUp,
                                        contentDescription = "Speak Commentary",
                                        tint = goldAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("JASHX AI Analysis", aiAnalysisText))
                                        Toast.makeText(context, "Copied analysis to clipboard", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = "Copy Analysis",
                                        tint = secondaryText,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    if (errorMessage != null) {
                        Text(
                            text = BrandSanitizer.sanitizeForUserDisplay(errorMessage),
                            color = redAccent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    } else {
                        Text(
                            text = formatCleanDisplay(aiAnalysisText),
                            color = primaryText,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
            }
        }

        item(key = "jashx_rates_disclaimer", contentType = "rates_disclaimer") {
            RatesDisclaimerBanner(tag = "jashx_ai_rates_disclaimer_card")
        }
    }
}

@Composable
private fun JashxLiveVoiceConsoleCard(
    liveVoiceState: LiveVoiceUiState,
    gold999: CommodityContract?,
    silver1kg: CommodityContract?,
    isMarketOpen: Boolean,
    micPermissionDeniedHint: Boolean,
    onToggleLiveVoice: () -> Unit,
    onSelectVoicePersona: (JashxVoicePersona) -> Unit,
    onClearVoiceError: () -> Unit
) {
    val isDarkMode = LocalIsDarkTheme.current
    val primaryText = if (isDarkMode) TextWhitePrimary else TerminalLightTextPrimary
    val secondaryText = if (isDarkMode) TextMutedSecondary else TerminalLightTextSecondary
    val goldSubtle = if (isDarkMode) GoldLight else GoldLightModeDark
    val isActive = liveVoiceState.status == LiveVoiceStatus.CONNECTING ||
        liveVoiceState.status == LiveVoiceStatus.LISTENING ||
        liveVoiceState.status == LiveVoiceStatus.THINKING ||
        liveVoiceState.status == LiveVoiceStatus.SPEAKING

    val pulseScaleState = if (isActive) {
        val pulseTransition = rememberInfiniteTransition(label = "jashx_voice_pulse")
        pulseTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = if (liveVoiceState.status == LiveVoiceStatus.SPEAKING) 1.24f else 1.15f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 750, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulse_scale"
        )
    } else {
        null
    }

    val statusColor = when (liveVoiceState.status) {
        LiveVoiceStatus.IDLE -> GoldPrimary
        LiveVoiceStatus.CONNECTING -> GoldLight
        LiveVoiceStatus.LISTENING -> MarketGreen
        LiveVoiceStatus.THINKING -> GoldPrimary
        LiveVoiceStatus.SPEAKING -> Color(0xFF38BDF8)
        LiveVoiceStatus.ERROR -> MarketRed
    }

    val statusBadgeText = when (liveVoiceState.status) {
        LiveVoiceStatus.IDLE -> "VOICE READY"
        LiveVoiceStatus.CONNECTING -> "CONNECTING"
        LiveVoiceStatus.LISTENING -> "LISTENING LIVE"
        LiveVoiceStatus.THINKING -> "THINKING"
        LiveVoiceStatus.SPEAKING -> "JASHX SPEAKING"
        LiveVoiceStatus.ERROR -> "ATTENTION"
    }

    TerminalCard(
        shape = RoundedCornerShape(20.dp),
        isDarkMode = isDarkMode,
        accentTint = if (isActive) statusColor else GoldPrimary,
        elevated = true,
        borderWidth = if (isActive) 1.6.dp else 1.2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("jashx_live_voice_console")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .graphicsLayer {
                                    val s = pulseScaleState?.value ?: 1f
                                    scaleX = s
                                    scaleY = s
                                }
                                .clip(CircleShape)
                                .background(statusColor.copy(alpha = if (isActive) 0.28f else 0.14f))
                        )
                        Image(
                            painter = painterResource(id = R.drawable.ic_jashx_ai_logo),
                            contentDescription = "JASHX AI Live Voice Logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .border(1.4.dp, statusColor, CircleShape)
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(TitaniumDarkSurface)
                                .border(1.dp, statusColor, CircleShape)
                        ) {
                            Icon(
                                imageVector = if (liveVoiceState.status == LiveVoiceStatus.SPEAKING) {
                                    Icons.Default.GraphicEq
                                } else {
                                    Icons.Default.Mic
                                },
                                contentDescription = "Voice Status",
                                tint = statusColor,
                                modifier = Modifier.size(10.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "JASHX AI Live Voice",
                            color = primaryText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Real-time two-way conversation • Interrupt anytime",
                            color = goldSubtle,
                            fontSize = 10.sp
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = statusColor.copy(alpha = 0.16f),
                    border = androidx.compose.foundation.BorderStroke(0.8.dp, statusColor)
                ) {
                    Text(
                        text = statusBadgeText,
                        color = statusColor,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Live 1s Bullion Telemetry Attachment Strip
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .terminalSurface(
                        shape = RoundedCornerShape(12.dp),
                        isDarkMode = isDarkMode,
                        accentTint = GoldPrimary,
                        elevated = false,
                        borderWidth = 0.9.dp
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isMarketOpen) MarketGreen else GoldPrimary)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        val goldRateText = gold999?.ltp?.let { "₹${String.format("%,.0f", it)}" } ?: "Syncing"
                        val silverRateText = silver1kg?.ltp?.let { "₹${String.format("%,.0f", it)}" } ?: "Syncing"
                        Text(
                            text = "1s Feed Linked • Gold $goldRateText • Silver $silverRateText",
                            style = TabularNumeralStyle,
                            color = primaryText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (liveVoiceState.lastTelemetrySyncTime.isNotBlank()) {
                        Text(
                            text = "Live",
                            color = MarketGreen,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Live Spoken Transcript & Tool Lookup Indicator
            AnimatedVisibility(
                visible = isActive ||
                    liveVoiceState.liveUserTranscript.isNotBlank() ||
                    liveVoiceState.liveAiTranscript.isNotBlank() ||
                    !liveVoiceState.activeToolCallLabel.isNullOrBlank()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .terminalSurface(
                            shape = RoundedCornerShape(14.dp),
                            isDarkMode = isDarkMode,
                            accentTint = statusColor,
                            elevated = false,
                            borderWidth = 0.9.dp
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val toolLabel = liveVoiceState.activeToolCallLabel
                        if (!toolLabel.isNullOrBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    strokeWidth = 1.5.dp,
                                    color = GoldPrimary,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = BrandSanitizer.sanitizeForUserDisplay(toolLabel),
                                    color = goldSubtle,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        if (isActive && liveVoiceState.status != LiveVoiceStatus.CONNECTING) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = when (liveVoiceState.status) {
                                        LiveVoiceStatus.SPEAKING -> "AI Speaking • Interrupt anytime"
                                        LiveVoiceStatus.THINKING -> "AI Thinking..."
                                        else -> "Mic Active"
                                    },
                                    color = when (liveVoiceState.status) {
                                        LiveVoiceStatus.SPEAKING -> Color(0xFF38BDF8)
                                        LiveVoiceStatus.THINKING -> GoldPrimary
                                        else -> MarketGreen
                                    },
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                LinearProgressIndicator(
                                    progress = { liveVoiceState.micLevel.coerceIn(0.06f, 1f) },
                                    color = if (liveVoiceState.micLevel > 0.12f) MarketGreen else GoldPrimary,
                                    trackColor = if (isDarkMode) TitaniumCardSurface else TerminalLightDivider,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                )
                            }
                        }

                        if (liveVoiceState.liveUserTranscript.isNotBlank()) {
                            Text(
                                text = "You: ${BrandSanitizer.sanitizeForUserDisplay(liveVoiceState.liveUserTranscript)}",
                                color = goldSubtle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 15.sp
                            )
                        }

                        if (liveVoiceState.liveAiTranscript.isNotBlank()) {
                            Text(
                                text = "JASHX AI: ${BrandSanitizer.sanitizeForUserDisplay(liveVoiceState.liveAiTranscript)}",
                                color = primaryText,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                        } else if (isActive) {
                            Text(
                                text = if (liveVoiceState.status == LiveVoiceStatus.CONNECTING) {
                                    "Opening secure low-latency audio channel & syncing latest live feeds..."
                                } else {
                                    "Listening now — ask about gold/silver rates, today's latest news, weather, or anything!"
                                },
                                color = secondaryText,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            // Clean Error / Mic Permission Notice
            val visibleError = when {
                micPermissionDeniedHint -> "Microphone permission is required for JASHX AI live voice."
                !liveVoiceState.errorMessage.isNullOrBlank() -> BrandSanitizer.sanitizeForUserDisplay(liveVoiceState.errorMessage)
                else -> null
            }
            if (!visibleError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MarketRed.copy(alpha = 0.14f),
                    border = androidx.compose.foundation.BorderStroke(0.8.dp, MarketRed.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = visibleError,
                            color = Color(0xFFFF8A80),
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onClearVoiceError) {
                            Text("Dismiss", color = GoldLight, fontSize = 10.5.sp)
                        }
                    }
                }
            }

            // Primary Start / End Live Voice Action Button (>= 48.dp touch target)
            Button(
                onClick = onToggleLiveVoice,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isActive) MarketRed else GoldPrimary,
                    contentColor = if (isActive) Color.White else Color.Black
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("jashx_live_voice_button")
            ) {
                if (liveVoiceState.status == LiveVoiceStatus.CONNECTING) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Connecting Live Voice... (Tap to Cancel)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp
                    )
                } else {
                    if (isActive) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = "End Live Voice",
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.ic_jashx_ai_logo),
                            contentDescription = "Start Live Voice",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .border(1.dp, Color.Black.copy(alpha = 0.55f), CircleShape)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isActive) {
                            "End Live Voice Session"
                        } else {
                            "Talk Live with JASHX AI"
                        },
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

// Deprecation alias so existing references compile seamlessly
@Composable
fun GeminiMarketAnalystView(
    gold999: CommodityContract?,
    silver1kg: CommodityContract?,
    mcxGold: CommodityContract?,
    mcxSilver: CommodityContract?,
    spotGold: CommodityContract?,
    spotInr: CommodityContract?,
    isMarketOpen: Boolean,
    aiAnalysisText: String,
    isGenerating: Boolean,
    errorMessage: String?,
    prediction: MarketPrediction? = null,
    chatMessages: List<ChatMessage> = emptyList(),
    liveVoiceState: LiveVoiceUiState = LiveVoiceUiState(),
    onStartLiveVoice: () -> Unit = {},
    onStopLiveVoice: () -> Unit = {},
    onSelectVoicePersona: (JashxVoicePersona) -> Unit = {},
    onClearVoiceError: () -> Unit = {},
    onGenerateAnalysis: () -> Unit,
    onRefreshPrediction: () -> Unit = {},
    onAskQuestion: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    JashxAiMarketAnalystView(
        gold999 = gold999,
        silver1kg = silver1kg,
        mcxGold = mcxGold,
        mcxSilver = mcxSilver,
        spotGold = spotGold,
        spotInr = spotInr,
        isMarketOpen = isMarketOpen,
        aiAnalysisText = aiAnalysisText,
        isGenerating = isGenerating,
        errorMessage = errorMessage,
        prediction = prediction,
        chatMessages = chatMessages,
        liveVoiceState = liveVoiceState,
        onStartLiveVoice = onStartLiveVoice,
        onStopLiveVoice = onStopLiveVoice,
        onSelectVoicePersona = onSelectVoicePersona,
        onClearVoiceError = onClearVoiceError,
        onGenerateAnalysis = onGenerateAnalysis,
        onRefreshPrediction = onRefreshPrediction,
        onAskQuestion = onAskQuestion,
        modifier = modifier
    )
}
