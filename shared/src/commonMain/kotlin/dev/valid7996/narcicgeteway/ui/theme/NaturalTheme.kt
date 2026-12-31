package dev.valid7996.narcicgeteway.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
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

/** True when the Lotus (green lotus) theme is selected; Classic leaves this false. */
val LocalLotusTheme = compositionLocalOf { false }

/** True when the Shell (blue nautilus / Sadaf) theme is selected. */
val LocalShellTheme = compositionLocalOf { false }

/** True when the Narcic (obsidian black & gold daffodil) theme is selected. */
val LocalNarcicTheme = compositionLocalOf { false }

/** Narcic obsidian dark: pure black canvas, warm charcoal cards, refined gold accent. */
fun narcicPalette(): NaturalPalette = NaturalPalette(
    isDark = true,
    bgCanvas = Color(0xFF000000),
    headerTint = Color(0xFF070706),
    cardSurface = Color(0xFF0D0C0A),
    cardSecondary = Color(0xFF171510),
    cardPressed = Color(0xFF242016),
    hairline = Color(0xFF2A261D),
    textPrimary = Color(0xFFF7F5EF),
    textSecondary = Color(0xFF9C988C),
    textTertiary = Color(0xFF6B685F),
    accent = Color(0xFFDDB15C),
    accentSoft = Color(0x33DDB15C),
    onAccentSoft = Color(0xFFF2D18A),
    connectBeamGreen = Color(0xFFDDB15C),
    connectBeamWhite = Color(0xFFF7F5EF),
    warning = Color(0xFFF2B84B),
    warningSoft = Color(0x2B3D2C0F),
    danger = Color(0xFFE06C58),
    dangerSoft = Color(0x2B3B1814),
    navBg = Color(0xFF080705),
    navActiveIndicator = Color(0xFF302615),
)

/** Narcic light (day): warm ivory canvas with soft gold accent. */
fun narcicLightPalette(): NaturalPalette = NaturalPalette(
    isDark = false,
    bgCanvas = Color(0xFFF8F6F0),
    headerTint = Color(0xFFF0ECE2),
    cardSurface = Color(0xFFFFFFFF),
    cardSecondary = Color(0xFFF1EDE4),
    cardPressed = Color(0xFFE7E1D3),
    hairline = Color(0xFFE0D8C8),
    textPrimary = Color(0xFF1A1813),
    textSecondary = Color(0xFF696254),
    textTertiary = Color(0xFF968E7E),
    accent = Color(0xFFB88424),
    accentSoft = Color(0xFFF4E8CE),
    onAccentSoft = Color(0xFF8C6214),
    connectBeamGreen = Color(0xFFB88424),
    connectBeamWhite = Color(0xFFFFFFFF),
    warning = Color(0xFFB56C08),
    warningSoft = Color(0xFFFEF0C7),
    danger = Color(0xFFB42318),
    dangerSoft = Color(0xFFFEE4E2),
    navBg = Color(0xFAF8F6F0),
    navActiveIndicator = Color(0xFFF4E8CE),
)

/** Shell dark: deep navy canvas, slate cards, bright nautilus blue accent. */
fun shellPalette(): NaturalPalette = NaturalPalette(
    isDark = true, bgCanvas = Color(0xFF050A12), headerTint = Color(0xFF0A1626),
    cardSurface = Color(0xFF0B1524), cardSecondary = Color(0xFF122036), cardPressed = Color(0xFF1A2E4A),
    hairline = Color(0xFF24344D), textPrimary = Color(0xFFF4F8FF), textSecondary = Color(0xFF9DB2CC),
    textTertiary = Color(0xFF647A99), accent = Color(0xFF3B9BFF), accentSoft = Color(0x383B9BFF),
    onAccentSoft = Color(0xFF7CC0FF), connectBeamGreen = Color(0xFF3B9BFF), connectBeamWhite = Color(0xFFF4F8FF),
    warning = Color(0xFFF5B84C), warningSoft = Color(0xFF3A2A10), danger = Color(0xFFF87171),
    dangerSoft = Color(0xFF3A1717), navBg = Color(0xFF07101E), navActiveIndicator = Color(0xFF123A66),
)

