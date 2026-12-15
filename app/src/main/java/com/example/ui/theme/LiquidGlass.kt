package com.example.ui.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

/**
 * Apple iOS 26 Liquid Glass Optical Material System for KRS Bullion.
 *
 * Designed for optical realism over Deep Black:
 * - Neutral translucent clear/frosted glass fills (no slate opacity, no fuzzy drop shadows, no neon glow)
 * - Upper concave specular meniscus reflections & thin Fresnel luminous rims
 * - Native API 31+ RenderEffect backdrop optical diffusion & API 33+ AGSL fluid refraction caustics
 * - Interactive touch caustic glint & spring-physics morphing capsules
 */
object LiquidGlassTokens {
    // Deep Black Canvas (Dark Mode)
    val DarkBackdropTop = Color(0xFF000000)
    val DarkBackdropMid = Color(0xFF040507)
    val DarkBackdropBottom = Color(0xFF000000)

    // Neutral Transparent Optical Glass Fills (Dark Mode)
    val DarkGlassFillTop = Color(0x5E202227)
    val DarkGlassFillMid = Color(0x3D121418)
    val DarkGlassFillBottom = Color(0x520B0C0F)

    val DarkGlassElevatedTop = Color(0x78282B31)
    val DarkGlassElevatedBottom = Color(0x6615171C)

    // Thin Luminous Fresnel Edges (Dark Mode)
    val DarkSpecularEdge = Color(0x78FFFFFF)
    val DarkGlassRim = Color(0x28FFFFFF)
    val DarkGlassBottomRim = Color(0x33E2E8F0)

    // Crisp Apple Crystal Frost Glass (Light Mode)
    val LightBackdropTop = Color(0xFFF2F5FA)
    val LightBackdropMid = Color(0xFFE9EEF6)
    val LightBackdropBottom = Color(0xFFF4F7FB)

    val LightGlassFillTop = Color(0xDBFFFFFF)
    val LightGlassFillMid = Color(0xB8F5F8FD)
    val LightGlassFillBottom = Color(0xC9EDF2F8)

    val LightGlassElevatedTop = Color(0xEBFFFFFF)
    val LightGlassElevatedBottom = Color(0xD9F0F4FA)

    val LightSpecularEdge = Color(0xFFFFFFFF)
    val LightGlassRim = Color(0x6694A3B8)
    val LightGlassBottomRim = Color(0x3D64748B)

    val DefaultDarkFillBrush: Brush by lazy {
        Brush.linearGradient(
            colors = listOf(DarkGlassFillTop, DarkGlassFillMid, DarkGlassFillBottom),
            start = Offset(0f, 0f),
            end = Offset(720f, 960f)
        )
    }
    val DefaultDarkElevatedFillBrush: Brush by lazy {
        Brush.linearGradient(
            colors = listOf(DarkGlassElevatedTop, DarkGlassFillMid, DarkGlassElevatedBottom),
            start = Offset(0f, 0f),
            end = Offset(720f, 960f)
        )
    }
    val DefaultLightFillBrush: Brush by lazy {
        Brush.linearGradient(
            colors = listOf(LightGlassFillTop, LightGlassFillMid, LightGlassFillBottom),
            start = Offset(0f, 0f),
            end = Offset(720f, 960f)
        )
    }
    val DefaultLightElevatedFillBrush: Brush by lazy {
        Brush.linearGradient(
            colors = listOf(LightGlassElevatedTop, LightGlassFillMid, LightGlassElevatedBottom),
            start = Offset(0f, 0f),
            end = Offset(720f, 960f)
        )
    }
    val DefaultDarkBorderBrush: Brush by lazy {
        Brush.linearGradient(
            colors = listOf(
                DarkSpecularEdge,
                DarkGlassRim,
                DarkSpecularEdge.copy(alpha = 0.30f),
                DarkGlassBottomRim
            ),
            start = Offset(0f, 0f),
            end = Offset(720f, 840f)
        )
    }
    val DefaultLightBorderBrush: Brush by lazy {
        Brush.linearGradient(
            colors = listOf(
                LightSpecularEdge,
                LightGlassRim,
                LightSpecularEdge.copy(alpha = 0.36f),
                LightGlassBottomRim
            ),
            start = Offset(0f, 0f),
            end = Offset(720f, 840f)
        )
    }
}

