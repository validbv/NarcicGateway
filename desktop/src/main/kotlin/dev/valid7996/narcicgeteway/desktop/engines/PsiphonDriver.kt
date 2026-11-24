package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.config.PsiphonConfigBuilder
import dev.valid7996.narcicgeteway.domain.config.PsiphonProfile
import java.io.File

class PsiphonDriver {
    private var process: ManagedProcess? = null

    fun start(
        profile: PsiphonProfile,
        preferredSocksPort: Int,
        preferredHttpPort: Int,
        upstreamSocksPort: Int? = null,
    ): Result<Pair<Int, Int>> {
        stop()
        val bin = EngineWorkspace.extractBinary("psiphon")
            ?: return Result.failure(IllegalStateException("psiphon binary is missing from desktop resources"))

        val (socksPort, httpPort) = PortAllocator.allocateMixedPair(preferredSocksPort, preferredHttpPort)
        val dataDir = HostOs.workDir("psiphon-data").apply { mkdirs() }

        var jsonCfg = PsiphonConfigBuilder.build(
            profile = profile,
            dataDirPath = dataDir.absolutePath,
            socksPort = socksPort,
            httpPort = httpPort,
        )
        if (upstreamSocksPort != null && upstreamSocksPort > 0) {
            jsonCfg = PsiphonConfigBuilder.withUpstreamProxy(jsonCfg, upstreamSocksPort)
        }

        val cfgFile = File(HostOs.workDir("psiphon"), "psiphon.config").apply {
            parentFile.mkdirs()
            writeText(jsonCfg)
        }

        val proc = ProcessSupervisor.start(
            tag = "Psiphon",
            command = listOf(bin.absolutePath, "-config", cfgFile.absolutePath),
            workingDir = dataDir,
        )
        process = proc

        if (!proc.waitForTcpPort(socksPort, timeoutMs = 45_000L)) {
            val out = proc.recentOutput(10)
            stop()
            return Result.failure(IllegalStateException("Psiphon tunnel did not become ready: $out"))
        }

        LogBus.append("I/Psiphon listening on socks=$socksPort, http=$httpPort")
        return Result.success(socksPort to httpPort)
    }

    fun isAlive(): Boolean = process?.isAlive == true

    fun stop() {
        process?.stop()
        process = null
    }
}
