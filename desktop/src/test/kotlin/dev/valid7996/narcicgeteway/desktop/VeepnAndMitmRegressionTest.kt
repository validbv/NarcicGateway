package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.domain.mitm.MitmCa
import dev.valid7996.narcicgeteway.domain.mitm.MitmSettings
import dev.valid7996.narcicgeteway.domain.mitm.MitmSocksServer
import dev.valid7996.narcicgeteway.domain.net.SocksUdpDnsRelay
import dev.valid7996.narcicgeteway.domain.net.VirtualDns
import dev.valid7996.narcicgeteway.domain.veepn.VeepnSocksServer
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.nio.file.Files
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class VeepnAndMitmRegressionTest {

    /**
     * Simulates Android's RootTrustManager when network_security_config.xml
     * has a <domain-config>: 2-arg checkServerTrusted always throws, while
     * the 3-arg hostname-aware overload validates and records the hostname.
     */
    private class FakeAndroidRootTrustManager(
        private val rejectHost: String? = null,
    ) : X509TrustManager {
        var lastHostname: String? = null
        var twoArgCalled = false

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            twoArgCalled = true
            throw CertificateException(
                "Domain specific configurations require that hostname aware " +
                    "checkServerTrusted(X509Certificate[], String, String) is used",
            )
        }

        @Suppress("unused")
        fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, host: String) {
            lastHostname = host
            if (host == rejectHost) {
                throw CertificateException("untrusted chain for $host")
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private fun withTempCa(block: (MitmCa) -> Unit) {
        val dir = Files.createTempDirectory("narcic-mitm-test").toFile()
        try {
            block(MitmCa.create(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `MITM trust manager invokes Android 3-arg hostname-aware checkServerTrusted`() = withTempCa { ca ->
        val leaf = ca.leafFor("cp.cloudflare.com")
        val delegate = FakeAndroidRootTrustManager()
        val tm = MitmSocksServer.hostnameAwareTrustManager(
            delegate = delegate,
            host = "cp.cloudflare.com",
            sni = "cp.cloudflare.com",
            allowed = listOf("cp.cloudflare.com", "cloudflare-ech.com"),
        )
        tm.checkServerTrusted(arrayOf(leaf), "RSA", null as Socket?)
        assertEquals(false, delegate.twoArgCalled)
        assertEquals("cp.cloudflare.com", delegate.lastHostname)
    }

    @Test
    fun `MITM trust manager matches wildcard SNI and passes matching host to delegate`() = withTempCa { ca ->
        val wildcardLeaf = ca.leafFor("*.google.com")
        val delegate = FakeAndroidRootTrustManager()
        val tm = MitmSocksServer.hostnameAwareTrustManager(
            delegate = delegate,
            host = "connectivitycheck.gstatic.com",
            sni = "www.google.com",
            allowed = listOf("connectivitycheck.gstatic.com", "www.google.com", "dns.google"),
        )
        tm.checkServerTrusted(arrayOf(wildcardLeaf), "RSA")
        assertEquals("www.google.com", delegate.lastHostname)
    }

    @Test
    fun `MITM trust manager rejects mismatched cert and unwraps delegate CertificateException`() = withTempCa { ca ->
        val evilLeaf = ca.leafFor("evil.example")
        val delegate = FakeAndroidRootTrustManager()
        val tm = MitmSocksServer.hostnameAwareTrustManager(
            delegate = delegate,
            host = "cp.cloudflare.com",
            sni = "cp.cloudflare.com",
            allowed = listOf("cp.cloudflare.com"),
        )
        assertFailsWith<CertificateException> {
            tm.checkServerTrusted(arrayOf(evilLeaf), "RSA")
        }

        val rejecting = FakeAndroidRootTrustManager(rejectHost = "cp.cloudflare.com")
        val tmReject = MitmSocksServer.hostnameAwareTrustManager(
            delegate = rejecting,
            host = "cp.cloudflare.com",
            sni = "cp.cloudflare.com",
            allowed = listOf("cp.cloudflare.com"),
        )
        val leaf = ca.leafFor("cp.cloudflare.com")
        val thrown = assertFailsWith<CertificateException> {
            tmReject.checkServerTrusted(arrayOf(leaf), "RSA")
        }
        assertTrue(thrown.message.orEmpty().contains("untrusted chain"))
    }

    @Test
    fun `MITM trust manager falls back to 2-arg checkServerTrusted on plain JVM delegate`() = withTempCa { ca ->
        var called = false
        val plainJvmDelegate = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                called = true
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val tm = MitmSocksServer.hostnameAwareTrustManager(
            delegate = plainJvmDelegate,
            host = "cp.cloudflare.com",
            sni = "cp.cloudflare.com",
            allowed = listOf("cp.cloudflare.com"),
        )
        tm.checkServerTrusted(arrayOf(ca.leafFor("cp.cloudflare.com")), "RSA")
        assertTrue(called)
    }

    @Test
    fun `VeepnSocksServer and MitmSocksServer bind 127_0_0_1 and answer UDP ASSOCIATE virtual DNS`() = withTempCa { ca ->
        val veepn = VeepnSocksServer(region = "nl", requestedPort = 0)
        val mitm = MitmSocksServer(requestedPort = 0, ca = ca) { MitmSettings() }
        try {
            val veepnPort = veepn.start()
            val mitmPort = mitm.start()
            assertUdpVirtualDnsWorks(veepnPort, veepn.virtualDns, "cp.cloudflare.com")
            assertUdpVirtualDnsWorks(mitmPort, mitm.virtualDns, "cp.cloudflare.com")
        } finally {
            veepn.stop()
            mitm.stop()
        }
    }

    @Test
    fun `SocksUdpDnsRelay binds IPv4 loopback`() {
        val relay = SocksUdpDnsRelay(VirtualDns())
        try {
            val port = relay.bind()
            assertTrue(port in 1..65535)
        } finally {
            relay.stop()
        }
    }

    private fun assertUdpVirtualDnsWorks(socksPort: Int, dns: VirtualDns, host: String) {
        val loopback = InetAddress.getByName("127.0.0.1")
        Socket(loopback, socksPort).use { control ->
            control.soTimeout = 5_000
            val input = BufferedInputStream(control.inputStream)
            val output = control.outputStream
            output.write(byteArrayOf(5, 1, 0))
            output.flush()
            val greeting = ByteArray(2)
            assertEquals(2, input.read(greeting))
            assertEquals(0, greeting[1].toInt())

            output.write(byteArrayOf(5, 3, 0, 1, 0, 0, 0, 0, 0, 0))
            output.flush()
            val reply = ByteArray(10)
            assertEquals(10, input.read(reply))
            assertEquals(0, reply[1].toInt())
            assertEquals(127, reply[4].toInt() and 0xFF)
            assertEquals(0, reply[5].toInt() and 0xFF)
            assertEquals(0, reply[6].toInt() and 0xFF)
            assertEquals(1, reply[7].toInt() and 0xFF)
            val udpPort = ((reply[8].toInt() and 0xFF) shl 8) or (reply[9].toInt() and 0xFF)

            val query = ByteArrayOutputStream().apply {
                write(byteArrayOf(0x12, 0x34, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0))
                host.split('.').forEach { label ->
                    write(label.length)
                    write(label.toByteArray(Charsets.US_ASCII))
                }
                write(0)
                write(byteArrayOf(0, 1, 0, 1))
            }.toByteArray()
            val packet = byteArrayOf(0, 0, 0, 1, 8, 8, 8, 8, 0, 53) + query
            DatagramSocket().use { udp ->
                udp.soTimeout = 5_000
                udp.send(DatagramPacket(packet, packet.size, loopback, udpPort))
                val buf = ByteArray(2048)
                val resp = DatagramPacket(buf, buf.size)
                udp.receive(resp)
                val fakeIp = parseDnsAnswer(buf, resp.length)
                assertTrue(fakeIp != null && dns.isFakeIp(fakeIp), "Expected fake IP, got $fakeIp")
                assertEquals(host, dns.domainFor(fakeIp!!))
            }
        }
    }

    private fun parseDnsAnswer(packet: ByteArray, length: Int): String? {
        var pos = 10
        if (length < pos + 12) return null
        val answers = ((packet[pos + 6].toInt() and 0xFF) shl 8) or (packet[pos + 7].toInt() and 0xFF)
        if (answers <= 0) return null
        pos += 12
        while (pos < length && packet[pos].toInt() != 0) {
            pos += (packet[pos].toInt() and 0xFF) + 1
        }
        pos += 5
        repeat(answers) {
            if (pos + 12 > length) return null
            val type = ((packet[pos + 2].toInt() and 0xFF) shl 8) or (packet[pos + 3].toInt() and 0xFF)
            val rdLength = ((packet[pos + 10].toInt() and 0xFF) shl 8) or (packet[pos + 11].toInt() and 0xFF)
            val rdata = pos + 12
            if (type == 1 && rdLength == 4 && rdata + 4 <= length) {
                return (0 until 4).joinToString(".") { (packet[rdata + it].toInt() and 0xFF).toString() }
            }
            pos = rdata + rdLength
        }
        return null
    }
}
