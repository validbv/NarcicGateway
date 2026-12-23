package dev.valid7996.narcicgeteway.core.tor

import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.tor.TorEngineSettings
import dev.valid7996.narcicgeteway.domain.tor.TorExitCountry
import dev.valid7996.narcicgeteway.domain.tor.WebTunnelBridge
import dev.valid7996.narcicgeteway.domain.tor.WebTunnelBridgeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TorWebTunnelTest {
    private val sampleBridgeLine =
        "webtunnel [2001:db8:3399:c6d4:1df6:9a66:79cc:6b8b]:443 58A830DF8B86A428D50BA88565F80D3E1AEED3C0 url=https://example.org/secret-path"

    @Test
    fun `webtunnel bridge parser normalizes RFC3849 ipv6 placeholder to deterministic TEST-NET-1`() {
        val bridge = WebTunnelBridgeParser.parseLine(sampleBridgeLine)
        assertNotNull(bridge)
        assertEquals("example.org", bridge!!.label)
        assertEquals("58A830DF8B86A428D50BA88565F80D3E1AEED3C0", bridge.fingerprint)
        val torrc = bridge.torrcLine()
        assertTrue(torrc.startsWith("Bridge webtunnel 192.0.2."))
        assertFalse(torrc.contains("2001:db8:"))
    }

    @Test
    fun `torrc renders webtunnel PT and ClientHello fragment proxy`() {
        val dir = File("/tmp/nrg-tor-test")
        val bridge = WebTunnelBridgeParser.parseLine(sampleBridgeLine)!!
        val plugin = File("/native/libwebtunnel.so")
        val out = TorRcWriter.render(
            settings = TorEngineSettings(fragmentMode = TorEngineSettings.FRAGMENT_ON, dualGuards = true),
            dataDirectory = dir,
            webtunnelPlugin = plugin,
            bridges = listOf(bridge, bridge),
            fragmentProxyPort = 18123,
            listenSocksPort = LocalPorts.TOR_SOCKS,
        )
        assertTrue(out.contains("UseBridges 1"))
        assertTrue(out.contains("ClientTransportPlugin webtunnel exec ${plugin.absolutePath}"))
        assertTrue(out.contains("Socks5Proxy 127.0.0.1:18123"))
        assertTrue(out.contains("NumEntryGuards 2"))
        assertTrue(out.contains("SocksPort 127.0.0.1:${LocalPorts.TOR_SOCKS} IsolateDestAddr"))
        assertFalse(out.contains("obfs4"))
        assertFalse(out.contains("snowflake"))
    }

    @Test
    fun `upstream proxy takes precedence over fragment proxy when chained`() {
        val dir = File("/tmp/nrg-tor-test")
        val bridge = WebTunnelBridgeParser.parseLine(sampleBridgeLine)!!
        val out = TorRcWriter.render(
            settings = TorEngineSettings(),
            dataDirectory = dir,
            webtunnelPlugin = File("/native/libwebtunnel.so"),
            bridges = listOf(bridge),
            fragmentProxyPort = 18123,
            upstreamSocksPort = LocalPorts.XRAY_SOCKS,
            listenSocksPort = LocalPorts.TOR_SOCKS,
        )
        assertTrue(out.contains("Socks5Proxy 127.0.0.1:${LocalPorts.XRAY_SOCKS}"))
        assertFalse(out.contains("Socks5Proxy 127.0.0.1:18123"))
    }

    @Test
    fun `tls record splitter chunks ClientHello safely`() {
        val fakeHello = ByteArray(180) { if (it == 0) 0x16 else if (it == 1) 0x03 else it.toByte() }
        assertTrue(TlsRecordSplitter.isTlsHandshake(fakeHello))
        val pieces = TlsRecordSplitter.pieces(fakeHello, chunk = 5)
        assertEquals(36, pieces.size)
        assertEquals(180, pieces.sumOf { it.size })
    }

    @Test
    fun `webtunnel handshake status parser matches HTTP 101 Switching Protocols`() {
        assertTrue(WebTunnelHandshake.isSwitchingProtocols("HTTP/1.1 101 Switching Protocols"))
        assertFalse(WebTunnelHandshake.isSwitchingProtocols("HTTP/1.1 200 OK"))
        assertFalse(WebTunnelHandshake.isSwitchingProtocols("HTTP/1.1 403 Forbidden"))
    }

    @Test
    fun `fast relays parser extracts top bandwidth relays`() {
        val body = """
            250+ns/all=
            r TestA AAAAAAAAAAAAAAAAAAAAAAAAAAA 0000 2026-12-01 00:00:00 1.2.3.4 443 0
            s Fast Running Stable Valid
            w Bandwidth=50000
            r TestB BBBBBBBBBBBBBBBBBBBBBBBBBBB 0000 2026-12-01 00:00:00 1.2.3.5 443 0
            s Fast Running Stable Valid BadExit
            w Bandwidth=99999
        """.trimIndent()
        val parsed = TorFastRelays.parse(body)
        val picked = TorFastRelays.pickMiddles(parsed, 5)
        assertEquals(1, picked.size)
    }

    @Test
    fun `exit country control commands support automatic, fast, and strict ISO`() {
        val fastCmds = TorExitCountry.controlCommands("", strict = false, fastExit = true)
        assertTrue(fastCmds.first().contains("{de}"))
        val strictCmds = TorExitCountry.controlCommands("de", strict = true)
        assertTrue(strictCmds.contains("""SETCONF ExitNodes="{de}""""))
        assertTrue(strictCmds.contains("SETCONF StrictNodes=1"))
    }

    @Test
    fun `bridge ranking prioritizes higher scored non-cooling bridges`() {
        val b1 = WebTunnelBridge("raw1", "192.0.2.1", 443, "https://one.example/p")
        val b2 = WebTunnelBridge("raw2", "192.0.2.2", 443, "https://two.example/p")
        val now = 1_000_000L
        val ordered = TorBridgeRanking.order(
            listOf(b1, b2),
            mapOf(
                TorBridgeRanking.key(b1) to TorBridgeScore(fail = 3, consecutiveFail = 3, lastFail = now - 5_000),
                TorBridgeRanking.key(b2) to TorBridgeScore(success = 2, latencyMs = 180, throughputKbps = 450, lastSeen = now),
            ),
            now = now,
        )
        assertEquals(listOf(b2, b1), ordered)
    }
}
