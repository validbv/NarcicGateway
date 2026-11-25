package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-JVM user-space TLS ClientHello fragmentation / SNI-split TCP forwarder.
 * Supports Rsta-style local targets (`127.0.0.1:40443` / `127.0.0.1:40433`) and `snispoof://`
 * profiles on Windows, macOS, and Linux without requiring kernel sockets or external native binaries.
 */
class SniSpoofDriver {
    private val running = AtomicBoolean(false)
    private val listeners = Collections.synchronizedList(mutableListOf<ServerSocket>())
    private val activeSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "narcic-snispf-${threadSeq.incrementAndGet()}").apply { isDaemon = true }
    }

    @Volatile
    var boundPorts: List<Int> = emptyList()
        private set

    @Volatile
    var statusText: String = "inactive"
        private set

    fun isAlive(): Boolean = running.get() && listeners.any { !it.isClosed }

    fun start(
        listenPorts: List<Int>,
        targetHost: String,
        targetPort: Int,
        fakeSni: String = SniSpoofConfig.DEFAULT_FAKE_SNI,
        method: String = SniSpoofConfig.DEFAULT_METHOD,
    ): Result<List<Int>> {
        stop()
        val host = targetHost.trim().ifBlank { SniSpoofConfig.defaultConnectIp }
        val port = targetPort.takeIf { it in 1..65535 } ?: SniSpoofConfig.defaultConnectPort
        val normMethod = SniSpoofConfig.method(method)
        val ports = listenPorts.distinct().ifEmpty { listOf(PortAllocator.allocateTcp()) }

        val opened = mutableListOf<ServerSocket>()
        return try {
            for (p in ports) {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), p), 128)
                }
                opened += ss
            }
            listeners.addAll(opened)
            boundPorts = opened.map { it.localPort }
            running.set(true)

            for (ss in opened) {
                pool.execute { acceptLoop(ss, host, port, normMethod) }
            }

            statusText = "active -> $host:$port (sni=$fakeSni, method=$normMethod)"
            activeInstances.add(this)
            val line = "I/SniSpoof active on 127.0.0.1:${boundPorts.joinToString(",")} -> $host:$port (sni=$fakeSni, method=$normMethod)"
            LogBus.append(line)
            recordLog(line)
            Result.success(boundPorts)
        } catch (t: Throwable) {
            opened.forEach { runCatching { it.close() } }
            stop()
            statusText = "failed: ${t.message ?: "bind error"}"
            val err = "E/SniSpoof failed to bind 127.0.0.1:${ports.joinToString(",")}: ${t.message}"
            LogBus.append(err)
            recordLog(err)
            Result.failure(t)
        }
    }

    fun startSingle(
        listenPort: Int,
        targetHost: String,
        targetPort: Int,
        fakeSni: String = SniSpoofConfig.DEFAULT_FAKE_SNI,
        method: String = SniSpoofConfig.DEFAULT_METHOD,
    ): Result<Int> = start(listOf(listenPort), targetHost, targetPort, fakeSni, method).map { it.first() }

    fun stop() {
        running.set(false)
        boundPorts = emptyList()
        statusText = "inactive"
        activeInstances.remove(this)
        synchronized(listeners) {
            listeners.forEach { runCatching { it.close() } }
            listeners.clear()
        }
        activeSockets.forEach { runCatching { it.close() } }
        activeSockets.clear()
    }

    private fun acceptLoop(server: ServerSocket, targetHost: String, targetPort: Int, method: String) {
        while (running.get() && !server.isClosed) {
            val client = try {
                server.accept()
            } catch (_: IOException) {
                break
            }
            activeSockets.add(client)
            pool.execute { handleClient(client, targetHost, targetPort, method) }
        }
    }

    private fun handleClient(client: Socket, targetHost: String, targetPort: Int, method: String) {
        var upstream: Socket? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 12_000

            val up = Socket()
            upstream = up
            activeSockets.add(up)
            up.connect(InetSocketAddress(targetHost, targetPort), 8_000)
            up.tcpNoDelay = true

            val clientIn = client.getInputStream()
            val clientOut = client.getOutputStream()
            val upIn = up.getInputStream()
            val upOut = up.getOutputStream()

            val firstBuf = ByteArray(8192)
            val firstLen = clientIn.read(firstBuf)
            if (firstLen <= 0) return

            client.soTimeout = 0
            writeInitialPacket(upOut, firstBuf, firstLen, method)

            val doneDown = pool.submit {
                pump(upIn, clientOut, up, client)
            }
            pump(clientIn, upOut, client, up)
            runCatching { doneDown.get() }
        } catch (_: Throwable) {
            // Connection reset / closed during peer disconnect
        } finally {
            upstream?.let {
                activeSockets.remove(it)
                runCatching { it.close() }
            }
            activeSockets.remove(client)
            runCatching { client.close() }
        }
    }

    private fun pump(inp: InputStream, out: OutputStream, src: Socket, dst: Socket) {
        val buf = ByteArray(16 * 1024)
        try {
            while (!src.isClosed && !dst.isClosed) {
                val n = inp.read(buf)
                if (n < 0) break
                if (n > 0) {
                    out.write(buf, 0, n)
                    out.flush()
                }
            }
        } catch (_: IOException) {
            // Peer closed or timed out
        } finally {
            runCatching { dst.shutdownOutput() }
        }
    }

    internal fun writeInitialPacket(out: OutputStream, buf: ByteArray, len: Int, method: String) {
        if (!isTlsClientHello(buf, len)) {
            out.write(buf, 0, len)
            out.flush()
            return
        }

        val chunks = computeSplitOffsets(buf, len, method)
        var pos = 0
        for ((idx, end) in chunks.withIndex()) {
            val clamped = end.coerceIn(pos, len)
            if (clamped > pos) {
                out.write(buf, pos, clamped - pos)
                out.flush()
                pos = clamped
                if (pos < len) {
                    val delayMs = when (method) {
                        "seg2delay" -> 12L
                        "fragment" -> 4L
                        else -> if (idx < 6) 4L else 2L
                    }
                    runCatching { Thread.sleep(delayMs) }
                }
            }
        }
        if (pos < len) {
            out.write(buf, pos, len - pos)
            out.flush()
        }
    }

    internal fun computeSplitOffsets(buf: ByteArray, len: Int, method: String): List<Int> {
        val sni = findSniRange(buf, len)
        if (method == "seg2delay" && sni != null) {
            val mid = (sni.first + sni.last) / 2
            return listOf(mid.coerceAtLeast(1), len)
        }

        val cuts = mutableListOf<Int>()
        // Split early TLS record bytes first (before ClientHello body and SNI)
        var cursor = 0
        if (len > 5) {
            cuts += 5
            cursor = 5
        }
        val splitEnd = sni?.let { (it.last + 2).coerceAtMost(len) } ?: minOf(len, 256)
        val rng = ThreadLocalRandom.current()
        while (cursor < splitEnd) {
            val inSni = sni != null && cursor in sni
            val step = when {
                method == "sni_triplicate" && inSni -> 2
                method == "random_split" -> rng.nextInt(4, 15)
                method == "fragment" -> 8
                inSni -> 4
                else -> rng.nextInt(8, 22)
            }
            cursor = (cursor + step).coerceAtMost(len)
            cuts += cursor
        }
        if (cursor < len) cuts += len
        return cuts
    }

    internal fun isTlsClientHello(buf: ByteArray, len: Int): Boolean =
        len >= 44 && buf[0] == 0x16.toByte() && buf[1] == 0x03.toByte() && buf[5] == 0x01.toByte()

    internal fun findSniRange(buf: ByteArray, len: Int): IntRange? {
        if (!isTlsClientHello(buf, len)) return null
        return runCatching {
            // 5B record hdr + 4B handshake hdr + 2B version + 32B random = 43
            var p = 43
            if (p >= len) return null
            val sessLen = buf[p].toInt() and 0xFF
            p += 1 + sessLen
            if (p + 2 > len) return null
            val cipherLen = ((buf[p].toInt() and 0xFF) shl 8) or (buf[p + 1].toInt() and 0xFF)
            p += 2 + cipherLen
            if (p >= len) return null
            val compLen = buf[p].toInt() and 0xFF
            p += 1 + compLen
            if (p + 2 > len) return null
            val extTotal = ((buf[p].toInt() and 0xFF) shl 8) or (buf[p + 1].toInt() and 0xFF)
            p += 2
            val extEnd = (p + extTotal).coerceAtMost(len)
            while (p + 4 <= extEnd) {
                val extType = ((buf[p].toInt() and 0xFF) shl 8) or (buf[p + 1].toInt() and 0xFF)
                val extLen = ((buf[p + 2].toInt() and 0xFF) shl 8) or (buf[p + 3].toInt() and 0xFF)
                val dataStart = p + 4
                val dataEnd = (dataStart + extLen).coerceAtMost(extEnd)
                if (extType == 0x0000 && dataStart + 5 <= dataEnd) {
                    val nameStart = dataStart + 5
                    return nameStart until dataEnd
                }
                p = dataEnd
            }
            null
        }.getOrNull()
    }

    companion object {
        const val LEGACY_LOCAL_PORT = 40433
        private val threadSeq = AtomicInteger(0)

        private data class LeaseKey(val ip: String, val port: Int, val sni: String, val method: String)

        private val leaseLock = Any()
        private val activeInstances = java.util.concurrent.CopyOnWriteArrayList<SniSpoofDriver>()
        private var sharedDriver: SniSpoofDriver? = null
        private var sharedKey: LeaseKey? = null
        private var leaseHolders = 0
        @Volatile private var lastStatus = "inactive"
        private val logRing = ArrayDeque<String>(200)

        private fun recordLog(line: String) {
            synchronized(logRing) {
                if (logRing.size >= 200) logRing.removeFirst()
                logRing.addLast(line)
            }
        }

        fun statusSummary(): String {
            activeInstances.firstOrNull { it.isAlive() }?.let { return it.statusText }
            synchronized(leaseLock) {
                if (sharedDriver?.isAlive() == true) return lastStatus
                if (lastStatus.startsWith("failed:")) return lastStatus
            }
            return "inactive"
        }

        fun recentLog(): List<String> = synchronized(logRing) { logRing.toList() }

        fun lease(settings: AppSettings): (() -> Unit)? {
            val wanted = LeaseKey(
                ip = settings.rstaSpoofConnectIp.trim().ifEmpty { SniSpoofConfig.DEFAULT_CONNECT_IP },
                port = settings.rstaSpoofConnectPort.takeIf { it in 1..65535 } ?: SniSpoofConfig.DEFAULT_CONNECT_PORT,
                sni = settings.rstaSpoofFakeSni.trim().ifEmpty { SniSpoofConfig.DEFAULT_FAKE_SNI },
                method = SniSpoofConfig.method(settings.rstaSpoofMethod),
            )
            synchronized(leaseLock) {
                val alive = sharedDriver?.isAlive() == true && sharedKey == wanted
                if (!alive) {
                    sharedDriver?.stop()
                    val drv = SniSpoofDriver()
                    val ports = listOf(SniSpoofConfig.RSTA_LOCAL_PORT, LEGACY_LOCAL_PORT)
                    val res = drv.start(ports, wanted.ip, wanted.port, wanted.sni, wanted.method)
                    if (res.isFailure) {
                        // Try at least binding primary port 40443 if 40433 was occupied
                        val retry = drv.start(listOf(SniSpoofConfig.RSTA_LOCAL_PORT), wanted.ip, wanted.port, wanted.sni, wanted.method)
                        if (retry.isFailure) {
                            lastStatus = "failed: ${retry.exceptionOrNull()?.message ?: "port unavailable"}"
                            return null
                        }
                    }
                    sharedDriver = drv
                    sharedKey = wanted
                    lastStatus = "active -> ${wanted.ip}:${wanted.port} (sni=${wanted.sni}, method=${wanted.method})"
                }
                leaseHolders++
            }
            return {
                synchronized(leaseLock) {
                    if (leaseHolders > 0) leaseHolders--
                    if (leaseHolders == 0) {
                        sharedDriver?.stop()
                        sharedDriver = null
                        sharedKey = null
                        lastStatus = "inactive"
                    }
                }
            }
        }
    }
}
