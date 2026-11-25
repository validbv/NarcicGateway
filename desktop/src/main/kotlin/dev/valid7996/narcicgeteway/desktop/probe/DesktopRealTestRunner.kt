package dev.valid7996.narcicgeteway.desktop.probe

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.net.RealTestResult
import dev.valid7996.narcicgeteway.data.net.TunnelProtocol
import dev.valid7996.narcicgeteway.data.net.TunnelTestExecutor
import dev.valid7996.narcicgeteway.desktop.engines.Ikev2Driver
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopConnectionManager
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

internal class DesktopRealTestRunner(
    private val settingsRepository: DesktopSettingsRepository,
    private val connectionManager: DesktopConnectionManager,
) : TunnelTestExecutor {
    private val seq = AtomicInteger(0)

    override suspend fun runWithTunnel(
        profile: VpnProfile,
        protocol: TunnelProtocol,
        runHttpTest: suspend (socksPort: Int?) -> RealTestResult,
    ): RealTestResult = withContext(Dispatchers.IO) {
        val status = VpnManager.status.value
        val sameActive = status.state == ConnectionState.Connected && status.serverName == profile.name
        if (sameActive && VpnManager.deviceVpnActive()) {
            return@withContext runHttpTest(VpnManager.activeSocksPort)
        }
        if (connectionManager.isDeviceVpnActive()) {
            return@withContext RealTestResult.Failed("Disconnect active VPN first")
        }

        when (protocol) {
            TunnelProtocol.IKEV2 -> runIkev2Test(profile, runHttpTest)
            TunnelProtocol.OPENVPN -> runCoreTunnelTest(profile, isOpenVpn = true, runHttpTest)
            TunnelProtocol.WIREGUARD, TunnelProtocol.AMNEZIAWG -> runCoreTunnelTest(profile, isOpenVpn = false, runHttpTest)
        }
    }

    private suspend fun runIkev2Test(
        profile: VpnProfile,
        runHttpTest: suspend (socksPort: Int?) -> RealTestResult,
    ): RealTestResult {
        val ike = profile.ikev2Settings() ?: return RealTestResult.Failed("Invalid IKEv2 config")
        val settings = settingsRepository.settings.value
        val driver = Ikev2Driver()
        val workDir = HostOs.workDir("ikev2-probe")
        val connectRes = driver.connect(
            profile = ike,
            workDir = workDir,
            enableIpv6 = settings.enableIpv6,
            mtu = settings.vpnMtu,
        )
        if (connectRes.isFailure) {
            val raw = connectRes.exceptionOrNull()?.message.orEmpty()
            return classifyIkev2ConnectFailure(raw)
        }
        return try {
            // Brief settle for OS routing table activation after IKE_AUTH
            delay(300L)
            runHttpTest(null)
        } finally {
            runCatching { driver.disconnect() }
        }
    }

    private suspend fun runCoreTunnelTest(
        profile: VpnProfile,
        isOpenVpn: Boolean,
        runHttpTest: suspend (socksPort: Int?) -> RealTestResult,
    ): RealTestResult {
        val xrayBin = EngineWorkspace.ensureXraySet()
            ?: return RealTestResult.Failed("Core binary missing")

        val rawConfig = when (val src = profile.source) {
            is ProfileSource.SingBoxConfig -> src.json
            else -> runCatching { profile.toXrayConfigJson(forSpeedtest = true) }
                .getOrElse { return RealTestResult.Failed("Invalid config") }
        }

        val port = PortAllocator.allocateTcp()
        val isSingBox = DesktopProbeEngine.isRawSingBoxConfig(rawConfig)
        val probeCfg = DesktopProbeEngine.buildProbeConfig(rawConfig, port, isSingBox)
            ?: return RealTestResult.Failed("Config build failed")

        val work = HostOs.workDir("realtest").apply { mkdirs() }
        val id = seq.incrementAndGet()
        val cfgFile = File(work, "rt-$id.json").apply { writeText(probeCfg) }

        var proc: ManagedProcess? = null
        return try {
            val cmd = if (isSingBox) {
                listOf(xrayBin.absolutePath, "singbox", "-c", cfgFile.absolutePath)
            } else {
                listOf(xrayBin.absolutePath, "run", "-c", cfgFile.absolutePath)
            }
            proc = ProcessSupervisor.start(
                tag = "RealTest-$id",
                command = cmd,
                workingDir = work,
                env = mapOf("XRAY_LOCATION_ASSET" to HostOs.geoDir().apply { mkdirs() }.absolutePath),
                logToBus = false,
            )

            val startupTimeoutMs = if (isOpenVpn || isSingBox) 8_500L else 4_500L
            val ready = waitForTunnelReady(proc, port, isOpenVpn, startupTimeoutMs)
            if (ready != null) {
                return ready
            }
            runHttpTest(port)
        } catch (t: Throwable) {
            LogBus.append("W/DesktopRealTest exception: ${t.message}")
            RealTestResult.Failed(t.message?.take(36) ?: "Test error")
        } finally {
            runCatching { proc?.stop(300L) }
            runCatching { cfgFile.delete() }
        }
    }

    private fun waitForTunnelReady(
        proc: ManagedProcess,
        port: Int,
        isOpenVpn: Boolean,
        timeoutMs: Long,
    ): RealTestResult? {
        if (!proc.waitForTcpPort(port, timeoutMs = timeoutMs)) {
            val snippet = proc.recentOutput(6)
            return classifyCoreStartupFailure(snippet, timedOut = proc.isAlive)
        }
        if (isOpenVpn) {
            // Brief window to fail fast if OpenVPN TLS/auth fails immediately after listener opens
            val deadline = System.currentTimeMillis() + 600L
            while (System.currentTimeMillis() < deadline && proc.isAlive) {
                val err = classifyOpenVpnLogFailure(proc.recentOutput(8))
                if (err != null) return err
                Thread.sleep(100L)
            }
        }
        return null
    }

    companion object {
        internal fun classifyIkev2ConnectFailure(raw: String): RealTestResult {
            val low = raw.lowercase()
            return when {
                "did not answer" in low || "timed out" in low || "timeout" in low -> RealTestResult.Timeout("IKE timeout")
                "13801" in low || "certificate" in low || "trust" in low -> RealTestResult.Failed("Cert untrusted")
                "691" in low || "703" in low || "credentials" in low || "authorized" in low -> RealTestResult.Failed("Auth failed")
                "13868" in low || "policy" in low -> RealTestResult.Failed("Proposal mismatch")
                else -> RealTestResult.Failed(raw.take(36).ifBlank { "IKE_AUTH failed" })
            }
        }

        internal fun classifyCoreStartupFailure(snippet: String, timedOut: Boolean): RealTestResult {
            classifyOpenVpnLogFailure(snippet)?.let { return it }
            return if (timedOut) {
                RealTestResult.Timeout("Startup timeout")
            } else {
                val short = snippet.lineSequence().lastOrNull { it.isNotBlank() }?.take(36) ?: "Core exited"
                RealTestResult.Failed(short)
            }
        }

        internal fun classifyOpenVpnLogFailure(output: String): RealTestResult? {
            if (output.isBlank()) return null
            val low = output.lowercase()
            return when {
                "auth_failed" in low || "authentication failed" in low -> RealTestResult.Failed("Auth failed")
                "tls handshake" in low || "tls error" in low -> RealTestResult.Failed("TLS handshake failed")
                "x509" in low || "certificate" in low -> RealTestResult.Failed("Cert failed")
                "connection refused" in low -> RealTestResult.Failed("Connection refused")
                "i/o timeout" in low || "context deadline exceeded" in low -> RealTestResult.Timeout("Handshake timeout")
                else -> null
            }
        }
    }
}
