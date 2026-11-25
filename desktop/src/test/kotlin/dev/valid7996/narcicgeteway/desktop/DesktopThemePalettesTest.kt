package dev.valid7996.narcicgeteway.desktop

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.ui.theme.DesktopPresetInfos
import dev.valid7996.narcicgeteway.ui.theme.applyDesktopPreset
import dev.valid7996.narcicgeteway.ui.theme.canonicalPresetId
import dev.valid7996.narcicgeteway.ui.theme.harmonizedPaletteFor
import dev.valid7996.narcicgeteway.ui.theme.readableAccentOn
import dev.valid7996.narcicgeteway.ui.theme.toDesktopPersonalization
import dev.valid7996.narcicgeteway.ui.theme.withDesktopThemeProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopThemePalettesTest {

    private val allPresetIds = DesktopPresetInfos.map { it.id } + listOf("noir", "blossom", null, "unknown_id")

    @Test
    fun allPresetsProduceHighContrastDayAndNightPalettes() {
        for (id in allPresetIds) {
            val night = harmonizedPaletteFor(id, dark = true)
            val day = harmonizedPaletteFor(id, dark = false)

            // Night mode must have dark canvas/card surfaces and crisp light ink
            assertTrue(night.bgTop.luminance() < 0.15f, "Night bgTop should be dark for $id")
            assertTrue(night.cardBg.luminance() < 0.15f, "Night cardBg should be dark for $id")
            assertTrue(night.ink.luminance() > 0.75f, "Night ink should be readable light for $id")
            assertTrue(night.accent.luminance() > 0.15f, "Night accent should stand out for $id")

            // Day mode must have light canvas/card surfaces, dark ink, and never washed-out near-white accent
            assertTrue(day.bgTop.luminance() > 0.78f, "Day bgTop should be bright for $id")
            assertTrue(day.cardBg.luminance() > 0.90f, "Day cardBg should be white/near-white for $id")
            assertTrue(day.ink.luminance() < 0.12f, "Day ink should be dark for $id")
            assertTrue(day.accent.luminance() < 0.45f, "Day accent must stay dark/saturated enough on light cards for $id")
            assertTrue(day.download.luminance() < 0.50f, "Day download tint must contrast on light tile for $id")
            assertTrue(day.upload.luminance() < 0.50f, "Day upload tint must contrast on light tile for $id")

            assertNotEquals(night.cardBg, day.cardBg, "Day and Night cardBg must differ for $id")
        }
    }

    @Test
    fun amoledDarkShiftsCanvasToPureBlackOnlyInDarkMode() {
        val amoledNight = harmonizedPaletteFor("cyberpunk_pink", dark = true, amoled = true)
        val amoledDay = harmonizedPaletteFor("cyberpunk_pink", dark = false, amoled = true)

        assertEquals(Color(0xFF000000), amoledNight.bgTop)
        assertEquals(Color(0xFF000000), amoledNight.bgBottom)
        assertTrue(amoledDay.bgTop.luminance() > 0.8f, "Day mode should ignore AMOLED black")
    }

    @Test
    fun desktopPersonalizationAndColorSchemePromoteWashedAccentsInDaylight() {
        // Legacy bright silver custom connect color should remain bright at night,
        // and be promoted to readable dark slate during Day mode.
        val silverOverride = 0xFFE2E8F0L
        val settings = AppSettings(themeProfileId = "noir", customConnectColor = silverOverride)

        val nightPers = settings.toDesktopPersonalization(dark = true)
        val dayPers = settings.toDesktopPersonalization(dark = false)

        assertTrue((nightPers.connectColor?.luminance() ?: 0f) > 0.65f)
        assertTrue((dayPers.connectColor?.luminance() ?: 1f) < 0.35f)

        val dayScheme = lightColorScheme().withDesktopThemeProfile("obsidian_silver", dark = false)
        assertTrue(dayScheme.primary.luminance() < 0.35f)
        assertTrue(dayScheme.onSurface.luminance() < 0.15f)

        val nightScheme = darkColorScheme().withDesktopThemeProfile("ice_ocean", dark = true)
        assertTrue(nightScheme.background.luminance() < 0.10f)
        assertTrue(nightScheme.onSurface.luminance() > 0.80f)
    }

    @Test
    fun applyDesktopPresetClearsCustomOverridesAndCanonicalizesAliases() {
        assertEquals("obsidian_silver", canonicalPresetId("noir"))
        assertEquals("cyberpunk_pink", canonicalPresetId("blossom"))

        val dirty = AppSettings(
            themeProfileId = "noir",
            customConnectColor = 0xFFF72585L,
            customCardBgColor = 0xFF12081CL,
            customBgGradientTop = 0xFF000000L,
        )
        val clean = dirty.applyDesktopPreset("matrix_emerald")

        assertEquals("matrix_emerald", clean.themeProfileId)
        assertNull(clean.customConnectColor)
        assertNull(clean.customCardBgColor)
        assertNull(clean.customBgGradientTop)

        // readableAccentOn preserves normal saturated colors in both polarities
        val emerald = Color(0xFF059669)
        assertEquals(emerald, readableAccentOn(emerald, isDark = false, fallback = Color.Black))
        assertEquals(emerald, readableAccentOn(emerald, isDark = true, fallback = Color.White))
    }
}