val LocalLiquidHazeState = staticCompositionLocalOf<HazeState?> { null }
val LocalLiquidBlurSupported = staticCompositionLocalOf { true }

fun liquidFrostedHazeStyle(
    isDarkMode: Boolean,
    accentTint: Color? = null,
    elevated: Boolean = false
): HazeStyle {
    val baseFill = if (isDarkMode) {
        if (elevated) Color(0xFF0A0D14).copy(alpha = 0.46f) else Color(0xFF0A0D14).copy(alpha = 0.34f)
    } else {
        if (elevated) Color(0xFFF6F9FF).copy(alpha = 0.56f) else Color(0xFFF6F9FF).copy(alpha = 0.44f)
    }
    val tintColor = if (accentTint != null) {
        val blend = if (isDarkMode) 0.14f else 0.10f
        Color(
            red = (baseFill.red * (1f - blend) + accentTint.red * blend).coerceIn(0f, 1f),
            green = (baseFill.green * (1f - blend) + accentTint.green * blend).coerceIn(0f, 1f),
            blue = (baseFill.blue * (1f - blend) + accentTint.blue * blend).coerceIn(0f, 1f),
            alpha = baseFill.alpha
        )
    } else {
        baseFill
    }
    return HazeStyle(
        backgroundColor = if (isDarkMode) Color(0xFF050608) else Color(0xFFEEF2F8),
        tint = HazeTint(color = tintColor),
        blurRadius = if (elevated) 22.dp else 16.dp,
        noiseFactor = 0.02f
    )
}

fun <T> liquidGlassSpring(
    dampingRatio: Float = 0.78f,
    stiffness: Float = Spring.StiffnessMediumLow
): SpringSpec<T> = spring(dampingRatio = dampingRatio, stiffness = stiffness)

fun liquidGlassFillBrush(
    isDarkMode: Boolean,
    accentTint: Color? = null,
    elevated: Boolean = false
): Brush {
    if (accentTint == null) {
        return when {
            isDarkMode && elevated -> LiquidGlassTokens.DefaultDarkElevatedFillBrush
            isDarkMode -> LiquidGlassTokens.DefaultDarkFillBrush
            elevated -> LiquidGlassTokens.DefaultLightElevatedFillBrush
            else -> LiquidGlassTokens.DefaultLightFillBrush
        }
    }

    val baseTop = when {
        isDarkMode && elevated -> LiquidGlassTokens.DarkGlassElevatedTop
        isDarkMode -> LiquidGlassTokens.DarkGlassFillTop
        elevated -> LiquidGlassTokens.LightGlassElevatedTop
        else -> LiquidGlassTokens.LightGlassFillTop
    }
    val baseMid = if (isDarkMode) LiquidGlassTokens.DarkGlassFillMid else LiquidGlassTokens.LightGlassFillMid
    val baseBottom = when {
        isDarkMode && elevated -> LiquidGlassTokens.DarkGlassElevatedBottom
        isDarkMode -> LiquidGlassTokens.DarkGlassFillBottom
        elevated -> LiquidGlassTokens.LightGlassElevatedBottom
        else -> LiquidGlassTokens.LightGlassFillBottom
    }

    val blendTop = if (isDarkMode) 0.14f else 0.10f
    val top = Color(
        red = (baseTop.red * (1f - blendTop) + accentTint.red * blendTop).coerceIn(0f, 1f),
        green = (baseTop.green * (1f - blendTop) + accentTint.green * blendTop).coerceIn(0f, 1f),
        blue = (baseTop.blue * (1f - blendTop) + accentTint.blue * blendTop).coerceIn(0f, 1f),
        alpha = if (isDarkMode) (if (elevated) 0.54f else 0.44f) else baseTop.alpha
    )

    val blendMid = if (isDarkMode) 0.08f else 0.06f
    val mid = Color(
        red = (baseMid.red * (1f - blendMid) + accentTint.red * blendMid).coerceIn(0f, 1f),
        green = (baseMid.green * (1f - blendMid) + accentTint.green * blendMid).coerceIn(0f, 1f),
        blue = (baseMid.blue * (1f - blendMid) + accentTint.blue * blendMid).coerceIn(0f, 1f),
        alpha = baseMid.alpha
    )

    val blendBottom = if (isDarkMode) 0.10f else 0.07f
    val bottom = Color(
        red = (baseBottom.red * (1f - blendBottom) + accentTint.red * blendBottom).coerceIn(0f, 1f),
        green = (baseBottom.green * (1f - blendBottom) + accentTint.green * blendBottom).coerceIn(0f, 1f),
        blue = (baseBottom.blue * (1f - blendBottom) + accentTint.blue * blendBottom).coerceIn(0f, 1f),
        alpha = if (isDarkMode) (if (elevated) 0.50f else 0.40f) else baseBottom.alpha
    )

    return Brush.linearGradient(
        colors = listOf(top, mid, bottom),
        start = Offset(0f, 0f),
        end = Offset(720f, 960f)
    )
}

