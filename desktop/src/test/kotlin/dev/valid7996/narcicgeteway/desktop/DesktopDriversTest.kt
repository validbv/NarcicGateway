package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.desktop.engines.SingBoxDriver
import dev.valid7996.narcicgeteway.desktop.engines.SniSpoofDriver
import dev.valid7996.narcicgeteway.desktop.engines.XrayDriver
import dev.valid7996.narcicgeteway.desktop.probe.DesktopProbeEngine
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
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

        val xrayRaw = """{ "outbounds": [ { "protocol": "trojan", "tag": "proxy", "streamSettings": { "security": "tls", "tlsSettings": { "allowInsecure": true, "serverName": "example.com" } } } ] }"""
        assertFalse(DesktopProbeEngine.isRawSingBoxConfig(xrayRaw))
        val xrProbe = DesktopProbeEngine.buildProbeConfig(xrayRaw, port = 19992, isSingBox = false)
        assertNotNull(xrProbe)
        assertFalse("allowInsecure" in xrProbe, "Xray 26.11+ rejects removed allowInsecure field")
        val xrInb = ((json.parseToJsonElement(xrProbe).jsonObject)["inbounds"] as JsonArray).first() as JsonObject
        assertEquals(19992, (xrInb["port"] as JsonPrimitive).intOrNull)
    }

    @Test
    fun `xray and singbox prepareConfig sanitize allowInsecure and block lan multicast noise`() {
        val rawXray = """
            {
              "outbounds": [
                {
                  "tag": "proxy",
                  "protocol": "vless",
                  "streamSettings": {
                    "security": "tls",
                    "tlsSettings": { "allowInsecure": true, "serverName": "cdn.example.com" }
                  }
                }
              ]
            }
        """.trimIndent()
        val preparedXray = XrayDriver().prepareConfig(rawXray, preferredSocksPort = 0, preferredHttpPort = 0)
        assertFalse("allowInsecure" in preparedXray.configJson)
        val xrRoot = json.parseToJsonElement(preparedXray.configJson).jsonObject
        val outTags = (xrRoot["outbounds"] as JsonArray).map { ((it as JsonObject)["tag"] as JsonPrimitive).contentOrNull }
        assertTrue("block" in outTags)
        val rules = ((xrRoot["routing"] as JsonObject)["rules"] as JsonArray).map { it as JsonObject }
        assertTrue(rules.any { (it["outboundTag"] as? JsonPrimitive)?.contentOrNull == "block" })

        val rawSb = """
            {
              "outbounds": [
                { "type": "vless", "tag": "proxy", "server": "1.2.3.4", "server_port": 443 }
              ]
            }
        """.trimIndent()
        val preparedSb = SingBoxDriver().prepareConfig(rawSb, preferredSocksPort = 0, preferredHttpPort = 0)
        val sbRoot = json.parseToJsonElement(preparedSb.configJson).jsonObject
        val sbRules = ((sbRoot["route"] as JsonObject)["rules"] as JsonArray).map { it as JsonObject }
        assertTrue(sbRules.any { (it["action"] as? JsonPrimitive)?.contentOrNull == "reject" })
    }

    @Test
    fun `snispoof driver detects tls sni range and forwards loopback traffic`() {
        val host = "example.com".toByteArray(Charsets.US_ASCII)
        // Minimal valid TLS ClientHello containing SNI extension (0x0000) for "example.com"
        val sniExt = byteArrayOf(0x00, 0x00, 0x00, (5 + host.size).toByte(), 0x00, (3 + host.size).toByte(), 0x00, 0x00, host.size.toByte()) + host
        val body = ByteArray(2 + 32 + 1 + 2 + 2 + 1 + 1 + 2 + sniExt.size).apply {
            this[0] = 0x03; this[1] = 0x03 // TLS 1.2
            this[34] = 0 // sessId len = 0
            this[35] = 0x00; this[36] = 0x02 // cipher len = 2
            this[37] = 0x13; this[38] = 0x01
            this[39] = 0x01; this[40] = 0x00 // comp methods
            this[41] = ((sniExt.size ushr 8) and 0xFF).toByte()
            this[42] = (sniExt.size and 0xFF).toByte()
            System.arraycopy(sniExt, 0, this, 43, sniExt.size)
        }
        val hsLen = body.size
        val recLen = 4 + hsLen
        val hello = byteArrayOf(
            0x16, 0x03, 0x01, ((recLen ushr 8) and 0xFF).toByte(), (recLen and 0xFF).toByte(),
            0x01, ((hsLen ushr 16) and 0xFF).toByte(), ((hsLen ushr 8) and 0xFF).toByte(), (hsLen and 0xFF).toByte(),
        ) + body

        val driver = SniSpoofDriver()
        val range = driver.findSniRange(hello, hello.size)
        assertNotNull(range)
        assertEquals("example.com", hello.copyOfRange(range.first, range.last + 1).decodeToString())
        val splits = driver.computeSplitOffsets(hello, hello.size, "combined")
        assertTrue(splits.size >= 3 && splits.last() == hello.size)

        // End-to-end echo test through SniSpoofDriver
        val upstreamPort = PortAllocator.allocateTcp()
        val listenPort = PortAllocator.allocateTcp(exclude = setOf(upstreamPort))
        val server = java.net.ServerSocket(upstreamPort, 4, java.net.InetAddress.getByName("127.0.0.1"))
        val echoThread = kotlin.concurrent.thread(isDaemon = true) {
            runCatching {
                server.accept().use { s ->
                    val buf = ByteArray(1024)
                    val total = java.io.ByteArrayOutputStream()
                    while (total.size() < hello.size) {
                        val n = s.getInputStream().read(buf)
                        if (n < 0) break
                        total.write(buf, 0, n)
                    }
                    s.getOutputStream().write(total.toByteArray())
                    s.getOutputStream().flush()
                }
            }
        }
        try {
            val started = driver.startSingle(listenPort, "127.0.0.1", upstreamPort, "cdnjs.cloudflare.com", "combined")
            assertTrue(started.isSuccess)
            java.net.Socket("127.0.0.1", listenPort).use { client ->
                client.soTimeout = 3_000
                client.getOutputStream().write(hello)
                client.getOutputStream().flush()
                val received = ByteArray(hello.size)
                var read = 0
                while (read < received.size) {
                    val n = client.getInputStream().read(received, read, received.size - read)
                    if (n < 0) break
                    read += n
                }
                assertEquals(hello.size, read)
                assertTrue(hello.contentEquals(received))
            }
        } finally {
            driver.stop()
            runCatching { server.close() }
            echoThread.join(1000)
        }
    }
}
