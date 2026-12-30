package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.example.util.AndroidOemCompatibility

val LocalIsDarkTheme = compositionLocalOf { true }
val LocalHardwareBlurEnabled = compositionLocalOf { false }

private val DarkColorScheme = darkColorScheme(
    primary = TerminalChampagneGold,
    onPrimary = TerminalDarkBg,
    secondary = TerminalBrightGold,
    onSecondary = TerminalDarkBg,
    tertiary = SilverPrimary,
    onTertiary = TerminalDarkBg,
    background = TerminalDarkBg,
    surface = TerminalCardBg,
    surfaceVariant = TerminalCardElevated,
    onBackground = TerminalTextPrimary,
    onSurface = TerminalTextPrimary,
    onSurfaceVariant = TerminalTextSecondary,
    outline = TerminalDivider
)

private val LightColorScheme = lightColorScheme(
    primary = TerminalLightGold,
    onPrimary = Color.White,
    secondary = TerminalLightGold,
    onSecondary = TerminalLightTextPrimary,
    tertiary = Color(0xFF1E293B),
    onTertiary = Color.White,
    background = TerminalLightBg,
    surface = TerminalLightCard,
    surfaceVariant = Color(0xFFFFFFFF),
    onBackground = TerminalLightTextPrimary,
    onSurface = TerminalLightTextPrimary,
    onSurfaceVariant = TerminalLightTextSecondary,
    outline = TerminalLightDivider
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val hardwareBlurSupported = remember(context) {
        AndroidOemCompatibility.isHardwareBlurSupported(context)
    }
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(
        LocalIsDarkTheme provides darkTheme,
        LocalHardwareBlurEnabled provides hardwareBlurSupported
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}

@Composable
fun KrsBullionTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MyApplicationTheme(darkTheme = darkTheme, content = content)
}
