package dev.valid7996.narcicgeteway.desktop

import com.sun.net.httpserver.HttpServer
import dev.valid7996.narcicgeteway.data.net.RealTestResult
import dev.valid7996.narcicgeteway.data.net.RealTestRunner
import dev.valid7996.narcicgeteway.data.net.RealTestUrls
import dev.valid7996.narcicgeteway.data.net.TunnelProtocol
import dev.valid7996.narcicgeteway.data.net.TunnelTestExecutor
import dev.valid7996.narcicgeteway.data.net.WireGuardHandshakeProbe
import dev.valid7996.narcicgeteway.desktop.probe.DesktopRealTestRunner
import dev.valid7996.narcicgeteway.domain.config.AwgConfig
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.platform.HttpStatusException
import dev.valid7996.narcicgeteway.platform.httpCheck204
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.bouncycastle.math.ec.rfc7748.X25519
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalEncodingApi::class)
class RealTestDesktopTest {
    @Test
    fun `classifyProtocol identifies OpenVPN, WireGuard, AmneziaWG, and IKEv2 accurately`() {
        val ikev2 = VpnProfile(
            id = "1",
            name = "ike",
            protocol = "IKEV2",
            address = "1.2.3.4",
            port = 0,
            transportLabel = "IKEv2",
            source = ProfileSource.Ikev2(Ikev2Profile(server = "1.2.3.4", remoteId = "vpn.example.com", username = "u", password = "p")),
            addedAt = 0L,
        )
        assertEquals(TunnelProtocol.IKEV2, RealTestRunner.classifyProtocol(ikev2))

        val ovpn = VpnProfile(
            id = "2",
            name = "ovpn",
            protocol = "OPENVPN",
            address = "5.6.7.8",
            port = 1194,
            transportLabel = "OpenVPN",
            source = ProfileSource.SingBox("""{"type":"openvpn","tag":"proxy","server":"5.6.7.8","server_port":1194}"""),
            addedAt = 0L,
        )
        assertEquals(TunnelProtocol.OPENVPN, RealTestRunner.classifyProtocol(ovpn))

        val wg = VpnProfile(
            id = "3",
            name = "wg",
            protocol = "WIREGUARD",
            address = "9.9.9.9",
            port = 51820,
            transportLabel = "WG",
            source = ProfileSource.Link("wireguard://AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=@9.9.9.9:51820/?publickey=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=#wg"),
            addedAt = 0L,
        )
        assertEquals(TunnelProtocol.WIREGUARD, RealTestRunner.classifyProtocol(wg))

        val awg = VpnProfile(
            id = "4",
            name = "awg",
            protocol = "AMNEZIAWG",
            address = "9.9.9.9",
            port = 51820,
            transportLabel = "AWG",
            source = ProfileSource.Link("awg://AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=@9.9.9.9:51820/?publickey=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=&jc=3&jmin=10&jmax=20&s1=12&s2=8&h1=11&h2=22#awg"),
            addedAt = 0L,
        )
        assertEquals(TunnelProtocol.AMNEZIAWG, RealTestRunner.classifyProtocol(awg))

        val vless = VpnProfile(
            id = "5",
            name = "vless",
            protocol = "VLESS",
            address = "1.1.1.1",
            port = 443,
            transportLabel = "ws",
            source = ProfileSource.Link("vless://00000000-0000-0000-0000-000000000000@1.1.1.1:443#vless"),
            addedAt = 0L,
        )
        assertEquals(null, RealTestRunner.classifyProtocol(vless))
    }

    @Test
    fun `runGenerate204Urls uses exact URL order, falls back only on failure, and enforces 5s timeout`(): Unit = runBlocking {
        assertEquals(
            listOf(
                "https://cp.cloudflare.com/generate_204",
                "https://www.google.com/generate_204",
                "https://connectivitycheck.gstatic.com/generate_204",
            ),
            RealTestUrls.ORDERED,
        )
        assertEquals(5_000L, RealTestUrls.TIMEOUT_MS)

        // Primary succeeds -> fallback URLs are never tried
        val calledPrimary = mutableListOf<String>()
        val resPrimary = RealTestRunner.runGenerate204Urls(socksPort = null) { url, _, _ ->
            calledPrimary += url
            42L
        }
        assertIs<RealTestResult.Success>(resPrimary)
        assertEquals(42L, resPrimary.latencyMs)
        assertEquals(listOf(RealTestUrls.PRIMARY), calledPrimary)

        // Primary fails, fallback 1 fails, fallback 2 succeeds
        val calledFallback = mutableListOf<String>()
        val resFallback = RealTestRunner.runGenerate204Urls(socksPort = null) { url, _, _ ->
            calledFallback += url
            when (url) {
                RealTestUrls.PRIMARY -> throw HttpStatusException(302)
                RealTestUrls.FALLBACK_1 -> throw java.net.ConnectException("refused")
                else -> 77L
            }
        }
        assertIs<RealTestResult.Success>(resFallback)
        assertEquals(RealTestUrls.FALLBACK_2, resFallback.urlUsed)
        assertEquals(RealTestUrls.ORDERED, calledFallback)

        // Timeout returns Timeout result
        val resTimeout = RealTestRunner.runGenerate204Urls(socksPort = null, totalTimeoutMs = 1_000L) { _, _, _ ->
            throw SocketTimeoutException("read timed out")
        }
        assertIs<RealTestResult.Timeout>(resTimeout)
    }

