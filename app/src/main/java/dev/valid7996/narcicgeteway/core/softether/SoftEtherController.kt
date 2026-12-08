package dev.valid7996.narcicgeteway.core.softether

import android.net.VpnService
import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.softether.kittoku.SoftEtherBridge
import dev.valid7996.narcicgeteway.core.softether.kittoku.SoftEtherSession
import dev.valid7996.narcicgeteway.core.softether.kittoku.UDPStatus
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.concurrent.atomic.AtomicLong

/**
 * Android SoftEther SSL-VPN controller driven inside [NrgVpnService], matching [SstpController].
 */
class SoftEtherController(
    private val service: VpnService,
    private val profile: SoftEtherProfile,
    private val configureBuilder: (VpnService.Builder) -> Unit,
    private val fallbackDns: List<String> = emptyList(),
    private val userMtu: Int = 1350,
    private val onUp: () -> Unit = {},
    private val onDown: (String?) -> Unit = {},
) {
    private var scope: CoroutineScope? = null
    private var bridge: SoftEtherBridge? = null
    private var session: SoftEtherSession? = null

    private val lastRx = AtomicLong(0L)
    private val lastTx = AtomicLong(0L)

    @Volatile
    var isRunning: Boolean = false
        private set

    fun trafficDelta(): Pair<Long, Long> {
        val b = bridge ?: return 0L to 0L
        val rx = b.rxBytes.get()
        val tx = b.txBytes.get()
        val dRx = (rx - lastRx.getAndSet(rx)).coerceAtLeast(0L)
        val dTx = (tx - lastTx.getAndSet(tx)).coerceAtLeast(0L)
        return dRx to dTx
    }

    fun isUdpAccelerationActive(): Boolean {
        val b = bridge ?: return false
        return isRunning && b.udpAccelerationConfig?.status == UDPStatus.OPEN
    }

    fun start(): Boolean {
        if (!profile.isValid) {
            val err = "Invalid SoftEther profile: host is required"
            LogBus.append("E/SoftEther $err")
            onDown(err)
            return false
        }

        val sessionScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        scope = sessionScope

        val b = SoftEtherBridge(
            scope = sessionScope,
            service = service,
            profile = profile,
            configureBuilder = configureBuilder,
            fallbackDns = fallbackDns,
            userMtu = userMtu,
            onUp = {
                isRunning = true
                onUp()
            },
            onDown = { reason ->
                isRunning = false
                onDown(reason)
            },
        )
        bridge = b
        val s = SoftEtherSession(b)
        session = s
        s.start()
        return true
    }

    fun stop() {
        LogBus.append("I/SoftEther stopping session...")
        isRunning = false
        runCatching { session?.stop() }
        runCatching { scope?.cancel() }
        session = null
        bridge = null
        scope = null
    }
}