fun liquidGlassBorderBrush(
    isDarkMode: Boolean,
    accentTint: Color? = null
): Brush {
    if (accentTint == null) {
        return if (isDarkMode) LiquidGlassTokens.DefaultDarkBorderBrush else LiquidGlassTokens.DefaultLightBorderBrush
    }
    val startColor = Color(
        red = (accentTint.red * 0.55f + 1f * 0.45f).coerceIn(0f, 1f),
        green = (accentTint.green * 0.55f + 1f * 0.45f).coerceIn(0f, 1f),
        blue = (accentTint.blue * 0.55f + 1f * 0.45f).coerceIn(0f, 1f),
        alpha = if (isDarkMode) 0.62f else 0.72f
    )
    val midColor = if (isDarkMode) LiquidGlassTokens.DarkGlassRim else LiquidGlassTokens.LightGlassRim
    val endColor = accentTint.copy(alpha = if (isDarkMode) 0.24f else 0.28f)
    return Brush.linearGradient(
        colors = listOf(startColor, midColor, startColor.copy(alpha = if (isDarkMode) 0.30f else 0.36f), endColor),
        start = Offset(0f, 0f),
        end = Offset(720f, 840f)
    )
}

/**
 * Core Apple iOS 26 Liquid Glass surface modifier:
 * - Clipped optical geometry
 * - Neutral multi-stop transparent fill with background-aware translucency
 * - Subtle concave top meniscus specular sheen & optical refraction highlight
 * - Razor-thin luminous Fresnel rim border (NO heavy dark shadows, NO artificial neon glow)
 */
fun Modifier.liquidGlassSurface(
    shape: Shape = RoundedCornerShape(20.dp),
    isDarkMode: Boolean = true,
    accentTint: Color? = null,
    elevated: Boolean = false,
    borderWidth: Dp = 0.85.dp,
    hazeState: HazeState? = null,
    blurEnabled: Boolean = true
): Modifier {
    val frostedLayer = if (hazeState != null && blurEnabled) {
        Modifier.hazeEffect(
            state = hazeState,
            style = liquidFrostedHazeStyle(
                isDarkMode = isDarkMode,
                accentTint = accentTint,
                elevated = elevated
            )
        )
    } else {
        Modifier
    }
    return this
        .clip(shape)
        .then(frostedLayer)
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val fillBrush = liquidGlassFillBrush(
                isDarkMode = isDarkMode,
                accentTint = accentTint,
                elevated = elevated
            )
            val borderBrush = liquidGlassBorderBrush(
                isDarkMode = isDarkMode,
                accentTint = accentTint
            )
            val meniscusHeight = (size.height * 0.42f).coerceAtLeast(1f)
            val meniscusBrush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (isDarkMode) (if (elevated) 0.14f else 0.09f) else 0.45f),
                    Color.White.copy(alpha = if (isDarkMode) 0.02f else 0.10f),
                    Color.Transparent
                ),
                startY = 0f,
                endY = meniscusHeight
            )
            val bounceBrush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    (accentTint ?: Color.White).copy(alpha = if (isDarkMode) 0.045f else 0.08f)
                ),
                startY = (size.height * 0.72f).coerceAtLeast(0f),
                endY = size.height.coerceAtLeast(1f)
            )
            val hairlineBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = if (isDarkMode) 0.42f else 0.85f),
                    (accentTint ?: Color.White).copy(alpha = if (isDarkMode) 0.24f else 0.55f),
                    Color.Transparent
                )
            )
            val strokePx = 1.dp.toPx()
            val borderStroke = Stroke(width = borderWidth.toPx())
            val hairlineY = strokePx * 0.6f
            val startOffset = Offset(size.width * 0.08f, hairlineY)
            val endOffset = Offset(size.width * 0.92f, hairlineY)
            onDrawWithContent {
                drawOutline(outline = outline, brush = fillBrush)
                drawRect(brush = meniscusBrush)
                drawRect(brush = bounceBrush)
                drawContent()
                drawLine(
                    brush = hairlineBrush,
                    start = startOffset,
                    end = endOffset,
                    strokeWidth = strokePx
                )
                drawOutline(outline = outline, brush = borderBrush, style = borderStroke)
            }
        }
}

