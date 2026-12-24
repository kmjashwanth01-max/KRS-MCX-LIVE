package com.example.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * High-performance opaque KRS Bullion Terminal surface system.
 * Uses solid Material 3 containers and crisp hairline borders with zero GPU overdraw,
 * zero backdrop bitmaps, and zero translucent blur passes for smooth 60-120fps scrolling.
 */
object TerminalSurfaceTokens {
    val DarkGreenBoxBg = Color(0xFF0B2419)
    val DarkRedBoxBg = Color(0xFF2B1016)
    val LightGreenBoxBg = Color(0xFFDCFCE7)
    val LightRedBoxBg = Color(0xFFFEE2E2)

    val DarkGreenBoxBorder = Color(0xFF1C7C54)
    val DarkRedBoxBorder = Color(0xFFB33939)
    val LightGreenBoxBorder = Color(0xFF16A34A)
    val LightRedBoxBorder = Color(0xFFDC2626)
}

fun terminalRateBoxBg(isDarkMode: Boolean, isDown: Boolean): Color = when {
    isDarkMode && isDown -> TerminalSurfaceTokens.DarkRedBoxBg
    isDarkMode -> TerminalSurfaceTokens.DarkGreenBoxBg
    isDown -> TerminalSurfaceTokens.LightRedBoxBg
    else -> TerminalSurfaceTokens.LightGreenBoxBg
}

fun terminalRateBoxBorderColor(isDarkMode: Boolean, isDown: Boolean): Color = when {
    isDarkMode && isDown -> TerminalSurfaceTokens.DarkRedBoxBorder
    isDarkMode -> TerminalSurfaceTokens.DarkGreenBoxBorder
    isDown -> TerminalSurfaceTokens.LightRedBoxBorder
    else -> TerminalSurfaceTokens.LightGreenBoxBorder
}

private fun blendOpaqueTint(base: Color, accentTint: Color?, factor: Float): Color {
    if (accentTint == null) return base
    return Color(
        red = (base.red * (1f - factor) + accentTint.red * factor).coerceIn(0f, 1f),
        green = (base.green * (1f - factor) + accentTint.green * factor).coerceIn(0f, 1f),
        blue = (base.blue * (1f - factor) + accentTint.blue * factor).coerceIn(0f, 1f),
        alpha = 1f
    )
}

fun terminalSurfaceFillColor(
    isDarkMode: Boolean,
    accentTint: Color? = null,
    elevated: Boolean = false
): Color {
    val base = when {
        isDarkMode && elevated -> TerminalCardElevated
        isDarkMode -> TerminalCardBg
        else -> TerminalLightCard
    }
    return blendOpaqueTint(base, accentTint, if (isDarkMode) 0.04f else 0.03f)
}

fun terminalSurfaceBorderColor(
    isDarkMode: Boolean,
    accentTint: Color? = null
): Color {
    if (accentTint == null) {
        return if (isDarkMode) TerminalDivider else TerminalLightDivider
    }
    return accentTint.copy(alpha = if (isDarkMode) 0.45f else 0.55f)
}

fun Modifier.terminalSurface(
    shape: Shape = RoundedCornerShape(16.dp),
    isDarkMode: Boolean = true,
    accentTint: Color? = null,
    elevated: Boolean = false,
    borderWidth: Dp = 1.dp
): Modifier {
    val fill = terminalSurfaceFillColor(isDarkMode = isDarkMode, accentTint = accentTint, elevated = elevated)
    val borderColor = terminalSurfaceBorderColor(isDarkMode = isDarkMode, accentTint = accentTint)
    return this
        .clip(shape)
        .background(fill, shape)
        .border(borderWidth, borderColor, shape)
}

@Composable
fun TerminalCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    isDarkMode: Boolean = LocalIsDarkTheme.current,
    accentTint: Color? = null,
    elevated: Boolean = false,
    borderWidth: Dp = 1.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val containerColor = terminalSurfaceFillColor(
        isDarkMode = isDarkMode,
        accentTint = accentTint,
        elevated = elevated
    )
    val borderColor = terminalSurfaceBorderColor(isDarkMode = isDarkMode, accentTint = accentTint)
    val tonalShadow = if (isDarkMode) 0.dp else (if (elevated) 2.dp else 1.dp)

    if (onClick == null) {
        Surface(
            modifier = modifier,
            shape = shape,
            color = containerColor,
            border = BorderStroke(borderWidth, borderColor),
            shadowElevation = tonalShadow
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = containerColor,
            border = BorderStroke(borderWidth, borderColor),
            shadowElevation = tonalShadow
        ) {
            Column(content = content)
        }
    }
}

@Composable
fun TerminalPill(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDarkMode: Boolean = LocalIsDarkTheme.current,
    accentColor: Color = GoldPrimary,
    shape: Shape = RoundedCornerShape(20.dp),
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val fillColor = when {
        selected && isDarkMode -> blendOpaqueTint(TerminalCardElevated, accentColor, 0.22f)
        selected -> accentColor.copy(alpha = 0.16f)
        isDarkMode -> TerminalCardElevated
        else -> TerminalLightBg
    }
    val borderColor = if (selected) {
        accentColor.copy(alpha = 0.85f)
    } else {
        terminalSurfaceBorderColor(isDarkMode = isDarkMode)
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(fillColor, shape)
            .border(if (selected) 1.dp else 0.85.dp, borderColor, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = accentColor.copy(alpha = 0.22f)),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
fun TerminalSegmentedBar(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    isDarkMode: Boolean = LocalIsDarkTheme.current,
    accentColor: Color = GoldPrimary
) {
    if (items.isEmpty()) return
    val clampedIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val trackColor = if (isDarkMode) TerminalSecondaryBg else TerminalLightBg
    val trackBorder = if (isDarkMode) TerminalDivider else TerminalLightDivider
    val selectedBg = if (isDarkMode) blendOpaqueTint(TerminalCardElevated, accentColor, 0.24f) else accentColor
    val selectedBorder = if (isDarkMode) accentColor.copy(alpha = 0.80f) else accentColor

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(trackColor, RoundedCornerShape(12.dp))
            .border(1.dp, trackBorder, RoundedCornerShape(12.dp))
            .padding(3.dp)
    ) {
        items.forEachIndexed { index, label ->
            val isSelected = index == clampedIndex
            val textColor = when {
                isSelected && isDarkMode -> GoldLight
                isSelected && !isDarkMode -> Color.Black
                isDarkMode -> TextMutedSecondary
                else -> TitaniumLightTextSecondary
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(9.dp))
                    .then(
                        if (isSelected) {
                            Modifier
                                .background(selectedBg, RoundedCornerShape(9.dp))
                                .border(0.85.dp, selectedBorder, RoundedCornerShape(9.dp))
                        } else {
                            Modifier
                        }
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = accentColor.copy(alpha = 0.22f)),
                        onClick = { onSelect(index) }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = textColor,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun TerminalDialogShell(
    modifier: Modifier = Modifier,
    isDarkMode: Boolean = LocalIsDarkTheme.current,
    accentTint: Color = GoldPrimary,
    shape: Shape = RoundedCornerShape(20.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    TerminalCard(
        modifier = modifier,
        shape = shape,
        isDarkMode = isDarkMode,
        accentTint = accentTint,
        elevated = true,
        borderWidth = 1.dp,
        content = content
    )
}
