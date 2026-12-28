package dev.valid7996.narcicgeteway.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * Natural Light/Dark semantic color tokens shared across Home, Engines, Servers, Settings,
 * Navigation, and sheets.
 *
 * 4.4.0 — the palette is the single source of truth for every screen. Screens must not hard-code
 * iOS blues / teals / card grays; they read a token from here instead. New tokens carry defaults
 * so older call sites keep compiling unchanged.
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
    // ── 4.4.0 additions ─────────────────────────────────────────────────────────────
    /** Ink drawn on top of a filled [accent] surface. */
    val onAccent: Color = Color.White,
    /** Card surface lifted one level (headers inside cards, popovers, bottom sheets). */
    val cardElevated: Color = cardSurface,
    /** Neutral chip / pill background (unselected). */
    val chipBg: Color = cardSecondary,
    /** Selected chip background. */
    val chipBgSelected: Color = accent,
    /** Ink drawn on top of [chipBgSelected]. */
    val onChipSelected: Color = onAccent,
    /** Hairline at ~55% alpha, used for inset dividers inside grouped cards. */
    val divider: Color = hairline,
    /** Informational blue (neutral "ready" accents, Lantern tags, links). */
    val info: Color = accent,
    val infoSoft: Color = accentSoft,
    val onInfoSoft: Color = onAccentSoft,
    /** Lantern free-engine accent (warm amber-gold) + soft container. */
    val lantern: Color = warning,
    val lanternSoft: Color = warningSoft,
    val onLanternSoft: Color = warning,
    /** Favorites ("★") accent. */
    val favorite: Color = warning,
    val favoriteSoft: Color = warningSoft,
    /** Manual config-group accent. */
    val group: Color = info,
    val groupSoft: Color = infoSoft,
    /** Overlay scrim for hero art / dialogs. */
    val scrim: Color = Color(0x66000000),
    /** Subtle pressed-state overlay on cards. */
    val pressOverlay: Color = Color(0x14000000),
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
        onAccent = Color(0xFF052E16),
        cardElevated = if (amoled) Color(0xFF141519) else Color(0xFF1C1F26),
        chipBg = if (amoled) Color(0xFF16171B) else Color(0xFF22252D),
        chipBgSelected = Color(0xFF22C55E),
        onChipSelected = Color(0xFF052E16),
        divider = Color(0xFF2A2E38),
        info = Color(0xFF60A5FA),
        infoSoft = Color(0x2660A5FA),
        onInfoSoft = Color(0xFF93C5FD),
        lantern = Color(0xFFFBBF24),
        lanternSoft = Color(0x2DFBBF24),
        onLanternSoft = Color(0xFFFCD34D),
        favorite = Color(0xFFFBBF24),
        favoriteSoft = Color(0x2DFBBF24),
        group = Color(0xFFA78BFA),
        groupSoft = Color(0x26A78BFA),
        scrim = Color(0x99000000),
        pressOverlay = Color(0x1FFFFFFF),
    )
} else {
    NaturalPalette(
        isDark = false,
        bgCanvas = Color(0xFFF2F2F7),
        headerTint = Color(0xFFE7F4F0),
        cardSurface = Color(0xFFFFFFFF),
        cardSecondary = Color(0xFFEFEFF4),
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
        onAccent = Color(0xFFFFFFFF),
        cardElevated = Color(0xFFFFFFFF),
        chipBg = Color(0xFFEFEFF4),
        chipBgSelected = Color(0xFF16A34A),
        onChipSelected = Color(0xFFFFFFFF),
        divider = Color(0xFFEBEDF1),
        info = Color(0xFF2563EB),
        infoSoft = Color(0xFFE0EAFF),
        onInfoSoft = Color(0xFF1D4ED8),
        lantern = Color(0xFFB45309),
        lanternSoft = Color(0xFFFFF4D6),
        onLanternSoft = Color(0xFF92400E),
        favorite = Color(0xFFD97706),
        favoriteSoft = Color(0xFFFFF4D6),
        group = Color(0xFF6D28D9),
        groupSoft = Color(0xFFEDE9FE),
        scrim = Color(0x66000000),
        pressOverlay = Color(0x14000000),
    )
}

@Composable
fun rememberNaturalPalette(amoled: Boolean = false): NaturalPalette {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return naturalPalette(dark = isDark, amoled = amoled).forDesignStyle(LocalDesignStyle.current)
}

fun NaturalPalette.pingTint(pingMs: Int?): Color = when {
    pingMs == null || pingMs <= 0 -> textTertiary
    pingMs < 150 -> accent
    pingMs < 350 -> warning
    else -> danger
}

/** Soft container matching [pingTint] for ping pills. */
fun NaturalPalette.pingSoftTint(pingMs: Int?): Color = when {
    pingMs == null || pingMs <= 0 -> chipBg
    pingMs < 150 -> accentSoft
    pingMs < 350 -> warningSoft
    else -> dangerSoft
}
