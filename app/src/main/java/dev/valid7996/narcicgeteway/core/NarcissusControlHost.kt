package dev.valid7996.narcicgeteway.core

import android.content.Context
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.narcissus.JvmNarcissusActions
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusActions
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusApiClient
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import kotlinx.coroutines.delay
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import kotlin.concurrent.Volatile

/**
 * UI-process coordinator for Firefox VPN (`libnarcissus.so`) account management,
 * re-using the live `:vpn` daemon whenever connected or starting a temporary hosted daemon
 * for interactive FxA authentication.
 */
class NarcissusControlHost(context: Context) {
    private val appContext = context.applicationContext

    @Volatile private var uiProcess: Process? = null
    @Volatile private var uiStdin: OutputStream? = null
    private val startLock = Any()

    val actions: NarcissusActions = JvmNarcissusActions(
        supportsEmbeddedBrowserSignIn = true,
        isAvailableFn = { NarcissusSupport.isBinaryAvailable(appContext) },
        ensureDaemonStartedFn = { ensureDaemonClient() },
        hasUsableAccountFn = { NarcissusSupport.hasUsableAccount(appContext) },
    )

    suspend fun syncAccountsQuietly() {
        if (!NarcissusSupport.isBinaryAvailable(appContext)) return
        val accountsDir = java.io.File(NarcissusSupport.dataDir(appContext), "accounts")
        val hasDirs = accountsDir.listFiles { f -> f.isDirectory }?.isNotEmpty() == true
        if (!hasDirs) return
        runCatching {
            val client = ensureDaemonClient()
            val list = client.getAccounts().getOrThrow().accounts
            NarcissusRuntime.updateAccounts(list)
        }
    }

    fun releaseForVpn() {
        val (base, token) = NarcissusSupport.readApiBaseAndToken(appContext)
        if (token.isNotEmpty()) {
            runCatching { NarcissusApiClient({ base }, { token }).exitApp() }
        }
        runCatching { uiStdin?.close() }
        uiStdin = null
        runCatching { uiProcess?.destroy() }
        uiProcess = null
    }

    private suspend fun ensureDaemonClient(): NarcissusApiClient {
        val (existingBase, existingToken) = NarcissusSupport.readApiBaseAndToken(appContext)
        if (existingToken.isNotEmpty()) {
            val existingClient = NarcissusApiClient({ existingBase }, { existingToken })
            if (existingClient.getStatus().isSuccess) {
                return existingClient
            }
        }

        val startedPorts = synchronized(startLock) {
            val (recheckBase, recheckToken) = NarcissusSupport.readApiBaseAndToken(appContext)
            if (recheckToken.isNotEmpty() && NarcissusApiClient({ recheckBase }, { recheckToken }).getStatus().isSuccess) {
                null to NarcissusApiClient({ recheckBase }, { recheckToken })
            } else {
                val bin = NarcissusSupport.binary(appContext)
                require(bin.canExecute()) { "libnarcissus.so is missing or not executable" }

                releaseForVpn()
                val socks = if (LocalPortPicker.isFree(LocalPorts.NARCISSUS_SOCKS)) LocalPorts.NARCISSUS_SOCKS else LocalPortPicker.pickPair(LocalPorts.NARCISSUS_SOCKS + 2)
                val api = if (LocalPortPicker.isFree(LocalPorts.NARCISSUS_API)) LocalPorts.NARCISSUS_API else LocalPortPicker.pickPair(socks + 2)
                NarcissusSupport.writeHostedConfig(appContext, socksPort = socks, apiPort = api)

                val dataDir = NarcissusSupport.dataDir(appContext)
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
                uiProcess = proc
                uiStdin = proc.outputStream
                Thread({
                    runCatching {
                        BufferedReader(InputStreamReader(proc.inputStream)).useLines { lines ->
                            lines.forEach { line -> LogBus.append("I/NarcissusHost $line") }
                        }
                    }
                }, "narcissus-ui-log").apply { isDaemon = true }.start()
                (socks to api) to null
            }
        }
        startedPorts.second?.let { return it }
        val apiPort = startedPorts.first!!.second

        val apiBase = "http://127.0.0.1:$apiPort"
        val client = NarcissusApiClient({ apiBase }, {
            NarcissusSupport.readApiBaseAndToken(appContext).second
        })
        repeat(60) {
            val (liveBase, tok) = NarcissusSupport.readApiBaseAndToken(appContext)
            if (tok.isNotEmpty() && client.getStatus().isSuccess) {
                return client
            }
            val proc = uiProcess
            if (proc != null && !proc.isAlive) {
                val exit = proc.exitValue()
                // If `:vpn` won the lock race, re-attach to the `:vpn` daemon instead of failing.
                if (exit == 3 && tok.isNotEmpty()) {
                    val liveClient = NarcissusApiClient({ liveBase }, { tok })
                    if (liveClient.getStatus().isSuccess) return liveClient
                }
                error("Narcissus host exited with code $exit")
            }
            delay(100)
        }
        error("Timed out waiting for Narcissus local control API")
    }
}
