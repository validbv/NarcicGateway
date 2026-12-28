package dev.valid7996.narcicgeteway.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import dev.valid7996.narcicgeteway.domain.model.DesignStyle

/** Currently selected design style for the whole UI; Classic keeps the original look. */
val LocalDesignStyle = staticCompositionLocalOf { DesignStyle.Classic }

/**
 * All designs built for Narcic Getway, selectable in Settings > Appearance.
 * Classic = original design (unchanged). Redesign = Z.ai first redesign palette.
 * Kashi/Mohr/Shafagh = concept palettes. Lotus/Wave/Galaxy/Phoenix = sculptural
 * element palettes (hero element drawn on Home, flag/map follows the location).
 */
fun NaturalPalette.forDesignStyle(style: DesignStyle): NaturalPalette = when (style) {
    DesignStyle.Classic, DesignStyle.Redesign -> this
    DesignStyle.Kashi -> copy(
        bgCanvas = if (isDark) Color(0xFF0A1628) else Color(0xFFF3EFE3),
        headerTint = if (isDark) Color(0xFF10233F) else Color(0xFFE8DFC8),
        cardSurface = if (isDark) Color(0xFF12263F) else Color(0xFFFFFBF0),
        cardSecondary = if (isDark) Color(0xFF1A3355) else Color(0xFFEDE4CC),
        cardElevated = if (isDark) Color(0xFF18304F) else Color(0xFFFFFBF0),
        hairline = if (isDark) Color(0xFF2A4A73) else Color(0xFFD8C9A3),
        accent = Color(0xFF14B8A6), accentSoft = Color(0x2614B8A6), onAccentSoft = Color(0xFF2DD4BF),
        connectBeamGreen = Color(0xFF14B8A6),
        info = Color(0xFFD4A017), lantern = Color(0xFFD4A017), favorite = Color(0xFFD4A017),
        navActiveIndicator = Color(0x2614B8A6),
    )
    DesignStyle.Mohr -> copy(
        bgCanvas = if (isDark) Color(0xFF171512) else Color(0xFFF7F1E3),
        headerTint = if (isDark) Color(0xFF211D17) else Color(0xFFEFE3CC),
        cardSurface = if (isDark) Color(0xFF221E18) else Color(0xFFFFFCF4),
        cardSecondary = if (isDark) Color(0xFF2E2921) else Color(0xFFEDE0C6),
        cardElevated = if (isDark) Color(0xFF2A251D) else Color(0xFFFFFCF4),
        hairline = if (isDark) Color(0xFF4A4234) else Color(0xFFC9B88F),
        accent = Color(0xFFC2410C), accentSoft = Color(0x26C2410C), onAccentSoft = Color(0xFFEA580C),
        connectBeamGreen = Color(0xFFC2410C),
        navActiveIndicator = Color(0x26C2410C),
    )
    DesignStyle.Shafagh -> copy(
        bgCanvas = if (isDark) Color(0xFF0B1026) else Color(0xFFEEF2FF),
        headerTint = if (isDark) Color(0xFF141B3D) else Color(0xFFE0E7FF),
        cardSurface = if (isDark) Color(0xCC1B2347) else Color(0xCCFFFFFF),
        cardSecondary = if (isDark) Color(0xFF232C57) else Color(0xFFE3E9FF),
        cardElevated = if (isDark) Color(0xFF20295A) else Color(0xFFFFFFFF),
        hairline = if (isDark) Color(0xFF35407A) else Color(0xFFC7D2FE),
        accent = Color(0xFF34D399), accentSoft = Color(0x2634D399), onAccentSoft = Color(0xFF6EE7B7),
        connectBeamGreen = Color(0xFF34D399),
        info = Color(0xFFA78BFA), group = Color(0xFFF472B6),
        navActiveIndicator = Color(0x2634D399),
    )
    DesignStyle.Lotus -> copy(
        bgCanvas = if (isDark) Color(0xFF160B18) else Color(0xFFFDF2F8),
        cardSurface = if (isDark) Color(0xFF241126) else Color(0xFFFFFFFF),
        cardSecondary = if (isDark) Color(0xFF331A36) else Color(0xFFFCE7F3),
        cardElevated = if (isDark) Color(0xFF2C1530) else Color(0xFFFFFFFF),
        hairline = if (isDark) Color(0xFF4A254E) else Color(0xFFF9A8D4),
        accent = Color(0xFFEC4899), accentSoft = Color(0x26EC4899), onAccentSoft = Color(0xFFF9A8D4),
        connectBeamGreen = Color(0xFFEC4899), navActiveIndicator = Color(0x26EC4899),
    )
    DesignStyle.Wave -> copy(
        bgCanvas = if (isDark) Color(0xFF04121F) else Color(0xFFEFF8FF),
        cardSurface = if (isDark) Color(0xFF0A2236) else Color(0xFFFFFFFF),
        cardSecondary = if (isDark) Color(0xFF10324E) else Color(0xFFDBEFFF),
        cardElevated = if (isDark) Color(0xFF0E2C47) else Color(0xFFFFFFFF),
        hairline = if (isDark) Color(0xFF1D4E73) else Color(0xFF93C5FD),
        accent = Color(0xFF38BDF8), accentSoft = Color(0x2638BDF8), onAccentSoft = Color(0xFF7DD3FC),
        connectBeamGreen = Color(0xFF38BDF8), navActiveIndicator = Color(0x2638BDF8),
    )
    DesignStyle.Galaxy -> copy(
        bgCanvas = if (isDark) Color(0xFF070714) else Color(0xFFF1F0FF),
        cardSurface = if (isDark) Color(0xFF14142B) else Color(0xFFFFFFFF),
        cardSecondary = if (isDark) Color(0xFF1E1E3D) else Color(0xFFE4E1FF),
        cardElevated = if (isDark) Color(0xFF1A1A36) else Color(0xFFFFFFFF),
        hairline = if (isDark) Color(0xFF33335E) else Color(0xFFC4B5FD),
        accent = Color(0xFFA78BFA), accentSoft = Color(0x26A78BFA), onAccentSoft = Color(0xFFC4B5FD),
        connectBeamGreen = Color(0xFFA78BFA), info = Color(0xFF67E8F9),
        navActiveIndicator = Color(0x26A78BFA),
    )
    DesignStyle.Phoenix -> copy(
        bgCanvas = if (isDark) Color(0xFF1A0D06) else Color(0xFFFFF7ED),
        cardSurface = if (isDark) Color(0xFF2A160B) else Color(0xFFFFFFFF),
        cardSecondary = if (isDark) Color(0xFF3D2010) else Color(0xFFFFEDD5),
        cardElevated = if (isDark) Color(0xFF341B0E) else Color(0xFFFFFFFF),
        hairline = if (isDark) Color(0xFF5C3317) else Color(0xFFFDBA74),
        accent = Color(0xFFF97316), accentSoft = Color(0x26F97316), onAccentSoft = Color(0xFFFDBA74),
        connectBeamGreen = Color(0xFFF97316), lantern = Color(0xFFFBBF24),
        navActiveIndicator = Color(0x26F97316),
    )
}
