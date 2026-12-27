package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.config.LanternDefaults
import dev.valid7996.narcicgeteway.domain.config.LanternProfile
import java.io.File

/**
 * Desktop driver for `lanternd` from getlantern/radiance, built with the
 * `novpn` tag so the core opens a local mixed SOCKS/HTTP inbound instead of
 * creating its own TUN; NarcicGateway keeps owning TUN/routing, exactly as
 * with [PsiphonDriver]. The binary ships through tools/cores.txt +
 * tools/get-cores.sh like the psiphon binary and is extracted with
 * [EngineWorkspace.extractBinary].
 */
class LanternDriver {
    private var process: ManagedProcess? = null

    /**
     * Starts lanternd in novpn (proxy-only) mode.
     *
     * Unlike Psiphon there is no config file to write: the core fetches
     * Lantern's config itself and creates an anonymous free account on first
     * run, keeping its state (user id/token) in the data directory. Returns
     * the mixed SOCKS/HTTP port: one port serves both protocols, unlike
     * Psiphon's pair.
     */
    fun start(
        profile: LanternProfile,
        preferredSocksPort: Int,
    ): Result<Int> {
        stop()
        val bin = EngineWorkspace.extractBinary("lantern")
            ?: return Result.failure(IllegalStateException("lantern binary is missing from desktop resources"))

        val socksPort = PortAllocator.allocateTcp(preferredSocksPort)
        val dataDir = HostOs.workDir(LanternDefaults.DATA_DIR_NAME).apply { mkdirs() }
        val logDir = File(dataDir, "logs").apply { mkdirs() }

        // TODO: profile.serverTag / smartRouting / blockAds are not applied
        // yet; selecting a server or toggling those settings needs the
        // lanternd IPC/CLI (`lantern connect --tag <tag>` etc.) after start.
        // Automatic server selection is used until then.
        if (profile.serverTag.isNotBlank() || profile.smartRouting || profile.blockAds) {
            LogBus.append("W/Lantern serverTag/smartRouting/blockAds are not applied yet; using automatic selection")
        }

        val proc = ProcessSupervisor.start(
            tag = "Lantern",
            command = listOf(
                bin.absolutePath, "run",
                "--data-path", dataDir.absolutePath,
                "--log-path", logDir.absolutePath,
                "--environment", LanternDefaults.ENV,
            ),
            workingDir = dataDir,
            env = mapOf(
                "RADIANCE_ENV" to LanternDefaults.ENV,
                "RADIANCE_SOCKS_ADDRESS" to "127.0.0.1:$socksPort",
                "RADIANCE_DATA_PATH" to dataDir.absolutePath,
                "RADIANCE_LOG_PATH" to logDir.absolutePath,
            ),
        )
        process = proc

        // First run creates the anonymous account and fetches config, so
        // allow more time than Psiphon's 45s. Note: the SOCKS listener may
        // open before the tunnel is actually connected, so an open port is
        // not proof of a working tunnel yet.
        // TODO: poll the lanternd status IPC (e.g. `lantern status`) until
        // the core reports connected before returning success.
        if (!proc.waitForTcpPort(socksPort, timeoutMs = 90_000L)) {
            val out = proc.recentOutput(10)
            stop()
            return Result.failure(IllegalStateException("Lantern tunnel did not become ready: $out"))
        }

        LogBus.append("I/Lantern listening on socks/http=$socksPort")
        return Result.success(socksPort)
    }

    fun isAlive(): Boolean = process?.isAlive == true

    fun stop() {
        process?.stop()
        process = null
    }
}
