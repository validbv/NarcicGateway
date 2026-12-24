package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.desktop.engines.DnsEngineLogTracker
import dev.valid7996.narcicgeteway.desktop.engines.DnsTunnelDriver
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopConnectionManager
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopGeoAssets
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopKeyValueStore
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopPlanner
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.desktop.sys.TunController
import dev.valid7996.narcicgeteway.domain.config.MasterDnsProfile
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.config.WhiteDnsProfile
import dev.valid7996.narcicgeteway.domain.config.WhiteDnsSettings
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.Base64
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A stand-in DNS engine process: reads the generated -config/-resolvers files like the upstream
 * clients, prints their log lines, and opens a real local SOCKS5 listener. Behaviour is keyed by
 * markers in the tunnel domain so failure paths can be driven end to end.
 */
object FakeDnsEngine {
    @JvmStatic
    fun main(args: Array<String>) {
        var configPath = ""
        var resolversPath = ""
        var i = 0
        while (i < args.size) {
            when (args[i]) {
                "-config" -> configPath = args.getOrElse(i + 1) { "" }
                "-resolvers" -> resolversPath = args.getOrElse(i + 1) { "" }
            }
            i++
        }
        val config = File(configPath).readText()
        val resolvers = File(resolversPath).readLines().map { it.trim() }.filter { it.isNotEmpty() }
        val port = Regex("""LISTEN_PORT\s*=\s*(\d+)""").find(config)?.groupValues?.get(1)?.toInt()
            ?: Regex(""""listen"\s*:\s*"127\.0\.0\.1:(\d+)"""").find(config)?.groupValues?.get(1)?.toInt()
            ?: error("no listen port in config")
        val firstResolver = resolvers.firstOrNull() ?: "203.0.113.9"

        fun out(line: String) {
            println(line)
            System.out.flush()
        }

        when {
            "fail-noresolver" in config -> {
                out("Rejected (1/1): t.example.com via $firstResolver | totals: valid=0, rejected=1")
                out("No valid connections found after MTU testing!")
                Thread.sleep(60_000)
            }
            "fail-session" in config -> {
                out("Accepted (1/1): t.example.com via $firstResolver | totals: valid=1, rejected=0")
                repeat(3) { out("Session initialization failed: server refused") }
                Thread.sleep(60_000)
            }
            "stall" in config -> {
                out("WD_PROGRESS phase=probing completed=1 total=10 valid=0")
                Thread.sleep(60_000)
            }
            else -> {
                val cottenMax = "cottenmax" in config
                val soar = "\"zone\"" in config
                val server = ServerSocket(port, 16, InetAddress.getByName("127.0.0.1"))
                thread(isDaemon = true) { acceptLoop(server) }
                if (soar) {
                    out("WD_RESOLVERS active=203.0.113.9 standby=- valid=203.0.113.9")
                    out("SOAR_READY authenticated=1 https=1")
                    out("WD_PROGRESS phase=connected percent=100")
                } else if (cottenMax) {
                    out("WD_PROGRESS phase=probing completed=1 total=1 valid=1")
                    Thread.sleep(900)
                    out("Accepted (1/1): t.example.com via $firstResolver | totals: valid=1, rejected=0")
                    out("WD_PROGRESS phase=connected percent=100")
                } else {
                    out("<green>Accepted (1/2): t.example.com via <cyan>$firstResolver</cyan> | totals: valid=<green>1</green>, rejected=0</green>")
                    out("Session Initialized Successfully (ID: 7)")
                }
                Thread.sleep(60_000)
            }
        }
    }

    private fun acceptLoop(server: ServerSocket) {
        while (true) {
            val client = runCatching { server.accept() }.getOrNull() ?: return
            thread(isDaemon = true) { handleSocks(client) }
        }
    }

    private fun handleSocks(client: Socket) {
        client.use { c ->
            val inp = c.getInputStream()
            val out = c.getOutputStream()
            val greeting = ByteArray(3)
            if (!readFully(inp, greeting)) return
            if (greeting[0].toInt() != 5) return
            out.write(byteArrayOf(5, 0)); out.flush()
            val header = ByteArray(4)
            if (!readFully(inp, header)) return
            val host = when (header[3].toInt()) {
                1 -> ByteArray(4).also { readFully(inp, it) }.joinToString(".") { (it.toInt() and 0xFF).toString() }
                3 -> {
                    val len = inp.read()
                    String(ByteArray(len).also { readFully(inp, it) }, Charsets.US_ASCII)
                }
                else -> return
            }
            val portBytes = ByteArray(2).also { readFully(inp, it) }
            val targetPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)
            Socket().use { target ->
                target.connect(InetSocketAddress(host, targetPort), 3_000)
                out.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0)); out.flush()
                val up = thread(isDaemon = true) {
                    runCatching { inp.copyTo(target.getOutputStream()) }
                    runCatching { target.shutdownOutput() }
                }
                runCatching { target.getInputStream().copyTo(out) }
                up.join(1_000)
            }
        }
    }

    private fun readFully(inp: java.io.InputStream, buf: ByteArray): Boolean {
        var read = 0
        while (read < buf.size) {
            val n = inp.read(buf, read, buf.size - read)
            if (n < 0) return false
            read += n
        }
        return true
    }
}

