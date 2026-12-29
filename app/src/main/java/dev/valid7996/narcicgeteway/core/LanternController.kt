package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.net.VpnService
import android.os.SystemClock
import dev.valid7996.narcicgeteway.core.AppLog as Log
import dev.valid7996.narcicgeteway.domain.config.LanternDefaults
import dev.valid7996.narcicgeteway.domain.config.LanternLocationStore
import dev.valid7996.narcicgeteway.domain.config.LanternProfile
import dev.valid7996.narcicgeteway.domain.config.parseLanternLocations
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import kotlinx.serialization.json.Json
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.Volatile

/**
 * Owns the Lantern (Radiance) core inside `:vpn` (`NrgVpnService`), with the same
 * constructor/callback shape as [GephController].
 *
 * The core is bound into `nrgcore.aar` with the `novpn` build tag, so it does not
 * create its own TUN; it exposes a mixed SOCKS/HTTP inbound on
 * [LocalPorts.LANTERN_SOCKS] which `NrgVpnService` bridges to the TUN exactly like
 * Geph/Psiphon. The core fetches Lantern's config itself and creates an anonymous
 * free account on first run; that state (user id/token) lives in its data
 * directory (`filesDir/lantern`) and must never be copied into a profile, a share
 * link, or a log line. There is no Pro login and no upstream-proxy (inner chain)
 * support in v1; as a SOCKS carrier for another engine it works as-is.
 *
 * All gomobile-generated class references are isolated in [LanternCoreBridge];
 * this file only speaks to that wrapper.
 */
