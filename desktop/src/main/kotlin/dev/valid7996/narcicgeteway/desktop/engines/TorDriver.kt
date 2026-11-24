package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.tor.TorConfigBuilder
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

class TorDriver {
    private var process: ManagedProcess? = null

    fun start(
        settings: AppSettings,
        preferredSocksPort: Int,
        upstreamSocksPort: Int? = null,
    ): Result<Int> {
        stop()
        val torBin = EngineWorkspace.ensureTorTree()
            ?: return Result.failure(IllegalStateException("Tor runtime tree is missing from desktop resources"))

        val torDir = torBin.parentFile
        val dataDir = HostOs.workDir("tor-data").apply { mkdirs() }
        val socksPort = PortAllocator.allocateTcp(preferredSocksPort)
        val controlPort = PortAllocator.allocateTcp(exclude = setOf(socksPort))

        val ptDir = File(torDir, "pt")
        val lyrebird = File(ptDir, HostOs.current.exeName("lyrebird")).takeIf { it.exists() }?.absolutePath
        val conjure = File(ptDir, HostOs.current.exeName("conjure-client")).takeIf { it.exists() }?.absolutePath
        val dnstt = EngineWorkspace.extractBinary("zeddns")?.absolutePath

        val transports = TorConfigBuilder.Transports(
            obfs = lyrebird,
            snowflake = lyrebird,
            conjure = conjure,
            dnstt = dnstt,
        )

        val torrcBody = TorConfigBuilder.build(
            settings = settings,
            nativeLibDir = torDir.absolutePath,
            torDir = torDir,
            dataDir = dataDir,
            upstreamSocksPort = upstreamSocksPort,
            transports = transports,
            socksPort = socksPort,
        ) + "\nControlPort 127.0.0.1:$controlPort\n"

        val torrc = File(HostOs.workDir("tor"), "torrc").apply {
            parentFile.mkdirs()
            writeText(torrcBody)
        }

        val env = when (HostOs.current) {
            HostOs.LINUX -> mapOf("LD_LIBRARY_PATH" to torDir.absolutePath)
            HostOs.MACOS -> mapOf("DYLD_LIBRARY_PATH" to torDir.absolutePath)
            HostOs.WINDOWS -> emptyMap()
        }

        var bootstrapped = false
        val proc = ProcessSupervisor.start(
            tag = "Tor",
            command = listOf(torBin.absolutePath, "-f", torrc.absolutePath),
            workingDir = torDir,
            env = env,
        ) { line ->
            if ("Bootstrapped 100%" in line) bootstrapped = true
        }
        process = proc

        if (!proc.waitForTcpPort(socksPort, timeoutMs = 20_000L)) {
            val out = proc.recentOutput(8)
            stop()
            return Result.failure(IllegalStateException("Tor failed to open SOCKS port: $out"))
        }

        val deadline = System.currentTimeMillis() + 75_000L
        while (!bootstrapped && System.currentTimeMillis() < deadline && proc.isAlive) {
            val pct = queryBootstrapProgress(controlPort)
            if (pct >= 100) {
                bootstrapped = true
                break
            }
            Thread.sleep(350)
        }

        if (!proc.isAlive) {
            val out = proc.recentOutput(10)
            stop()
            return Result.failure(IllegalStateException("Tor exited prematurely: $out"))
        }

        LogBus.append("I/Tor ready on 127.0.0.1:$socksPort (bootstrapped=$bootstrapped)")
        return Result.success(socksPort)
    }

    private fun queryBootstrapProgress(controlPort: Int): Int = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress("127.0.0.1", controlPort), 500)
            s.soTimeout = 600
            val out = s.getOutputStream().bufferedWriter()
            val inp = s.getInputStream().bufferedReader()
            out.write("AUTHENTICATE \"\"\r\nGETINFO status/bootstrap-phase\r\nQUIT\r\n")
            out.flush()
            val text = inp.readText()
            Regex("PROGRESS=(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        }
    }.getOrDefault(0)

    fun isAlive(): Boolean = process?.isAlive == true

    fun stop() {
        process?.stop()
        process = null
    }
}