class DesktopDnsEnginesTest {
    private fun driver(
        workRoot: File,
        binaryAvailable: Boolean = true,
    ): DnsTunnelDriver = DnsTunnelDriver(
        binaryFor = { if (binaryAvailable) File("fake-engine") else null },
        workRoot = workRoot,
        bundledResolvers = { listOf("203.0.113.1", "203.0.113.2") },
        systemResolvers = { listOf("192.168.1.1") },
        fastestResolvers = { candidates, count, _, _ -> candidates.take(count) },
        processStarter = { tag, command, dir, onLine ->
            val javaExe = File(System.getProperty("java.home"), "bin/java" + if (isWindows()) ".exe" else "")
            ProcessSupervisor.start(
                tag = tag,
                command = listOf(
                    javaExe.absolutePath, "-cp", System.getProperty("java.class.path"),
                    FakeDnsEngine::class.java.name,
                ) + command.drop(1),
                workingDir = dir,
                onLine = onLine,
            )
        },
    )

    private fun isWindows(): Boolean = System.getProperty("os.name").orEmpty().lowercase().contains("win")

    private fun tempRoot(): File = Files.createTempDirectory("dns-driver-test").toFile()

    private fun echoServer(): Pair<ServerSocket, Thread> {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val t = thread(isDaemon = true) {
            runCatching {
                server.accept().use { s ->
                    val buf = ByteArray(64)
                    val n = s.getInputStream().read(buf)
                    if (n > 0) {
                        s.getOutputStream().write(buf, 0, n)
                        s.getOutputStream().flush()
                    }
                }
            }
        }
        return server to t
    }

    private fun socksEcho(socksPort: Int, targetPort: Int): String {
        Socket().use { s ->
            s.connect(InetSocketAddress("127.0.0.1", socksPort), 3_000)
            s.soTimeout = 3_000
            val out = s.getOutputStream()
            val inp = s.getInputStream()
            out.write(byteArrayOf(5, 1, 0)); out.flush()
            val greeting = ByteArray(2); inp.read(greeting)
            assertEquals(5, greeting[0].toInt()); assertEquals(0, greeting[1].toInt())
            out.write(
                byteArrayOf(5, 1, 0, 1, 127, 0, 0, 1, (targetPort ushr 8).toByte(), (targetPort and 0xFF).toByte()),
            )
            out.flush()
            val reply = ByteArray(10)
            var read = 0
            while (read < reply.size) {
                val n = inp.read(reply, read, reply.size - read)
                assertTrue(n > 0, "SOCKS reply closed early")
                read += n
            }
            assertEquals(0, reply[1].toInt(), "SOCKS CONNECT must succeed")
            out.write("ping".toByteArray()); out.flush()
            val echoed = ByteArray(4)
            read = 0
            while (read < echoed.size) {
                val n = inp.read(echoed, read, echoed.size - read)
                assertTrue(n > 0, "echo closed early")
                read += n
            }
            return String(echoed)
        }
    }

