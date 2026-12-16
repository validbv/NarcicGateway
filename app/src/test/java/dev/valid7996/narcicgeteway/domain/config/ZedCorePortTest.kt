package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Backend coverage for the protocols and importers ported from ZedSecure 3.2/3.3. */
class ZedCorePortTest {
    @Test
    fun `mieru links become a sing-box outbound`() {
        val parsed = SingBoxLinks.parse("mierus://user:pass@example.com?port=443&protocol=TCP&profile=office")
        assertEquals("mieru", parsed.outbound["type"]?.jsonPrimitive?.content)
        assertEquals("example.com", parsed.outbound["server"]?.jsonPrimitive?.content)
        assertEquals("443", parsed.outbound["server_port"]?.jsonPrimitive?.content)
        assertEquals("office", parsed.name)
    }

    @Test
    fun `juicity and shadowquic links stay usable`() {
        val juicity = SingBoxLinks.parse("juicity://user:pass@example.com:443?congestion_control=bbr")
        assertEquals("juicity", juicity.outbound["type"]?.jsonPrimitive?.content)

        val shadow = SingBoxLinks.parse("shadowquic://user:pass@example.com:443?alpn=h3")
        assertEquals("shadowquic", shadow.outbound["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun `sudoku links round-trip through their compact form`() {
        val fields = mapOf("h" to "example.com", "p" to "443", "k" to "secret", "n" to "sudoku")
        val link = SingBoxLinks.sudokuLink(fields)
        val parsed = SingBoxLinks.parse(link)
        assertEquals("sudoku", parsed.outbound["type"]?.jsonPrimitive?.content)
        assertEquals("example.com", parsed.outbound["server"]?.jsonPrimitive?.content)
        assertEquals("443", parsed.outbound["server_port"]?.jsonPrimitive?.content)
    }

    @Test
    fun `trust tunnel links round-trip through the binary payload`() {
        val link = TrustTunnelLink.encode(
            TrustTunnelLink.Endpoint(
                hostname = "example.com",
                addresses = listOf("203.0.113.7:443"),
                customSni = null,
                username = "user",
                password = "pass",
                skipVerification = false,
                certificate = null,
                http3 = true,
                name = "tt",
            ),
        )
        val decoded = TrustTunnelLink.decode(link)
        assertEquals("example.com", decoded.hostname)
        assertEquals(listOf("203.0.113.7:443"), decoded.addresses)
        assertTrue(decoded.http3)
    }

    @Test
    fun `clash yaml imports proxies`() {
        val text = """
            proxies:
              - name: office
                type: ss
                server: 203.0.113.7
                port: 8388
                cipher: aes-128-gcm
                password: secret
        """.trimIndent()
        assertTrue(ClashYaml.looksLike(text))
        val items = ClashYaml.parse(text)
        assertEquals(1, items.size)
        assertNotNull(items.first().name)
    }
}