/** Shell light: coordinated pale-blue surfaces, same nautilus family. */
fun shellLightPalette(): NaturalPalette = NaturalPalette(
    isDark = false, bgCanvas = Color(0xFFEAF2FC), headerTint = Color(0xFFD9E9FA),
    cardSurface = Color(0xFFFFFFFF), cardSecondary = Color(0xFFE1EDFB), cardPressed = Color(0xFFCBDEF5),
    hairline = Color(0xFFB9D2F0), textPrimary = Color(0xFF0A1E38), textSecondary = Color(0xFF3D5A7D),
    textTertiary = Color(0xFF6E8AAC), accent = Color(0xFF1479E6), accentSoft = Color(0xFFD3E7FD),
    onAccentSoft = Color(0xFF0B5CBC), connectBeamGreen = Color(0xFF1479E6), connectBeamWhite = Color(0xFFFFFFFF),
    warning = Color(0xFFB54708), warningSoft = Color(0xFFFEF0C7), danger = Color(0xFFB42318),
    dangerSoft = Color(0xFFFEE4E2), navBg = Color(0xFAFFFFFF), navActiveIndicator = Color(0xFFD3E7FD),
)

/** Lotus palette from the reference: dark green-black canvas, mint accent, rounded green cards. */
fun lotusPalette(): NaturalPalette = NaturalPalette(
    isDark = true,
    bgCanvas = Color(0xFF04120D),
    headerTint = Color(0xFF07231A),
    cardSurface = Color(0xFF0A2016),
    cardSecondary = Color(0xFF102B1E),
    cardPressed = Color(0xFF173B2A),
    hairline = Color(0xFF1F4A36),
    textPrimary = Color(0xFFF2FFF8),
    textSecondary = Color(0xFFA7C4B4),
    textTertiary = Color(0xFF71907E),
    accent = Color(0xFF3CE8B0),
    accentSoft = Color(0x3863E6BE),
    onAccentSoft = Color(0xFF63E6BE),
    connectBeamGreen = Color(0xFF3CE8B0),
    connectBeamWhite = Color(0xFFF2FFF8),
    warning = Color(0xFFF5B84C),
    warningSoft = Color(0xFF3A2A10),
    danger = Color(0xFFF87171),
    dangerSoft = Color(0xFF3A1717),
    navBg = Color(0xFF061A12),
    navActiveIndicator = Color(0xFF14532D),
)


/** Lotus light (day): coordinated mint-green surfaces, same family as dark lotus. */
fun lotusLightPalette(): NaturalPalette = NaturalPalette(
    isDark = false,
    bgCanvas = Color(0xFFEAF6EF),
    headerTint = Color(0xFFD9F0E2),
    cardSurface = Color(0xFFFFFFFF),
    cardSecondary = Color(0xFFE2F2E8),
    cardPressed = Color(0xFFCFEAD9),
    hairline = Color(0xFFBFE0CC),
    textPrimary = Color(0xFF0B2E1F),
    textSecondary = Color(0xFF3E6650),
    textTertiary = Color(0xFF6E9180),
    accent = Color(0xFF0E9F6E),
    accentSoft = Color(0xFFCFF3DF),
    onAccentSoft = Color(0xFF067647),
    connectBeamGreen = Color(0xFF0E9F6E),
    connectBeamWhite = Color(0xFFFFFFFF),
    warning = Color(0xFFB54708),
    warningSoft = Color(0xFFFEF0C7),
    danger = Color(0xFFB42318),
    dangerSoft = Color(0xFFFEE4E2),
    navBg = Color(0xFAFFFFFF),
    navActiveIndicator = Color(0xFFCFF3DF),
)

/** Resolve the Lotus palette directly from an explicit light/dark choice. */
fun lotusPaletteFor(dark: Boolean): NaturalPalette =
    if (dark) lotusPalette() else lotusLightPalette()

@Composable
fun rememberNaturalPalette(amoled: Boolean = false): NaturalPalette {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    if (LocalNarcicTheme.current) return if (isDark) narcicPalette() else narcicLightPalette()
    if (LocalShellTheme.current) return if (isDark) shellPalette() else shellLightPalette()
    if (LocalLotusTheme.current) return if (isDark) lotusPalette() else lotusLightPalette()
    return naturalPalette(dark = isDark, amoled = amoled)
}

fun NaturalPalette.pingTint(pingMs: Int?): Color = when {
    pingMs == null || pingMs <= 0 -> textTertiary
    pingMs < 150 -> accent
    pingMs < 350 -> warning
    else -> danger
}
