package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.argo.ArgoBuiltInServers
import dev.valid7996.narcicgeteway.domain.argo.ArgoProfile
import dev.valid7996.narcicgeteway.domain.argo.ArgoProtocol
import dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime
import dev.valid7996.narcicgeteway.domain.argo.ArgoSessionInfo
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArgoProtocolAndPoolTest {
    private class MemKvStore : KeyValueStore {
        private val s = mutableMapOf<String, String>()
        private val i = mutableMapOf<String, Int>()
        private val b = mutableMapOf<String, Boolean>()
        override fun getString(key: String): String? = s[key]
        override fun putString(key: String, value: String?) {
            if (value == null) s.remove(key) else s[key] = value
        }
        override fun getInt(key: String, default: Int): Int = i[key] ?: default
        override fun putInt(key: String, value: Int) { i[key] = value }
        override fun getBoolean(key: String, default: Boolean): Boolean = b[key] ?: default
        override fun putBoolean(key: String, value: Boolean) { b[key] = value }
        override fun remove(key: String) { s.remove(key); i.remove(key); b.remove(key) }
    }

    private val json = Json { ignoreUnknownKeys = true }

    @BeforeTest
    @AfterTest
    fun resetArgoRuntime() {
        ArgoRuntime.install(MemKvStore())
    }

    @Test
    fun `bundled snapshot loads all 295 endpoints and 46 falcon origins`() {
        val snap = ArgoBuiltInServers.bundledSnapshot
        assertEquals(295, snap.profiles.size)
        assertEquals(61, snap.profiles.count { it.kind == ArgoProfile.KIND_BRIDGE })
        assertEquals(112, snap.profiles.count { it.kind == ArgoProfile.KIND_PUBLIC })
        assertEquals(122, snap.profiles.count { it.kind == ArgoProfile.KIND_FALCON })
        assertEquals(46, snap.falconOrigins.size)
        assertTrue(snap.profiles.all { ArgoBuiltInServers.looksLikeHost(it.host) })
        assertTrue(snap.falconOrigins.all { it.ip.isNotBlank() && it.cc.isNotBlank() })

        val vpnProfiles = ArgoBuiltInServers.buildVpnProfiles()
        val uniqueCount = snap.profiles.map { it.endpointId }.distinct().size
        assertTrue(uniqueCount >= 294)
        assertEquals(uniqueCount, vpnProfiles.size)
        assertTrue(vpnProfiles.all { it.isArgo && it.subscriptionId == ConfigRepository.DEFAULT_SUB_ARGO })
    }

    @Test
    fun `default sources include official endpoints github and telegram channels`() {
        val sources = ArgoBuiltInServers.defaultSources()
        assertEquals(14, sources.size)
        assertTrue(sources.any { it.id == "argo:config" && it.type == "argo:config" })
        assertTrue(sources.any { it.id == "argo:falcon" && it.type == "argo:falcon" })
        assertTrue(sources.any { it.id == "gh:bannedbook-ssvpn" && it.type == "url" })
        assertEquals(11, sources.count { it.type == "telegram" })
    }

    @Test
    fun `extractors parse bridge blocks and filter non falcon hosts`() {
        val sample = """
            --- BEGIN ARGO VPN BRIDGE BLOCK ---
            eJxLTEpOSU0sSU0sSU1Kzs9JTMpJzM9LSc3Nyc3LT05JTSxJTSxJTQIA0ZAOcg==
            --- END ARGO VPN BRIDGE BLOCK ---
            t.me
            google.com
            cloudflare.com
            https://my-falcon.example.org/path
            plain-falcon.example.net
        """.trimIndent()

        val bridges = ArgoBuiltInServers.extractBridgeRawBlocks(sample)
        assertEquals(1, bridges.size)
        assertTrue(ArgoBuiltInServers.isArgoBridgeText(sample))

        val falcons = ArgoBuiltInServers.extractFalconHosts(sample, allowUrls = true)
        assertEquals(listOf("my-falcon.example.org", "plain-falcon.example.net"), falcons)
    }

    @Test
    fun `authRequest and sessionHeader produce valid RSA OAEP gzipped envelopes`() {
        assertEquals(32, ArgoProtocol.MAC_KEY.size)
        val req = ArgoProtocol.authRequest(protocol = "B", clockOffsetSec = 15L, nowMs = 1_700_000_000_000L)
        assertEquals(32, req.key.size)
        assertEquals(12, req.iv.size)
        assertEquals(32, req.aad.size)

        val rawGzip = ArgoProtocol.b64Decode(req.header)
        val gunzipped = GZIPInputStream(ByteArrayInputStream(rawGzip)).use { it.readBytes() }
        // 256-byte RSA-2048 ciphertext + 1..32 random padding bytes
        assertTrue(gunzipped.size in 257..288, "Expected 257..288 bytes, got ${gunzipped.size}")

        val keepaliveHeader = ArgoProtocol.sessionHeader(
            kind = "keepalive",
            session = ArgoSessionInfo(uuid = "u1", token = "t1", wsPath = "/ws"),
            nowMs = 1_700_000_010_000L,
        )
        val kaGunzip = GZIPInputStream(ByteArrayInputStream(ArgoProtocol.b64Decode(keepaliveHeader))).use { it.readBytes() }
        assertTrue(kaGunzip.size in 257..288)
    }

    @Test
    fun `decodeSnowcfg publicServersOf decodeBridgeBlock and decodeFalconServers work cleanly`() {
        val snowJson = buildJsonObject {
            put(
                "parameters",
                buildJsonObject {
                    put("servers_global_1", """{"server":"ssam.lybsijm.com","port":"443","profile":"global"}""")
                    put("servers_ir_2", """{"server":"ir1.example.org","port":"8443","profile":"ir"}""")
                },
            )
        }.toString()
        val deflated = ArgoProtocol.zlibCompress(snowJson.toByteArray(Charsets.UTF_8))
        val inverted = ByteArray(deflated.size) { idx -> (deflated[idx].toInt().inv() and 0xFF).toByte() }
        val payloadB64 = Base64.getEncoder().encodeToString(inverted)
        val envelope = "v1.snowcfg.42.1700000000.$payloadB64.AAAA"
        val decodedSnow = ArgoProtocol.decodeSnowcfg(envelope)
        assertFalse(decodedSnow.sigOk)
        assertEquals(42L, decodedSnow.serial)
        val servers = ArgoProtocol.publicServersOf(decodedSnow.params)
        assertEquals(2, servers.size)
        assertEquals("ssam.lybsijm.com", servers[0].host)
        assertEquals(8443, servers[1].port)
        assertEquals("ir", servers[1].profileScope)

        val innerBridge = """{"server":"br1.example.com","port":"443","protocol":"B","headers":{"X-Argo":"yes"}}"""
        val innerB64 = Base64.getEncoder().encodeToString(innerBridge.toByteArray(Charsets.UTF_8))
        val bridgeOuter = """{"version":1,"payload":"$innerB64","signature":"AAAA"}"""
        val bridgeCompressed = Base64.getEncoder().encodeToString(
            ArgoProtocol.zlibCompress(bridgeOuter.toByteArray(Charsets.UTF_8)),
        )
        val wrappedBridge = "---+ BEGIN ARGO VPN BRIDGE BLOCK +---\n$bridgeCompressed\n---+ END ARGO VPN BRIDGE BLOCK +---"
        val bridge = ArgoProtocol.decodeBridgeBlock(wrappedBridge)
        assertEquals("br1.example.com", bridge.host)
        assertEquals(443, bridge.port)
        assertEquals("B", bridge.protocol)
        assertEquals("yes", bridge.headers["X-Argo"])
        assertFalse(bridge.sigOk)

        val falconsRaw = """[{"serverIp":"1.2.3.4","countryCode":"de","serverLoad":0.25}]"""
        val falconsB64 = Base64.getEncoder().encodeToString(
            ArgoProtocol.zlibCompress(falconsRaw.toByteArray(Charsets.UTF_8)),
        )
        val origins = ArgoProtocol.decodeFalconServers(falconsB64)
        assertEquals(1, origins.size)
        assertEquals("1.2.3.4", origins[0].ip)
        assertEquals("DE", origins[0].cc)
    }

    @Test
    fun `buildXrayConfigJson generates ws with custom headers and grpc for protocol B`() {
        val profile = ArgoProfile(
            host = "ssam.lybsijm.com",
            port = 443,
            kind = ArgoProfile.KIND_PUBLIC,
            protocol = "A",
            headers = mapOf("X-Edge" to "1"),
        )
        val wsSession = ArgoSessionInfo(
            uuid = "11111111-1111-1111-1111-111111111111",
            token = "tok-ws",
            wsPath = "/argo-ws",
            headers = mapOf("X-Session" to "abc"),
        )
        val wsJson = ArgoRuntime.buildXrayConfigJson(profile, session = wsSession, connectIp = "104.21.1.2")
        val wsObj = json.parseToJsonElement(wsJson).jsonObject["outbounds"]!!.jsonArray[0].jsonObject
        val streamWs = wsObj["streamSettings"]!!.jsonObject
        assertEquals("ws", streamWs["network"]!!.jsonPrimitive.content)
        val wsSettings = streamWs["wsSettings"]!!.jsonObject
        assertEquals("/argo-ws", wsSettings["path"]!!.jsonPrimitive.content)
        val headers = wsSettings["headers"]!!.jsonObject
        assertEquals("ssam.lybsijm.com", headers["Host"]!!.jsonPrimitive.content)
        assertEquals("1", headers["X-Edge"]!!.jsonPrimitive.content)
        assertEquals("abc", headers["X-Session"]!!.jsonPrimitive.content)

        val grpcProfile = profile.copy(protocol = "B")
        val grpcSession = ArgoSessionInfo(
            uuid = "22222222-2222-2222-2222-222222222222",
            token = "tok-grpc",
            grpcServiceName = "argo.Tunnel",
        )
        val grpcJson = ArgoRuntime.buildXrayConfigJson(grpcProfile, session = grpcSession)
        val grpcObj = json.parseToJsonElement(grpcJson).jsonObject["outbounds"]!!.jsonArray[0].jsonObject
        val streamGrpc = grpcObj["streamSettings"]!!.jsonObject
        assertEquals("grpc", streamGrpc["network"]!!.jsonPrimitive.content)
        assertEquals("argo.Tunnel", streamGrpc["grpcSettings"]!!.jsonObject["serviceName"]!!.jsonPrimitive.content)
    }

    @Test
    fun `ConfigRepository seeds bundled outline and argo and respects delete tombstone`() {
        val repo = ConfigRepository(MemKvStore())
        val expectedArgo = ArgoBuiltInServers.bundledSnapshot.profiles.map { it.endpointId }.distinct().size
        val outlineAdded = repo.ensureBuiltInOutlineServers()
        val argoAdded = repo.ensureBuiltInArgoServers()
        assertTrue(outlineAdded > 0)
        assertEquals(expectedArgo, argoAdded)
        assertEquals(expectedArgo, repo.profiles.value.count { it.isArgo })

        // Idempotent second call adds 0
        assertEquals(0, repo.ensureBuiltInArgoServers())

        // Removing an argo profile adds a tombstone so re-seeding does not resurrect it
        val removed = repo.profiles.value.first { it.isArgo }
        repo.remove(removed.id)
        assertEquals(expectedArgo - 1, repo.profiles.value.count { it.isArgo })
        assertEquals(0, repo.ensureBuiltInArgoServers())
        assertEquals(expectedArgo - 1, repo.profiles.value.count { it.isArgo })
    }
}
