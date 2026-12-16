package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarrierChainTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun outbounds(config: String): List<JsonObject> =
        Json.parseToJsonElement(config).jsonObject["outbounds"]!!.jsonArray.map { it.jsonObject }

    private fun byTag(config: String): Map<String, JsonObject> =
        outbounds(config).associateBy { it["tag"]!!.jsonPrimitive.content }

    private fun dialerOf(outbound: JsonObject?): String? =
        outbound?.get("streamSettings")?.jsonObject?.get("sockopt")?.jsonObject
            ?.get("dialerProxy")?.jsonPrimitive?.content

    @Test
    fun `carrier chain is off and Aether by default`() {
        val settings = CarrierChainSettings().normalized()
        assertFalse(settings.enabled)
        assertEquals(CarrierChainSettings.CARRIER_AETHER, settings.carrier)
        assertTrue(settings.isAether)
        assertEquals("", settings.carrierProfileId)
    }

    @Test
    fun `legacy WARP values migrate to Aether and keep the saved profile id`() {
        val old = CarrierChainSettings(
            enabled = true,
            carrier = CarrierChainSettings.CARRIER_MASQUE,
            carrierProfileId = " profile-1 ",
        ).normalized()

        assertEquals(CarrierChainSettings.CARRIER_AETHER, old.carrier)
        assertEquals("profile-1", old.carrierProfileId)
        assertTrue(old.isAether)
    }

    @Test
    fun `Firefox is a first-class chain carrier`() {
        val firefox = CarrierChainSettings(
            enabled = true,
            carrier = CarrierChainSettings.CARRIER_FIREFOX,
            carrierProfileId = "firefox-1",
        ).normalized()

        assertTrue(firefox.isFirefox)
        assertFalse(firefox.isAether)
        assertEquals("firefox-1", firefox.carrierProfileId)
    }

    @Test
    fun `unknown values fall back instead of leaking into the start json`() {
        val clean = CarrierChainSettings(
            enabled = true,
            carrier = "carrier-x",
            carrierProfileId = "  ",
            masqueMethod = "nope",
            warpMethod = "nope",
            scan = "unknown",
            ipVersion = "unknown",
            masqueSni = "not a host name",
        ).normalized()

        assertEquals(CarrierChainSettings.CARRIER_AETHER, clean.carrier)
        assertEquals("", clean.carrierProfileId)
        assertEquals(CarrierChainSettings.MASQUE_H2, clean.masqueMethod)
        assertEquals(CarrierChainSettings.WARP_DUAL, clean.warpMethod)
        assertEquals(WarpProfile.SCAN_BALANCED, clean.scan)
        assertEquals(WarpProfile.MASQUE_IP_AUTO, clean.ipVersion)
        assertEquals(WarpProfile.DEFAULT_MASQUE_SNI, clean.masqueSni)
    }

    @Test
    fun `the chain settings survive persistence`() {
        val original = CarrierChainSettings(
            enabled = true,
            carrier = CarrierChainSettings.CARRIER_FIREFOX,
            carrierProfileId = "firefox-9",
        )
        val decoded = json.decodeFromString(
            CarrierChainSettings.serializer(),
            json.encodeToString(CarrierChainSettings.serializer(), original),
        )
        assertEquals(original, decoded)
    }

    @Test
    fun `a Windscribe junk hop keeps its noises and dials the carrier`() {
        val windscribe = """
            {"outbounds":[
              {"tag":"proxy","protocol":"wireguard","settings":{},
               "streamSettings":{"sockopt":{"dialerProxy":"wg-junk"}}},
              {"tag":"wg-junk","protocol":"freedom","settings":{}},
              {"tag":"direct","protocol":"freedom"},
              {"tag":"block","protocol":"blackhole"}
            ]}
        """.trimIndent()

        val patched = byTag(XrayJsonBuilder.withCarrierProxy(windscribe, 10950))
        assertEquals("wg-junk", dialerOf(patched.getValue("proxy")))
        assertEquals(XrayJsonBuilder.CHAIN_OUT_TAG, dialerOf(patched.getValue("wg-junk")))

        val chainOut = patched.getValue(XrayJsonBuilder.CHAIN_OUT_TAG)
        val server = chainOut["settings"]!!.jsonObject["servers"]!!.jsonArray[0].jsonObject
        assertEquals(10950, server["port"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `a Windscribe config without junk dials the carrier directly`() {
        val windscribe = """
            {"outbounds":[
              {"tag":"proxy","protocol":"wireguard","settings":{}},
              {"tag":"direct","protocol":"freedom"}
            ]}
        """.trimIndent()

        val patched = byTag(XrayJsonBuilder.withCarrierProxy(windscribe, 10951))
        assertEquals(XrayJsonBuilder.CHAIN_OUT_TAG, dialerOf(patched.getValue("proxy")))
        assertNull(dialerOf(patched.getValue("direct")))
    }

    @Test
    fun `the carrier caps a nested WireGuard MTU to the WARP packet budget`() {
        val windscribe = """
            {"outbounds":[
              {"tag":"proxy","protocol":"wireguard","settings":{"mtu":1280}},
              {"tag":"direct","protocol":"freedom"}
            ]}
        """.trimIndent()

        val proxy = byTag(XrayJsonBuilder.withCarrierProxy(windscribe, 10950)).getValue("proxy")
        val mtu = proxy["settings"]!!.jsonObject["mtu"]!!.jsonPrimitive.content.toInt()
        assertEquals(XrayJsonBuilder.CARRIER_INNER_WG_MTU, mtu)
        assertEquals(1200, mtu)
    }

    @Test
    fun `a smaller WireGuard MTU survives the carrier patch`() {
        val windscribe = """
            {"outbounds":[
              {"tag":"proxy","protocol":"wireguard","settings":{"mtu":1100}},
              {"tag":"direct","protocol":"freedom"}
            ]}
        """.trimIndent()

        val proxy = byTag(XrayJsonBuilder.withCarrierProxy(windscribe, 10950)).getValue("proxy")
        assertEquals(1100, proxy["settings"]!!.jsonObject["mtu"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `a junk hop still leaves the WireGuard MTU capped`() {
        val windscribe = """
            {"outbounds":[
              {"tag":"proxy","protocol":"wireguard","settings":{"mtu":1420},
               "streamSettings":{"sockopt":{"dialerProxy":"wg-junk"}}},
              {"tag":"wg-junk","protocol":"freedom","settings":{}},
              {"tag":"direct","protocol":"freedom"}
            ]}
        """.trimIndent()

        val out = byTag(XrayJsonBuilder.withCarrierProxy(windscribe, 10950))
        assertEquals(
            XrayJsonBuilder.CARRIER_INNER_WG_MTU,
            out.getValue("proxy")["settings"]!!.jsonObject["mtu"]!!.jsonPrimitive.content.toInt(),
        )
        assertEquals(XrayJsonBuilder.CHAIN_OUT_TAG, dialerOf(out.getValue("wg-junk")))
    }
}
