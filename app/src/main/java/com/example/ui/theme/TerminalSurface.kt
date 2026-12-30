package com.example.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Zero-lag Apple Liquid Glass & Frosted Blur surface engine.
 * - Ambient atmospheric light orbs use hardware GPU RenderEffect blur ONCE on a cached
 *   static RenderNode (0ms blur work during 60-120fps scrolling or 1-second price ticks).
 * - Tables, cards, pills, and floating chrome use translucent frosted optical glass
 *   with cached diagonal specular refraction rims drawn in a single GPU drawWithCache pass.
 */
object TerminalSurfaceTokens {
    val DarkGreenBoxBg = Color(0x4210B981)
    val DarkRedBoxBg = Color(0x42EF4444)
    val LightGreenBoxBg = Color(0x2816A34A)
    val LightRedBoxBg = Color(0x28DC2626)

    val DarkGreenBoxBorder = Color(0xFF28D09B)
    val DarkRedBoxBorder = Color(0xFFF87171)
    val LightGreenBoxBorder = Color(0xFF16A34A)
    val LightRedBoxBorder = Color(0xFFDC2626)

    val DarkBackdropBase = Color(0xFF050811)
    val LightBackdropBase = Color(0xFFEAF0F7)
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

private fun blendGlassTint(base: Color, accentTint: Color?, factor: Float): Color {
    if (accentTint == null) return base
    return Color(
        red = (base.red * (1f - factor) + accentTint.red * factor).coerceIn(0f, 1f),
        green = (base.green * (1f - factor) + accentTint.green * factor).coerceIn(0f, 1f),
        blue = (base.blue * (1f - factor) + accentTint.blue * factor).coerceIn(0f, 1f),
        alpha = base.alpha
    )
}

fun terminalSurfaceFillColor(
    isDarkMode: Boolean,
    accentTint: Color? = null,
    elevated: Boolean = false
): Color {
    val base = when {
        isDarkMode && elevated -> Color(0xBA141C2B)
        isDarkMode -> Color(0xA8101622)
        elevated -> Color(0xD8FFFFFF)
        else -> Color(0xC8F8FAFC)
    }
    return blendGlassTint(base, accentTint, if (isDarkMode) 0.06f else 0.04f)
}

fun terminalSurfaceBorderColor(
    isDarkMode: Boolean,
    accentTint: Color? = null
): Color {
    if (accentTint == null) {
        return if (isDarkMode) Color.White.copy(alpha = 0.16f) else Color(0xFF94A3B8).copy(alpha = 0.34f)
    }
    return accentTint.copy(alpha = if (isDarkMode) 0.42f else 0.48f)
}

/**
 * Static GPU-cached ambient atmospheric backdrop for Apple Liquid Glass depth.
 * Blurred once into an offscreen hardware RenderNode on API 31+ capable GPUs; falls back
 * gracefully to soft layered radial gradients on older OS / low-RAM devices with zero frame drop.
 */
@Composable
fun LiquidGlassAmbientBackdrop(
    isDarkMode: Boolean = LocalIsDarkTheme.current,
    modifier: Modifier = Modifier
) {
    val hardwareBlur = LocalHardwareBlurEnabled.current
    val baseBg = if (isDarkMode) TerminalSurfaceTokens.DarkBackdropBase else TerminalSurfaceTokens.LightBackdropBase
    val goldGlow = if (isDarkMode) Color(0x45FFD700) else Color(0x40F59E0B)
    val silverGlow = if (isDarkMode) Color(0x3693C5FD) else Color(0x4060A5FA)
    val emeraldGlow = if (isDarkMode) Color(0x2B20B887) else Color(0x2810B981)
    val champagneWash = if (isDarkMode) Color(0x20EAB308) else Color(0x22FFFFFF)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .then(
                    if (hardwareBlur) {
                        Modifier.blur(radius = 54.dp, edgeTreatment = BlurredEdgeTreatment.Rectangle)
                    } else {
                        Modifier
                    }
                )
        ) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // Upper-right warm gold atmospheric bloom behind Physical Bullion & MCX tables
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(goldGlow, champagneWash, Color.Transparent),
                    center = Offset(w * 0.84f, h * 0.22f),
                    radius = w * 0.72f
                ),
                radius = w * 0.72f,
                center = Offset(w * 0.84f, h * 0.22f)
            )

            // Mid-left cool platinum-sapphire bloom behind Spot Cent & City rates
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(silverGlow, Color.Transparent),
                    center = Offset(w * 0.14f, h * 0.50f),
                    radius = w * 0.68f
                ),
                radius = w * 0.68f,
                center = Offset(w * 0.14f, h * 0.50f)
            )

            // Lower-right emerald market aura behind charts & bottom dock
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(emeraldGlow, Color.Transparent),
                    center = Offset(w * 0.78f, h * 0.82f),
                    radius = w * 0.64f
                ),
                radius = w * 0.64f,
                center = Offset(w * 0.78f, h * 0.82f)
            )
        }
    }
}

