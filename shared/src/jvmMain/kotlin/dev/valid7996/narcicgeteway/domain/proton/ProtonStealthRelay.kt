package dev.valid7996.narcicgeteway.domain.proton

import dev.valid7996.narcicgeteway.core.LogBus
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

/**
 * Multi-lane WireGuard-over-TLS (`TunSafe` 2-byte length+type framing on port 443 with random SNI)
 * and plain UDP (`wgPort`) relay for Proton VPN Stealth.
 *
 * Races Stealth IPv4 TLS, Stealth IPv6 TLS (when configured), and plain UDP in parallel, keeping
 * only a lane that returns real WireGuard payload packets (`type == 4`) rather than accepting bare
 * handshakes that Iran's GFW blackholes right after reply.
 */
class ProtonStealthRelay(
    private val proton: ProtonProfile,
    private val mode: ProtonTransportMode = proton.transportMode,
    private val socksProxyPort: Int? = null,
    /** Chain mode: the SOCKS carrier is the only allowed way out. */
    private val carrierOnly: Boolean = false,
    private val protectUdp: ((DatagramSocket) -> Boolean)? = null,
    private val protectTcp: ((Socket) -> Boolean)? = null,
) : ProtonRelayHandle {

    private val udp = DatagramSocket(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
    override val localUdpPort: Int = udp.localPort

    @Volatile private var closed = false
    @Volatile private var peer: SocketAddress? = null
    private val lock = Any()
    private val raceSeq = AtomicInteger(0)

    private sealed class Lane(val id: String, val isUdp: Boolean) {
        @Volatile var dropped = false
        @Volatile var retired = false
        @Volatile var dataCount = 0
        abstract fun offer(packet: ByteArray): Boolean
        abstract fun start()
        abstract fun close()
    }

    private inner class TlsLane(
        id: String,
        private val socket: Socket,
        private val input: InputStream,
        output: OutputStream,
    ) : Lane(id, isUdp = false) {
        private val out = BufferedOutputStream(output, 16 * 1024)
        private val queue = ArrayBlockingQueue<ByteArray>(SEND_QUEUE)
        @Volatile private var writer: Thread? = null

        override fun offer(packet: ByteArray): Boolean {
            val frame = ByteArray(packet.size + 2)
            frame[0] = (packet.size ushr 8).toByte()
            frame[1] = packet.size.toByte()
            System.arraycopy(packet, 0, frame, 2, packet.size)
            return queue.offer(frame)
        }

        override fun start() {
            writer = thread(name = "proton-tls-tx-$id", isDaemon = true) {
                try {
                    while (!closed) {
                        out.write(queue.take())
                        while (true) out.write(queue.poll() ?: break)
                        out.flush()
                    }
                } catch (_: InterruptedException) {
                } catch (e: Exception) {
                    if (!closed) dropLane(this, "send:${e.javaClass.simpleName}")
                }
            }
            thread(name = "proton-tls-rx-$id", isDaemon = true) { pumpTlsDown(this, input) }
        }

        override fun close() {
            runCatching { socket.close() }
            writer?.interrupt()
        }
    }

    private inner class UdpLane(
        id: String,
        private val sock: DatagramSocket,
    ) : Lane(id, isUdp = true) {
        override fun offer(packet: ByteArray): Boolean =
            runCatching { sock.send(DatagramPacket(packet, packet.size)); true }.getOrDefault(false)

        override fun start() {
            thread(name = "proton-udp-rx-$id", isDaemon = true) {
                val buf = ByteArray(65_535)
                try {
                    while (!closed) {
                        val p = DatagramPacket(buf, buf.size)
                        sock.receive(p)
                        if (p.length > 0) {
                            deliverPacket(this, buf.copyOfRange(p.offset, p.offset + p.length))
                        }
                    }
                } catch (e: Exception) {
                    if (!closed) dropLane(this, "udp:${e.javaClass.simpleName}")
                }
            }
        }

        override fun close() {
            runCatching { sock.close() }
        }
    }

    @Volatile private var activeLane: Lane? = null
    @Volatile private var racing = false
    @Volatile private var pendingDials = 0
    @Volatile private var lastRaceAt = 0L
    private val racers = ArrayList<Lane>()
    private val dialingSockets: MutableSet<Socket> = ConcurrentHashMap.newKeySet()
    private val recentPackets = ArrayDeque<Pair<Long, ByteArray>>()

    init {
        thread(name = "proton-relay-up", isDaemon = true) { pumpUp() }
    }

    override fun activeRouteLabel(): String? = activeLane?.id

    private fun pumpUp() {
        val buf = ByteArray(65_535)
        while (!closed) {
            val pkt = DatagramPacket(buf, buf.size)
            try {
                udp.receive(pkt)
            } catch (_: Exception) {
                if (closed) return else continue
            }
            peer = pkt.socketAddress
            val len = pkt.length
            if (len <= 0 || len > MAX_FRAME) continue
            val payload = buf.copyOfRange(pkt.offset, pkt.offset + len)
            val now = System.currentTimeMillis()
            for (target in resolveTargets(payload, now)) {
                target.offer(payload)
            }
        }
    }

    private fun resolveTargets(packet: ByteArray, now: Long): List<Lane> = synchronized(lock) {
        if (closed) return emptyList()
        activeLane?.let { return listOf(it) }
        if (!racing && now - lastRaceAt >= RACE_GAP_MS) {
            startRaceLocked(now)
        }
        recentPackets.addLast(now to packet)
        while (recentPackets.size > RECENT_MAX || (recentPackets.isNotEmpty() && now - recentPackets.first().first > RECENT_MS)) {
            recentPackets.removeFirst()
        }
        racers.toList()
    }

    private fun startRaceLocked(now: Long) {
        lastRaceAt = now
        racing = true
        val raceId = raceSeq.incrementAndGet()
        racers.clear()

        val targets = buildList {
            if (carrierOnly) {
                // Chained mode: the carrier is the only way out. Direct lanes would leak
                // around the chain, so they are not started at all.
                socksProxyPort?.let { proxy ->
                    add("stealth-proxy" to { openTls(proton.entryIp, "stealth-proxy", socksPort = proxy) })
                }
            } else {
                if (mode != ProtonTransportMode.UDP_WIREGUARD) {
                    proton.entryIpv6?.takeIf { it.isNotBlank() }?.let { v6 -> add("stealth-v6" to { openTls(v6, "stealth-v6", socksPort = null) }) }
                    add("stealth-v4" to { openTls(proton.entryIp, "stealth-v4", socksPort = null) })
                    if (socksProxyPort != null) {
                        add("stealth-proxy" to { openTls(proton.entryIp, "stealth-proxy", socksPort = socksProxyPort) })
                    }
                }
                if (mode != ProtonTransportMode.STEALTH_TLS) {
                    add("udp-v4" to { openUdp(proton.entryIp, proton.wgPort, "udp-v4") })
                }
            }
        }
        if (targets.isEmpty()) {
            racing = false
            return
        }
        pendingDials = targets.size

        for ((id, dialFn) in targets) {
            thread(name = "proton-dial-$id", isDaemon = true) {
                try {
                    if (id.startsWith("udp-") && mode == ProtonTransportMode.AUTO) {
                        // Slight head-start for TLS Stealth when AUTO so blackholed UDP does not race-eat first handshake
                        runCatching { Thread.sleep(150) }
                    }
                    if (closed || !racing || raceSeq.get() != raceId) return@thread
                    val lane = dialFn() ?: return@thread
                    val joined = synchronized(lock) {
                        if (closed || !racing || raceSeq.get() != raceId) {
                            false
                        } else {
                            racers += lane
                            recentPackets.forEach { lane.offer(it.second) }
                            true
                        }
                    }
                    if (!joined) {
                        lane.close()
                    } else {
                        lane.start()
                    }
                } finally {
                    finishDial(raceId)
                }
            }
        }
    }

    private fun finishDial(raceId: Int) {
        synchronized(lock) {
            if (raceSeq.get() != raceId) return
            if (pendingDials > 0) pendingDials--
            maybeEndRaceLocked()
        }
    }

    private fun maybeEndRaceLocked() {
        // Every lane can fail before the carrier has a data path. Without this reset
        // `racing` stayed true forever and the relay never tried again, even after
        // WARP came up: one early failure poisoned the whole session.
        if (racing && pendingDials == 0 && racers.isEmpty()) {
            racing = false
            LogBus.append("W/ProtonStealth no lane survived; will retry on the next packet")
        }
    }

    private fun openUdp(host: String, port: Int, id: String): Lane? = runCatching {
        val sock = DatagramSocket()
        protectUdp?.invoke(sock)
        sock.connect(InetSocketAddress(host, port))
        UdpLane(id, sock)
    }.getOrNull()

    private fun openTls(host: String, id: String, socksPort: Int?): Lane? {
        var raw: Socket? = null
        return try {
            val sni = randomSni()
            val sock = if (socksPort != null) {
                Socket(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort)))
            } else {
                Socket()
            }
            raw = sock
            dialingSockets += sock
            if (socksPort == null) {
                protectTcp?.invoke(sock)
            }
            if (closed) {
                sock.close()
                return null
            }
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(host, STEALTH_PORT), CONNECT_MS)
            sock.soTimeout = HANDSHAKE_MS
            val ssl = TRUST_ALL_SSL.socketFactory.createSocket(sock, sni, STEALTH_PORT, true) as SSLSocket
            ssl.sslParameters = ssl.sslParameters.apply { serverNames = listOf(SNIHostName(sni)) }
            ssl.startHandshake()
            ssl.soTimeout = 0
            Thread.sleep(100)
            LogBus.append("I/ProtonStealth $id connected (socks=${socksPort ?: "direct"})")
            TlsLane(id, ssl, ssl.inputStream, ssl.outputStream)
        } catch (e: Exception) {
            LogBus.append("W/ProtonStealth $id failed: ${e.javaClass.simpleName}: ${e.message}")
            runCatching { raw?.close() }
            null
        } finally {
            raw?.let { dialingSockets -= it }
        }
    }

    private fun pumpTlsDown(lane: Lane, stream: InputStream) {
        var prefix = ByteArray(8)
        var counter = 0L
        var hasDataHeader = false
        try {
            val input = DataInputStream(BufferedInputStream(stream))
            val hdr = ByteArray(2)
            while (!closed && !lane.retired) {
                input.readFully(hdr)
                val type = (hdr[0].toInt() and 0xff) ushr 6
                val size = ((hdr[0].toInt() and 0x3f) shl 8) or (hdr[1].toInt() and 0xff)
                val packet = when (type) {
                    TYPE_NORMAL -> ByteArray(size).also { input.readFully(it) }
                    TYPE_DATA -> {
                        if (!hasDataHeader || size + WG_DATA_HEADER > MAX_FRAME) {
                            throw IOException("invalid compressed Proton Stealth frame")
                        }
                        ByteArray(size + WG_DATA_HEADER).also { out ->
                            System.arraycopy(prefix, 0, out, 0, 8)
                            putLongLe(out, 8, counter)
                            input.readFully(out, WG_DATA_HEADER, size)
                        }
                    }
                    else -> throw IOException("unknown frame type $type")
                }
                if (type == TYPE_NORMAL && isWgData(packet)) {
                    prefix = packet.copyOfRange(0, 8)
                    counter = getLongLe(packet, 8)
                    hasDataHeader = true
                }
                if (isWgData(packet)) counter++
                deliverPacket(lane, packet)
            }
        } catch (e: Exception) {
            if (!closed && !lane.retired) dropLane(lane, "rx:${e.javaClass.simpleName}")
        }
    }

    private fun deliverPacket(lane: Lane, packet: ByteArray) {
        if (isPayload(packet)) {
            if (racing && ++lane.dataCount >= WIN_DATA) {
                winLane(lane)
            }
        }
        peer?.let { addr -> runCatching { udp.send(DatagramPacket(packet, packet.size, addr)) } }
    }

    private fun winLane(winner: Lane) {
        val losers = ArrayList<Lane>()
        synchronized(lock) {
            if (!racing || winner.dropped) return
            racing = false
            activeLane = winner
            racers.filterTo(losers) { it !== winner }
            racers.clear()
        }
        losers.forEach {
            it.retired = true
            it.close()
        }
        LogBus.append("I/ProtonStealth winner=${winner.id} -> ${proton.entryIp}")
    }

    private fun dropLane(lane: Lane, @Suppress("UNUSED_PARAMETER") reason: String) {
        if (lane.dropped) return
        lane.dropped = true
        synchronized(lock) {
            if (activeLane === lane) activeLane = null
            racers.remove(lane)
            maybeEndRaceLocked()
        }
        lane.close()
    }

    override fun close() {
        if (closed) return
        closed = true
        val toClose = synchronized(lock) {
            (racers + listOfNotNull(activeLane)).also {
                racers.clear()
                activeLane = null
                racing = false
            }
        }
        runCatching { udp.close() }
        dialingSockets.forEach { runCatching { it.close() } }
        toClose.forEach {
            it.retired = true
            it.close()
        }
    }

    private fun isWgData(p: ByteArray): Boolean =
        p.size >= WG_DATA_HEADER && p[0] == 4.toByte() && p[1] == 0.toByte() && p[2] == 0.toByte() && p[3] == 0.toByte()

    private fun isPayload(p: ByteArray): Boolean = p.size > WG_KEEPALIVE && p[0] == 4.toByte()

    private fun putLongLe(b: ByteArray, at: Int, v: Long) {
        for (i in 0 until 8) b[at + i] = (v ushr (8 * i)).toByte()
    }

    private fun getLongLe(b: ByteArray, at: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = v or ((b[at + i].toLong() and 0xff) shl (8 * i))
        return v
    }

    companion object {
        private const val STEALTH_PORT = 443
        private const val TYPE_NORMAL = 0
        private const val TYPE_DATA = 2
        private const val WG_DATA_HEADER = 16
        private const val WG_KEEPALIVE = 32
        private const val MAX_FRAME = 64 * 1024
        private const val SEND_QUEUE = 256
        private const val CONNECT_MS = 6_000
        private const val HANDSHAKE_MS = 6_000
        private const val RACE_GAP_MS = 1_500L
        private const val RECENT_MAX = 16
        private const val RECENT_MS = 4_000L
        private const val WIN_DATA = 2

        private val RNG = SecureRandom()
        private val TLDS = listOf("com", "net", "org", "it", "fr", "me", "ru", "tr", "top", "xyz", "info")

        private fun randomSni(): String {
            val n = 4 + RNG.nextInt(8)
            val name = CharArray(n) { ('a'.code + RNG.nextInt(26)).toChar() }
            return String(name) + "." + TLDS[RNG.nextInt(TLDS.size)]
        }

        private val TRUST_ALL_SSL: SSLContext by lazy {
            SSLContext.getInstance("TLS").apply {
                init(
                    null,
                    arrayOf<TrustManager>(
                        object : X509TrustManager {
                            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                        },
                    ),
                    RNG,
                )
            }
        }
    }
}
