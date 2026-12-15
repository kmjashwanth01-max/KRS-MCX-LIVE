package com.example.ui.components

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.repository.CloudAnnouncement
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val announcementIstFormatTL = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat =
        SimpleDateFormat("dd MMM yyyy, hh:mm a 'IST'", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
}

private fun formatAnnouncementTimeIst(item: CloudAnnouncement): String {
    val updatedMs = item.updatedAt?.toDate()?.time ?: 0L
    val createdMs = item.createdAt?.toDate()?.time ?: 0L
    val bestMs = maxOf(updatedMs, createdMs)
    if (bestMs <= 0L) return "Latest Broadcast"
    val fmt = announcementIstFormatTL.get()
        ?: SimpleDateFormat("dd MMM yyyy, hh:mm a 'IST'", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
    return fmt.format(Date(bestMs))
}

@Composable
private fun priorityColors(priority: String): Pair<Color, Color> {
    return when (priority.lowercase()) {
        "urgent" -> Color(0xFFFF5252) to Color(0xFF450A0A)
        "high" -> GoldPrimary to Color(0xFF332609)
        else -> MarketGreen to MarketGreenGlow
    }
}

/**
 * Dedicated Announcements ("Notices") tab displaying live official bulletins from Cloud Firestore
 * sorted newest/latest first.
 */
@Composable
fun AnnouncementsTabView(
    announcements: List<CloudAnnouncement>,
    isDarkMode: Boolean,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    isAdmin: Boolean = false,
    isDeleting: Boolean = false,
    isMutating: Boolean = false,
    onCreateAnnouncement: ((title: String, message: String, priority: String) -> Unit)? = null,
    onUpdateAnnouncement: ((item: CloudAnnouncement, title: String, message: String, priority: String, isActive: Boolean) -> Unit)? = null,
    onDeleteAnnouncement: ((CloudAnnouncement) -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    modifier: Modifier = Modifier
) {
    val primaryText = if (isDarkMode) Color.White else Color(0xFF0F172A)
    val secondaryText = if (isDarkMode) Color.LightGray else Color(0xFF334155)
    var announcementToDelete by remember { mutableStateOf<CloudAnnouncement?>(null) }
    var showEditorDialog by remember { mutableStateOf(false) }
    var editingAnnouncement by remember { mutableStateOf<CloudAnnouncement?>(null) }
    var editorTitle by remember { mutableStateOf("") }
    var editorMessage by remember { mutableStateOf("") }
    var editorPriority by remember { mutableStateOf("normal") }
    var editorIsActive by remember { mutableStateOf(true) }
    var editorError by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag("announcements_tab_view"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Header Card with Live Cloud Sync, Refresh Button & Admin New Announcement Button
        item(key = "announcements_header") {
            LiquidGlassCard(
                shape = RoundedCornerShape(18.dp),
                isDarkMode = isDarkMode,
                accentTint = GoldPrimary,
                elevated = true,
                borderWidth = 1.2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(GoldPrimary.copy(alpha = 0.18f))
                                .border(1.dp, GoldPrimary, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Campaign,
                                contentDescription = "Official Announcements",
                                tint = GoldPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Official KRS Announcements",
                                color = primaryText,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Real-time cloud bulletins • Latest shown first",
                                color = if (isDarkMode) GoldLight else Color(0xFFB45309),
                                fontSize = 11.sp
                            )
                        }
                    }

                    FilledTonalIconButton(
                        onClick = onRefresh,
                        enabled = !isRefreshing,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_refresh_announcements")
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = GoldPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh Announcements",
                                tint = GoldPrimary
                            )
                        }
                    }
                }

                if (isAdmin && onCreateAnnouncement != null) {
                    Button(
                        onClick = {
                            editingAnnouncement = null
                            editorTitle = ""
                            editorMessage = ""
                            editorPriority = "normal"
                            editorIsActive = true
                            editorError = null
                            showEditorDialog = true
                        },
                        enabled = !isMutating && !isDeleting,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GoldPrimary,
                            contentColor = Color.Black
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_new_announcement")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AddCircleOutline,
                            contentDescription = "New Announcement",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "New Announcement",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
        }

        // 2. Announcements List (Latest Highlighted First)
        if (announcements.isEmpty()) {
            item(key = "announcements_empty") {
                LiquidGlassCard(
                    shape = RoundedCornerShape(16.dp),
                    isDarkMode = isDarkMode,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("announcements_empty_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.NotificationsNone,
                            contentDescription = "No announcements",
                            tint = GoldPrimary,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = "Connecting to KRS Live Notices...",
                            color = primaryText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Official market notices, holiday schedules, and rate alerts pushed by Jashwanth appear here automatically.",
                            color = secondaryText,
                            fontSize = 12.sp
                        )
                        OutlinedButton(
                            onClick = onRefresh,
                            border = BorderStroke(1.dp, GoldPrimary),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = GoldPrimary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Fetch Latest Notices", color = GoldPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else {
            itemsIndexed(
                items = announcements,
                key = { index, item -> item.id.ifBlank { "ann_${index}_${item.title}" } }
            ) { index, item ->
                val isLatest = index == 0
                val (prioFg, prioBg) = priorityColors(item.priority)
                LiquidGlassCard(
                    shape = RoundedCornerShape(16.dp),
                    isDarkMode = isDarkMode,
                    accentTint = if (isLatest) GoldPrimary else null,
                    elevated = isLatest,
                    borderWidth = if (isLatest) 1.4.dp else 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(if (isLatest) "latest_announcement_card" else "announcement_card_$index")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isLatest) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = GoldPrimary
                                    ) {
                                        Text(
                                            text = "LATEST",
                                            color = Color.Black,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = prioBg
                                ) {
                                    Text(
                                        text = item.priority.uppercase(),
                                        color = prioFg,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            Text(
                                text = formatAnnouncementTimeIst(item),
                                color = if (isDarkMode) TextDimTertiary else Color(0xFF64748B),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Text(
                            text = item.title,
                            color = primaryText,
                            fontSize = if (isLatest) 15.5.sp else 14.sp,
                            fontWeight = FontWeight.ExtraBold
                        )

                        Text(
                            text = item.message,
                            color = secondaryText,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )

                        if (isAdmin && (onUpdateAnnouncement != null || onDeleteAnnouncement != null)) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (onUpdateAnnouncement != null) {
                                    OutlinedButton(
                                        onClick = {
                                            editingAnnouncement = item
                                            editorTitle = item.title
                                            editorMessage = item.message
                                            editorPriority = item.priority.lowercase().takeIf {
                                                it in listOf("normal", "high", "urgent")
                                            } ?: "normal"
                                            editorIsActive = item.isActive
                                            editorError = null
                                            showEditorDialog = true
                                        },
                                        enabled = !isMutating && !isDeleting,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, GoldPrimary.copy(alpha = 0.85f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = GoldPrimary),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("btn_edit_announcement_${item.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = "Edit Notice",
                                            tint = GoldPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Edit",
                                            color = if (isDarkMode) GoldLight else Color(0xFFB45309),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                if (onDeleteAnnouncement != null) {
                                    OutlinedButton(
                                        onClick = { announcementToDelete = item },
                                        enabled = !isDeleting && !isMutating,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, MarketRed.copy(alpha = 0.85f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A80)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("btn_delete_announcement_${item.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Delete Notice",
                                            tint = MarketRed,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Delete",
                                            color = if (isDarkMode) Color(0xFFFF8A80) else Color(0xFFB91C1C),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "announcements_bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (isAdmin && showEditorDialog) {
        val editingItem = editingAnnouncement
        val isEditMode = editingItem != null
        Dialog(
            onDismissRequest = {
                if (!isMutating) showEditorDialog = false
            },
            properties = DialogProperties(dismissOnBackPress = !isMutating, dismissOnClickOutside = !isMutating)
        ) {
            LiquidGlassDialogShell(
                isDarkMode = isDarkMode,
                accentTint = GoldPrimary,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("announcement_editor_dialog")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (isEditMode) Icons.Default.EditNote else Icons.Default.Campaign,
                            contentDescription = null,
                            tint = GoldPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = if (isEditMode) "Edit Announcement" else "Create Announcement",
                            color = if (isDarkMode) GoldPrimary else Color(0xFFB45309),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    OutlinedTextField(
                        value = editorTitle,
                        onValueChange = {
                            editorTitle = it
                            editorError = null
                        },
                        label = { Text("Notice Title *") },
                        placeholder = { Text("e.g. Market Holiday Notice") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GoldPrimary,
                            unfocusedBorderColor = if (isDarkMode) TitaniumBorder else Color(0xFFCBD5E1),
                            focusedTextColor = primaryText,
                            unfocusedTextColor = primaryText
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("announcement_title_input")
                    )

                    OutlinedTextField(
                        value = editorMessage,
                        onValueChange = {
                            editorMessage = it
                            editorError = null
                        },
                        label = { Text("Announcement Message *") },
                        placeholder = { Text("Write announcement details for all traders...") },
                        minLines = 3,
                        maxLines = 6,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GoldPrimary,
                            unfocusedBorderColor = if (isDarkMode) TitaniumBorder else Color(0xFFCBD5E1),
                            focusedTextColor = primaryText,
                            unfocusedTextColor = primaryText
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("announcement_message_input")
                    )

                    Text(
                        text = "Priority Level:",
                        color = secondaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("normal", "high", "urgent").forEach { level ->
                            val selected = editorPriority.equals(level, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = { editorPriority = level },
                                label = {
                                    Text(
                                        text = level.uppercase(),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = when (level) {
                                        "urgent" -> MarketRed
                                        "high" -> GoldPrimary
                                        else -> MarketGreen
                                    },
                                    selectedLabelColor = if (level == "urgent") Color.White else Color.Black
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("announcement_priority_$level")
                            )
                        }
                    }

                    if (isEditMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Active (visible in Notices tab)",
                                color = primaryText,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = editorIsActive,
                                onCheckedChange = { editorIsActive = it },
                                modifier = Modifier.testTag("announcement_active_switch")
                            )
                        }
                    }

                    if (!editorError.isNullOrBlank()) {
                        Text(
                            text = editorError ?: "",
                            color = Color(0xFFFF5252),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showEditorDialog = false },
                            enabled = !isMutating,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (isDarkMode) TitaniumBorder else Color(0xFFCBD5E1)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_cancel_announcement_editor")
                        ) {
                            Text("Cancel", color = secondaryText, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = {
                                val cleanTitle = editorTitle.trim()
                                val cleanMessage = editorMessage.trim()
                                if (cleanTitle.isBlank() || cleanMessage.isBlank()) {
                                    editorError = "Please enter both a title and message."
                                    return@Button
                                }
                                if (isEditMode && editingItem != null) {
                                    onUpdateAnnouncement?.invoke(
                                        editingItem,
                                        cleanTitle,
                                        cleanMessage,
                                        editorPriority,
                                        editorIsActive
                                    )
                                } else {
                                    onCreateAnnouncement?.invoke(
                                        cleanTitle,
                                        cleanMessage,
                                        editorPriority
                                    )
                                }
                                showEditorDialog = false
                            },
                            enabled = !isMutating,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GoldPrimary,
                                contentColor = Color.Black
                            ),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(48.dp)
                                .testTag("btn_save_announcement")
                        ) {
                            Text(
                                text = if (isEditMode) "Save Changes" else "Publish Notice",
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }
    }

    val pendingDelete = announcementToDelete
    if (isAdmin && onDeleteAnnouncement != null && pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { announcementToDelete = null },
            title = {
                Text("Delete Official Notice?", fontWeight = FontWeight.Bold, color = Color(0xFFFF8A80))
            },
            text = {
                Text(
                    text = "Permanently delete \"${pendingDelete.title}\" from Cloud Database so it is removed for all users?",
                    color = primaryText,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteAnnouncement(pendingDelete)
                        announcementToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MarketRed, contentColor = Color.White),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_confirm_delete_announcement")
                ) {
                    Text("Delete Notice", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { announcementToDelete = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = secondaryText)
                }
            },
            containerColor = if (isDarkMode) Color(0xEB07090D) else Color(0xF5FFFFFF)
        )
    }
}

/**
 * Shown strictly 1 time when a brand-new future announcement is released by Admin,
 * keeping users immediately informed without repeating on subsequent app launches.
 */
@Composable
fun LatestAnnouncementsLaunchDialog(
    announcements: List<CloudAnnouncement>,
    onViewNoticesTab: () -> Unit,
    onDismiss: () -> Unit,
    onDownloadUpdate: (() -> Unit)? = null
) {
    val isDark = LocalIsDarkTheme.current
    val latest = announcements.firstOrNull() ?: return
    val (prioFg, prioBg) = priorityColors(latest.priority)
    val primaryText = if (isDark) Color.White else Color(0xFF0F172A)
    val secondaryText = if (isDark) Color(0xFFE2E8F0) else Color(0xFF334155)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true)
    ) {
        LiquidGlassDialogShell(
            isDarkMode = isDark,
            accentTint = GoldPrimary,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("launch_announcement_dialog")
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(GoldPrimary.copy(alpha = 0.16f))
                                .border(0.9.dp, GoldPrimary.copy(alpha = 0.7f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Campaign,
                                contentDescription = "Latest Announcement",
                                tint = GoldPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Latest Announcement",
                                color = if (isDark) GoldPrimary else Color(0xFFB45309),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = formatAnnouncementTimeIst(latest),
                                color = if (isDark) Color.LightGray else Color(0xFF64748B),
                                fontSize = 10.sp
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = prioBg.copy(alpha = 0.72f)
                    ) {
                        Text(
                            text = latest.priority.uppercase(),
                            color = prioFg,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(14.dp),
                            isDarkMode = isDark,
                            accentTint = GoldPrimary,
                            elevated = false,
                            borderWidth = 0.85.dp
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = latest.title,
                            color = primaryText,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = latest.message,
                            color = secondaryText,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )
                    }
                }

                if (announcements.size > 1) {
                    Text(
                        text = "+${announcements.size - 1} more active notice(s) in Notices tab",
                        color = if (isDark) GoldLight else Color(0xFFB45309),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (onDownloadUpdate != null) {
                    Button(
                        onClick = onDownloadUpdate,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MarketGreen,
                            contentColor = Color.Black
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_launch_announcement_download_update")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Download & Install Update", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.9.dp, if (isDark) Color.White.copy(alpha = 0.18f) else Color(0xFFCBD5E1)),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("btn_dismiss_launch_announcement")
                    ) {
                        Text(
                            text = "Got It",
                            color = if (isDark) Color.LightGray else Color(0xFF475569),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }

                    Button(
                        onClick = onViewNoticesTab,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GoldPrimary,
                            contentColor = Color.Black
                        ),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(48.dp)
                            .testTag("btn_open_notices_from_dialog")
                    ) {
                        Icon(Icons.Default.Campaign, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open Notices", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
