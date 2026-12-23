package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.core.CoreProbe
import dev.valid7996.narcicgeteway.core.LogBus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Real WireGuard tunnel delay probe ported directly from Blackdey (`WgProbe` + `LivePing`):
 * starts an ephemeral Xray userspace WireGuard core on a free loopback SOCKS5 port and executes
 * real HTTP `generate_204` probes through the WireGuard tunnel.
 *
 * WireGuard is UDP and connectionless — only an HTTP reply returning back over the encrypted
 * tunnel proves the Noise IK handshake and data path succeeded. Taking the minimum of two probes
 * (cold handshake + warm pass) avoids inflating displayed latency with the initial handshake.
 */
object WindscribeLatencyProbe {
    const val TIMEOUT_MS = 5_000

    private data class Target(val host: String, val path: String, val port: Int = 80)

    private val TARGETS = listOf(
        Target("cp.cloudflare.com", "/generate_204"),
        Target("www.gstatic.com", "/generate_204"),
        Target("www.google.com", "/generate_204"),
        Target("1.1.1.1", "/cdn-cgi/trace"),
    )

    suspend fun measureRealTunnelDelay(
        buildProbeJson: (port: Int) -> String,
        timeoutMs: Int = TIMEOUT_MS,
    ): Long = withContext(Dispatchers.IO) {
        val starter = CoreProbe.startSocksCore
        if (starter != null) {
            val port = freeLoopbackPort()
            val configJson = buildProbeJson(port)
            var stop: (() -> Unit)? = null
            try {
                stop = starter(configJson, port) ?: return@withContext -1L
                val first = livePingMeasure("127.0.0.1", port, timeoutMs) ?: return@withContext -1L
                val second = livePingMeasure("127.0.0.1", port, timeoutMs)
                return@withContext listOfNotNull(first, second).minOrNull() ?: -1L
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                LogBus.append("W/Windscribe WgProbe error: ${t.message}")
                return@withContext -1L
            } finally {
                runCatching { stop?.invoke() }
            }
        }

        // Fallback if host only registered CoreProbe.measureOutboundDelay (e.g. smoke tests).
        val probeCfg = buildProbeJson(freeLoopbackPort())
        return@withContext runCatching {
            val ms = CoreProbe.measureOutboundDelay(probeCfg, "http://cp.cloudflare.com/generate_204")
            if (ms > 0L) ms else -1L
        }.getOrDefault(-1L)
    }

    /**
     * Exact port of Blackdey `LivePing.measure`: SOCKS5 HTTP/80 GET through [socksHost]:[socksPort].
     */
    fun livePingMeasure(socksHost: String, socksPort: Int, timeoutMs: Int = TIMEOUT_MS): Long? {
        for (target in TARGETS) {
            measureOneTarget(target, socksHost, socksPort, timeoutMs)?.let { return it }
        }
        return null
    }

    private fun measureOneTarget(
        target: Target,
        socksHost: String,
        socksPort: Int,
        timeoutMs: Int,
    ): Long? = runCatching {
        Socket().use { socket ->
            socket.tcpNoDelay = true
            socket.soTimeout = timeoutMs
            val started = System.nanoTime()
            socket.connect(InetSocketAddress(socksHost, socksPort), timeoutMs)
            val output = socket.getOutputStream()
            val input = socket.getInputStream()
            output.write(byteArrayOf(0x05, 0x01, 0x00))
            output.flush()
            val greeting = readExact(input, 2)
            check(greeting[0] == 0x05.toByte() && greeting[1] == 0x00.toByte()) { "socks auth" }

            output.write(connectRequest(target.host, target.port))
            output.flush()
            val head = readExact(input, 4)
            check(head[1] == 0x00.toByte()) { "socks connect" }
            when (head[3].toInt() and 0xFF) {
                0x01 -> readExact(input, 6)
                0x04 -> readExact(input, 18)
                0x03 -> readExact(input, (readExact(input, 1)[0].toInt() and 0xFF) + 2)
                else -> error("socks atyp")
            }

            val req = buildString {
                append("GET ").append(target.path).append(" HTTP/1.1\r\n")
                append("Host: ").append(target.host).append("\r\n")
                append("User-Agent: Mozilla/5.0\r\n")
                append("Accept: */*\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(req.toByteArray(Charsets.US_ASCII))
            output.flush()
            val status = readStatusLine(input)
            val code = status.trim().split(' ').getOrNull(1)?.toIntOrNull() ?: -1
            check(code in 200..399) { "HTTP $status" }
            ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
        }
    }.getOrNull()

    private fun connectRequest(host: String, port: Int): ByteArray {
        val parts = host.split('.')
        val isIpv4 = parts.size == 4 && parts.all { it.toIntOrNull()?.let { n -> n in 0..255 } == true }
        return if (isIpv4) {
            val octets = parts.map { it.toInt().toByte() }
            byteArrayOf(
                0x05, 0x01, 0x00, 0x01,
                octets[0], octets[1], octets[2], octets[3],
                ((port ushr 8) and 0xFF).toByte(),
                (port and 0xFF).toByte(),
            )
        } else {
            val hostBytes = host.toByteArray(Charsets.US_ASCII)
            ByteArray(7 + hostBytes.size).also { req ->
                req[0] = 0x05; req[1] = 0x01; req[2] = 0x00; req[3] = 0x03
                req[4] = hostBytes.size.toByte()
                System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
                req[5 + hostBytes.size] = ((port ushr 8) and 0xFF).toByte()
                req[6 + hostBytes.size] = (port and 0xFF).toByte()
            }
        }
    }

    private fun readStatusLine(input: InputStream): String {
        val builder = StringBuilder(64)
        while (builder.length < 128) {
            val byte = input.read()
            check(byte >= 0) { "http eof" }
            if (byte == '\n'.code) return builder.toString()
            if (byte != '\r'.code) builder.append(byte.toChar())
        }
        return builder.toString()
    }

    private fun readExact(input: InputStream, count: Int): ByteArray {
        val buffer = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(buffer, offset, count - offset)
            check(read > 0) { "socks eof" }
            offset += read
        }
        return buffer
    }

    fun freeLoopbackPort(): Int =
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
}
