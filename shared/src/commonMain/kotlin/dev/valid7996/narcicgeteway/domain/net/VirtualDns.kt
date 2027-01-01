package dev.valid7996.narcicgeteway.domain.net

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Virtual DNS, the tun2proxy behaviour the reference client uses: the TUN's
 * DNS queries are answered locally with a fake address from 198.18.0.0/15
 * that stands for the queried name, and the SOCKS front later receives a
 * CONNECT to that fake address and dials the *name* through the engine, so
 * the exit resolves it. No real DNS answer ever has to cross a filtered
 * network, and no fake address is ever handed to an upstream proxy.
 *
 * AAAA and other types get NODATA so clients fall back to the A record.
 */
class VirtualDns {
    private val byDomain = ConcurrentHashMap<String, String>()
    private val byIp = ConcurrentHashMap<String, String>()
    private val next = AtomicInteger(1)

    fun fakeIpFor(domain: String): String {
        val clean = domain.trim().trimEnd('.').lowercase()
        byDomain[clean]?.let { return it }
        val n = next.getAndIncrement() and 0x1_FFFF
        // 198.18.0.0/15, skipping the network/broadcast edges.
        val ip = "198.${18 + ((n shr 16) and 1)}.${(n shr 8) and 0xFF}.${n and 0xFF}"
        val raced = byDomain.putIfAbsent(clean, ip)
        if (raced != null) return raced
        byIp[ip] = clean
        return ip
    }

    fun domainFor(ip: String): String? = byIp[ip.trim()]

    fun isFakeIp(ip: String): Boolean {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return false
        val a = parts[0].toIntOrNull() ?: return false
        val b = parts[1].toIntOrNull() ?: return false
        return a == 198 && (b == 18 || b == 19)
    }

    /** One DNS query packet -> response packet, or null when unparseable. */
    fun answer(query: ByteArray, length: Int = query.size): ByteArray? {
        if (length < 12) return null
        val qdCount = u16(query, 4)
        if (qdCount < 1) return null
        var pos = 12
        val labels = ArrayList<String>()
        while (pos < length) {
            val len = query[pos].toInt() and 0xFF
            if (len == 0) {
                pos++
                break
            }
            if (len and 0xC0 != 0 || pos + 1 + len > length) return null
            labels += String(query, pos + 1, len, Charsets.US_ASCII)
            pos += 1 + len
        }
        if (pos + 4 > length) return null
        val qType = u16(query, pos)
        val qClass = u16(query, pos + 2)
        val questionEnd = pos + 4
        val domain = labels.joinToString(".").lowercase()
        if (domain.isEmpty()) return null

        val out = ByteArrayOutputStream()
        // Header: copy id, QR=1 RD=1 RA=1, RCODE=0.
        out.write(query, 0, 2)
        out.write(0x81)
        out.write(0x80)
        out.write(0); out.write(1) // QDCOUNT
        val answerCount = if (qType == TYPE_A && qClass == CLASS_IN) 1 else 0
        out.write(0); out.write(answerCount)
        out.write(0); out.write(0) // NSCOUNT
        out.write(0); out.write(0) // ARCOUNT
        out.write(query, 12, questionEnd - 12)
        if (answerCount == 1) {
            out.write(0xC0); out.write(0x0C) // name pointer to question
            out.write(0); out.write(TYPE_A)
            out.write(0); out.write(CLASS_IN)
            out.write(0); out.write(0); out.write(0); out.write(60) // TTL 60
            out.write(0); out.write(4)
            fakeIpFor(domain).split('.').forEach { out.write(it.toInt()) }
        }
        return out.toByteArray()
    }

    private fun u16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    companion object {
        private const val TYPE_A = 1
        private const val CLASS_IN = 1
    }
}

/**
 * SOCKS5 UDP ASSOCIATE relay that only answers DNS (port 53) through
 * [VirtualDns]; every other UDP datagram is dropped, because the engines
 * behind this front are TCP-only. The association lives as long as the TCP
 * control connection; [serve] blocks until [stop] or the control closes.
 */
class SocksUdpDnsRelay(
    private val dns: VirtualDns,
    private val log: (String) -> Unit = {},
) {
    @Volatile
    private var socket: DatagramSocket? = null

    val isRunning: Boolean get() = socket?.isClosed == false

    /** Binds the UDP socket; returns its IPv4 loopback port. */
    fun bind(): Int {
        val udp = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        socket = udp
        return udp.localPort
    }

    fun serve() {
        val udp = socket ?: return
        val buffer = ByteArray(4096)
        var logged = 0
        while (!udp.isClosed) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                udp.receive(packet)
            } catch (_: Exception) {
                break
            }
            val data = packet.data
            val len = packet.length
            // SOCKS UDP header: RSV(2) FRAG(1) ATYP(1) DST.ADDR DST.PORT
            if (len < 10 || data[2].toInt() != 0) continue
            var pos = 4
            val destHost: String = when (data[3].toInt() and 0xFF) {
                1 -> {
                    if (len < pos + 4 + 2) continue
                    val host = (0 until 4).joinToString(".") { (data[pos + it].toInt() and 0xFF).toString() }
                    pos += 4
                    host
                }
                3 -> {
                    val nameLen = data[pos].toInt() and 0xFF
                    if (len < pos + 1 + nameLen + 2) continue
                    val host = String(data, pos + 1, nameLen, Charsets.UTF_8)
                    pos += 1 + nameLen
                    host
                }
                4 -> {
                    if (len < pos + 16 + 2) continue
                    val host = InetAddress.getByAddress(data.copyOfRange(pos, pos + 16)).hostAddress ?: continue
                    pos += 16
                    host
                }
                else -> continue
            }
            val destPort = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
            pos += 2
            if (destPort != 53) continue // TCP-only engine: non-DNS UDP dies here
            val query = data.copyOfRange(pos, len)
            val response = dns.answer(query) ?: continue
            // Reply with the queried DNS server as source, as clients expect.
            val head = ByteArrayOutputStream()
            head.write(0); head.write(0); head.write(0)
            val destBytes = runCatching { InetAddress.getByName(destHost).address }.getOrNull()
            if (destBytes != null && destBytes.size == 4) {
                head.write(1)
                head.write(destBytes)
            } else if (destBytes != null && destBytes.size == 16) {
                head.write(4)
                head.write(destBytes)
            } else {
                val name = destHost.toByteArray(Charsets.UTF_8)
                head.write(3)
                head.write(name.size)
                head.write(name)
            }
            head.write((destPort shr 8) and 0xFF)
            head.write(destPort and 0xFF)
            val payload = head.toByteArray() + response
            runCatching {
                udp.send(DatagramPacket(payload, payload.size, packet.address, packet.port))
            }
            if (++logged <= 5) log("I/VirtualDns answered query via $destHost:53")
        }
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
    }
}
