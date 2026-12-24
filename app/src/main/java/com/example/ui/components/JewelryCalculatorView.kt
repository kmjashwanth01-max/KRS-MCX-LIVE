package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.*
import com.example.ui.theme.*

@Composable
fun JewelryCalculatorView(
    liveGoldLtp: Double,
    purity: GoldPurity,
    weightGrams: Double,
    makingType: MakingChargeType,
    makingRate: Double,
    includeHallmark: Boolean,
    billBreakdown: JewelryBillBreakdown?,
    onPurityChange: (GoldPurity) -> Unit,
    onWeightChange: (Double) -> Unit,
    onMakingTypeChange: (MakingChargeType) -> Unit,
    onMakingRateChange: (Double) -> Unit,
    onToggleHallmark: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val primaryText = if (isDark) Color.White else Color(0xFF0F172A)
    val secondaryText = if (isDark) TextMutedSecondary else Color(0xFF475569)
    val goldAccent = if (isDark) GoldLight else Color(0xFFB45309)
    val hairlineColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color(0xFF0F172A).copy(alpha = 0.10f)

    var weightInput by remember(weightGrams) { mutableStateOf(weightGrams.toString()) }
    var makingInput by remember(makingRate) { mutableStateOf(makingRate.toString()) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Purity Selector
        TerminalCard(
            shape = RoundedCornerShape(20.dp),
            isDarkMode = isDark,
            elevated = true,
            borderWidth = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Gold Purity / Karat",
                    color = primaryText,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GoldPurity.entries.forEach { p ->
                        val isSel = purity == p
                        TerminalPill(
                            selected = isSel,
                            onClick = { onPurityChange(p) },
                            isDarkMode = isDark,
                            accentColor = GoldPrimary,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = p.name.substringBefore("_"),
                                    color = if (isSel) goldAccent else secondaryText,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }

        // Inputs
        TerminalCard(
            shape = RoundedCornerShape(20.dp),
            isDarkMode = isDark,
            elevated = true,
            borderWidth = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = weightInput,
                    onValueChange = {
                        weightInput = it
                        it.toDoubleOrNull()?.let { w -> onWeightChange(w) }
                    },
                    label = { Text("Ornament Weight (Grams)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = primaryText,
                        unfocusedTextColor = primaryText,
                        focusedBorderColor = GoldPrimary,
                        unfocusedBorderColor = hairlineColor
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("jewelry_weight_input")
                )

                OutlinedTextField(
                    value = makingInput,
                    onValueChange = {
                        makingInput = it
                        it.toDoubleOrNull()?.let { m -> onMakingRateChange(m) }
                    },
                    label = { Text("Making Charges (${makingType.label})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = primaryText,
                        unfocusedTextColor = primaryText,
                        focusedBorderColor = GoldPrimary,
                        unfocusedBorderColor = hairlineColor
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("jewelry_making_rate_input")
                )

                // Hallmark toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Include BIS Hallmark Fee (₹45.00 + 3% GST)", color = primaryText, fontSize = 12.sp)
                    Switch(
                        checked = includeHallmark,
                        onCheckedChange = onToggleHallmark,
                        colors = SwitchDefaults.colors(checkedThumbColor = GoldPrimary)
                    )
                }
            }
        }

        // Bill Breakdown
        if (billBreakdown != null) {
            TerminalCard(
                shape = RoundedCornerShape(20.dp),
                isDarkMode = isDark,
                accentTint = GoldPrimary,
                elevated = true,
                borderWidth = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("jewelry_bill_breakdown_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Official Jewelry Invoice Breakdown",
                        color = goldAccent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    HorizontalDivider(color = hairlineColor, thickness = 0.75.dp)

                    BillLineItem("Gold Rate / Gram", "₹${String.format("%,.2f", billBreakdown.baseRatePerGram)}", primaryText, secondaryText)
                    BillLineItem("Net Metal Value (${billBreakdown.weightGrams}g)", "₹${String.format("%,.2f", billBreakdown.metalValue)}", primaryText, secondaryText)
                    BillLineItem("Making Charges", "₹${String.format("%,.2f", billBreakdown.makingChargeAmount)}", primaryText, secondaryText)
                    BillLineItem("BIS Hallmark Fee", "₹${String.format("%,.2f", billBreakdown.hallmarkFee)}", primaryText, secondaryText)
                    BillLineItem("Subtotal (Pre-Tax)", "₹${String.format("%,.2f", billBreakdown.subtotal)}", primaryText, secondaryText)
                    BillLineItem("CGST (1.5%) + SGST (1.5%)", "₹${String.format("%,.2f", billBreakdown.totalGst)}", primaryText, secondaryText)
                    HorizontalDivider(color = GoldPrimary.copy(alpha = 0.38f), thickness = 0.75.dp)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Grand Total (Incl. 3% GST)", color = primaryText, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = "₹${String.format("%,.2f", billBreakdown.grandTotal)}",
                            style = TabularNumeralStyle,
                            color = goldAccent,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }

        RatesDisclaimerBanner(tag = "calculator_rates_disclaimer_card")
    }
}

@Composable
private fun BillLineItem(
    label: String,
    value: String,
    primaryText: Color,
    secondaryText: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = secondaryText, fontSize = 11.5.sp)
        Text(
            text = value,
            style = TabularNumeralStyle,
            color = primaryText,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
