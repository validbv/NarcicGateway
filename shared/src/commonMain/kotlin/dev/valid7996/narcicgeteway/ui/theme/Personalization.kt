@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package dev.valid7996.narcicgeteway.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.CardCornerStyle
import dev.valid7996.narcicgeteway.domain.model.ListDensity
import dev.valid7996.narcicgeteway.domain.model.SettingsTileLayout
import dev.valid7996.narcicgeteway.domain.model.TrafficCardStyle
import dev.valid7996.narcicgeteway.domain.model.TrafficTileSize

data class AccentPreset(val name: String, val light: Color, val dark: Color)

val AccentPresets: List<AccentPreset> = listOf(
    AccentPreset("Narcissus", Color(0xFF0A7B58), Color(0xFF6FDBA8)),
    AccentPreset("Teal", Color(0xFF00897E), Color(0xFF52DDCF)),
    AccentPreset("Ocean", Color(0xFF1E63D0), Color(0xFFAAC7FF)),
    AccentPreset("Forest", Color(0xFF2E7D32), Color(0xFF9BD89B)),
    AccentPreset("Amber", Color(0xFFB4690E), Color(0xFFFFB870)),
    AccentPreset("Rose", Color(0xFFC4326B), Color(0xFFFFB0C8)),
    AccentPreset("Crimson", Color(0xFFC0362C), Color(0xFFFFB4A9)),
    AccentPreset("Cyan", Color(0xFF00838F), Color(0xFF4DD0E1)),
    AccentPreset("Grape", Color(0xFF8E24AA), Color(0xFFE9B3FF)),
    AccentPreset("Slate", Color(0xFF4A5B7A), Color(0xFFB6C6EA)),
)

fun Color.readableOn(): Color =
    if (luminance() > 0.5f) Color(0xFF10131A) else Color.White

private fun onColorFor(color: Color): Color = color.readableOn()

fun ColorScheme.withAccent(index: Int, dark: Boolean): ColorScheme {
    val preset = AccentPresets.getOrNull(index) ?: return this
    val base = if (dark) preset.dark else preset.light
    val container = if (dark) lerp(base, Color.Black, 0.55f) else lerp(base, Color.White, 0.82f)
    val onContainer = if (dark) lerp(base, Color.White, 0.85f) else lerp(base, Color.Black, 0.6f)
    return copy(
        primary = base,
        onPrimary = onColorFor(base),
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        inversePrimary = if (dark) preset.light else preset.dark,
        surfaceTint = base,
    )
}

fun ColorScheme.withThemeProfile(
    profileId: String?,
    accentIndex: Int,
    dark: Boolean,
): ColorScheme {
    val profile = themeProfileOf(profileId)
    val baseAccentColor = when (profile?.id) {
        "noir" -> Color(0xFFFFFFFF)
        "blossom" -> Color(0xFFF472B6)
        "narcis" -> Color(0xFF0F9D6C)
        else -> AccentPresets.getOrNull(accentIndex)?.let { if (dark) it.dark else it.light } ?: Color(0xFF0F9D6C)
    }

    val primary = baseAccentColor
    val onPrimary = onColorFor(primary)
    val primaryContainer = if (dark) {
        when (profile?.id) {
            "noir" -> Color(0xFF18181B)
            "blossom" -> Color(0xFF2A101D)
            "narcis" -> Color(0xFF0A2E22)
            else -> lerp(primary, Color.Black, 0.55f)
        }
    } else {
        lerp(primary, Color.White, 0.82f)
    }
    val onPrimaryContainer = if (dark) {
        when (profile?.id) {
            "noir" -> Color(0xFFF4F4F5)
            else -> lerp(primary, Color.White, 0.85f)
        }
    } else {
        lerp(primary, Color.Black, 0.6f)
    }

    val themeBackground = if (dark) {
        when (profile?.id) {
            "noir" -> Color(0xFF000000)
            "blossom" -> Color(0xFF140810)
            "narcis" -> Color(0xFF06140E)
            else -> Color(0xFF0B111E)
        }
    } else {
        Color(0xFFFAFAFC)
    }

    val themeSurface = if (dark) {
        when (profile?.id) {
            "noir" -> Color(0xFF121214)
            "blossom" -> Color(0xFF180A12)
            "narcis" -> Color(0xFF0B2A20)
            else -> Color(0xFF0B111E)
        }
    } else {
        Color(0xFFFFFFFF)
    }

    val themeSurfaceContainer = if (dark) {
        when (profile?.id) {
            "noir" -> Color(0xFF18181B)
            "blossom" -> Color(0xFF210E1A)
            "narcis" -> Color(0xFF0D2F24)
            else -> Color(0xFF171D2B)
        }
    } else {
        Color(0xFFF0F1F5)
    }

    val themeSurfaceContainerHigh = if (dark) {
        when (profile?.id) {
            "noir" -> Color(0xFF202024)
            "blossom" -> Color(0xFF2D1424)
            "narcis" -> Color(0xFF123B2D)
            else -> Color(0xFF222836)
        }
    } else {
        Color(0xFFE8E9EF)
    }

    return copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        inversePrimary = primary,
        surfaceTint = primary,
        background = themeBackground,
        surface = themeSurface,
        surfaceContainer = themeSurfaceContainer,
        surfaceContainerHigh = themeSurfaceContainerHigh,
        surfaceDim = themeBackground,
    )
}

