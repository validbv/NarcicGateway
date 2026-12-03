package dev.valid7996.narcicgeteway.domain.tunnelbear

import dev.valid7996.narcicgeteway.domain.config.DnsGuard
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import dev.valid7996.narcicgeteway.platform.closeQuietly
import dev.valid7996.narcicgeteway.platform.withImmediateCancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.net.ssl.SSLContext

/**
 * Protocol-level OpenVPN + TLS handshake reachability probe for TunnelBear server pools.
 *
 * Tests multiple backend IPv4 addresses behind `*.lazerpenguin.com` in parallel through the same
 * split framing that [OpenVpnSplitRelay] uses, rejecting servers whose TLS flight is dropped even
 * if they answer the initial reset packet, and records healthy IPs fastest-first for connect.
 */
object TunnelBearLatencyProbe {
    private const val MAX_CANDIDATES = 6
    private const val REPLY_MS = 3_500
    private const val TLS_MS = 5_000
    private const val FLIGHT_BYTES = 2_048

    private val tlsContext by lazy {
        SSLContext.getInstance("TLS").apply { init(null, null, null) }
    }

    private data class Handshake(val rttMs: Long?, val tls: Boolean)

    suspend fun candidateHosts(host: String): List<String> = withContext(Dispatchers.IO) {
        val clean = host.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        if (XrayJsonBuilder.isIpLiteral(clean)) return@withContext listOf(clean)

        val resolved = runCatching {
            InetAddress.getAllByName(clean)
                .filterIsInstance<Inet4Address>()
                .mapNotNull { it.hostAddress }
                .filterNot { DnsGuard.isPoisoned(it) }
        }.getOrDefault(emptyList())

        val cached = TunnelBearRuntime.healthyIpsFor(clean)
        val merged = (cached + resolved).distinct().take(MAX_CANDIDATES)
        if (merged.isNotEmpty()) merged else listOf(clean)
    }

