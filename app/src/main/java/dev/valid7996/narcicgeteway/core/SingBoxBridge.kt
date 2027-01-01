package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.net.VpnService
import dev.valid7996.narcicgeteway.core.AppLog as Log
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket

/**
 * libbox keeps one global command socket and one started service, so the
 * main sing-box engine and a sing-box bridge for separated Xray must never
 * run at the same time. Ownership is explicit instead of letting the second
 * start silently replace the first service.
 */
internal object LibboxSessionOwner {
    private var owner: Any? = null
    private var ownerLabel: String? = null

    /**
     * Explicit fail, never a silent takeover: when the main sing-box
     * engine holds libbox, a separated-Xray bridge start (and vice versa)
     * is rejected and the holder is named in the error. Running both at
     * once would need a second libbox process/bind, which does not exist.
     */
    @Synchronized
    fun acquire(candidate: Any, label: String = "sing-box"): Boolean {
        if (owner === candidate) return true
        if (owner != null) return false
        owner = candidate
        ownerLabel = label
        return true
    }

    @Synchronized
    fun currentOwnerLabel(): String? = ownerLabel

    @Synchronized
    fun release(candidate: Any) {
        if (owner === candidate) {
            owner = null
            ownerLabel = null
        }
    }

    @Synchronized
    fun isOwnedBy(candidate: Any): Boolean = owner === candidate
}

/**
 * Runs the sing-box fragments that used to be `protocol: "singbox"` outbounds
 * inside the combined core. The merged config from [XraySeparatedConfig]
 * exposes one loopback SOCKS inbound per original outbound; separated Xray
 * dials those ports. sing-box itself stays in nrgcore (libbox).
 */
internal class SingBoxBridge(
    private val context: Context,
    private val service: VpnService?,
    private val settings: AppSettings,
) {
    private var engine: SingBoxEngine? = null

    @Volatile
    var lastError: String? = null
        private set

    val isRunning: Boolean
        get() = engine?.isRunning == true

    @Synchronized
    fun start(plan: XraySeparatedConfig.SingBoxPlan): Boolean {
        stopLocked()
        lastError = null
        val candidate = SingBoxEngine(
            context = context.applicationContext,
            service = service,
            session = "Narcic sing-box bridge",
            settings = settings,
            onLog = { LogBus.append(it) },
            onStopped = { reason ->
                if (reason != null) Log.w(TAG, "sing-box bridge stopped: $reason")
            },
            protectFd = service?.let { vpn -> { fd: Int -> vpn.protect(fd) } },
        )
        return try {
            candidate.start(plan.configJson)
            engine = candidate
            val deadline = System.currentTimeMillis() + READY_TIMEOUT_MS
            val ports = plan.bridgePorts.values.distinct()
            while (System.currentTimeMillis() < deadline) {
                if (ports.all { isAccepting(it) }) return true
                Thread.sleep(25L)
            }
            lastError = "sing-box bridge SOCKS did not open on ${ports.joinToString()}"
            Log.e(TAG, lastError!!)
            stopLocked()
            false
        } catch (e: Exception) {
            lastError = e.message?.takeIf { it.isNotBlank() } ?: e.toString()
            Log.e(TAG, "sing-box bridge failed to start", e)
            runCatching { candidate.stop() }
            engine = null
            false
        }
    }

    @Synchronized
    fun stop() = stopLocked()

    private fun stopLocked() {
        val current = engine ?: return
        engine = null
        runCatching { current.stop() }
            .onFailure { Log.e(TAG, "sing-box bridge stop failed", it) }
    }

    private fun isAccepting(port: Int): Boolean = runCatching {
        Socket(Proxy.NO_PROXY).use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), 120)
        }
        true
    }.getOrDefault(false)

    private companion object {
        const val TAG = "SingBoxBridge"
        const val READY_TIMEOUT_MS = 5_000L
    }
}
