package dev.valid7996.narcicgeteway.core

import android.content.Context
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusApiClient
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusHostedConfig
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Helpers for managing the standalone `libnarcissus.so` binary, config.json,
 * loopback API token, and multi-process handoff between UI and `:vpn`.
 */
object NarcissusSupport {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    fun binary(context: Context): File = File(context.applicationInfo.nativeLibraryDir, "libnarcissus.so")

    fun isBinaryAvailable(context: Context): Boolean = binary(context).canExecute()

    fun dataDir(context: Context): File = File(context.filesDir, "narcissus").apply { mkdirs() }

    /**
     * Checks whether at least one authenticated Firefox VPN account exists (either in memory or
     * persisted under `<filesDir>/narcissus/accounts`), avoiding any delay on cold boot.
     */
    fun hasUsableAccount(context: Context): Boolean {
        if (NarcissusRuntime.hasReadyAccount()) return true
        val accountsDir = File(dataDir(context), "accounts")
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

    fun readApiBaseAndToken(context: Context): Pair<String, String> {
        val dir = dataDir(context)
        val cfgFile = File(dir, "config.json")
        var listen = "127.0.0.1:${LocalPorts.NARCISSUS_API}"
        if (cfgFile.isFile) {
            runCatching {
                val root = json.parseToJsonElement(cfgFile.readText()).jsonObject
                val dash = root["dashboard"]?.jsonObject?.get("listen")?.jsonPrimitive?.contentOrNull
                if (!dash.isNullOrBlank()) listen = dash
            }
        }
        val tokenFile = File(dir, "local-api.token")
        val token = if (tokenFile.isFile) runCatching { tokenFile.readText().trim() }.getOrDefault("") else ""
        return "http://$listen" to token
    }

    fun ensureFallbackServerListCache(context: Context) {
        val listFile = File(dataDir(context), "server-list.json")
        if (listFile.isFile && listFile.length() > 0L) return
        runCatching {
            val payload = NarcissusHostedConfig.buildFallbackServerListCacheJson()
            listFile.writeText(json.encodeToString(JsonObject.serializer(), payload))
        }
    }

    fun writeHostedConfig(
        context: Context,
        socksPort: Int,
        apiPort: Int,
        profile: NarcissusProfile? = null,
        upstreamProxy: String? = null,
    ) {
        val dir = dataDir(context)
        ensureFallbackServerListCache(context)
        val cfgFile = File(dir, "config.json")
        val existing: JsonObject? = if (cfgFile.isFile) {
            runCatching { json.parseToJsonElement(cfgFile.readText()).jsonObject }.getOrNull()
        } else null
        val merged = NarcissusHostedConfig.buildConfigJson(
            existing = existing,
            socksPort = socksPort,
            apiPort = apiPort,
            profile = profile,
            upstreamProxy = upstreamProxy,
        )
        cfgFile.writeText(json.encodeToString(JsonObject.serializer(), merged))
    }

    /**
     * Asks any existing Narcissus child holding `dataDir` (such as UI account manager) to exit
     * cleanly before `:vpn` spawns the long-lived tunnel child on the same directory lock.
     */
    fun stopAnyRunningDaemon(context: Context, waitMs: Long = 5_000L) {
        val (base, token) = readApiBaseAndToken(context)
        if (token.isEmpty()) return
        val client = NarcissusApiClient({ base }, { token })
        if (client.getStatus().isFailure) return
        client.exitApp()
        val deadline = System.currentTimeMillis() + waitMs
        while (System.currentTimeMillis() < deadline) {
            if (client.getStatus().isFailure) {
                Thread.sleep(250)
                return
            }
            Thread.sleep(100)
        }
    }
}