    suspend fun measure(
        host: String,
        splitTcp: Boolean = TunnelBearRuntime.useSplitTcp.value,
    ): Long = withContext(Dispatchers.IO) {
        val clean = host.trim()
        if (clean.isBlank() || clean == "-") return@withContext -1L

        val candidates = candidateHosts(clean).ifEmpty { return@withContext -1L }
        val results = coroutineScope {
            candidates.map { candidate ->
                async {
                    val outcome = try {
                        val addr = InetAddress.getByName(candidate)
                        if (splitTcp) {
                            handshakeTcp(addr, TunnelBearBuiltInServers.TCP_PORT, split = true)
                        } else {
                            handshakeUdp(addr, TunnelBearBuiltInServers.UDP_PORT)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Handshake(null, false)
                    }
                    candidate to outcome
                }
            }.awaitAll()
        }

        val passed = results
            .filter { it.second.tls && it.second.rttMs != null }
            .sortedBy { it.second.rttMs }
        if (passed.isNotEmpty()) {
            TunnelBearRuntime.recordHealthyIps(clean, passed.map { it.first })
            passed.first().second.rttMs ?: -1L
        } else {
            -1L
        }
    }

    private suspend fun handshakeTcp(address: InetAddress, port: Int, split: Boolean): Handshake {
        Socket().use { socket ->
            return withImmediateCancel(onCancel = { socket.closeQuietly() }) {
                socket.tcpNoDelay = true
                if (split) OpenVpnSocketTuning.clampReceiveWindow(socket, 1_024)
                val start = System.nanoTime()
                try {
                    socket.connect(InetSocketAddress(address, port), REPLY_MS)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    return@withImmediateCancel Handshake(null, false)
                }
                if (split) OpenVpnSocketTuning.clampReceiveWindow(socket, 1_024)
                socket.soTimeout = REPLY_MS
                val out = socket.getOutputStream()
                val input = DataInputStream(socket.getInputStream())
                val session = ByteArray(8).also { SecureRandom().nextBytes(it) }
                out.write(frame(OpenVpnProbePacket.request(session)))
                out.flush()
                val reply = try {
                    readFrame(input)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    return@withImmediateCancel Handshake(null, false)
                }
                if (!OpenVpnProbePacket.accepts(reply, session)) return@withImmediateCancel Handshake(null, false)
                val rtt = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
                currentCoroutineContext().ensureActive()

                val hello = OpenVpnProbePacket.control(
                    session = session,
                    ackId = OpenVpnProbePacket.packetId(reply),
                    remoteSession = OpenVpnProbePacket.serverSession(reply),
                    packetId = 1,
                    payload = clientHello(),
                )
                val framed = frame(hello)
                if (split) {
                    writeSplit(out, framed)
                } else {
                    out.write(framed)
                    out.flush()
                }

                val deadline = System.currentTimeMillis() + TLS_MS
                var got = 0
                while (System.currentTimeMillis() < deadline) {
                    currentCoroutineContext().ensureActive()
                    socket.soTimeout = (deadline - System.currentTimeMillis()).toInt().coerceIn(1, TLS_MS)
                    val pkt = try {
                        readFrame(input)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                        break
                    }
                    val tls = OpenVpnProbePacket.controlPayload(pkt) ?: continue
                    if (tls.isNotEmpty() && tls[0].toInt() == 0x15) return@withImmediateCancel Handshake(rtt, true)
                    got += tls.size
                    if (got >= FLIGHT_BYTES) return@withImmediateCancel Handshake(rtt, true)
                }
                Handshake(rtt, false)
            }
        }
    }

    private suspend fun handshakeUdp(address: InetAddress, port: Int): Handshake {
        DatagramSocket().use { socket ->
            return withImmediateCancel(onCancel = { socket.closeQuietly() }) {
                socket.connect(address, port)
                val session = ByteArray(8).also { SecureRandom().nextBytes(it) }
                val start = System.nanoTime()
                val request = OpenVpnProbePacket.request(session)
                socket.send(DatagramPacket(request, request.size))
                val deadline = System.nanoTime() + REPLY_MS * 1_000_000L
                var reply: ByteArray? = null
                while (reply == null && System.nanoTime() < deadline) {
                    currentCoroutineContext().ensureActive()
                    socket.soTimeout = ((deadline - System.nanoTime()) / 1_000_000L).toInt().coerceIn(1, REPLY_MS)
                    val packet = DatagramPacket(ByteArray(2048), 2048)
                    try {
                        socket.receive(packet)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                        break
                    }
                    val data = packet.data.copyOf(packet.length)
                    if (OpenVpnProbePacket.accepts(data, session)) reply = data
                }
                val r = reply ?: return@withImmediateCancel Handshake(null, false)
                val rtt = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
                val hello = OpenVpnProbePacket.control(
                    session = session,
                    ackId = OpenVpnProbePacket.packetId(r),
                    remoteSession = OpenVpnProbePacket.serverSession(r),
                    packetId = 1,
                    payload = clientHello(),
                )
                socket.send(DatagramPacket(hello, hello.size))
                val until = System.currentTimeMillis() + TLS_MS
                var got = 0
                while (System.currentTimeMillis() < until) {
                    currentCoroutineContext().ensureActive()
                    socket.soTimeout = (until - System.currentTimeMillis()).toInt().coerceIn(1, TLS_MS)
                    val packet = DatagramPacket(ByteArray(4096), 4096)
                    try {
                        socket.receive(packet)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                        break
                    }
                    val tls = OpenVpnProbePacket.controlPayload(packet.data.copyOf(packet.length)) ?: continue
                    if (tls.isNotEmpty() && tls[0].toInt() == 0x15) return@withImmediateCancel Handshake(rtt, true)
                    got += tls.size
                    if (got >= FLIGHT_BYTES) return@withImmediateCancel Handshake(rtt, true)
                }
                Handshake(rtt, false)
            }
        }
    }

    private fun frame(packet: ByteArray): ByteArray =
        byteArrayOf((packet.size ushr 8).toByte(), packet.size.toByte()) + packet

    private fun readFrame(input: DataInputStream): ByteArray {
        val length = input.readUnsignedShort()
        check(length in 1..4096)
        return ByteArray(length).also { input.readFully(it) }
    }

    private suspend fun writeSplit(out: OutputStream, bytes: ByteArray) {
        val rng = SecureRandom()
        var at = 0
        var first = true
        while (at < bytes.size) {
            currentCoroutineContext().ensureActive()
            val size = if (first) 1 else 3 + rng.nextInt(27)
            first = false
            val end = minOf(bytes.size, at + size)
            out.write(bytes, at, end - at)
            out.flush()
            at = end
            if (at < bytes.size) delay(2L + rng.nextInt(6))
        }
    }

    private fun clientHello(): ByteArray {
        val engine = tlsContext.createSSLEngine().apply { useClientMode = true }
        val out = ByteBuffer.allocate(engine.session.packetBufferSize)
        engine.beginHandshake()
        engine.wrap(ByteBuffer.allocate(0), out)
        out.flip()
        return ByteArray(out.remaining()).also { out.get(it) }
    }
}
