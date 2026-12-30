package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MarketGreen
import com.example.ui.theme.MarketGreenDark
import com.example.ui.theme.MarketRed
import com.example.ui.theme.MarketRedDark
import com.example.ui.theme.terminalRateBoxBg
import com.example.ui.theme.terminalRateBoxBorderColor

private const val COLOR_TRANSITION_MS = 240

/**
 * Lightweight color transition for market green/red/neutral indicators.
 * Short 240ms tween finishes well before the next 1-second tick so animations never pile up.
 */
@Composable
fun rememberSmoothMarketColor(
    targetColor: Color,
    durationMs: Int = COLOR_TRANSITION_MS
): State<Color> = animateColorAsState(
    targetValue = targetColor,
    animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
    label = "smooth_market_color"
)

data class SmoothRateBoxColors(
    val downProgress: State<Float>,
    val isDark: Boolean
) {
    val textColor: Color
        get() {
            val green = if (isDark) MarketGreen else MarketGreenDark
            val red = if (isDark) MarketRed else MarketRedDark
            return lerp(green, red, downProgress.value)
        }

    val backgroundColor: Color
        get() = lerp(
            terminalRateBoxBg(isDarkMode = isDark, isDown = false),
            terminalRateBoxBg(isDarkMode = isDark, isDown = true),
            downProgress.value
        )

    val borderColor: Color
        get() = lerp(
            terminalRateBoxBorderColor(isDarkMode = isDark, isDown = false),
            terminalRateBoxBorderColor(isDarkMode = isDark, isDown = true),
            downProgress.value
        )
}

/**
 * Animates BUY/SELL/BID/ASK pills using a SINGLE float tween (instead of 3 separate color tweens)
 * so direction flips stay silky-smooth at 60-120fps with minimal animation overhead.
 */
@Composable
fun rememberSmoothRateBoxColors(
    isDark: Boolean,
    isDown: Boolean,
    durationMs: Int = COLOR_TRANSITION_MS
): SmoothRateBoxColors {
    val progress = animateFloatAsState(
        targetValue = if (isDown) 1f else 0f,
        animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
        label = "rate_dir_progress"
    )
    return SmoothRateBoxColors(downProgress = progress, isDark = isDark)
}

/**
 * Draws a translucent Apple Liquid Glass rate capsule (frosted fill + top optical specular sheen
 * + glowing hairline rim) strictly in the GPU draw phase with zero recomposition during ticks.
 */
fun Modifier.smoothRateBoxSurface(
    colors: SmoothRateBoxColors,
    cornerRadius: Dp = 12.dp,
    borderWidth: Dp = 0.85.dp
): Modifier {
    val greenBg = terminalRateBoxBg(isDarkMode = colors.isDark, isDown = false)
    val redBg = terminalRateBoxBg(isDarkMode = colors.isDark, isDown = true)
    val greenBorder = terminalRateBoxBorderColor(isDarkMode = colors.isDark, isDown = false)
    val redBorder = terminalRateBoxBorderColor(isDarkMode = colors.isDark, isDown = true)
    val topSheenColor = if (colors.isDark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.45f)

    return this.drawBehind {
        val t = colors.downProgress.value
        val r = cornerRadius.toPx()
        val cr = CornerRadius(r, r)
        val strokePx = borderWidth.toPx()
        val inset = strokePx * 0.5f

        drawRoundRect(
            color = lerp(greenBg, redBg, t),
            cornerRadius = cr
        )
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(topSheenColor, Color.Transparent),
                startY = 0f,
                endY = (size.height * 0.56f).coerceAtLeast(1f)
            ),
            cornerRadius = cr
        )
        drawRoundRect(
            color = lerp(greenBorder, redBorder, t),
            topLeft = Offset(inset, inset),
            size = Size((size.width - strokePx).coerceAtLeast(0f), (size.height - strokePx).coerceAtLeast(0f)),
            cornerRadius = cr,
            style = Stroke(width = strokePx)
        )
    }
}

/**
 * Intentionally lightweight pass-through to preserve 60-120fps scroll smoothness
 * without spawning per-row LaunchedEffect/Animatable overlays every second.
 */
@Composable
fun Modifier.priceTickFlash(
    price: Double,
    isDown: Boolean,
    cornerRadius: Dp = 12.dp,
    isDark: Boolean = true
): Modifier = this
