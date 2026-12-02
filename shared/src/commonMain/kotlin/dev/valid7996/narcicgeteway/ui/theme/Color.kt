@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.valid7996.narcicgeteway.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.ui.graphics.Color

// Natural Emerald palette (daylight sky & midnight charcoal surfaces)
private val EmeraldLightPrimary = Color(0xFF16A34A)
private val EmeraldDarkPrimary = Color(0xFF22C55E)

val NrgLime = Color(0xFF22C55E)
val NrgOnLime = Color(0xFF052E16)
val NrgHotPink = Color(0xFFEF4444)

val NrgGreen = EmeraldLightPrimary
val NrgViolet = Color(0xFF2563EB)
val NrgDeepViolet = Color(0xFF0B0C0E)
val NrgCyan = Color(0xFF0891B2)

val LightColors: ColorScheme = expressiveLightColorScheme().copy(
    primary = EmeraldLightPrimary,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCFCE7),
    onPrimaryContainer = Color(0xFF14532D),
    inversePrimary = Color(0xFF4ADE80),

    secondary = Color(0xFF15803D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE7F4F0),
    onSecondaryContainer = Color(0xFF064E3B),

    tertiary = Color(0xFF0284C7),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE0F2FE),
    onTertiaryContainer = Color(0xFF0C4A6E),

    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),

    background = Color(0xFFF2F2F7),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE5E5EA),
    onSurfaceVariant = Color(0xFF6B7280),
    surfaceTint = EmeraldLightPrimary,

    inverseSurface = Color(0xFF1C1C1E),
    inverseOnSurface = Color(0xFFF2F2F7),

    outline = Color(0xFFD1D5DB),
    outlineVariant = Color(0xFFE5E7EB),
    scrim = Color(0xFF000000),

    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE5E5EA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F9FB),
    surfaceContainer = Color(0xFFF2F2F7),
    surfaceContainerHigh = Color(0xFFE5E5EA),
    surfaceContainerHighest = Color(0xFFDCDCE2),
)

val DarkColors: ColorScheme = darkColorScheme(
    primary = EmeraldDarkPrimary,
    onPrimary = Color(0xFF052E16),
    primaryContainer = Color(0xFF14532D),
    onPrimaryContainer = Color(0xFFBBF7D0),
    inversePrimary = EmeraldLightPrimary,

    secondary = Color(0xFF4ADE80),
    onSecondary = Color(0xFF052E16),
    secondaryContainer = Color(0xFF0F291E),
    onSecondaryContainer = Color(0xFFDCFCE7),

    tertiary = Color(0xFF38BDF8),
    onTertiary = Color(0xFF082F49),
    tertiaryContainer = Color(0xFF0F1A22),
    onTertiaryContainer = Color(0xFFE0F2FE),

    error = Color(0xFFEF4444),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2),

    background = Color(0xFF0B0C0E),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF16181D),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF22252D),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceTint = EmeraldDarkPrimary,

    inverseSurface = Color(0xFFF8FAFC),
    inverseOnSurface = Color(0xFF111827),

    outline = Color(0xFF374151),
    outlineVariant = Color(0xFF272B34),
    scrim = Color(0xFF000000),

    surfaceBright = Color(0xFF2A2E38),
    surfaceDim = Color(0xFF0B0C0E),
    surfaceContainerLowest = Color(0xFF07080A),
    surfaceContainerLow = Color(0xFF111317),
    surfaceContainer = Color(0xFF16181D),
    surfaceContainerHigh = Color(0xFF1E2128),
    surfaceContainerHighest = Color(0xFF262A33),
)
