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
    fun `carrier chain is off and MASQUE H2 by default`() {
        val settings = CarrierChainSettings().normalized()
        assertFalse(settings.enabled)
        assertTrue(settings.isMasque)
        assertEquals(WarpProfile.RECIPE_MASQUE_H2, settings.recipe())
    }

    @Test
    fun `every MASQUE method maps to its Cloudflare WARP recipe`() {
        fun recipe(method: String) = CarrierChainSettings(
            enabled = true,
            carrier = CarrierChainSettings.CARRIER_MASQUE,
            masqueMethod = method,
        ).toWarpProfile().linkRecipe

        assertEquals(WarpProfile.RECIPE_MASQUE_H2, recipe(CarrierChainSettings.MASQUE_H2))
        assertEquals(WarpProfile.RECIPE_MASQUE_H3, recipe(CarrierChainSettings.MASQUE_H3))
        assertEquals(WarpProfile.RECIPE_MASQUE_H3_OVER_H2, recipe(CarrierChainSettings.MASQUE_H3_OVER_H2))
        assertEquals(WarpProfile.RECIPE_MASQUE_H2_SPLIT, recipe(CarrierChainSettings.MASQUE_H2_SPLIT))
        assertEquals(WarpProfile.RECIPE_MASQUE_H2_SAVED, recipe(CarrierChainSettings.MASQUE_H2_SAVED))
    }

    @Test
    fun `every WARP method maps to its Cloudflare recipe`() {
        fun recipe(method: String) = CarrierChainSettings(
            enabled = true,
            carrier = CarrierChainSettings.CARRIER_WARP,
            warpMethod = method,
        ).toWarpProfile().linkRecipe

        assertEquals(WarpProfile.RECIPE_WARP_ANY, recipe(CarrierChainSettings.WARP_DUAL))
        assertEquals(WarpProfile.RECIPE_WARP_V6, recipe(CarrierChainSettings.WARP_IPV6))
        assertEquals(WarpProfile.RECIPE_WOW_ANY, recipe(CarrierChainSettings.WARP_IN_WARP))
        assertEquals(WarpProfile.RECIPE_WOW_V6, recipe(CarrierChainSettings.WARP_IN_WARP_V6))
    }

    @Test
    fun `chain carrier profile owns its settings and never nests Psiphon`() {
        val profile = CarrierChainSettings(
            enabled = true,
            carrier = CarrierChainSettings.CARRIER_MASQUE,
            masqueMethod = CarrierChainSettings.MASQUE_H3,
            scan = WarpProfile.SCAN_TURBO,
            ipVersion = "v6",
            optimized = false,
        ).toWarpProfile()

        assertTrue(profile.carrierOnly)
        assertEquals(WarpProfile.EXIT_WARP, profile.exitMode)
        assertFalse(profile.isChainExit)
        assertEquals(WarpProfile.RECIPE_MASQUE_H3, profile.linkRecipe)
        assertEquals(WarpProfile.SCAN_TURBO, profile.scanMode)
        assertEquals("v6", profile.masqueIpVersion)
        assertFalse(profile.optimizedMode)
    }

    @Test
    fun `WireGuard carriers keep the MASQUE IP setting out of the recipe profile`() {
        val profile = CarrierChainSettings(
            enabled = true,
            carrier = CarrierChainSettings.CARRIER_WARP,
            ipVersion = "v6",
        ).toWarpProfile()

        assertEquals(WarpProfile.MASQUE_IP_AUTO, profile.masqueIpVersion)
    }

    @Test
    fun `unknown values fall back instead of leaking into the start json`() {
        val clean = CarrierChainSettings(
            enabled = true,
            carrier = "carrier-x",
            masqueMethod = "nope",
            warpMethod = "nope",
            scan = "unknown",
            ipVersion = "unknown",
            masqueSni = "not a host name",
        ).normalized()

        assertEquals(CarrierChainSettings.CARRIER_MASQUE, clean.carrier)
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
            carrier = CarrierChainSettings.CARRIER_WARP,
            warpMethod = CarrierChainSettings.WARP_IN_WARP_V6,
            scan = WarpProfile.SCAN_IRONCLAD,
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
