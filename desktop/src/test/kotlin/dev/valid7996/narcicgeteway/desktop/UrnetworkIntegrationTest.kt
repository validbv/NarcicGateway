package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopGeoAssets
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopKeyValueStore
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopPlanner
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.NrgLink
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers
import dev.valid7996.narcicgeteway.domain.config.UrnetworkLocation
import dev.valid7996.narcicgeteway.domain.config.UrnetworkProfile
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class UrnetworkIntegrationTest {

    private fun tempRepo(): ConfigRepository {
        val tmp = Files.createTempDirectory("urnw-repo-test").toFile().apply { deleteOnExit() }
        return ConfigRepository(DesktopKeyValueStore(tmp.resolve("store.json")))
    }

    @Test
    fun `ensureBuiltInUrnetworkServers seeds ready country list idempotently`() {
        val repo = tempRepo()
        val inserted = repo.ensureBuiltInUrnetworkServers()
        val expectedCount = UrnetworkBuiltInServers.CURATED.size + 1
        assertEquals(expectedCount, inserted)

        val sub = repo.subscriptions.value.firstOrNull { it.id == UrnetworkBuiltInServers.SUBSCRIPTION_ID }
        assertNotNull(sub)
        assertEquals("URnetwork", sub.name)
        assertEquals(expectedCount, sub.serverCount)
        assertEquals(UrnetworkBuiltInServers.REMOTE_LOCATIONS_URL, sub.url)

        val profiles = repo.profiles.value
        assertEquals(expectedCount, profiles.size)
        assertEquals(UrnetworkBuiltInServers.BEST_PROFILE_ID, profiles.first().id)
        assertTrue(profiles.all { it.isUrnetwork && !it.isLocked && it.engineLabel == "URnetwork" })
        assertTrue(profiles.any { it.countryCode == "de" && it.urNetworkSettings()?.locationJson?.contains("country") == true })

        val secondPass = repo.ensureBuiltInUrnetworkServers()
        assertEquals(0, secondPass)
        assertEquals(expectedCount, repo.profiles.value.size)
    }

    @Test
    fun `parseLocationsJson filters non-countries and zero-provider locations`() {
        val sample = """
            {
              "locations": [
                {"location_id": "reg-eu", "location_type": "region", "country_code": "eu", "name": "Europe", "provider_count": 500},
                {"location_id": "empty-cc", "location_type": "country", "country_code": "xx", "name": "Empty", "provider_count": 0},
                {"location_id": "id-de", "location_type": "country", "country_code": "DE", "name": "Germany", "provider_count": 759},
                {"location_id": "id-de", "location_type": "country", "country_code": "DE", "name": "Germany Dup", "provider_count": 10},
                {"location_id": "id-us", "location_type": "country", "country_code": "US", "name": "United States", "provider_count": 19900}
              ]
            }
        """.trimIndent()

        val parsed = UrnetworkBuiltInServers.parseLocationsJson(sample)
        assertEquals(2, parsed.size)
        assertEquals("id-us", parsed[0].id)
        assertEquals("us", parsed[0].code)
        assertEquals(19900, parsed[0].providers)
        assertEquals("id-de", parsed[1].id)
        assertEquals("de", parsed[1].code)
    }

    @Test
    fun `syncUrnetworkServers preserves history and refreshes via subscription`() = runBlocking {
        val repo = tempRepo()
        repo.ensureBuiltInUrnetworkServers()

        val deLoc = UrnetworkBuiltInServers.CURATED.first { it.code == "de" }
        val deId = UrnetworkBuiltInServers.profileIdFor(deLoc.id)
        repo.setPing(deId, 145)
        repo.addUsage(deId, downDelta = 2048L, upDelta = 512L, persist = false)
        repo.setActive(deId)

        val previousHook = PingService.urnetworkLocations
        try {
            PingService.urnetworkLocations = {
                listOf(
                    deLoc.copy(providers = 999),
                    UrnetworkLocation("custom-nl", "nl", "Netherlands", 120),
                )
            }
            val result = repo.updateSubscription(ConfigRepository.DEFAULT_SUB_URNW)
            assertTrue(result.isSuccess)
            assertEquals(3, result.getOrThrow())

            val deAfter = repo.profile(deId)
            assertNotNull(deAfter)
            assertEquals(145, deAfter.lastPingMs)
            assertEquals(2048L, deAfter.bytesDown)
            assertEquals(512L, deAfter.bytesUp)
            assertTrue(repo.profile(UrnetworkBuiltInServers.BEST_PROFILE_ID) != null)
            assertTrue(repo.profile(UrnetworkBuiltInServers.profileIdFor("custom-nl")) != null)
            assertFalse(repo.profiles.value.any { it.id == UrnetworkBuiltInServers.profileIdFor(UrnetworkBuiltInServers.CURATED.first().id) })
        } finally {
            PingService.urnetworkLocations = previousHook
        }
    }

    @Test
    fun `shouldPrecheck skips raw TCP probe on urnetwork profiles and nrg link round trips`() {
        val loc = UrnetworkProfile(
            countryCode = "de",
            countryName = "Germany",
            locationJson = UrnetworkProfile.locationJsonFor("id-de", "de", "Germany"),
            blockerEnabled = true,
        )
        val profile = VpnProfile.fromUrnetwork(
            settings = loc,
            id = "urnetwork-id-de",
            addedAt = 1L,
            name = "Germany · URnetwork",
            subscriptionId = UrnetworkBuiltInServers.SUBSCRIPTION_ID,
            countryCode = "de",
        )
        assertFalse(PingService.shouldPrecheck(profile))

        val encoded = NrgLink.build(profile.name, ProfileSource.Urnetwork(loc))
        assertNotNull(encoded)
        val decoded = NrgLink.parse(encoded)
        assertNotNull(decoded)
        assertEquals(loc, (decoded.source as ProfileSource.Urnetwork).settings)
        assertTrue(LocalPorts.isInternal(LocalPorts.URNWORK_SOCKS))
    }

    @Test
    fun `desktop planner returns clear android-only failure for urnetwork`() {
        val tmp = Files.createTempDirectory("planner-urnw-test").toFile().apply { deleteOnExit() }
        val store = DesktopKeyValueStore(tmp.resolve("store.json"))
        val settings = DesktopSettingsRepository(store)
        val config = ConfigRepository(store)
        val geo = DesktopGeoAssets(tmp.resolve("geo"))
        val planner = DesktopPlanner(config, settings, geo)

        val profile = VpnProfile.fromUrnetwork(
            settings = UrnetworkProfile(),
            id = UrnetworkBuiltInServers.BEST_PROFILE_ID,
            addedAt = 0L,
            name = "URnetwork · خودکار",
        )
        val plan = planner.plan(profile)
        assertTrue(plan is DesktopPlanner.Plan.Failure)
    }

    @Test
    fun `urnetwork runtime tracks live phase and error cleanly`() {
        UrnetworkRuntime.beginSession()
        assertEquals(UrnetworkRuntime.Phase.STARTING, UrnetworkRuntime.live.value.phase)
        UrnetworkRuntime.updateLive { it.copy(phase = UrnetworkRuntime.Phase.FINDING, added = 2, target = 4) }
        assertEquals(2, UrnetworkRuntime.live.value.added)
        UrnetworkRuntime.endSession("failed")
        assertEquals(UrnetworkRuntime.Phase.FAILED, UrnetworkRuntime.live.value.phase)
        assertEquals("failed", UrnetworkRuntime.live.value.error)
        UrnetworkRuntime.endSession()
        assertEquals(UrnetworkRuntime.Phase.IDLE, UrnetworkRuntime.live.value.phase)
    }
}
