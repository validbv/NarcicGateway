package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesProfile
import dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesRegion
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Runs the bundled `opera-proxy` core (Opera's free SurfEasy proxy) in SOCKS mode.
 * The connection manager wraps it with the shared HTTP + traffic-statistics bridge,
 * exactly like the Geph and WARP drivers.
 */
class GoleNargesDriver {
    private var process: ManagedProcess? = null
    private val probeLock = Mutex()
    private val activeBypassHosts = ConcurrentHashMap.newKeySet<String>().apply {
        add(API_HOST)
    }

    fun isAvailable(): Boolean = EngineWorkspace.extractBinary("gole-narges") != null

    fun currentBypassHosts(): Set<String> = activeBypassHosts.toSet()

    fun start(profile: GoleNargesProfile, preferredSocksPort: Int? = null): Result<Int> {
        stop()
        val bin = EngineWorkspace.extractBinary("gole-narges")
            ?: return Result.failure(IllegalStateException(MISSING_BINARY))

        val socksPort = PortAllocator.allocateTcp(preferredSocksPort)
        val work = HostOs.workDir("golenarges").apply { mkdirs() }
        activeBypassHosts.clear()
        activeBypassHosts.add(API_HOST)

        val proc = ProcessSupervisor.start(
            tag = "GoleNarges",
            command = listOf(bin.absolutePath) + buildArgs(profile, socksPort),
            workingDir = work,
            env = mapOf("HOME" to work.absolutePath),
            onLine = { line ->
                parseSelectedHost(line)?.let { activeBypassHosts.add(it) }
            },
        )
        process = proc

        if (!proc.waitForTcpPort(socksPort, timeoutMs = 60_000L)) {
            val out = proc.recentOutput(12)
            stop()
            return Result.failure(IllegalStateException("Daffodil did not become ready: $out"))
        }

        LogBus.append("I/GoleNarges ready on socks=$socksPort region=${profile.region.cliValue}")
        return Result.success(socksPort)
    }

    fun isAlive(): Boolean = process?.isAlive == true

    fun stop() {
        process?.stop()
        process = null
    }

    suspend fun measureRegion(region: GoleNargesRegion): Long = withContext(Dispatchers.IO) {
        val bin = EngineWorkspace.extractBinary("gole-narges") ?: return@withContext -1L
        probeLock.withLock {
            val socksPort = PortAllocator.allocateTcp()
            val work = HostOs.workDir("golenarges").apply { mkdirs() }
            val proc = ProcessSupervisor.start(
                tag = "GoleNargesProbe",
                command = listOf(bin.absolutePath) + buildArgs(GoleNargesProfile(region = region), socksPort),
                workingDir = work,
                env = mapOf("HOME" to work.absolutePath),
                logToBus = false,
            )
            try {
                if (!proc.waitForTcpPort(socksPort, timeoutMs = 45_000L)) return@withLock -1L
                httpOverSocksDelay(socksPort)
            } finally {
                proc.stop()
            }
        }
    }

    private fun buildArgs(profile: GoleNargesProfile, socksPort: Int): List<String> = buildList {
        profile.region.desktopCountry()?.let { code ->
            add("-country"); add(code)
        }
        add("-bind-address"); add("127.0.0.1:$socksPort")
        add("-socks-mode")
        val upstream = profile.upstreamSocksPort
        if (upstream != null && upstream in 1..65535) {
            add("-proxy"); add("socks5://127.0.0.1:$upstream")
        }
    }

    private fun parseSelectedHost(line: String): String? {
        val marker = "Selected endpoint address:"
        val idx = line.indexOf(marker)
        if (idx < 0) return null
        val endpoint = line.substring(idx + marker.length).trim()
        val host = endpoint.substringBeforeLast(':').removeSurrounding("[", "]").trim()
        return host.takeIf { it.isNotEmpty() }
    }

    private fun httpOverSocksDelay(socksPort: Int): Long {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
        for (url in listOf("https://api.ipify.org/", "http://cp.cloudflare.com/generate_204")) {
            val started = System.nanoTime()
            val ms = runCatching {
                val conn = (URL(url).openConnection(proxy) as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    instanceFollowRedirects = false
                }
                try {
                    val code = conn.responseCode
                    if (code in 200..399) ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L) else -1L
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(-1L)
            if (ms > 0L) return ms
        }
        return -1L
    }

    companion object {
        private const val API_HOST = "api2.sec-tunnel.com"

        val MISSING_BINARY: String
            get() = "Daffodil core (opera-proxy) is missing from this build; the native workflow bundles it."
    }
}