/**
 * Interactive touch optical glint overlay that illuminates the glass right under the user's touch.
 */
fun Modifier.liquidTouchGlint(
    touchPoint: Offset?,
    isPressed: Boolean,
    accentColor: Color = Color.White,
    alphaFactor: Float = 0.22f
): Modifier = this.drawWithContent {
    drawContent()
    if (isPressed && touchPoint != null) {
        val radius = (maxOf(size.width, size.height) * 0.45f).coerceAtLeast(60f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    accentColor.copy(alpha = alphaFactor),
                    Color.White.copy(alpha = alphaFactor * 0.4f),
                    Color.Transparent
                ),
                center = touchPoint,
                radius = radius
            ),
            center = touchPoint,
            radius = radius,
            blendMode = BlendMode.Plus
        )
    }
}

/**
 * Deep Black / Crystal optical backdrop with calm static metallic gold & cool silver optical fields.
 * Avoids 60fps full-screen continuous RenderEffect/shader thrash so foreground Apple frosted Haze
 * blur and tab switches stay completely smooth at 60-120fps.
 */
@Composable
fun LiquidGlassBackdrop(
    isDarkMode: Boolean,
    backdropHazeState: HazeState? = null,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val topColor by animateColorAsState(
        targetValue = if (isDarkMode) LiquidGlassTokens.DarkBackdropTop else LiquidGlassTokens.LightBackdropTop,
        animationSpec = tween(220),
        label = "backdropTop"
    )
    val midColor by animateColorAsState(
        targetValue = if (isDarkMode) LiquidGlassTokens.DarkBackdropMid else LiquidGlassTokens.LightBackdropMid,
        animationSpec = tween(220),
        label = "backdropMid"
    )
    val bottomColor by animateColorAsState(
        targetValue = if (isDarkMode) LiquidGlassTokens.DarkBackdropBottom else LiquidGlassTokens.LightBackdropBottom,
        animationSpec = tween(220),
        label = "backdropBottom"
    )

    val bgBrush = remember(topColor, midColor, bottomColor) {
        Brush.verticalGradient(listOf(topColor, midColor, bottomColor))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgBrush)
    ) {
        // Soft multi-stop radial ambient gold & cool silver optical orbs cached cleanly per size/theme
        val orbsHazeMod = if (backdropHazeState != null) {
            Modifier.hazeSource(backdropHazeState)
        } else {
            Modifier
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(orbsHazeMod)
                .drawWithCache {
                    val w = size.width.coerceAtLeast(1f)
                    val h = size.height.coerceAtLeast(1f)
                    val orb1Center = Offset(w * 0.18f, h * 0.15f)
                    val orb1Radius = (w * 0.68f).coerceAtLeast(1f)
                    val orb1Brush = Brush.radialGradient(
                        colors = listOf(
                            GoldPrimary.copy(alpha = if (isDarkMode) 0.16f else 0.18f),
                            GoldPrimary.copy(alpha = if (isDarkMode) 0.05f else 0.06f),
                            Color.Transparent
                        ),
                        center = orb1Center,
                        radius = orb1Radius
                    )

                    val orb2Center = Offset(w * 0.86f, h * 0.44f)
                    val orb2Radius = (w * 0.62f).coerceAtLeast(1f)
                    val orb2Brush = Brush.radialGradient(
                        colors = listOf(
                            SilverPrimary.copy(alpha = if (isDarkMode) 0.12f else 0.18f),
                            SilverPrimary.copy(alpha = if (isDarkMode) 0.04f else 0.06f),
                            Color.Transparent
                        ),
                        center = orb2Center,
                        radius = orb2Radius
                    )

                    val orb3Center = Offset(w * 0.28f, h * 0.84f)
                    val orb3Radius = (w * 0.58f).coerceAtLeast(1f)
                    val orb3Brush = Brush.radialGradient(
                        colors = listOf(
                            GoldLight.copy(alpha = if (isDarkMode) 0.10f else 0.12f),
                            Color.Transparent
                        ),
                        center = orb3Center,
                        radius = orb3Radius
                    )

                    onDrawBehind {
                        drawCircle(brush = orb1Brush, center = orb1Center, radius = orb1Radius)
                        drawCircle(brush = orb2Brush, center = orb2Center, radius = orb2Radius)
                        drawCircle(brush = orb3Brush, center = orb3Center, radius = orb3Radius)
                    }
                }
        )

        content()
    }
}

