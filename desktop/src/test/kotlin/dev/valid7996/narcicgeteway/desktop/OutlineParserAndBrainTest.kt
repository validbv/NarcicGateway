package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.Protocol
import dev.valid7996.narcicgeteway.domain.outline.OutlineBuiltInServers
import dev.valid7996.narcicgeteway.domain.outline.OutlineCarrierMode
import dev.valid7996.narcicgeteway.domain.outline.OutlineParser
import dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime
import dev.valid7996.narcicgeteway.domain.outline.OutlineSources
import dev.valid7996.narcicgeteway.domain.outline.OutlineWarpCarrierConfig
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class OutlineParserAndBrainTest {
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
    fun `parses SIP002 legacy base64 plain userinfo and rejects private IPs or plugins`() {
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString("chacha20-ietf-poly1305:secret123".toByteArray())
        val sip002 = OutlineParser.parse(
            "ss://$b64@198.51.100.10:8388?outline=1&prefix=%16%03%01#DE%20Frankfurt",
            sourceId = OutlineSources.USER_SOURCE,
            now = 1_000L,
        )
        assertNotNull(sip002)
        assertEquals("198.51.100.10", sip002!!.profile.host)
        assertEquals(8388, sip002.profile.port)
        assertEquals("chacha20-ietf-poly1305", sip002.profile.method)
        assertTrue(sip002.profile.prefix)
        assertTrue(sip002.profile.userAdded)

        val fullB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("aes-256-gcm:pw123@203.0.113.5:443".toByteArray())
        val legacy = OutlineParser.parse("ss://$fullB64#NL%20Node", OutlineSources.SHADOWMERE, 1_000L)
        assertNotNull(legacy)
        assertEquals("aes-256-gcm", legacy!!.profile.method)
        assertEquals("203.0.113.5", legacy.profile.host)

        val plain = OutlineParser.parse("ss://aes-128-gcm:pass@example.org:9000#Plain", OutlineSources.USER_SOURCE, 1_000L)
        assertNotNull(plain)
        assertEquals("example.org", plain!!.profile.host)

        assertNull(OutlineParser.parse("ss://$b64@127.0.0.1:8388#Local", OutlineSources.SHADOWMERE, 1_000L))
        assertNull(OutlineParser.parse("ss://$b64@192.168.1.5:8388#Lan", OutlineSources.SHADOWMERE, 1_000L))
        assertNull(OutlineParser.parse("ss://$b64@198.51.100.10:8388?plugin=obfs-local#Plugin", OutlineSources.SHADOWMERE, 1_000L))
    }

    @Test
    fun `parses ssconf URLs Shadowmere page JSON and SIP008 arrays`() {
        val (url, label) = OutlineParser.ssconfUrl("ssconf://keys.example.org/outline/config.json#Work%20Key")!!
        assertEquals("https://keys.example.org/outline/config.json", url)
        assertEquals("Work Key", label)

        val ssconfServer = OutlineParser.parseSsconfBody(
            """{"server":"198.51.100.20","server_port":443,"method":"chacha20-ietf-poly1305","password":"abc"}""",
            keyUrl = url,
            now = 2_000L,
            name = label,
        )
        assertNotNull(ssconfServer)
        assertEquals("Work Key", ssconfServer!!.profile.name)
        assertEquals(url, ssconfServer.profile.ssconf)
        assertTrue(ssconfServer.profile.userAdded)

        val cred = Base64.getUrlEncoder().withoutPadding().encodeToString("chacha20-ietf-poly1305:xyz".toByteArray())
        val shadowmereJson = """
            {
              "count": 2,
              "total_pages": 1,
              "results": [
                {"is_active": true, "url": "ss://$cred@198.51.100.30:8388", "location": "Amsterdam, NH, NL", "location_country_code": "NL", "last_checked": "2026-10-25T10:00:00Z", "times_checked": 10, "times_check_succeeded": 9},
                {"is_active": false, "url": "ss://$cred@198.51.100.31:8388", "location": "Dead", "location_country_code": "US"}
              ]
            }
        """.trimIndent()
        val page = OutlineParser.parseShadowmerePage(shadowmereJson, OutlineSources.SHADOWMERE, 3_000L)
        assertNotNull(page)
        assertEquals(1, page!!.batch.servers.size)
        assertEquals("NL", page.batch.servers.single().profile.countryCode)
        assertEquals(90, page.batch.servers.single().profile.uptime)

        val sip008 = OutlineParser.parseSip008(
            """[{"server":"198.51.100.40","server_port":8388,"method":"aes-256-gcm","password":"p","remarks":"Frankfurt"}]""",
            sourceId = "openray",
            now = 3_000L,
        )
        assertNotNull(sip008)
        assertEquals(1, sip008!!.servers.size)
    }

    @Test
    fun `default seed merges with tombstones favorites and WARP carrier Xray build`() {
        val store = MemoryKvStore()
        OutlineRuntime.install(store)
        val defaults = OutlineBuiltInServers.defaultProfiles(addedAt = 1_000L)
        assertTrue("Expected bundled Shadowmere snapshot to have >= 180 servers", defaults.size >= 180)

        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString("chacha20-ietf-poly1305:k1".toByteArray())
        val s1 = OutlineParser.parse("ss://$b64@198.51.100.50:8388#UserKey", OutlineSources.USER_SOURCE, 1_000L)!!
        val s2 = OutlineParser.parse("ss://$b64@198.51.100.51:8388#Tombstoned", OutlineSources.SHADOWMERE, 1_000L)!!
        val userProfile = OutlineBuiltInServers.toProfile(s1, addedAt = 1_000L)

        val merged = OutlineBuiltInServers.mergeProfiles(
            existingAll = listOf(userProfile),
            incoming = listOf(s2),
            tombstones = mapOf(OutlineBuiltInServers.profileIdFor(s2.serverId) to 900L),
            favorites = setOf(userProfile.id),
            now = 2_000L,
        )
        assertEquals(1, merged.size)
        assertEquals(userProfile.id, merged.single().id)

        // Direct mode vs WARP carrier chain mode
        OutlineRuntime.updateSettings {
            it.copy(
                carrierMode = OutlineCarrierMode.DIRECT_ONLY,
                cachedCarrier = OutlineWarpCarrierConfig(
                    protocol = Protocol.WIREGUARD.name,
                    address = "162.159.192.1",
                    port = 2408,
                    publicKey = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=",
                    privateKey = "aGVsY29tZXRveHJheWNvcmV3aXJlZ3VhcmRzZWNyZXQ=",
                ),
            )
        }
        val directJson = OutlineRuntime.buildXrayConfigJson(s1.profile, forSpeedtest = true, forceCarrier = false)
        val directOutbounds = Json.parseToJsonElement(directJson).jsonObject["outbounds"]!!.jsonArray
        assertTrue(directOutbounds.any { it.jsonObject["protocol"]?.jsonPrimitive?.content == "shadowsocks" })
        assertFalse(directJson.contains("dialerProxy"))

        val warpChainJson = OutlineRuntime.buildXrayConfigJson(s1.profile, forSpeedtest = true, forceCarrier = true)
        assertTrue(warpChainJson.contains("dialerProxy"))
        assertTrue(warpChainJson.contains("wireguard"))

        val repo = ConfigRepository(store)
        assertTrue(repo.ensureBuiltInOutlineServers() >= 180)
        assertTrue(repo.profiles.value.any { it.isOutline })
    }
}
