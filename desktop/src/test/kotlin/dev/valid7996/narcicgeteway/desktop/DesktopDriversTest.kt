package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.desktop.engines.SingBoxDriver
import dev.valid7996.narcicgeteway.desktop.engines.XrayDriver
import dev.valid7996.narcicgeteway.desktop.probe.DesktopProbeEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DesktopDriversTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `xray driver prepares socks, http, and api inbounds without ObservatoryService unless observatory exists`() {
        val raw = """
            {
              "dns": { "servers": ["https://cloudflare-dns.com/dns-query", "223.5.5.5"] },
              "outbounds": [
                { "tag": "proxy", "protocol": "vless", "settings": { "vnext": [{ "address": "example.com", "port": 443 }] } }
              ]
            }
        """.trimIndent()
        val driver = XrayDriver()
        val prepared = driver.prepareConfig(raw, preferredSocksPort = 0, preferredHttpPort = 0, allowLan = false)
        val root = json.parseToJsonElement(prepared.configJson).jsonObject

        val inbounds = root["inbounds"] as JsonArray
        val tags = inbounds.map { ((it as JsonObject)["tag"] as JsonPrimitive).contentOrNull }
        assertTrue("socks-in" in tags, "missing socks-in: $tags")
        assertTrue("http-in" in tags, "missing http-in: $tags")
        assertTrue("api" in tags, "missing api: $tags")
        assertNotNull(root["stats"])

        val services = (root["api"] as JsonObject)["services"]!!.jsonArray.map { it.jsonPrimitive.contentOrNull }
        assertTrue("StatsService" in services)
        assertFalse("ObservatoryService" in services, "ObservatoryService causes 'not all dependencies are resolved' without observatory block")

        val dnsServers = (root["dns"] as JsonObject)["servers"]!!.jsonArray.map { (it as? JsonPrimitive)?.contentOrNull }
        assertTrue("tcp://8.8.8.8" in dnsServers, "should migrate CF DoH to reliable tcp://8.8.8.8")
        assertFalse("https://cloudflare-dns.com/dns-query" in dnsServers)
    }

    @Test
    fun `xray driver includes ObservatoryService when observatory block is present`() {
        val raw = """
            {
              "observatory": { "subjectSelector": ["proxy"] },
              "outbounds": [
                { "tag": "proxy", "protocol": "vless", "settings": { "vnext": [{ "address": "example.com", "port": 443 }] } }
              ]
            }
        """.trimIndent()
        val prepared = XrayDriver().prepareConfig(raw, preferredSocksPort = 0, preferredHttpPort = 0)
        val root = json.parseToJsonElement(prepared.configJson).jsonObject
        val services = (root["api"] as JsonObject)["services"]!!.jsonArray.map { it.jsonPrimitive.contentOrNull }
        assertTrue("StatsService" in services)
        assertTrue("ObservatoryService" in services)
    }

    @Test
    fun `xray driver parses statsquery json totals accurately`() {
        val sample = """
            {
              "stat": [
                { "name": "inbound>>>socks-in>>>traffic>>>downlink", "value": 1200 },
                { "name": "inbound>>>http-in>>>traffic>>>downlink", "value": 800 },
                { "name": "inbound>>>socks-in>>>traffic>>>uplink", "value": 300 },
                { "name": "inbound>>>api>>>traffic>>>downlink", "value": 99999 }
              ]
            }
        """.trimIndent()
        val totals = XrayDriver().parseStatsQueryOutput(sample)
        assertEquals(2000L to 300L, totals)
    }

    @Test
    fun `singbox driver enforces remote tcp dns, ipv4_only, mixed and http inbounds, and clash_api`() {
        val raw = """
            {
              "endpoints": [
                { "type": "openvpn-client", "tag": "ovpn-out", "server": "85.204.70.113", "server_port": 1443 }
              ]
            }
        """.trimIndent()
        val driver = SingBoxDriver()
        val prepared = driver.prepareConfig(raw, preferredSocksPort = 0, preferredHttpPort = 0, enableIpv6 = false)
        val root = json.parseToJsonElement(prepared.configJson).jsonObject

        val route = root["route"] as JsonObject
        assertEquals("dns-remote", (route["default_domain_resolver"] as JsonPrimitive).contentOrNull)
        assertEquals("ovpn-out", (route["final"] as JsonPrimitive).contentOrNull)

        val dns = root["dns"] as JsonObject
        assertEquals("ipv4_only", (dns["strategy"] as JsonPrimitive).contentOrNull)
        val servers = dns["servers"] as JsonArray
        val remote = servers.firstOrNull { ((it as JsonObject)["tag"] as JsonPrimitive).contentOrNull == "dns-remote" } as? JsonObject
        assertNotNull(remote)
        assertEquals("tcp", (remote["type"] as JsonPrimitive).contentOrNull)
        assertEquals("ovpn-out", (remote["detour"] as JsonPrimitive).contentOrNull)

        val inbounds = root["inbounds"] as JsonArray
        assertEquals(2, inbounds.size)
        val experimental = root["experimental"] as JsonObject
        assertNotNull(experimental["clash_api"])
    }

    @Test
    fun `probe engine identifies singbox vs xray and injects probe socks inbound`() {
        val sbRaw = """{ "outbounds": [ { "type": "wireguard", "tag": "wg-ep", "server": "1.2.3.4", "server_port": 51820 } ] }"""
        assertTrue(DesktopProbeEngine.isRawSingBoxConfig(sbRaw))
        val sbProbe = DesktopProbeEngine.buildProbeConfig(sbRaw, port = 19991, isSingBox = true)
        assertNotNull(sbProbe)
        val sbRoot = json.parseToJsonElement(sbProbe).jsonObject
        val inb = (sbRoot["inbounds"] as JsonArray).first() as JsonObject
        assertEquals(19991, (inb["listen_port"] as JsonPrimitive).intOrNull)

        val xrayRaw = """{ "outbounds": [ { "protocol": "trojan", "tag": "proxy" } ] }"""
        assertFalse(DesktopProbeEngine.isRawSingBoxConfig(xrayRaw))
        val xrProbe = DesktopProbeEngine.buildProbeConfig(xrayRaw, port = 19992, isSingBox = false)
        assertNotNull(xrProbe)
        val xrInb = ((json.parseToJsonElement(xrProbe).jsonObject)["inbounds"] as JsonArray).first() as JsonObject
        assertEquals(19992, (xrInb["port"] as JsonPrimitive).intOrNull)
    }
}