@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    isDarkMode: Boolean = LocalIsDarkTheme.current,
    accentTint: Color? = null,
    elevated: Boolean = false,
    borderWidth: Dp = 0.85.dp,
    hazeState: HazeState? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val blurSupported = LocalLiquidBlurSupported.current
    if (onClick == null) {
        Column(
            modifier = modifier.liquidGlassSurface(
                shape = shape,
                isDarkMode = isDarkMode,
                accentTint = accentTint,
                elevated = elevated,
                borderWidth = borderWidth,
                hazeState = hazeState,
                blurEnabled = blurSupported
            ),
            content = content
        )
        return
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var lastTapOffset by remember { mutableStateOf<Offset?>(null) }

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.985f else 1f,
        animationSpec = liquidGlassSpring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "glassCardScale"
    )

    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Press) {
                lastTapOffset = interaction.pressPosition
            }
        }
    }

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .liquidGlassSurface(
                shape = shape,
                isDarkMode = isDarkMode,
                accentTint = accentTint,
                elevated = elevated,
                borderWidth = borderWidth,
                hazeState = hazeState,
                blurEnabled = blurSupported
            )
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = (accentTint ?: SilverPrimary).copy(alpha = 0.20f)),
                onClick = onClick
            )
            .liquidTouchGlint(
                touchPoint = lastTapOffset,
                isPressed = isPressed,
                accentColor = accentTint ?: Color.White
            ),
        content = content
    )
}