class LanternController(
    private val context: Context,
    private val profileJson: String,
    private val onEstablished: (socksPort: Int) -> Unit,
    private val onStopped: (String?) -> Unit,
) {
    private val stopped = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    @Volatile private var worker: Thread? = null
    @Volatile private var established = false

    /**
     * True once the tunnel reported connected and the SOCKS inbound answered.
     * Deliberately not `LanternCoreBridge.isVPNConnected()` per stats tick: what
     * that flag means in a `novpn` build is unconfirmed, and a wrong reading
     * would make the stats loop tear a working tunnel down. TODO(spike): once
     * the flag's semantics are verified on device, fold it in here (or drive
     * [fail] from a core disconnect event) so a dead core is noticed.
     */
    val isRunning: Boolean
        get() = !stopped.get() && established

    fun start(): Boolean {
        if (!started.compareAndSet(false, true)) return !stopped.get()
        val profile = runCatching {
            json.decodeFromString(LanternProfile.serializer(), profileJson)
        }.getOrElse {
            stopped.set(true)
            onStopped("Invalid Lantern profile")
            return false
        }
        stopped.set(false)
        val t = Thread({ runSession(profile) }, "lantern-vpn-worker").apply { isDaemon = true }
        worker = t
        t.start()
        return true
    }

    /** Idempotent. Does not call [onStopped] (same contract as [GephController.stop]). */
    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        established = false
        runCatching { worker?.interrupt() }
        // stopVPN may block while the core drains; never block the caller
        // (stopEngines can run on the main thread via onTunnelFailed paths).
        // A following start() serializes behind this in LanternCoreBridge.
        Thread({
            runCatching { LanternCoreBridge.stopVPN() }
                .onFailure { Log.w(TAG, "stopVPN failed", it) }
        }, "lantern-stop").apply { isDaemon = true }.start()
    }

    private fun runSession(profile: LanternProfile) {
        if (VpnManager.status.value.engineKind == VpnManager.KIND_LANTERN) {
            VpnManager.onStage(ConnectStage.ConfigFetch)
        }
        try {
            val dataDir = File(context.filesDir, LanternDefaults.DATA_DIR_NAME).apply { mkdirs() }
            val logDir = File(dataDir, "logs").apply { mkdirs() }

            LanternCoreBridge.initLogging(dataDir.absolutePath, logDir.absolutePath, LOG_LEVEL)
            if (stopped.get()) return
            LanternCoreBridge.setupRadiance(
                LanternCoreBridge.SetupOptions(
                    context = context,
                    dataDir = dataDir.absolutePath,
                    logDir = logDir.absolutePath,
                    deviceId = stableDeviceId(dataDir),
                    // Core version, not Narcic's: see LanternDefaults.CORE_VERSION.
                    appVersion = LanternDefaults.CORE_VERSION,
                    logLevel = LOG_LEVEL,
                    // Upstream Android sends language_country (fa_IR), not a
                    // BCP-47 tag (fa-IR); match DeviceUtil.getLanguageCode.
                    locale = localeTag(),
                    timeZone = TimeZone.getDefault().id,
                    env = LanternDefaults.ENV,
                    socksAddress = "127.0.0.1:${LocalPorts.LANTERN_SOCKS}",
                    platform = platformHooks,
                    onEvent = ::onCoreEvent,
                ),
            )
            if (stopped.get()) return

            // Profile toggles are preferences, not connect prerequisites: a core
            // that rejects one (e.g. before first config fetch) must not fail the
            // session. TODO(gomobile): confirm the setter names and whether they
            // persist in the data dir (then re-applying every start is still right,
            // because the profile is the source of truth).
            runCatching { LanternCoreBridge.setSmartRoutingEnabled(profile.smartRouting) }
                .onFailure { Log.w(TAG, "setSmartRoutingEnabled failed", it) }
            runCatching { LanternCoreBridge.setBlockAdsEnabled(profile.blockAds) }
                .onFailure { Log.w(TAG, "setBlockAdsEnabled failed", it) }

            LogBus.append("I/LANTERN starting (env=${LanternDefaults.ENV})")
            if (profile.serverTag.isBlank()) {
                if (VpnManager.status.value.engineKind == VpnManager.KIND_LANTERN) {
                    VpnManager.onStage(ConnectStage.Dial)
                }
                LanternCoreBridge.startVPN()
            } else {
                if (VpnManager.status.value.engineKind == VpnManager.KIND_LANTERN) {
                    VpnManager.onStage(ConnectStage.LocationSelect)
                }
                // A picked location goes through connectToServer from the
                // start: upstream starts the tunnel with that tag (or
                // switches live if already connected), so the selection is
                // what actually connects, not an after-the-fact switch. A
                // tag that vanished from the config must not brick the
                // session — fall back to auto and say so in the log.
                val picked = runCatching {
                    LanternCoreBridge.connectToServer(profile.serverTag)
                }
                if (picked.isFailure) {
                    Log.w(TAG, "connectToServer(${profile.serverTag}) failed, falling back to auto", picked.exceptionOrNull())
                    LogBus.append("W/LANTERN picked location unavailable, using auto")
                    LanternCoreBridge.startVPN()
                } else {
                    LogBus.append("I/LANTERN location tag=${profile.serverTag}")
                }
            }
            if (stopped.get()) return

            if (VpnManager.status.value.engineKind == VpnManager.KIND_LANTERN) {
                VpnManager.onStage(ConnectStage.Listener)
            }
            if (!awaitConnected()) {
                if (!stopped.get()) {
                    fail(
                        trRuntime(
                            en = "Lantern did not connect in time",
                            fa = "Lantern در زمان مقرر متصل نشد",
                            ar = "لم يتصل Lantern في الوقت المحدد",
                            es = "Lantern no se conectó a tiempo",
                            ru = "Lantern не подключился вовремя",
                            zh = "Lantern 未能在超时前连接",
                        ),
                    )
                }
                return
            }
            if (stopped.get()) return

            established = true
            Log.i(TAG, "tunnel established, socks on ${LocalPorts.LANTERN_SOCKS}")
            LogBus.append("I/LANTERN connected port=${LocalPorts.LANTERN_SOCKS}")
            publishLocations()
            onEstablished(LocalPorts.LANTERN_SOCKS)
        } catch (t: Throwable) {
            if (!stopped.get()) {
                LogBus.append("E/Lantern session error: ${t.message}")
                fail(
                    t.message ?: trRuntime(
                        en = "Error running Lantern",
                        fa = "خطا در اجرای Lantern",
                        ar = "خطأ في تشغيل Lantern",
                        es = "Error al ejecutar Lantern",
                        ru = "Ошибка запуска Lantern",
                        zh = "运行 Lantern 出错",
                    ),
                )
            }
        }
    }

    /**
     * Fetches the core's server list for the location picker and publishes
     * it to [LanternLocationStore] for the UI. Best-effort with a few
     * retries (the config may still be refreshing right after connect);
     * failure only means the picker keeps its previous list. The raw JSON
     * carries outbound credentials, so only parsed city/protocol labels are
     * ever logged.
     */
    private fun publishLocations() {
        Thread({
            var published = false
            // Keep refreshing while connected: the core's probe cycle keeps
            // updating each server's selection_history RTT, and the UI list
            // shows those as the real per-location ping.
            while (!stopped.get()) {
                val locations = runCatching {
                    parseLanternLocations(LanternCoreBridge.getAvailableServers())
                }.getOrDefault(emptyList())
                if (locations.isNotEmpty()) {
                    LanternLocationStore.update(locations)
                    if (!published) {
                        published = true
                        LogBus.append(
                            "I/LANTERN locations=${locations.size} " +
                                locations.joinToString(", ") {
                                    it.label + (it.pingMs?.let { ms -> " ${ms}ms" } ?: "")
                                },
                        )
                    }
                    runCatching { Thread.sleep(15_000) }
                } else if (!published) {
                    runCatching { Thread.sleep(2_000) }
                } else {
                    runCatching { Thread.sleep(15_000) }
                }
            }
            if (!published) LogBus.append("W/LANTERN locations unavailable from core")
        }, "lantern-locations").apply { isDaemon = true }.start()
    }

    /**
     * Polls until the core reports connected *and* the mixed SOCKS/HTTP inbound
     * accepts a TCP connection. The second half matters: bridging the TUN to a
     * port nothing listens on yet would blackhole traffic, and it also proves
     * the `novpn` inbound really came up on the expected address.
     * First run additionally creates the anonymous account, hence 90s (Geph's budget).
     */
    private fun awaitConnected(): Boolean {
        val deadline = SystemClock.elapsedRealtime() + CONNECT_TIMEOUT_MS
        var warnedConnectedNoSocks = false
        while (!stopped.get() && SystemClock.elapsedRealtime() < deadline) {
            val connected = runCatching { LanternCoreBridge.isVPNConnected() }.getOrDefault(false)
            if (connected && socksListening()) return true
            if (connected && !warnedConnectedNoSocks) {
                // Run #41: tunnel connected but inbound was on the core's
                // default 1080, not LANTERN_SOCKS, so this loop timed out
                // and killed a working VPN. Keep waiting (the inbound may
                // still be coming up) but make the mismatch visible.
                warnedConnectedNoSocks = true
                Log.w(TAG, "core connected but socks not listening on ${LocalPorts.LANTERN_SOCKS} yet")
                LogBus.append("W/LANTERN connected, socks ${LocalPorts.LANTERN_SOCKS} not listening yet")
            }
            try {
                Thread.sleep(POLL_MS)
            } catch (_: InterruptedException) {
                return false
            }
        }
        return !stopped.get() &&
            runCatching { LanternCoreBridge.isVPNConnected() }.getOrDefault(false) &&
            socksListening()
    }

    private fun socksListening(): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", LocalPorts.LANTERN_SOCKS), SOCKS_PROBE_TIMEOUT_MS) }
        true
    }.getOrDefault(false)

    /**
     * `language_country` (fa_IR) like upstream DeviceUtil, which reads the
     * resources configuration locale. `Locale.getDefault()` on the test
     * device had an empty country and produced a malformed `fa_` (run #41
     * log); fall back to language only rather than a trailing underscore.
     */
    private fun localeTag(): String {
        val locale = runCatching {
            context.resources.configuration.locales[0]
        }.getOrNull() ?: Locale.getDefault()
        return if (locale.country.isBlank()) locale.language
        else "${locale.language}_${locale.country}"
    }

    /**
     * Core events. The payload shape is unconfirmed and may embed account data,
     * so only a leading event-name token is ever logged — never the payload,
     * never a token or device id.
     */
    private fun onCoreEvent(raw: String) {
        val name = raw.trimStart()
            .takeWhile { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }
            .take(64)
        LogBus.append("I/LANTERN event ${name.ifBlank { "(unnamed)" }}")
    }

    private val platformHooks = object : LanternCoreBridge.PlatformHooks {
        override fun protect(fd: Int): Boolean {
            val service = context as? VpnService
            // NrgVpnService always passes itself, so protect() keeps the core's own
            // sockets off the TUN (the app is also disallowed from the TUN, belt and
            // braces like Psiphon). With no VpnService there is no TUN to loop into
            // (proxy-only), so report success rather than failing every dial.
            return service?.protect(fd) ?: true
        }

        override fun restartService() {
            // TODO(spike): find out when the core asks for this in novpn mode
            // (network change?) and whether startVPN() must be re-issued. Logging
            // only for now; blindly restarting could loop.
            Log.w(TAG, "core requested restartService (ignored in v1)")
            LogBus.append("W/LANTERN core requested restartService (ignored)")
        }

        override fun postServiceClose() {
            Log.i(TAG, "core postServiceClose")
        }
    }

    /** Exactly-once failure: stops the core, then reports. Runs on the worker thread. */
    private fun fail(message: String) {
        if (!stopped.compareAndSet(false, true)) return
        established = false
        Log.e(TAG, message)
        LogBus.append("E/LANTERN $message")
        runCatching { LanternCoreBridge.stopVPN() }
            .onFailure { Log.w(TAG, "stopVPN after failure failed", it) }
        onStopped(message)
    }

    companion object {
        private const val TAG = "Lantern"
        private const val LOG_LEVEL = "info"
        private const val CONNECT_TIMEOUT_MS = 90_000L
        private const val POLL_MS = 500L
        private const val SOCKS_PROBE_TIMEOUT_MS = 300

        private val json = Json { ignoreUnknownKeys = true }
        private val deviceIdLock = Any()

        /**
         * Stable per-install device id for the core, kept in the Lantern data dir
         * only — never in the profile/share link, never logged. A reinstall (or
         * clearing app data) mints a new one, which matches the anonymous account
         * the core creates alongside it.
         */
        private fun stableDeviceId(dataDir: File): String = synchronized(deviceIdLock) {
            val file = File(dataDir, "device-id.txt")
            val existing = runCatching { file.readText().trim() }.getOrNull()
            if (!existing.isNullOrBlank() && existing.length >= 16) return@synchronized existing
            val fresh = UUID.randomUUID().toString()
            runCatching {
                val tmp = File(dataDir, "device-id.txt.tmp")
                tmp.writeText(fresh)
                if (!tmp.renameTo(file)) {
                    file.writeText(fresh)
                    tmp.delete()
                }
            }
            fresh
        }
    }
}
