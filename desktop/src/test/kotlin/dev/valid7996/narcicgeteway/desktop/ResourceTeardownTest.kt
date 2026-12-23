package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.core.SocksTunBridge
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.domain.tunnelbear.OpenVpnSplitRelay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ResourceTeardownTest {
    private fun lingeringThreadSummary(prefix: String, timeoutMs: Long = 2_000L): Pair<Int, String> {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val alive = Thread.getAllStackTraces().keys.count { it.name.startsWith(prefix) && it.isAlive }
            if (alive == 0) return 0 to ""
            Thread.sleep(25)
        }
        val traces = Thread.getAllStackTraces()
            .filterKeys { it.name.startsWith(prefix) && it.isAlive }
        val desc = traces.entries.joinToString("\n") { (t, stack) ->
            "${t.name} [${t.state}]: " + stack.take(6).joinToString(" <- ") { "${it.className}.${it.methodName}:${it.lineNumber}" }
        }
        return traces.size to desc
    }

    @Test
    fun `cancelling active HTTP probe aborts stalling socket without waiting for timeout`() = runBlocking {
        val previousKind = VpnManager.activeKind.value
        val previousSocks = VpnManager.activeSocksPort
        val previousProbe = VpnManager.deviceVpnProbe
        val acceptedLatch = CountDownLatch(1)
        val serverSocketRef = AtomicReference<Socket?>(null)
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val acceptThread = Thread {
            runCatching {
                val client = server.accept()
                serverSocketRef.set(client)
                acceptedLatch.countDown()
                // Hold connection open silently unless peer closes it.
                runCatching {
                    val buf = ByteArray(1024)
                    while (client.getInputStream().read(buf) >= 0) {
                        // discard HTTP request bytes and keep stalling
                    }
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            VpnManager.activeSocksPort = null
            VpnManager.deviceVpnProbe = { false }
            VpnManager.setActiveKind(VpnManager.KIND_IKEV2)
            val probeJob = launch(Dispatchers.IO) {
                PingService.realDelayOfActiveConnection("http://127.0.0.1:${server.localPort}/generate_204")
            }

            assertTrue(acceptedLatch.await(3, TimeUnit.SECONDS), "HTTP probe should connect to local server")

            val startNs = System.nanoTime()
            probeJob.cancelAndJoin()
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

            assertTrue(
                elapsedMs < 1_000L,
                "Expected cancelled probe to abort under 1000ms (read timeout is 4000ms), took ${elapsedMs}ms",
            )
            assertTrue(probeJob.isCancelled)
        } finally {
            VpnManager.setActiveKind(previousKind)
            VpnManager.activeSocksPort = previousSocks
            VpnManager.deviceVpnProbe = previousProbe
            runCatching { serverSocketRef.get()?.close() }
            runCatching { server.close() }
            acceptThread.join(1_000L)
        }
    }

    @Test
    fun `OpenVpnSplitRelay close unblocks active sessions and leaves zero threads`() {
        val upstreamServer = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val upstreamSockets = mutableListOf<Socket>()
        val upstreamAcceptor = Thread {
            while (!upstreamServer.isClosed) {
                val sock = runCatching { upstreamServer.accept() }.getOrNull() ?: break
                synchronized(upstreamSockets) { upstreamSockets += sock }
            }
        }.apply { isDaemon = true; start() }

        try {
            repeat(6) {
                val acceptedSignal = CountDownLatch(1)
                val relay = OpenVpnSplitRelay(
                    hosts = listOf("127.0.0.1"),
                    port = upstreamServer.localPort,
                )
                relay.start()

                val client = Socket("127.0.0.1", relay.localPort)
                client.soTimeout = 1_500
                // Send enough bytes so OpenVpnSplitRelay enters upSplit pause/stream path cleanly.
                client.getOutputStream().write(byteArrayOf(0x00, 0x0E) + ByteArray(64))
                client.getOutputStream().flush()
                Thread {
                    runCatching { client.getInputStream().read() }
                    acceptedSignal.countDown()
                }.apply { isDaemon = true; start() }

                Thread.sleep(60)
                relay.close()
                assertTrue(
                    acceptedSignal.await(1_500, TimeUnit.MILLISECONDS),
                    "Relay client socket should unblock when OpenVpnSplitRelay closes",
                )
                runCatching { client.close() }
            }

            val (lingering, traces) = lingeringThreadSummary("ovpn-split-")
            assertEquals(0, lingering, "Expected zero lingering ovpn-split-* threads after closing relays:\n$traces")
        } finally {
            synchronized(upstreamSockets) {
                upstreamSockets.forEach { runCatching { it.close() } }
            }
            runCatching { upstreamServer.close() }
            upstreamAcceptor.join(1_000L)
        }
    }

    @Test
    fun `SocksTunBridge stop closes active sockets and leaves zero bridge threads`() {
        val blackholeUpstream = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val upstreamAccepted = AtomicReference<CountDownLatch>(CountDownLatch(1))
        val upstreamClients = mutableListOf<Socket>()
        val upstreamAcceptor = Thread {
            while (!blackholeUpstream.isClosed) {
                val s = runCatching { blackholeUpstream.accept() }.getOrNull() ?: break
                synchronized(upstreamClients) { upstreamClients += s }
                upstreamAccepted.get().countDown()
            }
        }.apply { isDaemon = true; start() }

        try {
            repeat(5) {
                upstreamAccepted.set(CountDownLatch(1))
                val port = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { it.localPort }
                val bridge = SocksTunBridge(
                    listenHost = "127.0.0.1",
                    listenPort = port,
                    upstreamHost = "127.0.0.1",
                    upstreamPort = blackholeUpstream.localPort,
                )
                assertTrue(bridge.start(), "Bridge should start on ephemeral port $port")

                val client = Socket("127.0.0.1", port)
                client.soTimeout = 1_500
                val out = client.getOutputStream()
                val inp = client.getInputStream()
                out.write(byteArrayOf(0x05, 0x01, 0x00))
                out.flush()
                assertEquals(0x05, inp.read())
                assertEquals(0x00, inp.read())

                // Ask bridge to connect to blackhole upstream so upstream handshake blocks.
                out.write(byteArrayOf(0x05, 0x01, 0x00, 0x01, 1, 2, 3, 4, 0x01, 0xBB.toByte()))
                out.flush()
                assertTrue(
                    upstreamAccepted.get().await(2, TimeUnit.SECONDS),
                    "Upstream should accept bridge socket",
                )

                val clientClosed = CountDownLatch(1)
                Thread {
                    runCatching { while (inp.read() >= 0) Unit }
                    clientClosed.countDown()
                }.apply { isDaemon = true; start() }

                bridge.stop()
                assertFalse(bridge.isRunning)
                assertTrue(
                    clientClosed.await(1_500, TimeUnit.MILLISECONDS),
                    "Client socket should unblock when SocksTunBridge stops",
                )
                runCatching { client.close() }
            }

            val (lingering, traces) = lingeringThreadSummary("socks-bridge")
            assertEquals(0, lingering, "Expected zero lingering socks-bridge threads after stopping bridge:\n$traces")
        } finally {
            synchronized(upstreamClients) {
                upstreamClients.forEach { runCatching { it.close() } }
            }
            runCatching { blackholeUpstream.close() }
            upstreamAcceptor.join(1_000L)
        }
    }
}