/**
 * Smooth Apple-style sheet backdrop blur that stays completely disabled (0.dp, zero cost)
 * during normal scrolling and animates smoothly only while a modal/dialog is presented.
 */
@Composable
fun Modifier.appleModalBackdropBlur(isActive: Boolean): Modifier {
    val hardwareBlur = LocalHardwareBlurEnabled.current
    if (!hardwareBlur) return this
    val targetRadius = if (isActive) 12.dp else 0.dp
    val animatedRadius by animateDpAsState(
        targetValue = targetRadius,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "apple_modal_backdrop_blur"
    )
    return if (animatedRadius > 0.5.dp) {
        this.blur(radius = animatedRadius, edgeTreatment = BlurredEdgeTreatment.Rectangle)
    } else {
        this
    }
}

/**
 * Core Apple Liquid Glass surface modifier using single-pass GPU drawWithCache.
 * Renders frosted translucency, top-down optical depth sheen, diagonal specular border rim,
 * and subtle curved top-edge light catchlight with zero allocation during scroll or 1s ticks.
 */
fun Modifier.liquidGlassSurface(
    shape: Shape = RoundedCornerShape(16.dp),
    isDarkMode: Boolean = true,
    accentTint: Color? = null,
    elevated: Boolean = false,
    borderWidth: Dp = 1.dp,
    cornerRadiusDp: Dp = 16.dp
): Modifier {
    val topFill = terminalSurfaceFillColor(
        isDarkMode = isDarkMode,
        accentTint = accentTint,
        elevated = elevated
    )
    val bottomFill = when {
        isDarkMode && elevated -> blendGlassTint(Color(0x9C0B101A), accentTint, 0.04f)
        isDarkMode -> blendGlassTint(Color(0x8E090D16), accentTint, 0.03f)
        elevated -> blendGlassTint(Color(0xB8EEF3F9), accentTint, 0.03f)
        else -> blendGlassTint(Color(0xAAE9EFF7), accentTint, 0.02f)
    }
    val topSheen = if (isDarkMode) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.65f)
    val rimTopLeft = if (isDarkMode) {
        accentTint?.copy(alpha = 0.44f) ?: Color.White.copy(alpha = 0.34f)
    } else {
        Color.White.copy(alpha = 0.96f)
    }
    val rimMid = if (isDarkMode) {
        Color.White.copy(alpha = 0.14f)
    } else {
        accentTint?.copy(alpha = 0.34f) ?: Color(0xFF94A3B8).copy(alpha = 0.30f)
    }
    val rimBottomRight = if (isDarkMode) {
        accentTint?.copy(alpha = 0.20f) ?: Color.White.copy(alpha = 0.07f)
    } else {
        Color(0xFF64748B).copy(alpha = 0.16f)
    }
    val topHighlightCenter = if (isDarkMode) Color.White.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.95f)

    return this
        .clip(shape)
        .drawWithCache {
            val w = size.width
            val h = size.height
            val rPx = cornerRadiusDp.toPx().coerceAtMost(minOf(w, h) * 0.5f)
            val strokePx = borderWidth.toPx()
            val cr = CornerRadius(rPx, rPx)
            val bodyBrush = Brush.verticalGradient(
                colors = listOf(topFill, bottomFill),
                startY = 0f,
                endY = h.coerceAtLeast(1f)
            )
            val sheenBrush = Brush.verticalGradient(
                colors = listOf(topSheen, Color.Transparent),
                startY = 0f,
                endY = (h * 0.45f).coerceAtLeast(1f)
            )
            val borderBrush = Brush.linearGradient(
                colors = listOf(rimTopLeft, rimMid, rimBottomRight),
                start = Offset.Zero,
                end = Offset(w.coerceAtLeast(1f), h.coerceAtLeast(1f))
            )
            val specularLineBrush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, topHighlightCenter, Color.Transparent),
                startX = rPx * 0.5f,
                endX = (w - rPx * 0.5f).coerceAtLeast(rPx + 1f)
            )
            val borderStroke = Stroke(width = strokePx)
            val inset = strokePx * 0.5f
            val borderSize = Size((w - strokePx).coerceAtLeast(0f), (h - strokePx).coerceAtLeast(0f))

            onDrawBehind {
                drawRoundRect(brush = bodyBrush, cornerRadius = cr)
                drawRoundRect(brush = sheenBrush, cornerRadius = cr)
                if (w > rPx * 2f) {
                    drawLine(
                        brush = specularLineBrush,
                        start = Offset(rPx * 0.65f, strokePx),
                        end = Offset(w - rPx * 0.65f, strokePx),
                        strokeWidth = strokePx.coerceAtLeast(1f)
                    )
                }
                drawRoundRect(
                    brush = borderBrush,
                    topLeft = Offset(inset, inset),
                    size = borderSize,
                    cornerRadius = cr,
                    style = borderStroke
                )
            }
        }
}

