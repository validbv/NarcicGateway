package dev.valid7996.narcicgeteway.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * Natural Light/Dark semantic color tokens shared across Home, Servers, Settings,
 * Navigation, and sheets — clean iOS/Material surfaces without legacy neon effects.
 */
@Immutable
data class NaturalPalette(
    val isDark: Boolean,
    val bgCanvas: Color,
    val headerTint: Color,
    val cardSurface: Color,
    val cardSecondary: Color,
    val cardPressed: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccentSoft: Color,
    val connectBeamGreen: Color,
    val connectBeamWhite: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val navBg: Color,
    val navActiveIndicator: Color,
)

fun naturalPalette(dark: Boolean, amoled: Boolean = false): NaturalPalette = if (dark) {
    val bg = if (amoled) Color(0xFF000000) else Color(0xFF0B0C0E)
    val card = if (amoled) Color(0xFF0F1013) else Color(0xFF16181D)
    val secondary = if (amoled) Color(0xFF181A1F) else Color(0xFF22252D)
    NaturalPalette(
        isDark = true,
        bgCanvas = bg,
        headerTint = Color(0xFF0F1A22),
        cardSurface = card,
        cardSecondary = secondary,
        cardPressed = Color(0xFF292D37),
        hairline = Color(0xFF272B34),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFF94A3B8),
        textTertiary = Color(0xFF64748B),
        accent = Color(0xFF22C55E),
        accentSoft = Color(0x2922C55E),
        onAccentSoft = Color(0xFF4ADE80),
        connectBeamGreen = Color(0xFF22C55E),
        connectBeamWhite = Color(0xFFF8FAFC),
        warning = Color(0xFFF59E0B),
        warningSoft = Color(0x26F59E0B),
        danger = Color(0xFFEF4444),
        dangerSoft = Color(0x26EF4444),
        navBg = card.copy(alpha = 0.96f),
        navActiveIndicator = Color(0x2622C55E),
    )
} else {
    NaturalPalette(
        isDark = false,
        bgCanvas = Color(0xFFF2F2F7),
        headerTint = Color(0xFFE7F4F0),
        cardSurface = Color(0xFFFFFFFF),
        cardSecondary = Color(0xFFE5E5EA),
        cardPressed = Color(0xFFDFDFE5),
        hairline = Color(0xFFE5E7EB),
        textPrimary = Color(0xFF111827),
        textSecondary = Color(0xFF6B7280),
        textTertiary = Color(0xFF9CA3AF),
        accent = Color(0xFF16A34A),
        accentSoft = Color(0xFFDCFCE7),
        onAccentSoft = Color(0xFF15803D),
        connectBeamGreen = Color(0xFF16A34A),
        connectBeamWhite = Color(0xFFFFFFFF),
        warning = Color(0xFFD97706),
        warningSoft = Color(0xFFFEF3C7),
        danger = Color(0xFFDC2626),
        dangerSoft = Color(0xFFFEE2E2),
        navBg = Color(0xFAFFFFFF),
        navActiveIndicator = Color(0xFFDCFCE7),
    )
}

@Composable
fun rememberNaturalPalette(amoled: Boolean = false): NaturalPalette {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return naturalPalette(dark = isDark, amoled = amoled)
}

fun NaturalPalette.pingTint(pingMs: Int?): Color = when {
    pingMs == null || pingMs <= 0 -> textTertiary
    pingMs < 150 -> accent
    pingMs < 350 -> warning
    else -> danger
}