fun ColorScheme.amoled(dark: Boolean): ColorScheme {
    if (!dark) return this
    val black = Color(0xFF000000)
    val bright = Color(0xFF1A1A1A)
    val low = Color(0xFF0B0B0B)
    val container = Color(0xFF0F0F0F)
    val high = Color(0xFF161616)
    val highest = Color(0xFF1E1E1E)
    return copy(
        background = black,
        surface = black,
        surfaceBright = bright,
        surfaceDim = black,
        surfaceContainer = container,
        surfaceContainerHigh = high,
        surfaceContainerHighest = highest,
        surfaceContainerLow = low,
        surfaceContainerLowest = black,
    )
}

data class Personalization(
    val downloadColor: Color? = null,
    val uploadColor: Color? = null,

    val downloadTileColor: Color? = null,
    val uploadTileColor: Color? = null,
    val connectColor: Color? = null,
    val connectedColor: Color? = null,
    val tapHintColor: Color? = null,

    val configCardColor: Color? = null,
    val configCardTextColor: Color? = null,
    val serverCardColor: Color? = null,
    val serverActiveColor: Color? = null,
    val textColor: Color? = null,
    val serverBorderColor: Color? = null,
    val cardWaterColor: Color? = null,
    val cardBgColor: Color? = null,
    val dashboardBorderColor: Color? = null,
    val dashboardBgColor: Color? = null,
    val dashboardTextColor: Color? = null,
    val navActiveColor: Color? = null,
    val navBgColor: Color? = null,
    val navBorderColor: Color? = null,
    val ambientGlowColor: Color? = null,
    val bgGradientTop: Color? = null,
    val bgGradientBottom: Color? = null,
    val alwaysShowDashboard: Boolean = false,
    val settingsTileLayout: SettingsTileLayout = SettingsTileLayout.MasonryGrid,
    val cornerStyle: CardCornerStyle = CardCornerStyle.Rounded,
    val density: ListDensity = ListDensity.Comfortable,
    val showServerPing: Boolean = true,
    val showServerUsage: Boolean = true,
    val monospaceAddress: Boolean = false,

    val showTrafficTiles: Boolean = true,
    val trafficTilesAboveHero: Boolean = false,
    val trafficTileSize: TrafficTileSize = TrafficTileSize.Normal,
    val trafficCardStyle: TrafficCardStyle = TrafficCardStyle.Cards,
    val themeProfileId: String? = "noir",
    val amoledBlack: Boolean = false,
    val dynamicColor: Boolean = false,
) {
    companion object {
        val Default = Personalization(
            connectColor = Color(0xFFE2E8F0),
            connectedColor = Color(0xFF27272A),
            serverBorderColor = Color(0xFF94A3B8),
            cardWaterColor = Color(0xFF64748B),
            cardBgColor = Color(0xFF111115),
            dashboardBorderColor = Color(0xFFCBD5E1),
            dashboardBgColor = Color(0xE616161A),
            navActiveColor = Color(0xFFE2E8F0),
            navBgColor = Color(0xF2111115),
            navBorderColor = Color(0xFF94A3B8),
            ambientGlowColor = Color(0xFF94A3B8),
            bgGradientTop = Color(0xFF141418),
            bgGradientBottom = Color(0xFF050506),
            themeProfileId = "noir",
        )
    }
}

