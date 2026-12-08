package dev.valid7996.narcicgeteway.domain.golenarges

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Daffodil engine has no per-server config: its "servers" are the four
 * region entries (Europe, Americas, Asia, Auto), so the seed must be stable and
 * round-trip through [dev.valid7996.narcicgeteway.domain.config.VpnProfile].
 */
class GoleNargesSeedTest {

    @Test
    fun seedsOneEntryPerRegionWithStableIds() {
        val seeded = GoleNargesBuiltInServers.defaultProfiles(addedAt = 7L)

        assertEquals(
            listOf("eu", "us", "as", "auto"),
            seeded.map { it.goleNargesSettings()?.region?.cliValue },
        )
        assertEquals(
            listOf(
                "builtin-gole-narges-eu",
                "builtin-gole-narges-us",
                "builtin-gole-narges-as",
                "builtin-gole-narges-auto",
            ),
            seeded.map { it.id },
        )
        assertTrue(seeded.all { it.subscriptionId == GoleNargesBuiltInServers.SUBSCRIPTION_ID })
        assertTrue(seeded.all { it.isGoleNarges })
    }

    @Test
    fun everyEntryNamesItsRegion() {
        val seeded = GoleNargesBuiltInServers.defaultProfiles(addedAt = 0L)

        val auto = seeded.firstOrNull { it.goleNargesSettings()?.region == GoleNargesRegion.Auto }
        assertNotNull(auto)
        assertTrue(auto!!.name.contains(GoleNargesRegion.Auto.label()))
        assertTrue(seeded.all { it.name.startsWith("Daffodil · ") })
    }

    @Test
    fun desktopRegionCodesMatchSurfEasyCodes() {
        assertEquals("EU", GoleNargesRegion.Europe.desktopCountry())
        assertEquals("AM", GoleNargesRegion.Americas.desktopCountry())
        assertEquals("AS", GoleNargesRegion.Asia.desktopCountry())
        assertEquals(null, GoleNargesRegion.Auto.desktopCountry())
    }
}
