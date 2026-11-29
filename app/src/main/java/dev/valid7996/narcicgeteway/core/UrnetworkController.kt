package dev.valid7996.narcicgeteway.core

import android.content.Context
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.UrnetworkProfile
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.Volatile
import org.json.JSONObject

/**
 * Owns the `liburnetwork.so` child process inside `:vpn` (`NrgVpnService`).
 *
 * SOCKS mode, exactly like the Firefox VPN core: the core serves SOCKS5 on 127.0.0.1
 * and the service bridges the TUN into it with `bridgeEngine`. Because `NrgVpnService`
 * places this app package in `addDisallowedApplication`, the core's own control
 * traffic (sign-in, balance, locations) bypasses the TUN directly while phone traffic
 * flows into the bridge.
 *
 * The core's contract: only lines starting `[ur] ` are read — `listening` when the
 * SOCKS server is up, `error <text>` on failure, `ev {json}` for window/contract/
 * refused/logout events. Stop by closing stdin; the core exits on its own. A refused
 * sign-in (`logout` with a `register` cause) is retried once after signing in again
 * with the stored recovery phrase.
 */
class UrnetworkController(
    private val context: Context,
    private val profileJson: String,
    private val onEstablished: (socksPort: Int) -> Unit,
    private val onStopped: (String?) -> Unit,
) {
    private val stopped = AtomicBoolean(false)
    @Volatile private var process: Process? = null
    @Volatile private var stdinStream: OutputStream? = null
    @Volatile private var worker: Thread? = null
    @Volatile private var lastErrorLine: String? = null
    @Volatile private var loggedOut = false
    @Volatile private var accountRefused = false
    @Volatile private var addedProviders = 0

    val isRunning: Boolean
        get() = !stopped.get() && process?.isAlive == true

    fun start(): Boolean {
        val bin = UrnetworkSupport.binary(context)
        if (!bin.canExecute()) {
            LogBus.append("E/urnetwork liburnetwork.so is missing for this device ABI")
            onStopped("هسته URnetwork (liburnetwork.so) در این نسخه موجود نیست")
            return false
        }
        if (!UrnetworkSupport.hasAccount(context)) {
            onStopped("اول حساب URnetwork را بسازید")
            return false
        }
        stopped.set(false)
        val t = Thread({
            runSession()
        }, "urnetwork-vpn-worker").apply { isDaemon = true }
        worker = t
        t.start()
        return true
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        runCatching { stdinStream?.close() }
        stdinStream = null
        runCatching { process?.destroy() }
        process = null
        runCatching { worker?.interrupt() }
    }

    private fun runSession() {
        val profile = runCatching {
            Json { ignoreUnknownKeys = true }.decodeFromString(UrnetworkProfile.serializer(), profileJson)
        }.getOrElse {
            onStopped("پروفایل URnetwork نامعتبر است")
            return
        }
        val socksPort = if (LocalPortPicker.isFree(LocalPorts.URNWORK_SOCKS)) {
            LocalPorts.URNWORK_SOCKS
        } else {
            LocalPortPicker.pickPair(LocalPorts.URNWORK_SOCKS + 2)
        }
        val roleDir = UrnetworkSupport.roleDir(context, "vpn")
        val accountFile = UrnetworkSupport.accountFile(context)

        // A refused sign-in is retried once after signing in again with the recovery phrase.
        for (attempt in 1..2) {
            if (stopped.get()) return
            loggedOut = false
            accountRefused = false
            addedProviders = 0
            lastErrorLine = null
            val result = runAttempt(profile, roleDir, accountFile, socksPort)
            when (result) {
                AttemptResult.Established -> return
                AttemptResult.Stopped -> return
                AttemptResult.Failed -> {
                    if (!stopped.get()) onStopped(lastErrorLine ?: "اتصال URnetwork برقرار نشد")
                    return
                }
                AttemptResult.LoggedOut -> {
                    if (attempt == 1 && UrnetworkSupport.reauth(context)) {
                        LogBus.append("I/urnetwork signed in again, retrying the session")
                        continue
                    }
                    if (!stopped.get()) {
                        onStopped("URnetwork ورود این حساب را دیگر نمی‌پذیرد؛ با عبارت بازیابی دوباره وارد شوید")
                    }
                    return
                }
            }
        }
    }

    private enum class AttemptResult { Established, Stopped, Failed, LoggedOut }

    private fun runAttempt(
        profile: UrnetworkProfile,
        roleDir: java.io.File,
        accountFile: java.io.File,
        socksPort: Int,
    ): AttemptResult {
        try {
            val args = arrayListOf(
                UrnetworkSupport.binary(context).absolutePath,
                "-state", roleDir.absolutePath,
                "-account", accountFile.absolutePath,
                "-socks", "127.0.0.1:$socksPort",
                "-memory", "48",
                "-desc", "NarcicGetway · ${android.os.Build.MODEL}".take(60),
                "-dns", UrnetworkSupport.systemDns(context).joinToString(","),
                "-country", UrnetworkSupport.networkCountry(context),
                "-control",
            )
            profile.effectiveLocationJson().takeIf { it.isNotBlank() }?.let { args += listOf("-location", it) }
            if (profile.blockerEnabled) args += "-blocker"

            val spawned = ProcessBuilder(args).directory(roleDir).redirectErrorStream(true)
                .also { UrnetworkSupport.runEnv(it, context, roleDir) }.start()
            process = spawned
            stdinStream = spawned.outputStream

            val listening = AtomicBoolean(false)
            Thread({
                runCatching {
                    BufferedReader(InputStreamReader(spawned.inputStream, Charsets.UTF_8)).useLines { lines ->
                        lines.forEach { raw ->
                            val line = raw.trim()
                            if (!line.startsWith("[ur] ")) return@forEach
                            val ev = line.removePrefix("[ur] ")
                            when {
                                ev.startsWith("listening") -> listening.set(true)
                                ev.startsWith("error ") -> {
                                    lastErrorLine = ev.removePrefix("error ")
                                    LogBus.append("E/urnetwork $ev")
                                }
                                ev.startsWith("ev ") -> {
                                    val json = runCatching { JSONObject(ev.removePrefix("ev ")) }.getOrNull()
                                        ?: return@forEach
                                    when (json.optString("t")) {
                                        "window" -> addedProviders = json.optInt("added")
                                        "refused" -> lastErrorLine = json.optString("why")
                                        "logout" -> {
                                            loggedOut = true
                                            accountRefused = json.optString("cause").startsWith("register")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }, "urnetwork-vpn-log").apply { isDaemon = true }.start()

            val deadline = System.currentTimeMillis() + 45_000L
            var ready = false
            while (!stopped.get() && System.currentTimeMillis() < deadline) {
                if (!spawned.isAlive) break
                if (listening.get() && canConnectTcp("127.0.0.1", socksPort)) {
                    ready = true
                    break
                }
                if (loggedOut) break
                Thread.sleep(150)
            }
            if (stopped.get()) return AttemptResult.Stopped
            if (loggedOut) return AttemptResult.LoggedOut
            if (!ready || !spawned.isAlive) {
                return AttemptResult.Failed
            }

            onEstablished(socksPort)

            val exitCode = spawned.waitFor()
            if (stopped.get()) return AttemptResult.Stopped
            if (loggedOut) return AttemptResult.LoggedOut
            lastErrorLine = lastErrorLine ?: "URnetwork core stopped unexpectedly (code $exitCode)"
            return AttemptResult.Failed
        } catch (t: Throwable) {
            if (!stopped.get()) {
                LogBus.append("E/urnetwork ${t.message}")
                lastErrorLine = t.message ?: "URnetwork startup failed"
            }
            return if (stopped.get()) AttemptResult.Stopped else AttemptResult.Failed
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