    @Test
    fun `masterdns starts a local socks5, bypasses only accepted resolvers and cleans up`() {
        val root = tempRoot()
        val driver = driver(root)
        val (echo, echoThread) = echoServer()
        try {
            val started = driver.startMasterDns(
                MasterDnsProfile(
                    domains = "t.example.com",
                    encryptionKey = "secret-key",
                    resolvers = "198.51.100.53, 198.51.100.54",
                ),
                AppSettings(),
                preferredPort = 0,
                idleTimeoutMs = 10_000,
                maxTimeoutMs = 20_000,
            ).getOrThrow()

            assertTrue(started.socksPort > 0)
            assertEquals(listOf("198.51.100.53"), started.bypassRoutes)
            assertEquals("ping", socksEcho(started.socksPort, echo.localPort))

            val cfg = File(root, "masterdns").listFiles()!!.single { it.name.endsWith(".toml") }
            val text = cfg.readText()
            assertTrue("LISTEN_IP = \"127.0.0.1\"" in text, text)
            assertTrue("LISTEN_PORT = ${started.socksPort}" in text, text)
            assertTrue("PROTOCOL_TYPE = \"SOCKS5\"" in text, text)
            assertTrue("SOCKS5_AUTH = false" in text, text)

            driver.stop()
            assertFalse(driver.isAlive())
            assertTrue(File(root, "masterdns").listFiles()!!.none { it.name.startsWith(".dns-") })
            assertFalse(DnsTunnelDriver.socks5Accepts(started.socksPort, timeoutMs = 300))
        } finally {
            driver.stop()
            runCatching { echo.close() }
            echoThread.join(1_000)
        }
    }

    @Test
    fun `whitedns storm starts locally and extra toml cannot move the listener`() {
        val root = tempRoot()
        val driver = driver(root)
        try {
            val started = driver.startWhiteDns(
                WhiteDnsProfile(
                    engine = WhiteDnsProfile.ENGINE_STORM,
                    domains = "t.example.com",
                    encryptionKey = "secret-key",
                    resolvers = "198.51.100.53",
                    extraToml = "LISTEN_IP = \"0.0.0.0\"\nLISTEN_PORT = 1\nSTARTUP_MODE = \"ask\"\nSOCKS5_AUTH = true",
                ),
                AppSettings(),
                preferredPort = 0,
                idleTimeoutMs = 10_000,
                maxTimeoutMs = 20_000,
            ).getOrThrow()
            assertTrue(started.socksPort > 1024)
            assertEquals(listOf("198.51.100.53"), started.bypassRoutes)
            val cfg = File(root, "whitedns/stormdns").listFiles()!!.single { it.name.endsWith(".toml") }
            val text = cfg.readText()
            assertTrue("LISTEN_IP = \"127.0.0.1\"" in text, text)
            assertTrue("LISTEN_PORT = ${started.socksPort}" in text, text)
            assertTrue("STARTUP_MODE = \"resolvers\"" in text, text)
            assertTrue("SOCKS5_AUTH = false" in text, text)
        } finally {
            driver.stop()
        }
    }

    @Test
    fun `cottenmax is not ready until the engine reports connected`() {
        val root = tempRoot()
        val driver = driver(root)
        try {
            val begin = System.currentTimeMillis()
            val started = driver.startWhiteDns(
                WhiteDnsProfile(
                    engine = WhiteDnsProfile.ENGINE_COTTEN,
                    domains = "t.example.com",
                    encryptionKey = "secret-key",
                    resolvers = "198.51.100.53",
                    tunnelMode = "cottenmax",
                ),
                AppSettings(),
                preferredPort = 0,
                idleTimeoutMs = 10_000,
                maxTimeoutMs = 20_000,
            ).getOrThrow()
            val elapsed = System.currentTimeMillis() - begin
            assertTrue(elapsed >= 800, "returned after ${elapsed}ms, before the connected marker")
            assertEquals(listOf("198.51.100.53"), started.bypassRoutes)
        } finally {
            driver.stop()
        }
    }

    @Test
    fun `soar starts with bundled resolvers and bypasses its active path`() {
        val root = tempRoot()
        val driver = driver(root)
        try {
            val key = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
            val started = driver.startWhiteDns(
                WhiteDnsProfile(
                    engine = WhiteDnsProfile.ENGINE_SOAR,
                    domains = "t.example.com",
                    encryptionKey = key,
                ),
                AppSettings(),
                preferredPort = 0,
                idleTimeoutMs = 10_000,
                maxTimeoutMs = 20_000,
            ).getOrThrow()
            assertEquals(listOf("203.0.113.9"), started.bypassRoutes)
            assertTrue(started.resolverEntries.first() == "8.8.8.8")
            val cfg = File(root, "whitedns/soar").listFiles()!!.single { it.name.endsWith(".json") }
            assertTrue("\"listen\": \"127.0.0.1:${started.socksPort}\"" in cfg.readText())
            assertTrue("192.168.1.1" in cfg.readText(), "system resolvers must reach the Soar config")
        } finally {
            driver.stop()
        }
    }

