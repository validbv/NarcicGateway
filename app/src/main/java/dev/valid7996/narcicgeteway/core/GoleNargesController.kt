package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.os.SystemClock
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesProfile
import dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesRuntime
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.Volatile

/**
 * Owns the `libopera.so` child process inside `:vpn` (`NrgVpnService`).
 * Because `NrgVpnService` places this app package in `addDisallowedApplication`, all
 * outbound SurfEasy/Fastly traffic from `libopera.so` bypasses TUN directly while
 * device traffic flows through `FrontCore` -> `127.0.0.1:socksPort`.
 */
class GoleNargesController(
    private val context: Context,
    private val profileJson: String,
    private val onEstablished: (socksPort: Int) -> Unit,
    private val onStopped: (String?) -> Unit,
) {
    private val stopped = AtomicBoolean(false)
    @Volatile private var process: Process? = null
    @Volatile private var worker: Thread? = null
    @Volatile private var reader: Thread? = null
    @Volatile private var tunnelUp = false
    @Volatile private var lastLine: String? = null

    val isRunning: Boolean
        get() = !stopped.get() && process?.isAlive == true

    fun start(): Boolean {
        if (!GoleNargesSupport.isBinaryAvailable(context)) {
            LogBus.append("E/Daffodil libopera.so is missing for this device ABI")
            onStopped(
                trRuntime(
                    en = "The Daffodil core (libopera.so) is not bundled in this build.",
                    fa = "هسته دافودیل (libopera.so) در این نسخه موجود نیست.",
                    ar = "نواة Daffodil (libopera.so) غير مضمنة في هذا الإصدار.",
                    es = "El núcleo de Daffodil (libopera.so) no está incluido en esta compilación.",
                    ru = "Ядро Daffodil (libopera.so) не входит в эту сборку.",
                    zh = "此版本未内置 Daffodil（libopera.so）核心。",
                ),
            )
            return false
        }
        val profile = runCatching {
            json.decodeFromString(GoleNargesProfile.serializer(), profileJson)
        }.getOrElse {
            onStopped("Invalid Daffodil profile")
            return false
        }
        stopped.set(false)
        val t = Thread({ runSession(profile) }, "daffodil-vpn-worker").apply { isDaemon = true }
        worker = t
        t.start()
        return true
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        GoleNargesRuntime.setStatus(null)
        val proc = process
        process = null
        val r = reader
        reader = null
        GoleNargesSupport.shutdownProcess(proc, r)
        runCatching { worker?.interrupt() }
        worker = null
    }

    private fun runSession(profile: GoleNargesProfile) {
        var proc: Process? = null
        var logThread: Thread? = null
        try {
            val basePort = LocalPortPicker.pickPair(LocalPorts.GOLE_NARGES_SOCKS)
            val socksPort = basePort
            val httpPort = basePort + 1
            tunnelUp = false
            lastLine = null

            GoleNargesRuntime.setStatus(
                trRuntime(
                    en = "Starting Daffodil (${profile.region.label()})...",
                    fa = "در حال راه‌اندازی دافودیل (${profile.region.label()})...",
                    ar = "جارٍ تشغيل Daffodil (${profile.region.label()})...",
                    es = "Iniciando Daffodil (${profile.region.label()})...",
                    ru = "Запуск Daffodil (${profile.region.label()})...",
                    zh = "正在启动 Daffodil (${profile.region.label()})...",
                ),
            )

            if (VpnManager.status.value.engineKind == VpnManager.KIND_GOLE_NARGES) {
                VpnManager.onStage(ConnectStage.CoreStart)
            }
            proc = GoleNargesSupport.startProcess(
                context = context,
                profile = profile,
                httpPort = httpPort,
                socksPort = socksPort,
            )
            process = proc
            logThread = GoleNargesSupport.pumpOutput(proc, "daffodil-vpn-log") { text ->
                lastLine = text
                if (GoleNargesSupport.isReadyLine(text)) {
                    tunnelUp = true
                }
                LogBus.append("I/Daffodil ${text.take(240)}")
            }
            reader = logThread

            if (VpnManager.status.value.engineKind == VpnManager.KIND_GOLE_NARGES) {
                VpnManager.onStage(ConnectStage.Listener)
            }
            val deadline = SystemClock.elapsedRealtime() + CONNECT_BUDGET_MS
            var connected = false
            while (!stopped.get() && SystemClock.elapsedRealtime() < deadline) {
                if (!proc.isAlive) {
                    val code = runCatching { proc.exitValue() }.getOrNull()
                    val tail = lastLine?.take(160).orEmpty()
                    if (!stopped.get()) {
                        onStopped("Daffodil exited ($code) $tail".trim())
                    }
                    return
                }
                if (tunnelUp && GoleNargesSupport.canConnectTcp("127.0.0.1", socksPort)) {
                    connected = true
                    break
                }
                Thread.sleep(200L)
            }

            if (!connected || stopped.get()) {
                if (!stopped.get()) {
                    onStopped(
                        lastLine?.take(160)?.ifBlank { null }
                            ?: trRuntime(
                                en = "Daffodil did not establish a tunnel in time",
                                fa = "تونل دافودیل به موقع برقرار نشد",
                                ar = "لم ينشئ Daffodil نفقًا في الوقت المحدد",
                                es = "Daffodil no estableció un túnel a tiempo",
                                ru = "Daffodil не успел установить туннель",
                                zh = "Daffodil 未能及时建立隧道",
                            ),
                    )
                }
                return
            }

            GoleNargesRuntime.setStatus(null)
            LogBus.append("I/Daffodil ready on socks=$socksPort region=${profile.region.cliValue}")
            onEstablished(socksPort)

            val exitCode = proc.waitFor()
            if (!stopped.get()) {
                onStopped(lastLine?.take(160)?.ifBlank { null } ?: "Daffodil stopped (code $exitCode)")
            }
        } catch (_: InterruptedException) {
            // Shutdown in progress.
        } catch (t: Throwable) {
            if (!stopped.get()) {
                LogBus.append("E/Daffodil ${t.message}")
                onStopped(t.message ?: "Daffodil startup failed")
            }
        } finally {
            GoleNargesRuntime.setStatus(null)
            if (process === proc) process = null
            if (reader === logThread) reader = null
            GoleNargesSupport.shutdownProcess(proc, logThread)
        }
    }

    private companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private const val CONNECT_BUDGET_MS = 240_000L
    }
}
