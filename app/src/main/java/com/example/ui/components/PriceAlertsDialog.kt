package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.ActivePriceAlert
import com.example.model.CommodityContract
import com.example.ui.theme.*
import java.text.DecimalFormat

@Composable
fun PriceAlertsDialog(
    contracts: List<CommodityContract>,
    selectedContractId: String? = null,
    activeAlerts: List<ActivePriceAlert> = emptyList(),
    onDismiss: () -> Unit,
    onSetAlert: (contractId: String, targetPrice: Double, isAbove: Boolean) -> Unit,
    onRemoveAlert: ((String) -> Unit)? = null
) {
    val isDark = LocalIsDarkTheme.current
    val primaryText = if (isDark) Color.White else Color(0xFF0F172A)
    val secondaryText = if (isDark) TextMutedSecondary else Color(0xFF475569)
    val dimText = if (isDark) TextDimTertiary else Color(0xFF64748B)
    val goldAccent = if (isDark) GoldLight else Color(0xFFB45309)
    val hairline = if (isDark) Color.White.copy(alpha = 0.14f) else Color(0xFFCBD5E1)
    val rupeeFormat = remember { DecimalFormat("##,##,##0.00") }

    val eligibleContracts = remember(contracts) {
        if (contracts.isNotEmpty()) contracts else emptyList()
    }

    var chosenContractId by remember {
        mutableStateOf(selectedContractId ?: eligibleContracts.firstOrNull()?.id ?: "gold_999")
    }

    val currentContract = eligibleContracts.firstOrNull { it.id == chosenContractId }
        ?: eligibleContracts.firstOrNull()

    var isBuyTarget by remember { mutableStateOf(false) } // False = Sell (Rises above), True = Buy (Drops below)
    var targetPriceInput by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LiquidGlassDialogShell(
            isDarkMode = isDark,
            accentTint = GoldPrimary,
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f)
                .padding(vertical = 12.dp)
                .testTag("price_alert_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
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
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = "Alerts",
                                tint = GoldPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Gold & Silver Price Alerts",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = primaryText,
                                fontSize = 16.sp
                            )
                            Text(
                                text = "Real-time Push Notifications • 1s Live Stream",
                                style = MaterialTheme.typography.labelSmall,
                                color = goldAccent,
                                fontSize = 10.sp
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("close_alert_dialog_btn")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .liquidGlassSurface(shape = CircleShape, isDarkMode = isDark)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = secondaryText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 1. Commodity Selector Chips
                Text(
                    text = "SELECT COMMODITY CONTRACT:",
                    color = dimText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Spacer(modifier = Modifier.height(6.dp))

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(eligibleContracts) { c ->
                        val isSelected = c.id == chosenContractId
                        LiquidGlassPill(
                            selected = isSelected,
                            onClick = {
                                chosenContractId = c.id
                                targetPriceInput = ""
                                statusMessage = null
                            },
                            isDarkMode = isDark,
                            accentColor = GoldPrimary,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.testTag("select_contract_${c.id}")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = c.symbol,
                                    color = if (isSelected) goldAccent else primaryText,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "₹${rupeeFormat.format(c.ltp)}",
                                    style = TabularNumeralStyle,
                                    color = if (isSelected) goldAccent else secondaryText,
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Current Contract Status Banner
                if (currentContract != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlassSurface(
                                shape = RoundedCornerShape(14.dp),
                                isDarkMode = isDark,
                                accentTint = GoldPrimary,
                                elevated = false,
                                borderWidth = 0.8.dp
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = currentContract.name,
                                    color = primaryText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Current LTP: ₹${rupeeFormat.format(currentContract.ltp)}",
                                    style = TabularNumeralStyle,
                                    color = if (isDark) GoldPrimary else goldAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            val openVal = currentContract.open.takeIf { it > 0.0 }
                                ?: currentContract.previousClose.takeIf { it > 0.0 }
                                ?: currentContract.ltp
                            val closeVal = currentContract.previousClose.takeIf { it > 0.0 } ?: openVal
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Open: ₹${rupeeFormat.format(openVal)}",
                                    style = TabularNumeralStyle,
                                    color = secondaryText,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Close: ₹${rupeeFormat.format(closeVal)}",
                                    style = TabularNumeralStyle,
                                    color = dimText,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 2. Buy vs Sell Target Mode
                Text(
                    text = "TARGET TYPE & CONDITION:",
                    color = dimText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // BUY TARGET (Dip buying: drops below)
                    LiquidGlassPill(
                        selected = isBuyTarget,
                        onClick = { isBuyTarget = true },
                        isDarkMode = isDark,
                        accentColor = MarketGreen,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("alert_target_buy")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "🛒 BUY TARGET",
                                color = if (isBuyTarget) MarketGreen else secondaryText,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Drops Below (≤ Target)",
                                color = dimText,
                                fontSize = 9.5.sp
                            )
                        }
                    }

                    // SELL TARGET (Profit booking: rises above)
                    LiquidGlassPill(
                        selected = !isBuyTarget,
                        onClick = { isBuyTarget = false },
                        isDarkMode = isDark,
                        accentColor = GoldPrimary,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("alert_target_sell")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "📈 SELL TARGET",
                                color = if (!isBuyTarget) goldAccent else secondaryText,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Rises Above (≥ Target)",
                                color = dimText,
                                fontSize = 9.5.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 3. Quick Percentage Delta Presets
                val basePrice = currentContract?.ltp ?: 146040.0
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val presets = if (isBuyTarget) {
                        listOf(-0.25, -0.5, -1.0, -2.0)
                    } else {
                        listOf(0.25, 0.5, 1.0, 2.0)
                    }
                    presets.forEach { pct ->
                        val calcPrice = basePrice * (1.0 + pct / 100.0)
                        LiquidGlassPill(
                            selected = false,
                            onClick = { targetPriceInput = String.format("%.0f", calcPrice) },
                            isDarkMode = isDark,
                            accentColor = if (pct > 0) GoldPrimary else MarketGreen,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "${if (pct > 0) "+" else ""}$pct%",
                                style = TabularNumeralStyle,
                                color = if (pct > 0) goldAccent else MarketGreen,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 7.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // 4. Target Trigger Price TextField (starts empty — never auto-filled)
                val parsedTarget = targetPriceInput.trim().toDoubleOrNull()
                val hasUserEnteredTarget = targetPriceInput.isNotBlank() && parsedTarget != null && parsedTarget > 0.0

                OutlinedTextField(
                    value = targetPriceInput,
                    onValueChange = { raw ->
                        val sanitized = buildString {
                            var dotSeen = false
                            for (ch in raw) {
                                if (ch.isDigit()) {
                                    append(ch)
                                } else if (ch == '.' && !dotSeen) {
                                    dotSeen = true
                                    append(ch)
                                }
                            }
                        }
                        targetPriceInput = sanitized
                    },
                    label = { Text("Target Trigger Price (₹)") },
                    placeholder = {
                        Text(
                            text = "Enter target price",
                            color = dimText
                        )
                    },
                    singleLine = true,
                    leadingIcon = {
                        Text(
                            text = "₹",
                            color = GoldPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = primaryText,
                        unfocusedTextColor = primaryText,
                        focusedBorderColor = GoldPrimary,
                        unfocusedBorderColor = hairline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("alert_price_input")
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Activate Button — only enabled once the user enters a valid target price
                Button(
                    onClick = {
                        val target = targetPriceInput.trim().toDoubleOrNull()
                        if (target != null && target > 0.0) {
                            val isAbove = !isBuyTarget
                            onSetAlert(chosenContractId, target, isAbove)
                            targetPriceInput = ""
                            statusMessage = "Alert activated for ${currentContract?.symbol ?: chosenContractId} at ₹${rupeeFormat.format(target)}!"
                        } else {
                            statusMessage = "Please enter a valid numeric target price."
                        }
                    },
                    enabled = hasUserEnteredTarget,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GoldPrimary,
                        contentColor = Color.Black,
                        disabledContainerColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFE2E8F0),
                        disabledContentColor = dimText
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("save_alert_button")
                ) {
                    Icon(Icons.Default.AddAlert, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isBuyTarget) "Set BUY Target Alert" else "Set SELL Target Alert",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }

                AnimatedVisibility(visible = statusMessage != null) {
                    Text(
                        text = statusMessage ?: "",
                        color = goldAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                // 5. Active & Triggered Price Alerts List
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ACTIVE & TRIGGERED ALERTS (${activeAlerts.size})",
                        color = dimText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (activeAlerts.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlassSurface(
                                shape = RoundedCornerShape(14.dp),
                                isDarkMode = isDark,
                                elevated = false,
                                borderWidth = 0.75.dp
                            )
                    ) {
                        Text(
                            text = "No price alerts currently set. Create a target threshold above to receive instant push notifications.",
                            color = dimText,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        activeAlerts.forEach { alert ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .liquidGlassSurface(
                                        shape = RoundedCornerShape(14.dp),
                                        isDarkMode = isDark,
                                        accentTint = if (alert.isTriggered) MarketRed else GoldPrimary,
                                        elevated = false,
                                        borderWidth = 0.85.dp
                                    )
                                    .testTag("alert_item_${alert.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = if (alert.contractSymbol.isNotBlank()) alert.contractSymbol else alert.contractId.uppercase(),
                                                color = primaryText,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = if (alert.isBuyTarget) MarketGreen.copy(alpha = 0.2f) else GoldPrimary.copy(alpha = 0.2f)
                                            ) {
                                                Text(
                                                    text = if (alert.isBuyTarget) "BUY ≤" else "SELL ≥",
                                                    color = if (alert.isBuyTarget) MarketGreen else goldAccent,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "Target Price: ₹${rupeeFormat.format(alert.targetPrice)}",
                                            style = TabularNumeralStyle,
                                            color = if (isDark) GoldPrimary else goldAccent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (alert.isTriggered) "🚨 TRIGGERED & NOTIFIED" else "🟢 Monitoring every 1s",
                                            color = if (alert.isTriggered) Color(0xFFFF8A80) else MarketGreen,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    if (onRemoveAlert != null) {
                                        IconButton(
                                            onClick = { onRemoveAlert(alert.id) },
                                            modifier = Modifier.size(48.dp).testTag("delete_alert_${alert.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteOutline,
                                                contentDescription = "Remove Alert",
                                                tint = secondaryText,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
