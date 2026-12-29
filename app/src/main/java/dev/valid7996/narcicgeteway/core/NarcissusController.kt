package dev.valid7996.narcicgeteway.core

import android.content.Context
import dev.valid7996.narcicgeteway.NrgSecureApp
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusApiClient
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusStatusView
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.Volatile

/**
 * Owns the `libnarcissus.so` child process inside `:vpn` (`NrgVpnService`).
 * Because `NrgVpnService` places this app package in `addDisallowedApplication`, all
 * outbound Mozilla/Fastly & FxA traffic from `libnarcissus.so` bypasses TUN directly
 * while phone traffic flows into `FrontCore` -> `127.0.0.1:socksPort`.
 */
class NarcissusController(
    private val context: Context,
    private val profileJson: String,
    /** Optional local SOCKS carrier in front of Mozilla's endpoints, e.g. an Aether/Windscribe hop. */
    private val upstreamProxy: String? = null,
    private val onEstablished: (socksPort: Int) -> Unit,
    private val onStopped: (String?) -> Unit,
) {
    private val stopped = AtomicBoolean(false)
    @Volatile private var process: Process? = null
    @Volatile private var stdinStream: OutputStream? = null
    @Volatile private var worker: Thread? = null
    @Volatile private var reader: Thread? = null
    @Volatile private var apiClient: NarcissusApiClient? = null
    @Volatile private var lastErrorLine: String? = null

    val isRunning: Boolean
        get() = !stopped.get() && process?.isAlive == true

    fun start(): Boolean {
        val bin = NarcissusSupport.binary(context)
        if (!bin.canExecute()) {
            LogBus.append("E/narcissus libnarcissus.so is missing for this device ABI")
            onStopped("Firefox VPN core binary (libnarcissus.so) is missing")
            return false
        }
        val profile = runCatching {
            Json { ignoreUnknownKeys = true }.decodeFromString(NarcissusProfile.serializer(), profileJson)
        }.getOrElse {
            onStopped("Invalid Firefox VPN profile")
            return false
        }
        stopped.set(false)
        val t = Thread({
            runSession(bin, profile)
        }, "narcissus-vpn-worker").apply { isDaemon = true }
        worker = t
        t.start()
        return true
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        runCatching { apiClient?.exitApp() }
        runCatching { stdinStream?.close() }
        stdinStream = null
        val proc = process
        process = null
        if (proc != null) {
            runCatching { proc.inputStream.close() }
            runCatching { proc.errorStream.close() }
            runCatching { proc.destroy() }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && proc.isAlive) {
                runCatching { proc.destroyForcibly() }
            }
        }
        runCatching { reader?.interrupt() }
        reader = null
        runCatching { worker?.interrupt() }
    }

    private fun runSession(bin: java.io.File, profile: NarcissusProfile) {
        if (VpnManager.status.value.engineKind == VpnManager.KIND_NARCISSUS) {
            VpnManager.onStage(ConnectStage.CoreStart)
        }
        try {
            runCatching {
                (context.applicationContext as? NrgSecureApp)?.container?.narcissusControlHost?.releaseForVpn()
            }
            NarcissusSupport.stopAnyRunningDaemon(context)

            val socksPort = if (LocalPortPicker.isFree(LocalPorts.NARCISSUS_SOCKS)) {
                LocalPorts.NARCISSUS_SOCKS
            } else {
                LocalPortPicker.pickPair(LocalPorts.NARCISSUS_SOCKS + 2)
            }
            val apiPort = if (LocalPortPicker.isFree(LocalPorts.NARCISSUS_API)) {
                LocalPorts.NARCISSUS_API
            } else {
                LocalPortPicker.pickPair(socksPort + 2)
            }
            NarcissusSupport.writeHostedConfig(
                context = context,
                socksPort = socksPort,
                apiPort = apiPort,
                profile = profile,
                upstreamProxy = upstreamProxy,
            )

            val dataDir = NarcissusSupport.dataDir(context)
            val tokenFile = java.io.File(dataDir, "local-api.token")
            var proc: Process? = null
            var apiReady = false
            val apiBase = "http://127.0.0.1:$apiPort"
            val client = NarcissusApiClient({ apiBase }, {
                NarcissusSupport.readApiBaseAndToken(context).second
            })
            apiClient = client

            for (spawnAttempt in 1..3) {
                if (stopped.get()) return
                lastErrorLine = null
                runCatching { tokenFile.delete() }
                val spawned = ProcessBuilder(
                    bin.absolutePath,
                    "-app",
                    "-data-dir",
                    dataDir.absolutePath,
                ).apply {
                    directory(dataDir)
                    redirectErrorStream(true)
                }.start()
                proc = spawned
                process = spawned
                stdinStream = spawned.outputStream

                val logReader = Thread({
                    runCatching {
                        BufferedReader(InputStreamReader(spawned.inputStream)).useLines { lines ->
                            lines.forEach { line ->
                                if (line.contains("error", ignoreCase = true) || line.contains("failed", ignoreCase = true)) {
                                    lastErrorLine = line
                                }
                                LogBus.append("I/Narcissus $line")
                            }
                        }
                    }
                }, "narcissus-vpn-log").apply { isDaemon = true }
                reader = logReader
                logReader.start()

                var retryLockHandoff = false
                val apiDeadline = System.currentTimeMillis() + 8_000L
                while (!stopped.get() && System.currentTimeMillis() < apiDeadline) {
                    if (!spawned.isAlive) {
                        val exitCode = spawned.exitValue()
                        if (exitCode == 3 && spawnAttempt < 3) {
                            // Previous `:ui` host child is still releasing its data-dir lock.
                            Thread.sleep(450)
                            retryLockHandoff = true
                            break
                        }
                        val msg = lastErrorLine ?: "Narcissus core exited (code $exitCode)"
                        if (!stopped.get()) onStopped(msg)
                        return
                    }
                    val (_, tok) = NarcissusSupport.readApiBaseAndToken(context)
                    if (tok.isNotEmpty() && client.getStatus().isSuccess) {
                        apiReady = true
                        break
                    }
                    Thread.sleep(100)
                }
                if (apiReady) break
                if (!retryLockHandoff) break
            }
            if (!apiReady || stopped.get() || proc == null) {
                if (!stopped.get()) onStopped(lastErrorLine ?: "Narcissus API did not respond")
                return
            }

            if (VpnManager.status.value.engineKind == VpnManager.KIND_NARCISSUS) {
                VpnManager.onStage(ConnectStage.LocationSelect)
            }
            client.applyLocationAndTransport(profile).getOrThrow()
            if (VpnManager.status.value.engineKind == VpnManager.KIND_NARCISSUS) {
                VpnManager.onStage(ConnectStage.Dial)
            }
            client.setPower(on = true).getOrThrow()
            if (VpnManager.status.value.engineKind == VpnManager.KIND_NARCISSUS) {
                VpnManager.onStage(ConnectStage.Listener)
            }

            var socksUp = false
            var lastWakeError = ""
            val startDeadline = System.currentTimeMillis() + 45_000L
            while (!stopped.get() && System.currentTimeMillis() < startDeadline) {
                if (!proc.isAlive) break
                val status = client.getStatus().getOrNull()
                NarcissusRuntime.updateStatus(status)
                if (status != null) {
                    status.proxy?.wakeError?.trim()?.takeIf { it.isNotEmpty() }?.let { lastWakeError = it }
                    when (val readiness = status.evaluateStartup(canConnectTcp("127.0.0.1", socksPort))) {
                        is NarcissusStatusView.StartupReadiness.NeedsAuth -> {
                            val msg = trRuntime(
                                "Create and sign in to a Firefox VPN profile first",
                                "ابتدا پروفایل Firefox VPN بسازید و احراز هویت کنید",
                                "أنشئ ملف Firefox VPN وسجّل الدخول أولاً",
                                "Crea e inicia sesión en un perfil de Firefox VPN primero",
                                "Сначала создайте профиль Firefox VPN и войдите",
                                "请先创建并登录 Firefox VPN 配置文件",
                            )
                            NarcissusRuntime.requestAuth(
                                profileId = "",
                                serverName = profile.countryName.ifBlank { "Firefox VPN" },
                                autoConnectAfterAuth = true,
                                reason = readiness.reason.ifBlank { msg },
                            )
                            stop()
                            onStopped(msg)
                            return
                        }
                        is NarcissusStatusView.StartupReadiness.Failed -> {
                            stop()
                            onStopped(readiness.message)
                            return
                        }
                        NarcissusStatusView.StartupReadiness.Ready -> {
                            socksUp = true
                            break
                        }
                        NarcissusStatusView.StartupReadiness.Pending -> Unit
                    }
                }
                Thread.sleep(200)
            }

            if (!socksUp || stopped.get()) {
                if (!stopped.get()) {
                    onStopped(
                        lastWakeError.ifBlank {
                            lastErrorLine ?: trRuntime(
                                "Could not connect Firefox VPN to server",
                                "اتصال Firefox VPN به سرور برقرار نشد",
                                "تعذر اتصال Firefox VPN بالخادم",
                                "No se pudo conectar Firefox VPN al servidor",
                                "Не удалось подключить Firefox VPN к серверу",
                                "Firefox VPN 无法连接到服务器",
                            )
                        },
                    )
                }
                return
            }

            onEstablished(socksPort)

            val exitCode = proc.waitFor()
            if (!stopped.get()) {
                onStopped(lastErrorLine ?: "Narcissus core stopped unexpectedly (code $exitCode)")
            }
        } catch (t: Throwable) {
            if (!stopped.get()) {
                LogBus.append("E/Narcissus ${t.message}")
                onStopped(t.message ?: "Narcissus startup failed")
            }
        } finally {
            runCatching { stdinStream?.close() }
            stdinStream = null
            runCatching { process?.destroy() }
            process = null
        }
    }

    private fun canConnectTcp(host: String, port: Int): Boolean = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 350)
            true
        }
    }.getOrDefault(false)
}
