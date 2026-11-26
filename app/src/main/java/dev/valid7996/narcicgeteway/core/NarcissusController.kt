package dev.valid7996.narcicgeteway.core

import android.content.Context
import dev.valid7996.narcicgeteway.NrgSecureApp
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusApiClient
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusEngineState
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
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
    private val onEstablished: (socksPort: Int) -> Unit,
    private val onStopped: (String?) -> Unit,
) {
    private val stopped = AtomicBoolean(false)
    @Volatile private var process: Process? = null
    @Volatile private var stdinStream: OutputStream? = null
    @Volatile private var worker: Thread? = null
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
        runCatching { process?.destroy() }
        process = null
        runCatching { worker?.interrupt() }
    }

    private fun runSession(bin: java.io.File, profile: NarcissusProfile) {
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
            )

            val dataDir = NarcissusSupport.dataDir(context)
            val tokenFile = java.io.File(dataDir, "local-api.token")
            runCatching { tokenFile.delete() }

            val proc = ProcessBuilder(
                bin.absolutePath,
                "-app",
                "-data-dir",
                dataDir.absolutePath,
            ).apply {
                directory(dataDir)
                redirectErrorStream(true)
            }.start()
            process = proc
            stdinStream = proc.outputStream

            val reader = Thread({
                runCatching {
                    BufferedReader(InputStreamReader(proc.inputStream)).useLines { lines ->
                        lines.forEach { line ->
                            if (line.contains("error", ignoreCase = true) || line.contains("failed", ignoreCase = true)) {
                                lastErrorLine = line
                            }
                            LogBus.append("I/Narcissus $line")
                        }
                    }
                }
            }, "narcissus-vpn-log").apply { isDaemon = true }
            reader.start()

            val apiBase = "http://127.0.0.1:$apiPort"
            val client = NarcissusApiClient({ apiBase }, {
                NarcissusSupport.readApiBaseAndToken(context).second
            })
            apiClient = client

            var apiReady = false
            val apiDeadline = System.currentTimeMillis() + 8_000L
            while (!stopped.get() && System.currentTimeMillis() < apiDeadline) {
                if (!proc.isAlive) {
                    val msg = lastErrorLine ?: "Narcissus core exited (code ${proc.exitValue()})"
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
            if (!apiReady || stopped.get()) {
                if (!stopped.get()) onStopped(lastErrorLine ?: "Narcissus API did not respond")
                return
            }

            client.applyLocationAndTransport(profile)
            client.setPower(on = true).getOrThrow()

            var socksUp = false
            val startDeadline = System.currentTimeMillis() + 30_000L
            while (!stopped.get() && System.currentTimeMillis() < startDeadline) {
                if (!proc.isAlive) break
                val status = client.getStatus().getOrNull()
                NarcissusRuntime.updateStatus(status)
                if (status != null) {
                    when (status.state.code) {
                        NarcissusEngineState.CODE_NO_ACCOUNTS,
                        NarcissusEngineState.CODE_NO_USABLE_ACCOUNT -> {
                            val msg = "ابتدا پروفایل Firefox VPN بسازید و احراز هویت کنید"
                            NarcissusRuntime.requestAuth(
                                profileId = "",
                                serverName = profile.countryName.ifBlank { "Firefox VPN" },
                                autoConnectAfterAuth = true,
                                reason = status.state.message.ifBlank { msg },
                            )
                            stop()
                            onStopped(msg)
                            return
                        }
                    }
                    if (status.state.phase == NarcissusEngineState.PHASE_ERROR) {
                        val msg = status.state.message.ifBlank { "Narcissus proxy error" }
                        stop()
                        onStopped(msg)
                        return
                    }
                    if (status.state.phase == NarcissusEngineState.PHASE_RUNNING && canConnectTcp("127.0.0.1", socksPort)) {
                        socksUp = true
                        break
                    }
                }
                Thread.sleep(200)
            }

            if (!socksUp || stopped.get()) {
                if (!stopped.get()) onStopped(lastErrorLine ?: "Firefox VPN proxy listener timed out")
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
