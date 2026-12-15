package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = AgentEmerald,
    onPrimary = Color(0xFF022C22),
    primaryContainer = Color(0xFF064E3B),
    onPrimaryContainer = Color(0xFFD1FAE5),
    secondary = Color(0xFF60A5FA),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF1E3A5F),
    onSecondaryContainer = Color(0xFFDBEAFE),
    tertiary = AgentWhatsAppGreen,
    onTertiary = Color.White,
    background = AgentDarkBackground,
    onBackground = Color(0xFFF1F5F9),
    surface = AgentDarkSurface,
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = AgentDarkSurfaceVariant,
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerLow = AgentDarkSurface,
    surfaceContainer = AgentDarkSurfaceElevated,
    surfaceContainerHigh = AgentDarkSurfaceVariant,
    outline = AgentDarkOutline,
    outlineVariant = AgentDarkOutlineVariant,
    error = AgentDangerLight,
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFECACA)
)

private val LightColorScheme = lightColorScheme(
    primary = AgentEmeraldDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD1FAE5),
    onPrimaryContainer = Color(0xFF064E3B),
    secondary = Color(0xFF2563EB),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDBEAFE),
    onSecondaryContainer = Color(0xFF1E3A8A),
    tertiary = AgentWhatsAppGreen,
    onTertiary = Color.White,
    background = AgentLightBackground,
    onBackground = Color(0xFF0F172A),
    surface = AgentLightSurface,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = AgentLightSurfaceVariant,
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLow = AgentLightSurfaceElevated,
    surfaceContainer = AgentLightSurface,
    surfaceContainerHigh = AgentLightSurfaceVariant,
    outline = AgentLightOutline,
    outlineVariant = AgentLightOutlineVariant,
    error = AgentDanger,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B)
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is intentionally OFF by default so the emerald / neutral brand palette
    // stays predictable and crisp across devices.
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