/**
 * Liquid Gold Glass header bar for bullion rate tables.
 * Preserves sharp obsidian contrast for BUY | SELL | H|L labels while adding
 * Apple-style specular glass depth and luminous metallic sheen.
 */
fun Modifier.liquidGlassGoldHeader(isDarkMode: Boolean = true): Modifier = this.drawWithCache {
    val w = size.width
    val h = size.height.coerceAtLeast(1f)
    val baseGradient = if (isDarkMode) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xF5FFF056),
                Color(0xE8FFD700),
                Color(0xDCF5B301)
            ),
            startY = 0f,
            endY = h
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xF5FFEE58),
                Color(0xE8FACC15),
                Color(0xE0EAB308)
            ),
            startY = 0f,
            endY = h
        )
    }
    val topGlint = Brush.verticalGradient(
        colors = listOf(Color.White.copy(alpha = 0.34f), Color.Transparent),
        startY = 0f,
        endY = h * 0.52f
    )
    val bottomEdge = Brush.horizontalGradient(
        colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.45f), Color.Transparent),
        startX = 0f,
        endX = w.coerceAtLeast(1f)
    )
    onDrawBehind {
        drawRect(brush = baseGradient)
        drawRect(brush = topGlint)
        drawLine(
            brush = bottomEdge,
            start = Offset(0f, h - 0.75.dp.toPx()),
            end = Offset(w, h - 0.75.dp.toPx()),
            strokeWidth = 0.75.dp.toPx()
        )
    }
}

/**
 * Hairline specular divider inside Liquid Glass tables.
 */
@Composable
fun LiquidGlassDivider(
    accentTint: Color? = null,
    isDarkMode: Boolean = LocalIsDarkTheme.current,
    modifier: Modifier = Modifier
) {
    val centerColor = accentTint?.copy(alpha = if (isDarkMode) 0.28f else 0.34f)
        ?: if (isDarkMode) Color.White.copy(alpha = 0.14f) else Color(0xFF0F172A).copy(alpha = 0.12f)
    val edgeColor = centerColor.copy(alpha = 0.04f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(0.75.dp)
            .drawWithCache {
                val brush = Brush.horizontalGradient(
                    colors = listOf(edgeColor, centerColor, edgeColor),
                    startX = 0f,
                    endX = size.width.coerceAtLeast(1f)
                )
                onDrawBehind {
                    drawRect(brush = brush)
                }
            }
    )
}