@Composable
fun LiquidGlassPill(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDarkMode: Boolean = LocalIsDarkTheme.current,
    accentColor: Color = GoldPrimary,
    shape: Shape = RoundedCornerShape(24.dp),
    hazeState: HazeState? = null,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var lastTapOffset by remember { mutableStateOf<Offset?>(null) }

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else if (selected) 1.015f else 1f,
        animationSpec = liquidGlassSpring(),
        label = "glassPillScale"
    )

    val fillBrush = remember(selected, isDarkMode, accentColor) {
        if (selected) {
            Brush.linearGradient(
                listOf(
                    accentColor.copy(alpha = if (isDarkMode) 0.28f else 0.88f),
                    accentColor.copy(alpha = if (isDarkMode) 0.14f else 0.72f)
                )
            )
        } else {
            liquidGlassFillBrush(isDarkMode = isDarkMode, elevated = false)
        }
    }

    val borderBrush = remember(selected, isDarkMode, accentColor) {
        if (selected) {
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = 0.65f),
                    accentColor.copy(alpha = 0.75f),
                    accentColor.copy(alpha = 0.28f)
                )
            )
        } else {
            liquidGlassBorderBrush(isDarkMode = isDarkMode)
        }
    }

    val blurSupported = LocalLiquidBlurSupported.current
    val pillHazeModifier = if (hazeState != null && blurSupported && !selected) {
        Modifier.hazeEffect(
            state = hazeState,
            style = liquidFrostedHazeStyle(isDarkMode = isDarkMode, accentTint = accentColor, elevated = false)
        )
    } else {
        Modifier
    }

    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Press) {
                lastTapOffset = interaction.pressPosition
            }
        }
    }

    Surface(
        shape = shape,
        color = Color.Transparent,
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(shape)
            .then(pillHazeModifier)
            .background(fillBrush, shape)
            .liquidTouchGlint(
                touchPoint = lastTapOffset,
                isPressed = isPressed,
                accentColor = accentColor
            )
            .drawWithCache {
                val selectedSheen = if (selected) {
                    Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = if (isDarkMode) 0.20f else 0.45f), Color.Transparent),
                        endY = size.height * 0.5f
                    )
                } else null
                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                onDrawWithContent {
                    drawContent()
                    if (selectedSheen != null) {
                        drawRoundRect(
                            brush = selectedSheen,
                            cornerRadius = radius
                        )
                    }
                }
            }
            .border(if (selected) 1.0.dp else 0.8.dp, borderBrush, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = accentColor.copy(alpha = 0.24f)),
                onClick = onClick
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

/**
 * Apple iOS 26 Segmented Glass Lens Bar with smooth spring-animated sliding glass capsule.
 */
@Composable
fun LiquidGlassSegmentedBar(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    isDarkMode: Boolean = LocalIsDarkTheme.current,
    accentColor: Color = GoldPrimary
) {
    if (items.isEmpty()) return
    val clampedIndex = selectedIndex.coerceIn(0, items.lastIndex)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .liquidGlassSurface(
                shape = RoundedCornerShape(22.dp),
                isDarkMode = isDarkMode,
                elevated = false,
                borderWidth = 0.85.dp
            )
            .padding(3.dp)
    ) {
        val segmentWidth = maxWidth / items.size
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * clampedIndex,
            animationSpec = liquidGlassSpring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
            label = "segmentedLensOffset"
        )

        val capsuleFillBrush = remember(isDarkMode, accentColor) {
            Brush.linearGradient(
                listOf(
                    accentColor.copy(alpha = if (isDarkMode) 0.28f else 0.90f),
                    accentColor.copy(alpha = if (isDarkMode) 0.14f else 0.75f)
                )
            )
        }
        val capsuleBorderBrush = remember(accentColor) {
            Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.65f), accentColor.copy(alpha = 0.55f))
            )
        }

        // Sliding Optical Glass Capsule Lens
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(19.dp))
                .background(capsuleFillBrush)
                .border(
                    width = 0.9.dp,
                    brush = capsuleBorderBrush,
                    shape = RoundedCornerShape(19.dp)
                )
        )

        Row(modifier = Modifier.fillMaxSize()) {
            items.forEachIndexed { index, label ->
                val isSelected = index == clampedIndex
                val textColor by animateColorAsState(
                    targetValue = when {
                        isSelected && isDarkMode -> GoldLight
                        isSelected && !isDarkMode -> Color(0xFF1E1B18)
                        isDarkMode -> TextMutedSecondary
                        else -> TitaniumLightTextSecondary
                    },
                    animationSpec = tween(180),
                    label = "segmentLabelColor"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(19.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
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
}

@Composable
fun LiquidGlassDialogShell(
    modifier: Modifier = Modifier,
    isDarkMode: Boolean = LocalIsDarkTheme.current,
    accentTint: Color = GoldPrimary,
    shape: Shape = RoundedCornerShape(26.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + scaleIn(
            initialScale = 0.92f,
            animationSpec = liquidGlassSpring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        )
    ) {
        LiquidGlassCard(
            modifier = modifier,
            shape = shape,
            isDarkMode = isDarkMode,
            accentTint = accentTint,
            elevated = true,
            borderWidth = 1.0.dp,
            content = content
        )
    }
}
