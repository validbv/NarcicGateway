package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesProfile
import dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesRegion
import java.io.File

/**
 * Runs the bundled `opera-proxy` core (Opera's free SurfEasy proxy) in SOCKS mode.
 * The connection manager wraps it with the shared HTTP + traffic-statistics bridge,
 * exactly like the Geph and WARP drivers.
 */
class GoleNargesDriver {
    private var process: ManagedProcess? = null

    fun isAvailable(): Boolean = EngineWorkspace.extractBinary("gole-narges") != null

    fun start(profile: GoleNargesProfile, preferredSocksPort: Int): Result<Int> {
        stop()
        val bin = EngineWorkspace.extractBinary("gole-narges")
            ?: return Result.failure(IllegalStateException(MISSING_BINARY))

        val socksPort = PortAllocator.allocateTcp(preferredSocksPort)
        val work = HostOs.workDir("golenarges").apply { mkdirs() }

        val args = buildList {
            if (profile.region != GoleNargesRegion.Auto) {
                add("-country"); add(profile.region.cliValue)
            }
            add("-bind-address"); add("127.0.0.1:$socksPort")
            add("-socks-mode")
            val upstream = profile.upstreamSocksPort
            if (upstream != null && upstream in 1..65535) {
                add("-proxy"); add("socks5://127.0.0.1:$upstream")
            }
        }

        val proc = ProcessSupervisor.start(
            tag = "GoleNarges",
            command = listOf(bin.absolutePath) + args,
            workingDir = work,
            env = mapOf("HOME" to work.absolutePath),
        )
        process = proc

        if (!proc.waitForTcpPort(socksPort, timeoutMs = 60_000L)) {
            val out = proc.recentOutput(12)
            stop()
            return Result.failure(IllegalStateException("Gole Narges did not become ready: $out"))
        }

        LogBus.append("I/GoleNarges ready on socks=$socksPort region=${profile.region.cliValue}")
        return Result.success(socksPort)
    }

    fun isAlive(): Boolean = process?.isAlive == true

    fun stop() {
        process?.stop()
        process = null
    }

    companion object {
        val MISSING_BINARY: String
            get() = "Gole Narges core (opera-proxy) is missing from this build; the native workflow bundles it."
    }
}