    @Test
    fun `no usable resolver, session refusal, stall and missing binary fail cleanly`() {
        val root = tempRoot()

        val noResolver = driver(root).startMasterDns(
            MasterDnsProfile(domains = "fail-noresolver.example.com", encryptionKey = "k", resolvers = "198.51.100.53"),
            AppSettings(), preferredPort = 0, idleTimeoutMs = 10_000, maxTimeoutMs = 20_000,
        )
        assertTrue(noResolver.isFailure)
        assertTrue("no usable resolver" in noResolver.exceptionOrNull()!!.message!!)
        assertTrue(File(root, "masterdns").listFiles()!!.none { it.name.startsWith(".dns-") })

        val refused = driver(root).startWhiteDns(
            WhiteDnsProfile(domains = "fail-session.example.com", encryptionKey = "k", resolvers = "198.51.100.53"),
            AppSettings(), preferredPort = 0, idleTimeoutMs = 10_000, maxTimeoutMs = 20_000,
        )
        assertTrue(refused.isFailure)
        assertTrue("refused the session" in refused.exceptionOrNull()!!.message!!)

        val stalled = driver(root).startMasterDns(
            MasterDnsProfile(domains = "stall.example.com", encryptionKey = "k", resolvers = "198.51.100.53"),
            AppSettings(), preferredPort = 0, idleTimeoutMs = 700, maxTimeoutMs = 20_000,
        )
        assertTrue(stalled.isFailure)
        assertTrue("stalled" in stalled.exceptionOrNull()!!.message!!)

        val missing = driver(root, binaryAvailable = false).startMasterDns(
            MasterDnsProfile(domains = "t.example.com", encryptionKey = "k", resolvers = "198.51.100.53"),
            AppSettings(), preferredPort = 0,
        )
        assertTrue(missing.isFailure)
        assertTrue("missing from this desktop build" in missing.exceptionOrNull()!!.message!!)
    }

    @Test
    fun `resolver plans mirror android choice`() {
        val bundled = listOf("203.0.113.1")
        val master = MasterDnsProfile(domains = "t.example.com", encryptionKey = "k", resolvers = "198.51.100.1")

        val (global, _) = DnsTunnelDriver.masterResolverPlan(
            master,
            AppSettings(dnsGlobalResolverEnabled = true, dnsGlobalResolvers = "198.51.100.9"),
            bundled,
        )
        assertEquals("198.51.100.9", global.resolvers)

        val (own, ownPool) = DnsTunnelDriver.masterResolverPlan(master, AppSettings(), bundled)
        assertEquals("198.51.100.1", own.resolvers)
        assertTrue(ownPool.isEmpty())

        val (fallback, fallbackPool) = DnsTunnelDriver.masterResolverPlan(
            master.copy(resolvers = ""), AppSettings(), bundled,
        )
        assertEquals("203.0.113.1", fallback.resolvers)
        assertEquals(bundled, fallbackPool)

        val white = WhiteDnsProfile(domains = "t.example.com", encryptionKey = "k")
        assertEquals(
            listOf("198.51.100.7"),
            DnsTunnelDriver.whiteResolverPlan(
                white,
                AppSettings(whiteDns = WhiteDnsSettings(resolvers = "198.51.100.7")),
                bundled,
            ),
        )
        assertEquals(bundled, DnsTunnelDriver.whiteResolverPlan(white, AppSettings(), bundled))
        assertEquals(
            listOf("198.51.100.8"),
            DnsTunnelDriver.whiteResolverPlan(
                white.copy(resolvers = "198.51.100.8, not-an-ip.example"),
                AppSettings(),
                bundled,
            ),
        )
    }