fun Modifier.terminalSurface(
    shape: Shape = RoundedCornerShape(16.dp),
    isDarkMode: Boolean = true,
    accentTint: Color? = null,
    elevated: Boolean = false,
    borderWidth: Dp = 1.dp
): Modifier = liquidGlassSurface(
    shape = shape,
    isDarkMode = isDarkMode,
    accentTint = accentTint,
    elevated = elevated,
    borderWidth = borderWidth,
    cornerRadiusDp = 18.dp
)

@Composable
fun TerminalCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    isDarkMode: Boolean = LocalIsDarkTheme.current,
    accentTint: Color? = null,
    elevated: Boolean = false,
    borderWidth: Dp = 1.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val rippleColor = (accentTint ?: if (isDarkMode) GoldPrimary else GoldLightMode).copy(alpha = 0.20f)
    val glassModifier = modifier
        .liquidGlassSurface(
            shape = shape,
            isDarkMode = isDarkMode,
            accentTint = accentTint,
            elevated = elevated,
            borderWidth = borderWidth,
            cornerRadiusDp = 18.dp
        )
        .then(
            if (onClick != null) {
                Modifier.clickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = rippleColor),
                    onClick = onClick
                )
            } else {
                Modifier
            }
        )

    Box(modifier = glassModifier) {
        Column(content = content)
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
    val fillBrush = remember(selected, isDarkMode, accentColor) {
        when {
            selected && isDarkMode -> Brush.verticalGradient(
                listOf(
                    blendGlassTint(Color(0xCC1E293B), accentColor, 0.30f),
                    blendGlassTint(Color(0xAA111827), accentColor, 0.18f)
                )
            )
            selected -> Brush.verticalGradient(
                listOf(
                    accentColor.copy(alpha = 0.24f),
                    accentColor.copy(alpha = 0.14f)
                )
            )
            isDarkMode -> Brush.verticalGradient(
                listOf(Color(0xA6182234), Color(0x8A0F1624))
            )
            else -> Brush.verticalGradient(
                listOf(Color(0xCCFFFFFF), Color(0xB3EEF2F7))
            )
        }
    }
    val borderBrush = remember(selected, isDarkMode, accentColor) {
        if (selected) {
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = if (isDarkMode) 0.45f else 0.90f),
                    accentColor.copy(alpha = 0.85f)
                )
            )
        } else {
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = if (isDarkMode) 0.22f else 0.88f),
                    if (isDarkMode) Color.White.copy(alpha = 0.06f) else Color(0xFF94A3B8).copy(alpha = 0.26f)
                )
            )
        }
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(fillBrush, shape)
            .border(if (selected) 1.dp else 0.85.dp, borderBrush, shape)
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
    val trackBg = if (isDarkMode) Color(0x9A0D1320) else Color(0xC2E8EEF6)
    val trackBorder = if (isDarkMode) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.85f)
    val selectedBrush = remember(isDarkMode, accentColor) {
        if (isDarkMode) {
            Brush.verticalGradient(
                listOf(
                    blendGlassTint(Color(0xD9242E42), accentColor, 0.30f),
                    blendGlassTint(Color(0xBF151C2B), accentColor, 0.20f)
                )
            )
        } else {
            Brush.verticalGradient(listOf(accentColor, accentColor.copy(alpha = 0.88f)))
        }
    }
    val selectedBorder = if (isDarkMode) accentColor.copy(alpha = 0.82f) else accentColor

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(trackBg, RoundedCornerShape(14.dp))
            .border(0.9.dp, trackBorder, RoundedCornerShape(14.dp))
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
                    .clip(RoundedCornerShape(10.dp))
                    .then(
                        if (isSelected) {
                            Modifier
                                .background(selectedBrush, RoundedCornerShape(10.dp))
                                .border(0.85.dp, selectedBorder, RoundedCornerShape(10.dp))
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
    shape: Shape = RoundedCornerShape(22.dp),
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
