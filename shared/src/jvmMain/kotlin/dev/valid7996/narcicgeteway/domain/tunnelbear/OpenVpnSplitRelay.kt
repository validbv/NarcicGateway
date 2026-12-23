package dev.valid7996.narcicgeteway.domain.tunnelbear

import dev.valid7996.narcicgeteway.core.LogBus
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Local loopback OpenVPN-over-TCP split relay ported cleanly from MLMVPN for Narcic.
 *
 * Keeps the opening OpenVPN reset packet intact so strict filters answer normally, then slices
 * the following control-channel TLS bytes into tiny misaligned TCP chunks and clamps the TCP
 * receive window during the TLS certificate flight before promoting to a full-speed raw copy.
 */
class OpenVpnSplitRelay(
    private val hosts: List<String>,
    private val port: Int = TunnelBearBuiltInServers.TCP_PORT,
    private val protectSocket: (Socket) -> Boolean = { true },
) : Closeable {
    init {
        require(hosts.isNotEmpty()) { "OpenVpnSplitRelay requires at least one host" }
    }

    @Volatile
    private var nextIndex = 0

    @Volatile
    private var closed = false

    private val closeSignal = CountDownLatch(1)

    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val localPort: Int get() = server.localPort
    private val openSockets = mutableListOf<Socket>()

    fun start() {
        thread(name = "ovpn-split-accept", isDaemon = true) {
            while (!closed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                thread(name = "ovpn-split-conn", isDaemon = true) { serve(client) }
            }
        }
    }

    private fun serve(client: Socket) {
        synchronized(openSockets) {
            if (closed) {
                runCatching { client.close() }
                return
            }
            openSockets += client
        }
        var upstream: Socket? = null
        try {
            client.tcpNoDelay = true
            val (host, up) = connectUpstream()
            upstream = up
            val t0 = System.currentTimeMillis()
            val clamped = OpenVpnSocketTuning.clampReceiveWindow(up, HANDSHAKE_WINDOW)
            val trace = Trace(t0)

            if (clamped) {
                synchronized(openSockets) {
                    if (closed) throw IOException("relay closed")
                }
                thread(name = "ovpn-split-unclamp", isDaemon = true) {
                    runCatching {
                        while (
                            !closed &&
                            trace.downBytes < UNCLAMP_AFTER_BYTES &&
                            System.currentTimeMillis() - t0 < UNCLAMP_AFTER_MS
                        ) {
                            if (closeSignal.await(100, TimeUnit.MILLISECONDS)) break
                        }
                        if (!closed) OpenVpnSocketTuning.clampReceiveWindow(up, OPEN_WINDOW)
                    }
                }
            }

            synchronized(openSockets) {
                if (closed) throw IOException("relay closed")
            }
            thread(name = "ovpn-split-down", isDaemon = true) {
                try {
                    pump(up.getInputStream(), client.getOutputStream(), trace)
                    if (trace.downBytes < HANDSHAKE_BYTES) skipHost(host)
                } catch (_: Exception) {
                } finally {
                    runCatching { client.shutdownOutput() }
                    runCatching { up.close() }
                }
            }

            upSplit(client.getInputStream(), up.getOutputStream(), trace)
            if (trace.downBytes < HANDSHAKE_BYTES) skipHost(host)
            runCatching { up.shutdownOutput() }
        } catch (e: Exception) {
            LogBus.append("W/OpenVpnRelay error: ${e.message}")
            runCatching { client.close() }
            runCatching { upstream?.close() }
        } finally {
            if (closed) {
                runCatching { client.close() }
                runCatching { upstream?.close() }
            }
            synchronized(openSockets) {
                openSockets -= client
                upstream?.let { openSockets -= it }
            }
        }
    }

    private fun connectUpstream(): Pair<String, Socket> {
        var lastError: Exception? = null
        val start = nextIndex
        val timeoutMs = if (hosts.size > 1) FAILOVER_CONNECT_MS else CONNECT_MS
        for (i in hosts.indices) {
            if (closed) break
            val idx = (start + i) % hosts.size
            val candidate = hosts[idx]
            val socket = Socket()
            synchronized(openSockets) {
                if (closed) {
                    runCatching { socket.close() }
                    throw IOException("relay closed")
                }
                openSockets += socket
            }
            try {
                socket.tcpNoDelay = true
                if (!protectSocket(socket)) {
                    LogBus.append("W/OpenVpnRelay protectSocket returned false for $candidate")
                }
                OpenVpnSocketTuning.clampReceiveWindow(socket, HANDSHAKE_WINDOW)
                socket.connect(InetSocketAddress(InetAddress.getByName(candidate), port), timeoutMs)
                if (closed) {
                    runCatching { socket.close() }
                    synchronized(openSockets) { openSockets -= socket }
                    throw IOException("relay closed")
                }
                nextIndex = idx
                return candidate to socket
            } catch (e: IOException) {
                lastError = e
                runCatching { socket.close() }
                synchronized(openSockets) { openSockets -= socket }
            }
        }
        throw lastError ?: IOException("Unable to connect OpenVPN split relay")
    }

    private fun skipHost(host: String) {
        if (hosts.size > 1 && hosts[nextIndex] == host) {
            nextIndex = (nextIndex + 1) % hosts.size
            LogBus.append("I/OpenVpnRelay switching next attempt from $host to ${hosts[nextIndex]}")
        }
    }

    private fun upSplit(input: InputStream, output: OutputStream, trace: Trace) {
        val rng = SecureRandom()
        val buf = ByteArray(16 * 1024)
        var budget = SPLIT_BYTES
        var first = true
        var resetLeft = -1

        while (!closed) {
            val n = input.read(buf)
            if (n < 0) return
            trace.upBytes += n
            var at = 0

            if (resetLeft != 0) {
                if (resetLeft < 0) {
                    if (n < 2) {
                        output.write(buf, 0, n)
                        output.flush()
                        resetLeft = 0
                        continue
                    }
                    resetLeft = 2 + (((buf[0].toInt() and 0xff) shl 8) or (buf[1].toInt() and 0xff))
                }
                val whole = minOf(resetLeft, n)
                output.write(buf, 0, whole)
                output.flush()
                resetLeft -= whole
                at = whole
                if (at >= n) continue
            }

            if (budget <= 0) {
                output.write(buf, at, n - at)
                output.flush()
                continue
            }

            while (at < n) {
                val size = if (first) 1 else MIN_PIECE + rng.nextInt(MAX_PIECE - MIN_PIECE + 1)
                first = false
                val end = minOf(n, at + size)
                output.write(buf, at, end - at)
                output.flush()
                budget -= end - at
                at = end
                if (budget <= 0) {
                    if (at < n) {
                        output.write(buf, at, n - at)
                        output.flush()
                    }
                    break
                }
                if (at < n) {
                    if (closeSignal.await(PAUSE_MIN_MS + rng.nextInt(PAUSE_SPREAD_MS).toLong(), TimeUnit.MILLISECONDS)) {
                        return
                    }
                }
            }
        }
    }

    private fun pump(input: InputStream, output: OutputStream, trace: Trace) {
        val buf = ByteArray(32 * 1024)
        try {
            while (!closed) {
                val n = input.read(buf)
                if (n < 0) return
                trace.downBytes += n
                output.write(buf, 0, n)
                output.flush()
            }
        } catch (_: Exception) {
        }
    }

    private class Trace(val t0: Long) {
        @Volatile
        var upBytes = 0L

        @Volatile
        var downBytes = 0L
    }

    override fun close() {
        closed = true
        closeSignal.countDown()
        runCatching { server.close() }
        synchronized(openSockets) {
            openSockets.forEach { runCatching { it.close() } }
            openSockets.clear()
        }
    }

    companion object {
        private const val CONNECT_MS = 8_000
        private const val FAILOVER_CONNECT_MS = 4_000
        private const val HANDSHAKE_BYTES = 2_048L
        private const val HANDSHAKE_WINDOW = 1_024
        private const val OPEN_WINDOW = 16 * 1024 * 1024
        private const val UNCLAMP_AFTER_BYTES = 12 * 1024L
        private const val UNCLAMP_AFTER_MS = 20_000L
        const val SPLIT_BYTES = 6 * 1024
        private const val MIN_PIECE = 3
        private const val MAX_PIECE = 29
        private const val PAUSE_MIN_MS = 2
        private const val PAUSE_SPREAD_MS = 6
    }
}