fun AppSettings.toPersonalization(dark: Boolean = true): Personalization {
    val base = toPersonalizationPalette()
    return if (dark) base else base.daylight()
}

/**
 * Day-Theme palette. The night profiles (Noir/Blossom) pin near-black chrome that survives the
 * light color scheme, so screens stayed night-dark and text became unreadable. The day palette
 * lights every surface up, switches the ink to dark, and keeps each profile's accent character.
 */
private fun Personalization.daylight(): Personalization {
    val isBlossom = themeProfileId == "blossom" || themeProfileId == "cyberpunk_pink"
    val themeAccent = connectColor ?: (if (isBlossom) Color(0xFFF72585) else Color(0xFF0284C7))
    val themeBorder = serverBorderColor ?: themeAccent
    val ink = Color(0xFF0F172A)
    val subInk = Color(0xFF475569)

    return copy(
        downloadColor = themeAccent,
        uploadColor = themeBorder,
        downloadTileColor = Color(0xFFF1F5F9),
        uploadTileColor = Color(0xFFE2E8F0),
        connectColor = themeAccent,
        connectedColor = themeAccent,
        tapHintColor = subInk,
        configCardColor = Color(0xFFFFFFFF),
        configCardTextColor = ink,
        serverCardColor = Color(0xFFFFFFFF),
        serverActiveColor = themeAccent,
        textColor = ink,
        serverBorderColor = themeBorder,
        cardWaterColor = themeAccent.copy(alpha = 0.35f),
        cardBgColor = Color(0xFFFFFFFF),
        dashboardBorderColor = Color(0xFFE2E8F0),
        dashboardBgColor = Color(0xF7FFFFFF),
        dashboardTextColor = ink,
        navActiveColor = themeAccent,
        navBgColor = Color(0xF7FFFFFF),
        navBorderColor = Color(0xFFCBD5E1),
        ambientGlowColor = themeAccent.copy(alpha = 0.15f),
        bgGradientTop = Color(0xFFF8FAFD),
        bgGradientBottom = Color(0xFFE8EEF7),
        amoledBlack = false,
    )
}