    @Test
    fun `bypass routes prefer accepted resolvers and keep cidr`() {
        assertEquals(
            listOf("198.51.100.53"),
            DnsTunnelDriver.bypassRoutes(listOf("198.51.100.53", "198.51.100.54"), listOf("198.51.100.53:53")),
        )
        assertEquals(
            listOf("198.51.100.0/24", "203.0.113.1"),
            DnsTunnelDriver.bypassRoutes(listOf("198.51.100.77/24", "203.0.113.1:53", "[2001:db8::1]:53"), emptyList()),
        )
        assertEquals("198.51.100.0/24", TunController.normalizeBypassRoute("198.51.100.77/24"))
        assertEquals(null, TunController.normalizeBypassRoute("198.51.100.1; rm -rf /"))
        assertEquals("198.51.100.0" to "255.255.255.0", TunController.routeNetworkAndMask("198.51.100.0/24"))
        val linux = TunController.bypassRouteCommands(
            listOf("198.51.100.53", "203.0.113.0/24"), "192.168.1.1", "eth0", isMacos = false, add = true,
        )
        assertEquals(
            listOf(
                "ip route replace 198.51.100.53/32 via 192.168.1.1 dev eth0 >/dev/null 2>&1 || true",
                "ip route replace 203.0.113.0/24 via 192.168.1.1 dev eth0 >/dev/null 2>&1 || true",
            ),
            linux,
        )
    }

    @Test
    fun `tun dns servers never collide with bypass routes`() {
        val dns = DesktopConnectionManager.tunDnsServers(
            AppSettings(vpnDns = "8.8.8.8"),
            listOf("8.8.8.8", "1.1.1.1"),
        )
        assertFalse("8.8.8.8" in dns)
        assertFalse("1.1.1.1" in dns)
        assertTrue(dns.isNotEmpty())
    }

    @Test
    fun `log tracker reads upstream lines`() {
        val tracker = DnsEngineLogTracker()
        tracker.feed("<green>Accepted (3/10): t.example.com via <cyan>198.51.100.53</cyan> | totals: valid=<green>2</green>, rejected=1</green>")
        assertEquals(3, tracker.checked)
        assertEquals(10, tracker.total)
        assertEquals(2, tracker.usable)
        assertEquals(listOf("198.51.100.53"), tracker.acceptedResolvers())

        tracker.feed("2026/12/24 21:00:00 [ERROR] Session initialization failed: busy")
        assertEquals(1, tracker.sessionFailures)
        tracker.feed("Session Initialized Successfully (ID: 3)")
        assertEquals(0, tracker.sessionFailures)
        assertTrue(tracker.tunnelReady)

        tracker.feed("WD_RESOLVERS active=203.0.113.1,203.0.113.2 standby=- valid=203.0.113.1")
        assertTrue("203.0.113.2" in tracker.acceptedResolvers())
    }

    @Test
    fun `planner plans masterdns and whitedns and refuses them in cross chains`() {
        val tmp = Files.createTempDirectory("dns-planner-test").toFile()
        val store = DesktopKeyValueStore(tmp.resolve("store.json"))
        val settings = DesktopSettingsRepository(store)
        val config = ConfigRepository(store)
        val planner = DesktopPlanner(config, settings, DesktopGeoAssets(tmp.resolve("geo")))

        val master = VpnProfile.fromMasterDns(
            MasterDnsProfile(domains = "t.example.com", encryptionKey = "k", resolvers = "198.51.100.53"),
            id = "m1", addedAt = 0L, name = "Master",
        )
        assertTrue(planner.plan(master) is DesktopPlanner.Plan.MasterDns)

        val white = VpnProfile.fromWhiteDns(
            WhiteDnsProfile(domains = "t.example.com", encryptionKey = "k", resolvers = "198.51.100.53"),
            id = "w1", addedAt = 0L, name = "White",
        )
        val whitePlan = planner.plan(white)
        assertTrue(whitePlan is DesktopPlanner.Plan.WhiteDns, "was $whitePlan")

        val invalid = VpnProfile.fromWhiteDns(
            WhiteDnsProfile(domains = "", encryptionKey = ""),
            id = "w2", addedAt = 0L, name = "Broken",
        )
        assertTrue(planner.plan(invalid) is DesktopPlanner.Plan.Failure)

        val storedMaster = config.addMasterDns(
            MasterDnsProfile(domains = "t.example.com", encryptionKey = "k", resolvers = "198.51.100.53"),
            name = "Master",
        )
        val storedTor = config.addTor()
        val chain = config.addCrossChain(storedMaster.id, storedTor.id, name = "Chain")
        val chainPlan = planner.plan(chain)
        assertTrue(chainPlan is DesktopPlanner.Plan.Failure, "was $chainPlan")
        assertTrue("cross-chain" in (chainPlan as DesktopPlanner.Plan.Failure).message.lowercase())
    }
}
