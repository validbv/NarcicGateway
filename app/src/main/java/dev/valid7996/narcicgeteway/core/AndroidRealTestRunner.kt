package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import dev.valid7996.narcicgeteway.data.net.RealTestResult
import dev.valid7996.narcicgeteway.data.net.TunnelProtocol
import dev.valid7996.narcicgeteway.data.net.TunnelTestExecutor
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Android tunnel-based RealTest executor for OpenVPN (via sing-box), WireGuard, AmneziaWG, and IKEv2.
 * Brings up the real Android TUN / IPsec VPN interface one test at a time, runs HTTP(S) GET to the
 * generate_204 endpoints bound to TRANSPORT_VPN, and tears down the tunnel in finally.
 */
object AndroidRealTestRunner {
    @Volatile
    var consentRequester: (suspend (Intent) -> Boolean)? = null

    fun createExecutor(context: Context): TunnelTestExecutor {
        val app = context.applicationContext
        return TunnelTestExecutor { profile, protocol, runHttpTest ->
            runWithAndroidTunnel(app, profile, protocol, runHttpTest)
        }
    }

    private suspend fun runWithAndroidTunnel(
        app: Context,
        profile: VpnProfile,
        protocol: TunnelProtocol,
        runHttpTest: suspend (socksPort: Int?) -> RealTestResult,
    ): RealTestResult {
        val currentStatus = VpnManager.status.value
        if (currentStatus.state == ConnectionState.Connected &&
            currentStatus.serverName == profile.name &&
            VpnManager.deviceVpnActive()
        ) {
            return runHttpTest(null)
        }

        ensureStoppedBeforeTest(app)

        return if (protocol == TunnelProtocol.IKEV2) {
            runIkev2Test(app, profile, runHttpTest)
        } else {
            runVpnServiceTest(app, profile, protocol, runHttpTest)
        }
    }

    private suspend fun runVpnServiceTest(
        app: Context,
        profile: VpnProfile,
        protocol: TunnelProtocol,
        runHttpTest: suspend (socksPort: Int?) -> RealTestResult,
    ): RealTestResult {
        val consentIntent = withContext(Dispatchers.Main) {
            runCatching { VpnService.prepare(app) }.getOrNull()
        }
        if (consentIntent != null) {
            val requester = consentRequester
                ?: return RealTestResult.Failed("VPN permission needed")
            val granted = withContext(Dispatchers.Main) { requester(consentIntent) }
            if (!granted) return RealTestResult.Failed("VPN permission denied")
        }

        val plan = withContext(Dispatchers.IO) {
            StartPlanner(app).plan(profile, allowProxyOnly = false)
        }
        if (plan is StartPlanner.Plan.Failure) {
            return RealTestResult.Failed(plan.message.take(36))
        }
        if (plan !is StartPlanner.Plan.Start) {
            return RealTestResult.Failed("Invalid plan")
        }

        val logOffset = LogBus.lines.value.size
        withContext(Dispatchers.Main) {
            AndroidVpn.start(app, plan.configJson, plan.remark, plan.socksPort, plan.kind, proxyOnly = false)
        }

        return try {
            val startupError = awaitTunnelUp(
                app = app,
                isOpenVpn = protocol == TunnelProtocol.OPENVPN,
                logStartIndex = logOffset,
                timeoutMs = if (protocol == TunnelProtocol.OPENVPN) 12_000L else 8_000L,
            )
            if (startupError != null) {
                return startupError
            }
            runHttpTest(null)
        } finally {
            teardownVpnService(app)
        }
    }

