package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusApiClient
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusHostedConfig
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusStatusView
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.Volatile

/**
 * Desktop host/driver for the bundled `narcissus` Firefox VPN core running in `-app` mode.
 */
class NarcissusDriver {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    private val lock = Any()
    @Volatile private var process: ManagedProcess? = null
    @Volatile private var apiPort: Int = LocalPorts.NARCISSUS_API
    @Volatile private var socksPort: Int = LocalPorts.NARCISSUS_SOCKS
    @Volatile private var tunnelActive: Boolean = false
    @Volatile private var activeBypassHosts: Set<String> = emptySet()

    fun currentBypassHosts(profile: NarcissusProfile): Set<String> = buildSet {
        profile.serverHost.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
        addAll(activeBypassHosts)
    }

    val dataDir: File by lazy { File(HostOs.dataDir(), "narcissus").apply { mkdirs() } }

    fun isAvailable(): Boolean = EngineWorkspace.extractBinary("narcissus") != null

    fun hasUsableAccount(): Boolean {
        if (NarcissusRuntime.hasReadyAccount()) return true
        val accountsDir = File(dataDir, "accounts")
        val subdirs = accountsDir.listFiles { f -> f.isDirectory } ?: return false
        return subdirs.any { dir ->
            val file = File(dir, "account.json")
            if (!file.isFile) return@any false
            val text = runCatching { file.readText() }.getOrNull() ?: return@any false
            val status = runCatching {
                json.parseToJsonElement(text).jsonObject["status"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            status == "ready" || status.isNullOrBlank()
        }
    }

    fun isAlive(): Boolean = tunnelActive && process?.isAlive == true

    fun syncAccountsQuietly() {
        if (!isAvailable()) return
        val accountsDir = File(dataDir, "accounts")
        if (accountsDir.listFiles { f -> f.isDirectory }.isNullOrEmpty()) return
        ensureDaemonStarted().onSuccess { client ->
            client.getAccounts().onSuccess { resp ->
                NarcissusRuntime.updateAccounts(resp.accounts)
            }
        }
    }

    fun ensureDaemonStarted(): Result<NarcissusApiClient> = runCatching {
        synchronized(lock) {
            val existing = process
            if (existing?.isAlive == true) {
                val client = apiClientFor(apiPort)
                if (client.getStatus().isSuccess) return@runCatching client
            }

            val bin = EngineWorkspace.extractBinary("narcissus")
                ?: error("narcissus binary is missing from desktop resources")

            if (existing != null) {
                runCatching { apiClientFor(apiPort).exitApp() }
                runCatching { existing.stop() }
                process = null
            }

            val socks = PortAllocator.allocateTcp(LocalPorts.NARCISSUS_SOCKS)
            val api = PortAllocator.allocateTcp(LocalPorts.NARCISSUS_API, exclude = setOf(socks))
            socksPort = socks
            apiPort = api
            writeConfig(socksPort = socks, apiPort = api)
            runCatching { File(dataDir, "local-api.token").delete() }

            val proc = ProcessSupervisor.start(
                tag = "Narcissus",
                command = listOf(bin.absolutePath, "-app", "-data-dir", dataDir.absolutePath),
                workingDir = dataDir,
            )
            process = proc
        }

        val client = apiClientFor(apiPort)
        val deadline = System.currentTimeMillis() + 8_000L
        while (System.currentTimeMillis() < deadline) {
            val proc = process ?: break
            if (!proc.isAlive) {
                error("Narcissus core exited: ${proc.recentOutput(8)}")
            }
            if (readToken().isNotEmpty() && client.getStatus().isSuccess) {
                return@runCatching client
            }
            Thread.sleep(100)
        }
        error("Timed out waiting for Narcissus daemon API on port $apiPort")
    }

    fun start(profile: NarcissusProfile): Result<Int> = runCatching {
        val client = ensureDaemonStarted().getOrThrow()
        client.applyLocationAndTransport(profile).getOrThrow()
        client.setPower(on = true).getOrThrow()
        tunnelActive = true

        var lastWakeError = ""
        val deadline = System.currentTimeMillis() + 45_000L
        while (System.currentTimeMillis() < deadline) {
            val proc = process ?: error("Narcissus process stopped")
            if (!proc.isAlive) {
                tunnelActive = false
                error("Narcissus core stopped: ${proc.recentOutput(8)}")
            }
            val status = client.getStatus().getOrNull()
            NarcissusRuntime.updateStatus(status)
            if (status != null) {
                status.proxy?.wakeError?.trim()?.takeIf { it.isNotEmpty() }?.let { lastWakeError = it }
                when (val readiness = status.evaluateStartup(canConnectTcp("127.0.0.1", socksPort))) {
                    is NarcissusStatusView.StartupReadiness.NeedsAuth -> {
                        tunnelActive = false
                        runCatching { client.setPower(on = false) }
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
                        error(msg)
                    }
                    is NarcissusStatusView.StartupReadiness.Failed -> {
                        tunnelActive = false
                        runCatching { client.setPower(on = false) }
                        error(readiness.message)
                    }
                    NarcissusStatusView.StartupReadiness.Ready -> {
                        activeBypassHosts = buildSet {
                            profile.serverHost.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                            status.proxy?.upstream?.substringBeforeLast(':')?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                        }
                        LogBus.append("I/Narcissus Firefox VPN ready on 127.0.0.1:$socksPort (upstream=${status.proxy?.upstream.orEmpty()})")
                        return@runCatching socksPort
                    }
                    NarcissusStatusView.StartupReadiness.Pending -> Unit
                }
            }
            Thread.sleep(200)
        }
        tunnelActive = false
        runCatching { client.setPower(on = false) }
        error(
            lastWakeError.ifBlank {
                trRuntime(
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

    fun stopTunnel() {
        tunnelActive = false
        activeBypassHosts = emptySet()
        if (process?.isAlive == true) {
            runCatching { apiClientFor(apiPort).setPower(on = false) }
        }
    }

    fun shutdown() {
        tunnelActive = false
        activeBypassHosts = emptySet()
        val proc = process ?: return
        process = null
        if (proc.isAlive) {
            runCatching { apiClientFor(apiPort).exitApp() }
            Thread.sleep(150)
        }
        runCatching { proc.process.outputStream.close() }
        runCatching { proc.stop() }
    }

    private fun apiClientFor(port: Int): NarcissusApiClient =
        NarcissusApiClient({ "http://127.0.0.1:$port" }, { readToken() })

    private fun readToken(): String {
        val file = File(dataDir, "local-api.token")
        return if (file.isFile) runCatching { file.readText().trim() }.getOrDefault("") else ""
    }

    private fun writeConfig(socksPort: Int, apiPort: Int) {
        val listFile = File(dataDir, "server-list.json")
        if (!listFile.isFile || listFile.length() == 0L) {
            runCatching {
                val payload = NarcissusHostedConfig.buildFallbackServerListCacheJson()
                listFile.writeText(json.encodeToString(JsonObject.serializer(), payload))
            }
        }
        val cfgFile = File(dataDir, "config.json")
        val existing: JsonObject? = if (cfgFile.isFile) {
            runCatching { json.parseToJsonElement(cfgFile.readText()).jsonObject }.getOrNull()
        } else null
        val merged = NarcissusHostedConfig.buildConfigJson(
            existing = existing,
            socksPort = socksPort,
            apiPort = apiPort,
            profile = null,
        )
        cfgFile.writeText(json.encodeToString(JsonObject.serializer(), merged))
    }

    private fun canConnectTcp(host: String, port: Int): Boolean = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 300)
            true
        }
    }.getOrDefault(false)
}
