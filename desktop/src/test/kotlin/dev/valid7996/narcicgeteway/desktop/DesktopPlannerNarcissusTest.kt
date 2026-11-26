package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopGeoAssets
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopKeyValueStore
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopPlanner
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

class DesktopPlannerNarcissusTest {
    private fun planner(available: Boolean, hasAccount: Boolean): DesktopPlanner {
        val tmp = Files.createTempDirectory("planner-fx-test").toFile().apply { deleteOnExit() }
        val store = DesktopKeyValueStore(tmp.resolve("store.json"))
        val settings = DesktopSettingsRepository(store)
        val config = ConfigRepository(store)
        val geo = DesktopGeoAssets(tmp.resolve("geo"))
        return DesktopPlanner(
            configRepository = config,
            settingsRepository = settings,
            geoAssets = geo,
            narcissusAvailable = { available },
            narcissusHasAccount = { hasAccount },
        )
    }

    private fun fxProfile() = VpnProfile.fromNarcissus(
        settings = NarcissusProfile(countryCode = "DE", countryName = "Germany", serverHost = "muc139.m1.fastly-masque.net"),
        id = "fx-de",
        addedAt = 0L,
        name = "Germany · Firefox",
    )

    @Test
    fun `missing binary yields clear failure plan`() {
        val p = planner(available = false, hasAccount = false)
        assertTrue(p.plan(fxProfile()) is DesktopPlanner.Plan.Failure)
    }

    @Test
    fun `missing fx account triggers interactive auth gate before connecting`() {
        val p = planner(available = true, hasAccount = false)
        assertTrue(p.plan(fxProfile()) is DesktopPlanner.Plan.NeedsNarcissusAuth)
    }

    @Test
    fun `ready fx account starts narcissus plan`() {
        val p = planner(available = true, hasAccount = true)
        assertTrue(p.plan(fxProfile()) is DesktopPlanner.Plan.Narcissus)
    }
}