    private suspend fun runIkev2Test(
        app: Context,
        profile: VpnProfile,
        runHttpTest: suspend (socksPort: Int?) -> RealTestResult,
    ): RealTestResult {
        val ike = profile.ikev2Settings() ?: return RealTestResult.Failed("Invalid IKEv2 config")
        if (!Ikev2Controller.isSupportedSdk || !Ikev2Controller.isSupported(app)) {
            return RealTestResult.Failed("IKEv2 unsupported")
        }

        val provisionResult = withContext(Dispatchers.IO) {
            runCatching { Ikev2Controller.provision(app, ike) }
        }
        if (provisionResult.isFailure) {
            val msg = provisionResult.exceptionOrNull()?.message.orEmpty().take(36)
            return RealTestResult.Failed(msg.ifBlank { "IKEv2 config error" })
        }

        val consentIntent = provisionResult.getOrNull()
        if (consentIntent != null) {
            val requester = consentRequester
                ?: return RealTestResult.Failed("VPN permission needed")
            val granted = withContext(Dispatchers.Main) { requester(consentIntent) }
            if (!granted) {
                Ikev2Controller.forgetProvisionedProfile(app)
                return RealTestResult.Failed("VPN permission denied")
            }
        }

        return try {
            coroutineScope {
                VpnManager.onStarting(profile.name)
                val dialJob = launch(Dispatchers.IO) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Ikev2Controller.startProvisioned(app, profile.name)
                    }
                }
                val connected = withTimeoutOrNull(20_000L) {
                    VpnManager.status.first {
                        it.state == ConnectionState.Connected || it.state == ConnectionState.Error
                    }
                }
                if (connected == null) {
                    dialJob.cancel()
                    return@coroutineScope RealTestResult.Timeout("IKE_AUTH timeout")
                }
                if (connected.state == ConnectionState.Error) {
                    val reason = connected.error?.take(36) ?: "IKE_AUTH failed"
                    return@coroutineScope RealTestResult.Failed(reason)
                }
                awaitTransportVpnNetwork(app, 3_500L)
                runHttpTest(null)
            }
        } finally {
            withContext(Dispatchers.IO) {
                runCatching { Ikev2Controller.stop(app) }
                withTimeoutOrNull(3_000L) {
                    VpnManager.status.first { !it.state.isActive && !it.state.isTransitioning }
                }
            }
        }
    }

    private suspend fun awaitTunnelUp(
        app: Context,
        isOpenVpn: Boolean,
        logStartIndex: Int,
        timeoutMs: Long,
    ): RealTestResult? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val status = VpnManager.status.value
            if (status.state == ConnectionState.Error) {
                val err = status.error?.take(36) ?: "Tunnel failed"
                return RealTestResult.Failed(err)
            }
            if (isOpenVpn) {
                val lines = LogBus.lines.value
                val newLines = if (logStartIndex < lines.size) lines.subList(logStartIndex, lines.size) else emptyList()
                classifyOpenVpnFailure(newLines)?.let { return it }
            }
            if (status.state == ConnectionState.Connected) {
                awaitTransportVpnNetwork(app, 2_500L)
                if (isOpenVpn) delay(350L)
                return null
            }
            delay(120L)
        }
        return RealTestResult.Timeout("Startup timeout")
    }

    private suspend fun awaitTransportVpnNetwork(app: Context, timeoutMs: Long) {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            @Suppress("DEPRECATION")
            val ready = runCatching {
                cm.allNetworks.any { n ->
                    cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                }
            }.getOrDefault(false)
            if (ready) {
                delay(150L)
                return
            }
            delay(100L)
        }
    }

    private suspend fun ensureStoppedBeforeTest(app: Context) {
        val state = VpnManager.status.value.state
        if (state == ConnectionState.Idle) return
        if (Ikev2Controller.isActive) {
            withContext(Dispatchers.IO) { runCatching { Ikev2Controller.stop(app) } }
        } else {
            withContext(Dispatchers.Main) { runCatching { AndroidVpn.stop(app) } }
        }
        withTimeoutOrNull(4_000L) {
            VpnManager.status.first { !it.state.isActive && !it.state.isTransitioning }
        }
        delay(200L)
    }

    private suspend fun teardownVpnService(app: Context) {
        withContext(Dispatchers.Main) { runCatching { AndroidVpn.stop(app) } }
        withTimeoutOrNull(4_000L) {
            VpnManager.status.first { !it.state.isActive && !it.state.isTransitioning }
        }
        delay(150L)
    }

    internal fun classifyOpenVpnFailure(lines: List<String>): RealTestResult? {
        for (line in lines) {
            val low = line.lowercase()
            when {
                "auth_failed" in low || "authentication failed" in low -> return RealTestResult.Failed("Auth failed")
                "tls handshake" in low || "tls error" in low -> return RealTestResult.Failed("TLS handshake failed")
                "x509" in low || "certificate verify failed" in low -> return RealTestResult.Failed("Cert failed")
                "connection refused" in low -> return RealTestResult.Failed("Connection refused")
            }
        }
        return null
    }
}
