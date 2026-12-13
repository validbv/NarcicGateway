package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.proton.JvmProtonActions
import dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers
import dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ProtonApiAndRelayTest {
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
    fun `parses proton wireguard conf and builds Xray WireGuard config`() {
        val conf = """
            [Interface]
            PrivateKey = aGVsY29tZXRveHJheWNvcmV3aXJlZ3VhcmRzZWNyZXQ=
            Address = 10.2.0.2/32
            DNS = 10.2.0.1

            [Peer]
            # NL-FREE#12
            PublicKey = bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=
            AllowedIPs = 0.0.0.0/0
            Endpoint = 185.159.157.10:51820
        """.trimIndent()

        val parsed = ProtonBuiltInServers.parseWireGuardConf(conf)
        assertNotNull(parsed)
        assertEquals("NL-FREE#12", parsed!!.logicalName)
        assertEquals("NL", parsed.countryCode)
        assertEquals("185.159.157.10", parsed.entryIp)
        assertEquals(51820, parsed.wgPort)

        val xrayJson = ProtonRuntime.buildWireGuardXrayJson(
            proton = parsed,
            endpointHost = "127.0.0.1",
            endpointPort = 54321,
            forSpeedtest = true,
        )
        assertTrue(xrayJson.contains("127.0.0.1:54321"))
        val outbounds = Json.parseToJsonElement(xrayJson).jsonObject["outbounds"]!!.jsonArray
        assertTrue(outbounds.any { it.jsonObject["protocol"]?.jsonPrimitive?.content == "wireguard" })
    }

    @Test
    fun `generates Proton Ed25519 X25519 twin keys picks free logicals and upserts repository`() {
        val store = MemoryKvStore()
        ProtonRuntime.install(store)
        val repo = ConfigRepository(store)
        val actions = JvmProtonActions(repo) { null }

        val seed = ByteArray(32) { (it + 1).toByte() }
        val kp1 = actions.generateProtonKeyPair(seed)
        val kp2 = actions.generateProtonKeyPair(seed)
        assertEquals(32, kp1.ed25519Public.size)
        assertEquals(32, kp1.x25519Private.size)
        assertTrue(kp1.ed25519Public.contentEquals(kp2.ed25519Public))
        assertTrue(kp1.x25519Private.contentEquals(kp2.x25519Private))
        // X25519 clamping invariants
        assertEquals(0, kp1.x25519Private[0].toInt() and 0x07)
        assertEquals(0, kp1.x25519Private[31].toInt() and 0x80)
        assertTrue((kp1.x25519Private[31].toInt() and 0x40) != 0)

        val logicals = Json.parseToJsonElement(
            """
            [
              {"Name":"NL-FREE#1","ExitCountry":"NL","Tier":0,"Features":0,"Status":1,"Score":1.0,"Load":10,"Servers":[{"EntryIP":"198.51.100.1","EntryIPv6":"2001:db8::1","X25519PublicKey":"pk1","Label":"0","Status":1}]},
              {"Name":"NL-TOR#1","ExitCountry":"NL","Tier":0,"Features":2,"Status":1,"Score":0.5,"Load":5,"Servers":[{"EntryIP":"198.51.100.2","X25519PublicKey":"pk2","Label":"0","Status":1}]},
              {"Name":"CH-PLUS#1","ExitCountry":"CH","Tier":2,"Features":0,"Status":1,"Score":0.2,"Load":5,"Servers":[{"EntryIP":"198.51.100.3","X25519PublicKey":"pk3","Label":"0","Status":1}]},
              {"Name":"JP-FREE#1","ExitCountry":"JP","Tier":0,"Features":0,"Status":1,"Score":2.0,"Load":20,"Servers":[{"EntryIP":"198.51.100.4","X25519PublicKey":"pk4","Label":"1","Status":1}]}
            ]
            """.trimIndent(),
        ).jsonArray

        val picked = actions.pickFreeServers(
            logicals = logicals,
            maxTier = 0,
            have = setOf("198.51.100.4"),
            max = 10,
            random = Random(42),
        )
        assertEquals(1, picked.size)
        assertEquals("NL-FREE#1", picked.single().name)
        assertEquals("2001:db8::1", picked.single().ipv6)

        val conf = """
            [Interface]
            PrivateKey = aGVsY29tZXRveHJheWNvcmV3aXJlZ3VhcmRzZWNyZXQ=
            [Peer]
            # US-FREE#5
            PublicKey = bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=
            Endpoint = 198.51.100.77:51820
        """.trimIndent()
        val imported = actions.importWireGuardConf(conf).getOrThrow()
        assertEquals("US-FREE#5", imported.logicalName)
        assertTrue(repo.profiles.value.any { it.isProton && it.address == "198.51.100.77" })

        actions.signOut()
        assertFalse(repo.profiles.value.any { it.isProton })
    }
}
