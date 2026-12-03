package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopGeoAssets
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopPlanner
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.domain.config.NrgLink
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.WindscribeProfile
import dev.valid7996.narcicgeteway.domain.config.WindscribeProtocol
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeAccount
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeApiClient
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeConfigBuilder
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeOvpnCredentials
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeSessionHelper
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeWireGuardCredentials
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WindscribeIntegrationTest {
    private class FakeKeyValueStore : KeyValueStore {
        private val strings = mutableMapOf<String, String>()
        private val ints = mutableMapOf<String, Int>()
        private val bools = mutableMapOf<String, Boolean>()
        override fun getString(key: String): String? = strings[key]
        override fun putString(key: String, value: String?) {
            if (value == null) strings.remove(key) else strings[key] = value
        }
        override fun getInt(key: String, default: Int): Int = ints[key] ?: default
        override fun putInt(key: String, value: Int) { ints[key] = value }
        override fun getBoolean(key: String, default: Boolean): Boolean = bools[key] ?: default
        override fun putBoolean(key: String, value: Boolean) { bools[key] = value }
        override fun remove(key: String) {
            strings.remove(key); ints.remove(key); bools.remove(key)
        }
    }

    @Test
    fun `windscribe built-in seeding, live sync, and engine filtering work cleanly`() {
        val store = FakeKeyValueStore()
        WindscribeRuntime.install(store)
        val repo = ConfigRepository(store)
        repo.ensureBuiltInNarcissusServers()
        repo.ensureBuiltInUrnetworkServers()
        repo.ensureBuiltInTunnelBearServers()
        val seeded = repo.ensureBuiltInWindscribeServers()
        assertEquals(WindscribeBuiltInServers.CURATED.size, seeded)

        val wsProfiles = repo.profiles.value.filter { it.isWindscribe }
        assertTrue(wsProfiles.isNotEmpty())
        assertTrue(wsProfiles.all { ConfigRepository.isEngineProfile(it) })
        assertTrue(ConfigRepository.isEngineSubscription(WindscribeBuiltInServers.SUBSCRIPTION_ID))

        // Add one normal manual server and ensure AutoSelect("all") excludes all 4 dedicated engines.
        repo.importText("vless://11111111-1111-1111-1111-111111111111@1.2.3.4:443#ManualNode").getOrThrow()
        val manual = repo.profiles.value.first { it.name == "ManualNode" }
        val allAutoMembers = repo.autoSelectMembers(subscriptionId = null)
        assertTrue(allAutoMembers.any { it.id == manual.id })
        assertTrue(allAutoMembers.none { ConfigRepository.isEngineProfile(it) })

        // Sync live node & confirm ping metric carryover
        val firstWs = wsProfiles.first()
        repo.setPing(firstWs.id, 42, "de", persist = true)
        val syncedNode = WindscribeProfile(
            serverId = firstWs.windscribeSettings()!!.serverId,
            dcId = "dc-10",
            locationId = "loc-de",
            countryCode = "DE",
            cityName = "Frankfurt",
            nick = "Castle",
            hostname = "de-fra-01.windscribe.com",
            ip = "185.217.69.10",
            ip2 = "185.217.69.11",
            ip3 = "185.217.69.12",
            wgPublicKey = WindscribeApiClient.generateWireGuardKeyPair().publicKeyBase64,
            ovpnX509 = "de-fra-01.windscribe.com",
            load = 18,
            weight = 5,
        )
        val syncCount = repo.syncWindscribeServers(listOf(syncedNode))
        assertEquals(1, syncCount)
        val updated = repo.profile(firstWs.id)!!
        assertEquals(42, updated.lastPingMs)
        assertEquals("185.217.69.12", updated.windscribeSettings()?.ip3)

        // Check no forbidden DEX subscription marker leaks in Windscribe subscription constants
        assertFalse(WindscribeBuiltInServers.SUBSCRIPTION_ID.contains("default-windscribe"))
        assertFalse(WindscribeBuiltInServers.SUBSCRIPTION_ID.contains("windscribewg"))
        assertFalse(WindscribeBuiltInServers.SUBSCRIPTION_ID.contains("windscribe_"))
    }

    @Test
    fun `windscribe X25519 keygen, HashedCIDR address derivation, and Xray WireGuard+AWG build`() {
        val kp = WindscribeApiClient.generateWireGuardKeyPair()
        assertEquals(kp.publicKeyBase64, WindscribeApiClient.deriveWireGuardPublicKey(kp.privateKeyBase64))
        val derived = WindscribeApiClient.deriveWireGuardAddress(kp.publicKeyBase64, "100.64.0.0/10")
        assertTrue(derived.startsWith("100.") && derived.endsWith("/32"), "unexpected derived address: $derived")

        val psk = WindscribeApiClient.generateWireGuardKeyPair().publicKeyBase64
        val srvPub = WindscribeApiClient.generateWireGuardKeyPair().publicKeyBase64
        val node = WindscribeProfile(
            serverId = "s-de-1",
            countryCode = "DE",
            cityName = "Frankfurt",
            nick = "Castle",
            hostname = "de-fra.windscribe.com",
            ip = "198.51.100.1",
            ip2 = "198.51.100.2",
            ip3 = "198.51.100.3",
            wgPublicKey = srvPub,
            ovpnX509 = "de-fra.windscribe.com",
        )
        val wgJson = WindscribeConfigBuilder.buildWireGuardXrayJson(
            profile = node,
            wgCreds = WindscribeWireGuardCredentials(kp.privateKeyBase64, kp.publicKeyBase64, psk, listOf("100.64.0.0/10")),
            options = XrayJsonBuilder.BuildOptions(),
            useAmneziaObfuscation = true,
        )
        val root = Json.parseToJsonElement(wgJson).jsonObject
        val proxyOb = root["outbounds"]!!.jsonArray.first().jsonObject
        assertEquals("wireguard", proxyOb["protocol"]?.jsonPrimitive?.content)
        val settings = proxyOb["settings"]!!.jsonObject
        assertEquals(kp.privateKeyBase64, settings["secretKey"]?.jsonPrimitive?.content)
        assertEquals(derived, settings["address"]!!.jsonArray.first().jsonPrimitive.content)
        assertTrue(settings["awg"] != null, "AWG obfuscation parameters expected")
        val peer = settings["peers"]!!.jsonArray.first().jsonObject
        assertEquals("198.51.100.3:443", peer["endpoint"]?.jsonPrimitive?.content)
        assertEquals(psk, peer["preSharedKey"]?.jsonPrimitive?.content)
    }

    @Test
    fun `windscribe OpenVPN builds sing-box fragment and split relay wraps TCP endpoint`() {
        val template = buildString {
            appendLine("client")
            appendLine("dev tun")
            appendLine("proto udp")
            appendLine("remote example.invalid 443")
            appendLine("cipher AES-256-GCM")
            appendLine("<ca>")
            TunnelBearBuiltInServers.CA_CERT_LINES.forEach { appendLine(it) }
            appendLine("</ca>")
        }
        val node = WindscribeProfile(
            serverId = "s-nl-1",
            countryCode = "NL",
            cityName = "Amsterdam",
            ip = "198.51.100.10",
            ip2 = "198.51.100.11",
            ip3 = "198.51.100.12",
            ovpnX509 = "nl-ams.windscribe.com",
        )
        val xrayJson = WindscribeConfigBuilder.buildOpenVpnXrayJson(
            profile = node,
            ovpnCreds = WindscribeOvpnCredentials("ws-user", "ws-pass", template),
            protocol = WindscribeProtocol.OPENVPN_TCP,
            options = XrayJsonBuilder.BuildOptions(),
        )
        assertTrue(xrayJson.contains("\"openvpn-client\""))
        assertTrue(xrayJson.contains("\"ws-user\""))
        assertTrue(xrayJson.contains("198.51.100.11"))

        val prepared = WindscribeSessionHelper.prepareSession(xrayJson)
        try {
            assertTrue(prepared.relay != null)
            assertTrue(prepared.configJson.contains("127.0.0.1"))
            assertTrue("198.51.100.11" in prepared.upstreamHosts)
        } finally {
            prepared.relay?.close()
        }
    }

    @Test
    fun `desktop planner prompts auth when signed out and plans WireGuard once signed in`() {
        val store = FakeKeyValueStore()
        WindscribeRuntime.install(store)
        val repo = ConfigRepository(store)
        val settings = DesktopSettingsRepository(store)
        val planner = DesktopPlanner(repo, settings, DesktopGeoAssets())

        val srvPub = WindscribeApiClient.generateWireGuardKeyPair().publicKeyBase64
        val profile = repo.addWindscribe(
            settings = WindscribeProfile(
                serverId = "planner-ws-1",
                countryCode = "DE",
                cityName = "Frankfurt",
                ip = "198.51.100.20",
                ip2 = "198.51.100.21",
                ip3 = "198.51.100.22",
                wgPublicKey = srvPub,
                ovpnX509 = "de-fra.windscribe.com",
            ),
            name = "Frankfurt · Castle",
        )

        val needsAuth = planner.plan(profile)
        assertIs<DesktopPlanner.Plan.NeedsWindscribeAuth>(needsAuth)

        WindscribeRuntime.upsertAccount(
            WindscribeAccount(id = "u1", username = "tester", sessionAuthHash = "hash123", sessionValid = true),
            makeActive = true,
        )
        val kp = WindscribeApiClient.generateWireGuardKeyPair()
        WindscribeRuntime.saveWgCredentials(
            "u1",
            WindscribeWireGuardCredentials(kp.privateKeyBase64, kp.publicKeyBase64, kp.publicKeyBase64, listOf("100.64.0.0/10")),
        )
        val planned = planner.plan(profile)
        assertIs<DesktopPlanner.Plan.Xray>(planned)
        assertTrue(planned.configJson.contains("198.51.100.22:443"))

        // NrgLink roundtrip
        val nrg = NrgLink.build(profile.name, profile.source)!!
        val parsedBack = NrgLink.parse(nrg)!!
        assertTrue(parsedBack.source is ProfileSource.Windscribe)
    }
}