private fun AppSettings.toPersonalizationPalette(): Personalization {
    val isBlossom = themeProfileId == "blossom"
    val defaultConnect = if (isBlossom) Color(0xFFF72585) else Color(0xFFE2E8F0)
    val defaultConnected = if (isBlossom) Color(0xFFDB2777) else Color(0xFF27272A)
    val defaultServerBorder = if (isBlossom) Color(0xFFF72585) else Color(0xFF94A3B8)
    val defaultCardWater = if (isBlossom) Color(0xFF7C3AED) else Color(0xFF64748B)
    val defaultCardBg = if (isBlossom) Color(0xFF12081C) else Color(0xFF111115)
    val defaultDashBorder = if (isBlossom) Color(0xFFF72585) else Color(0xFFCBD5E1)
    val defaultDashBg = if (isBlossom) Color(0xE6140A20) else Color(0xE616161A)
    val defaultNavActive = if (isBlossom) Color(0xFFF72585) else Color(0xFFE2E8F0)
    val defaultNavBg = if (isBlossom) Color(0xF212081C) else Color(0xF2111115)
    val defaultNavBorder = if (isBlossom) Color(0xFFF72585) else Color(0xFF94A3B8)
    val defaultAmbientGlow = if (isBlossom) Color(0xFFF72585) else Color(0xFF94A3B8)
    val defaultBgTop = if (isBlossom) Color(0xFF0E071A) else Color(0xFF141418)
    val defaultBgBottom = if (isBlossom) Color(0xFF050308) else Color(0xFF050506)

    return Personalization(
        downloadColor = customDownloadColor?.argbLongToColor(),
        uploadColor = customUploadColor?.argbLongToColor(),
        downloadTileColor = customDownloadTileColor?.argbLongToColor(),
        uploadTileColor = customUploadTileColor?.argbLongToColor(),
        connectColor = customConnectColor?.argbLongToColor() ?: defaultConnect,
        connectedColor = customConnectedColor?.argbLongToColor() ?: defaultConnected,
        tapHintColor = customTapHintColor?.argbLongToColor(),
        configCardColor = customConfigCardColor?.argbLongToColor(),
        configCardTextColor = customConfigCardTextColor?.argbLongToColor(),
        serverCardColor = customServerCardColor?.argbLongToColor(),
        serverActiveColor = customServerActiveColor?.argbLongToColor(),
        textColor = customTextColor?.argbLongToColor(),
        serverBorderColor = customServerBorderColor?.argbLongToColor() ?: defaultServerBorder,
        cardWaterColor = customCardWaterColor?.argbLongToColor() ?: defaultCardWater,
        cardBgColor = customCardBgColor?.argbLongToColor() ?: defaultCardBg,
        dashboardBorderColor = customDashboardBorderColor?.argbLongToColor() ?: defaultDashBorder,
        dashboardBgColor = customDashboardBgColor?.argbLongToColor() ?: defaultDashBg,
        dashboardTextColor = customDashboardTextColor?.argbLongToColor(),
        navActiveColor = customNavActiveColor?.argbLongToColor() ?: defaultNavActive,
        navBgColor = customNavBgColor?.argbLongToColor() ?: defaultNavBg,
        navBorderColor = customNavBorderColor?.argbLongToColor() ?: defaultNavBorder,
        ambientGlowColor = customAmbientGlowColor?.argbLongToColor() ?: defaultAmbientGlow,
        bgGradientTop = customBgGradientTop?.argbLongToColor() ?: defaultBgTop,
        bgGradientBottom = customBgGradientBottom?.argbLongToColor() ?: defaultBgBottom,
        alwaysShowDashboard = alwaysShowDashboard,
        settingsTileLayout = settingsTileLayout,
        cornerStyle = cardCornerStyle,
        density = listDensity,
        showServerPing = showServerPing,
        showServerUsage = showServerUsage,
        monospaceAddress = monospaceAddress,
        showTrafficTiles = showTrafficTiles,
        trafficTilesAboveHero = trafficTilesAboveHero,
        trafficTileSize = trafficTileSize,
        trafficCardStyle = trafficCardStyle,
        themeProfileId = themeProfileId ?: "noir",
        amoledBlack = amoledBlack,
        dynamicColor = dynamicColor,
    )
}

fun AppSettings.resetPersonalization(): AppSettings = copy(
    customDownloadColor = null,
    customUploadColor = null,
    customDownloadTileColor = null,
    customUploadTileColor = null,
    customConnectColor = null,
    customConnectedColor = null,
    customTapHintColor = null,
    customConfigCardColor = null,
    customConfigCardTextColor = null,
    customServerCardColor = null,
    customServerActiveColor = null,
    customTextColor = null,
    customServerBorderColor = null,
    customCardWaterColor = null,
    customCardBgColor = null,
    customDashboardBorderColor = null,
    customDashboardBgColor = null,
    customDashboardTextColor = null,
    customNavActiveColor = null,
    customNavBgColor = null,
    customNavBorderColor = null,
    customAmbientGlowColor = null,
    customBgGradientTop = null,
    customBgGradientBottom = null,

    themeProfileId = "noir",
    cardCornerStyle = CardCornerStyle.Rounded,
    listDensity = ListDensity.Comfortable,
    showServerPing = true,
    showServerUsage = true,
    monospaceAddress = false,
)

val AppSettings.hasPersonalization: Boolean
    get() = customDownloadColor != null || customUploadColor != null ||
        customDownloadTileColor != null || customUploadTileColor != null || customConnectColor != null ||
        customConnectedColor != null || customTapHintColor != null ||
        customConfigCardColor != null || customConfigCardTextColor != null ||
        customServerCardColor != null || customServerActiveColor != null ||
        cardCornerStyle != CardCornerStyle.Rounded || listDensity != ListDensity.Comfortable ||
        !showServerPing || !showServerUsage || monospaceAddress

fun goodPingColor(container: Color): Color =
    if (container.luminance() > 0.5f) Color(0xFF1B7A3C) else NrgLime

fun fairPingColor(container: Color): Color =
    if (container.luminance() > 0.5f) Color(0xFF8A5A00) else Color(0xFFFFC46B)

fun pingColor(ping: Int, container: Color, error: Color = Color(0xFFD1453B)): Color = when {
    ping < 0 -> error
    ping < 200 -> goodPingColor(container)
    ping < 500 -> fairPingColor(container)
    else -> error
}
