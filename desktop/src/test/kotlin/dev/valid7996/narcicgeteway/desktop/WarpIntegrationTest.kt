package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopGeoAssets
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopPlanner
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.domain.config.NrgLink
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.config.WarpProfile
import dev.valid7996.narcicgeteway.domain.warp.WarpBuiltInServers
import dev.valid7996.narcicgeteway.domain.warp.WarpCoreConfig
import dev.valid7996.narcicgeteway.domain.warp.WarpRuntime
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import dev.valid7996.narcicgeteway.ui.engines.BuiltInEngineKind
import dev.valid7996.narcicgeteway.ui.engines.engineKindForProfile
import dev.valid7996.narcicgeteway.ui.servers.ServersUiConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WarpIntegrationTest {
    private class MemoryKvStore : KeyValueStore {
        private val map = linkedMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun getInt(key: String, default: Int): Int = map[key]?.toIntOrNull() ?: default
        override fun putInt(key: String, value: Int) { map[key] = value.toString() }
        override fun getBoolean(key: String, default: Boolean): Boolean = map[key]?.toBooleanStrictOrNull() ?: default
        override fun putBoolean(key: String, value: Boolean) { map[key] = value.toString() }
        override fun remove(key: String) { map.remove(key) }
    }

    @Test
    fun `add sheet hides deprecated Aether option`() {
        assertFalse(ServersUiConfig.SHOW_AETHER)
    }

    @Test
    fun `warp recipes build expected outer plans and native start json`() {
        val h2 = WarpProfile(linkRecipe = WarpProfile.RECIPE_MASQUE_H2, h2Fingerprint = "chrome")
        val h2Plan = h2.outerPlan()
        assertEquals(listOf(WarpProfile.PROTO_MASQUE), h2Plan.protocols)
        assertEquals("h2", h2Plan.masqueTransport)
        assertEquals("both", h2Plan.ipMode)

        val h3New = WarpProfile(linkRecipe = WarpProfile.RECIPE_MASQUE_H3_OVER_H2)
        val h3Plan = h3New.outerPlan()
        assertEquals(WarpProfile.TRANSPORT_H3_OVER_H2, h3Plan.masqueTransport)

        val wow = WarpProfile(linkRecipe = WarpProfile.RECIPE_WOW_ANY)
        assertEquals(listOf(WarpProfile.PROTO_GOOL), wow.outerPlan().protocols)

        val tempDir = Files.createTempDirectory("warp-cfg-test").toFile()
        try {
            val rawJson = WarpCoreConfig.buildStartJson(
                workDir = tempDir,
                protocol = WarpProfile.PROTO_MASQUE,
                settings = h2,
                socksPort = 10950,
            )
            val obj = Json.parseToJsonElement(rawJson).jsonObject
            assertEquals("masque", obj["protocol"]?.jsonPrimitive?.content)
            assertEquals("127.0.0.1:10950", obj["listen"]?.jsonPrimitive?.content)
            assertEquals("h2", obj["masque_transport"]?.jsonPrimitive?.content)
            assertEquals("chrome", obj["h2_fingerprint"]?.jsonPrimitive?.content)
            assertEquals(true, obj["h2_large_windows"]?.jsonPrimitive?.boolean)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `toml identity and path memory snapshots parse cleanly`() {
        val tempDir = Files.createTempDirectory("warp-toml-test").toFile()
        try {
            WarpCoreConfig.identityFile(tempDir).writeText(
                """
                device_id = "dev-12345"
                access_token = "tok-999999999"
                cert_pem = "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n"
                key_pem = "-----BEGIN PRIVATE KEY-----\nMC4C\n-----END PRIVATE KEY-----\n"
                cert_issued_at = 1700000000
                ipv4 = "172.16.0.2"
                ipv6 = "2606:4700::2"
                wg_private_key = "12345678901234567890123456789012"
                wg_peer_public_key = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="
                assigned_endpoint = "162.159.196.1"
                """.trimIndent(),
            )
            WarpCoreConfig.cleanH2File(tempDir).writeText("""{"peers":["162.159.192.1:443","162.159.195.2:443"]}""")
            WarpCoreConfig.lastconnFile(tempDir).writeText("""peer = "162.159.192.1:443"""")

            val identity = WarpCoreConfig.readIdentityStatus(tempDir)
            assertTrue(identity.present)
            assertTrue(identity.enrolled)
            assertTrue(identity.masqueCertificate)
            assertEquals("dev-12345", identity.deviceId)
            assertEquals("172.16.0.2", identity.ipv4)

            val path = WarpCoreConfig.readLearnedPath(tempDir, "masque")
            assertEquals("162.159.192.1:443", path.masqueLastPeer)
            assertEquals(listOf("162.159.192.1:443", "162.159.195.2:443"), path.cleanH2Peers)

            assertTrue(WarpCoreConfig.forgetPathMemory(tempDir) >= 2)
            assertTrue(WarpCoreConfig.readLearnedPath(tempDir, null).isEmpty)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `repository seeds warp profiles, nrg links round trip, and planner routes warp`() {
        val store = MemoryKvStore()
        WarpRuntime.attachStore(store)
        val repo = ConfigRepository(store)
        repo.ensureBuiltInWarpServers()

        val warpProfiles = repo.profiles.value.filter { it.isWarp }
        assertTrue(warpProfiles.size > 1)
        val direct = warpProfiles.first { it.id == WarpBuiltInServers.AUTO_PROFILE_ID }
        assertEquals(BuiltInEngineKind.Warp, engineKindForProfile(direct))
        assertTrue(ConfigRepository.isEngineProfile(direct))
        assertEquals(WarpProfile.EXIT_WARP, direct.warpSettings()?.exitMode)

        val chainDe = warpProfiles.first { it.id == WarpBuiltInServers.profileIdFor("DE") }
        assertEquals(WarpProfile.EXIT_CHAIN, chainDe.warpSettings()?.exitMode)
        assertEquals("DE", chainDe.warpSettings()?.exitCountryCode)

        val link = NrgLink.build(chainDe.name, chainDe.source)
        assertNotNull(link)
        val parsed = NrgLink.parse(link!!)
        assertTrue(parsed?.source is ProfileSource.Warp)
        assertEquals("DE", (parsed!!.source as ProfileSource.Warp).settings.exitCountryCode)

        val planner = DesktopPlanner(
            configRepository = repo,
            settingsRepository = DesktopSettingsRepository(store),
            geoAssets = DesktopGeoAssets(),
            warpAvailable = { true },
        )
        val plan = planner.plan(chainDe)
        assertTrue(plan is DesktopPlanner.Plan.Warp)
        val warpPlan = plan as DesktopPlanner.Plan.Warp
        assertEquals("DE", warpPlan.profile.exitCountryCode)
    }

    @Test
    fun `engines kind list includes Cloudflare WARP`() {
        assertTrue(BuiltInEngineKind.entries.contains(BuiltInEngineKind.Warp))
    }
}
