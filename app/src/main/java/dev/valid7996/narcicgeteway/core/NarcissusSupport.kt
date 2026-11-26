package dev.valid7996.narcicgeteway.core

import android.content.Context
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusApiClient
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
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

    fun writeHostedConfig(
        context: Context,
        socksPort: Int,
        apiPort: Int,
        profile: NarcissusProfile? = null,
    ) {
        val dir = dataDir(context)
        val cfgFile = File(dir, "config.json")
        val existing: JsonObject? = if (cfgFile.isFile) {
            runCatching { json.parseToJsonElement(cfgFile.readText()).jsonObject }.getOrNull()
        } else null

        val oldProxy = existing?.get("proxy") as? JsonObject
        val oldNetwork = existing?.get("network") as? JsonObject
        val oldAccounts = existing?.get("accounts") as? JsonObject

        val merged = buildJsonObject {
            put("version", 2)
            putJsonObject("proxy") {
                oldProxy?.forEach { (k, v) ->
                    if (k != "listen" && k != "country" && k != "server" && k != "transport") put(k, v)
                }
                put("listen", "127.0.0.1:$socksPort")
                if (profile != null) {
                    put("country", profile.effectiveLocationParam())
                    put("server", "")
                    put("transport", profile.transport.ifBlank { NarcissusProfile.TRANSPORT_H2 })
                } else {
                    put("country", oldProxy?.get("country") ?: JsonPrimitive(""))
                    put("server", oldProxy?.get("server") ?: JsonPrimitive(""))
                    put("transport", oldProxy?.get("transport") ?: JsonPrimitive(NarcissusProfile.TRANSPORT_H2))
                }
            }
            putJsonObject("dashboard") {
                put("enabled", true)
                put("listen", "127.0.0.1:$apiPort")
            }
            putJsonObject("system_proxy") {
                put("mode", "clear")
            }
            putJsonObject("routing") {
                put("enabled", false)
            }
            if (oldAccounts != null) {
                put("accounts", oldAccounts)
            }
            putJsonObject("network") {
                if (oldNetwork != null) {
                    oldNetwork.forEach { (k, v) ->
                        if (profile == null || (k != "shared_relay_enabled" && !(profile.apiRelay.isNotBlank() && (k == "api_relay" || k == "api_relay_enabled")))) {
                            put(k, v)
                        }
                    }
                }
                if (profile != null) {
                    if (profile.apiRelay.isNotBlank()) {
                        put("api_relay", profile.apiRelay.trim())
                        put("api_relay_enabled", true)
                    }
                    put("shared_relay_enabled", profile.sharedRelayEnabled)
                } else if (oldNetwork == null) {
                    put("shared_relay_enabled", true)
                }
            }
        }
        cfgFile.writeText(json.encodeToString(JsonObject.serializer(), merged))
    }

    /**
     * Asks any existing Narcissus child holding `dataDir` (such as UI account manager) to exit
     * cleanly before `:vpn` spawns the long-lived tunnel child on the same directory lock.
     */
    fun stopAnyRunningDaemon(context: Context, waitMs: Long = 2_500L) {
        val (base, token) = readApiBaseAndToken(context)
        if (token.isEmpty()) return
        val client = NarcissusApiClient({ base }, { token })
        if (client.getStatus().isFailure) return
        client.exitApp()
        val deadline = System.currentTimeMillis() + waitMs
        while (System.currentTimeMillis() < deadline) {
            if (client.getStatus().isFailure) {
                Thread.sleep(150)
                return
            }
            Thread.sleep(100)
        }
    }
}