    @Test
    fun `httpCheck204 accepts strictly HTTP 204 and rejects 200 or 302 captive portals`(): Unit = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/generate_204") { ex ->
            ex.sendResponseHeaders(204, -1)
            ex.close()
        }
        server.createContext("/captive") { ex ->
            val bytes = "login".encodeToByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/redirect") { ex ->
            ex.responseHeaders.add("Location", "http://127.0.0.1:${server.address.port}/captive")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val okMs = httpCheck204("$base/generate_204", socksPort = null, timeoutMs = 2_000)
            assertTrue(okMs >= 1L)

            val thrown200 = runCatching { httpCheck204("$base/captive", socksPort = null, timeoutMs = 2_000) }.exceptionOrNull()
            assertIs<HttpStatusException>(thrown200)
            assertEquals(200, thrown200.statusCode)

            val thrown302 = runCatching { httpCheck204("$base/redirect", socksPort = null, timeoutMs = 2_000) }.exceptionOrNull()
            assertIs<HttpStatusException>(thrown302)
            assertEquals(302, thrown302.statusCode)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `realTest runs sequential tunnels, validates WireGuard and AmneziaWG Noise handshakes, and still enforces HTTP 204`(): Unit = runBlocking {
        val rng = SecureRandom()
        val clientPriv = ByteArray(32).also { rng.nextBytes(it) }
        val serverPriv = ByteArray(32).also { rng.nextBytes(it) }
        val serverPub = ByteArray(32).also { X25519.scalarMultBase(serverPriv, 0, it, 0) }
        val wrongPub = ByteArray(32).also {
            val wrongPriv = ByteArray(32).also { wp -> rng.nextBytes(wp) }
            X25519.scalarMultBase(wrongPriv, 0, it, 0)
        }

        val awgS1 = 10
        val awgS2 = 6
        val awgH1 = 100200300L
        val awgH2 = 400500600L

        // Start a local UDP WireGuard/AmneziaWG Noise responder
        val udpSock = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        udpSock.soTimeout = 4_000
        val serverThread = Thread {
            val rxBuf = ByteArray(2048)
            while (!udpSock.isClosed) {
                val pkt = DatagramPacket(rxBuf, rxBuf.size)
                val ok = runCatching { udpSock.receive(pkt) }.isSuccess
                if (!ok) break
                val len = pkt.length
                // Match AWG initiation (S1 + 148) with H1 header, or standard WG initiation (148) with type=1
                val sOffset = when {
                    len == awgS1 + 148 && readLe32(rxBuf, awgS1) == awgH1 -> awgS1
                    len == 148 && readLe32(rxBuf, 0) == 1L -> 0
                    else -> continue
                }
                val isAwg = sOffset == awgS1
                val reply = buildNoiseResponse(
                    initCore = rxBuf.copyOfRange(sOffset, sOffset + 148),
                    serverPriv = serverPriv,
                    serverPub = serverPub,
                    clientPriv = clientPriv,
                    h2 = if (isAwg) awgH2 else 2L,
                    s2 = if (isAwg) awgS2 else 0,
                    rng = rng,
                ) ?: continue
                udpSock.send(DatagramPacket(reply, reply.size, pkt.address, pkt.port))
            }
        }.apply { isDaemon = true; start() }

        try {
            val cPrivB64 = Base64.encode(clientPriv)
            val sPubB64 = Base64.encode(serverPub)
            val wPubB64 = Base64.encode(wrongPub)
            val port = udpSock.localPort

            val awgProf = VpnProfile(
                id = "awg-1",
                name = "awg-good",
                protocol = "AMNEZIAWG",
                address = "127.0.0.1",
                port = port,
                transportLabel = "AWG",
                source = ProfileSource.Link(
                    "awg://${java.net.URLEncoder.encode(cPrivB64, "UTF-8")}@127.0.0.1:$port/?" +
                        "publickey=${java.net.URLEncoder.encode(sPubB64, "UTF-8")}&jc=2&jmin=8&jmax=16&s1=$awgS1&s2=$awgS2&h1=$awgH1&h2=$awgH2#awg",
                ),
                addedAt = 0L,
            )

            // 1. Valid AWG handshake + working HTTP 204 through tunnel -> Success
            var executorCalls = 0
            val okRes = RealTestRunner.realTest(
                profile = awgProf,
                executor = TunnelTestExecutor { _, _, runHttp ->
                    executorCalls++
                    runHttp(null)
                },
                httpChecker = { _, _, _ -> 35L },
            )
            assertIs<RealTestResult.Success>(okRes)
            assertEquals(1, executorCalls, "HTTP test must still run even after handshake succeeds")

            // 2. Valid handshake BUT HTTP forwarding broken (AllowedIPs misconfigured) -> MUST FAIL HTTP check
            val noForward = RealTestRunner.realTest(
                profile = awgProf,
                executor = TunnelTestExecutor { _, _, runHttp -> runHttp(null) },
                httpChecker = { _, _, _ -> throw SocketTimeoutException("blocked") },
                timeoutMs = 700L,
            )
            assertIs<RealTestResult.Timeout>(noForward)

            // 3. Wrong AWG H1/H2 or wrong key -> fails fast BEFORE even invoking TunnelTestExecutor
            val badKeyWg = VpnProfile(
                id = "wg-bad",
                name = "wg-bad",
                protocol = "WIREGUARD",
                address = "127.0.0.1",
                port = port,
                transportLabel = "WG",
                source = ProfileSource.Link(
                    "wireguard://${java.net.URLEncoder.encode(cPrivB64, "UTF-8")}@127.0.0.1:$port/?" +
                        "publickey=${java.net.URLEncoder.encode(wPubB64, "UTF-8")}#wg",
                ),
                addedAt = 0L,
            )
            var badExecutorCalled = false
            val badRes = RealTestRunner.realTest(
                profile = badKeyWg,
                executor = TunnelTestExecutor { _, _, _ ->
                    badExecutorCalled = true
                    RealTestResult.Success(1L)
                },
                httpChecker = { _, _, _ -> 10L },
                handshakeChecker = { p, _ -> WireGuardHandshakeProbe.verifyHandshake(p, timeoutMs = 600) },
            )
            assertFalse(badRes is RealTestResult.Success)
            assertFalse(badExecutorCalled, "Precheck failure must fail fast without bringing up full tunnel")

            // 4. Concurrent invocations on tunnel tests are strictly serialized (max 1 tunnel at a time)
            val active = AtomicInteger(0)
            val maxActive = AtomicInteger(0)
            val ovpn1 = VpnProfile("o1", "o1", "OPENVPN", "1.1.1.1", 1194, "OpenVPN", ProfileSource.SingBox("""{"type":"openvpn"}"""), 0L)
            val ovpn2 = VpnProfile("o2", "o2", "OPENVPN", "1.1.1.2", 1194, "OpenVPN", ProfileSource.SingBox("""{"type":"openvpn"}"""), 0L)
            val serialExec = TunnelTestExecutor { _, _, runHttp ->
                val cur = active.incrementAndGet()
                maxActive.updateAndGet { maxOf(it, cur) }
                try {
                    delay(80L)
                    runHttp(null)
                } finally {
                    active.decrementAndGet()
                }
            }
            val batch = listOf(
                async { RealTestRunner.realTest(ovpn1, serialExec, httpChecker = { _, _, _ -> 15L }) },
                async { RealTestRunner.realTest(ovpn2, serialExec, httpChecker = { _, _, _ -> 25L }) },
            ).awaitAll()
            assertEquals(1, maxActive.get(), "Tunnel tests must execute sequentially, one tunnel at a time")
            assertTrue(batch.all { it is RealTestResult.Success })
        } finally {
            udpSock.close()
            serverThread.join(1000)
        }
    }

    @Test
    fun `desktop runner classifies IKEv2 and OpenVPN failures into concise statuses`() {
        assertIs<RealTestResult.Timeout>(DesktopRealTestRunner.classifyIkev2ConnectFailure("The server did not answer on UDP 500 and 4500"))
        assertEquals("Cert untrusted", (DesktopRealTestRunner.classifyIkev2ConnectFailure("Windows does not trust (13801)") as RealTestResult.Failed).reason)
        assertEquals("Auth failed", (DesktopRealTestRunner.classifyOpenVpnLogFailure("ERROR: AUTH_FAILED received") as RealTestResult.Failed).reason)
        assertEquals("TLS handshake failed", (DesktopRealTestRunner.classifyOpenVpnLogFailure("TLS handshake failed") as RealTestResult.Failed).reason)
        assertEquals(0, AwgConfig().jcOrDefault())
    }

    private fun AwgConfig.jcOrDefault(): Int = this["jc"].toIntOrNull() ?: 0

    private fun readLe32(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFF) or
            ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or
            ((b[off + 3].toLong() and 0xFF) shl 24)

    private fun buildNoiseResponse(
        initCore: ByteArray,
        serverPriv: ByteArray,
        serverPub: ByteArray,
        clientPriv: ByteArray,
        h2: Long,
        s2: Int,
        rng: SecureRandom,
    ): ByteArray? {
        val cPub = ByteArray(32).also { X25519.scalarMultBase(clientPriv, 0, it, 0) }
        val senderIdx = initCore.copyOfRange(4, 8)
        val eInitiatorPub = initCore.copyOfRange(8, 40)
        val encStatic = initCore.copyOfRange(40, 88)
        val encTs = initCore.copyOfRange(88, 116)

        var c = WireGuardHandshakeProbe.blake2s("Noise_IKpsk2_25519_ChaChaPoly_BLAKE2s".encodeToByteArray())
        var h = WireGuardHandshakeProbe.blake2s(c + "WireGuard v1 zx2c4 Jason@zx2c4.com".encodeToByteArray())
        h = WireGuardHandshakeProbe.blake2s(h + serverPub)
        c = WireGuardHandshakeProbe.kdf1(c, eInitiatorPub)
        h = WireGuardHandshakeProbe.blake2s(h + eInitiatorPub)

        val es = ByteArray(32).also { X25519.scalarMult(serverPriv, 0, eInitiatorPub, 0, it, 0) }
        val (c1, k1) = WireGuardHandshakeProbe.kdf2(c, es)
        c = c1
        val decodedStatic = runCatching { WireGuardHandshakeProbe.aeadDecrypt(k1, ByteArray(12), encStatic, h) }.getOrNull()
            ?: return null
        if (!decodedStatic.contentEquals(cPub)) return null
        h = WireGuardHandshakeProbe.blake2s(h + encStatic)

        val ss = ByteArray(32).also { X25519.scalarMult(serverPriv, 0, decodedStatic, 0, it, 0) }
        val (c2, k2) = WireGuardHandshakeProbe.kdf2(c, ss)
        c = c2
        runCatching { WireGuardHandshakeProbe.aeadDecrypt(k2, ByteArray(12), encTs, h) }.getOrNull() ?: return null
        h = WireGuardHandshakeProbe.blake2s(h + encTs)

        val rEphemPriv = ByteArray(32).also { rng.nextBytes(it) }
        val rEphemPub = ByteArray(32).also { X25519.scalarMultBase(rEphemPriv, 0, it, 0) }
        c = WireGuardHandshakeProbe.kdf1(c, rEphemPub)
        h = WireGuardHandshakeProbe.blake2s(h + rEphemPub)

        val ee = ByteArray(32).also { X25519.scalarMult(rEphemPriv, 0, eInitiatorPub, 0, it, 0) }
        c = WireGuardHandshakeProbe.kdf1(c, ee)
        val se = ByteArray(32).also { X25519.scalarMult(rEphemPriv, 0, decodedStatic, 0, it, 0) }
        c = WireGuardHandshakeProbe.kdf1(c, se)

        val (_, tau, kResp) = WireGuardHandshakeProbe.kdf3(c, ByteArray(32))
        h = WireGuardHandshakeProbe.blake2s(h + tau)
        val encEmpty = WireGuardHandshakeProbe.aeadEncrypt(kResp, ByteArray(12), ByteArray(0), h)

        val core = ByteArray(92)
        core[0] = (h2 and 0xFF).toByte()
        core[1] = ((h2 ushr 8) and 0xFF).toByte()
        core[2] = ((h2 ushr 16) and 0xFF).toByte()
        core[3] = ((h2 ushr 24) and 0xFF).toByte()
        ByteArray(4).also { rng.nextBytes(it) }.copyInto(core, 4)
        senderIdx.copyInto(core, 8)
        rEphemPub.copyInto(core, 12)
        encEmpty.copyInto(core, 44)

        return if (s2 > 0) {
            ByteArray(s2 + core.size).also { out ->
                ByteArray(s2).also { rng.nextBytes(it) }.copyInto(out, 0)
                core.copyInto(out, s2)
            }
        } else {
            core
        }
    }
}
