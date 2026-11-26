package dev.valid7996.narcicgeteway.domain.narcissus

import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Loopback HTTP+JSON client talking to `narcissus -app` via its per-instance
 * `X-Local-Token` header.
 */
class NarcissusApiClient(
    private val baseUrlProvider: () -> String,
    private val tokenProvider: () -> String,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun getStatus(): Result<NarcissusStatusView> = runCatching {
        val body = request("GET", "/api/status")
        json.decodeFromString(NarcissusStatusView.serializer(), body)
    }

    fun getAccounts(): Result<NarcissusAccountsResponse> = runCatching {
        val body = request("GET", "/api/accounts")
        json.decodeFromString(NarcissusAccountsResponse.serializer(), body)
    }

    fun setPower(on: Boolean, auto: Boolean = false): Result<Unit> = runCatching {
        val payload = """{"on":$on,"auto":$auto}"""
        request("POST", "/api/power", payload)
    }

    fun setLocation(countryCode: String): Result<Unit> = runCatching {
        val escaped = json.encodeToString(kotlinx.serialization.serializer<String>(), countryCode)
        request("POST", "/api/location", """{"country":$escaped}""")
    }

    fun activateAccount(id: String): Result<Unit> = runCatching {
        request("POST", "/api/accounts/$id/activate", "{}")
    }

    fun setAccountEnabled(id: String, enabled: Boolean): Result<Unit> = runCatching {
        request("POST", "/api/accounts/$id/enabled", """{"enabled":$enabled}""")
    }

    fun refreshAccountUsage(id: String): Result<Unit> = runCatching {
        request("POST", "/api/accounts/$id/refresh", "{}")
    }

    fun removeAccount(id: String): Result<Unit> = runCatching {
        request("DELETE", "/api/accounts/$id")
    }

    fun startSignIn(email: String, password: String): Result<NarcissusSignInState> = runCatching {
        val e = json.encodeToString(kotlinx.serialization.serializer<String>(), email.trim())
        val p = json.encodeToString(kotlinx.serialization.serializer<String>(), password)
        val body = request("POST", "/api/signin", """{"email":$e,"password":$p}""")
        json.decodeFromString(NarcissusSignInState.serializer(), body)
    }

    fun reauthAccount(accountId: String): Result<NarcissusSignInState> = runCatching {
        val a = json.encodeToString(kotlinx.serialization.serializer<String>(), accountId.trim())
        val body = request("POST", "/api/signin", """{"account_id":$a}""")
        json.decodeFromString(NarcissusSignInState.serializer(), body)
    }

    fun startBrowserSignIn(email: String, sessionToken: String): Result<NarcissusSignInState> = runCatching {
        val e = json.encodeToString(kotlinx.serialization.serializer<String>(), email.trim())
        val t = json.encodeToString(kotlinx.serialization.serializer<String>(), sessionToken.trim())
        val body = request("POST", "/api/signin/browser", """{"email":$e,"session_token":$t}""")
        json.decodeFromString(NarcissusSignInState.serializer(), body)
    }

    fun getSignIn(id: String): Result<NarcissusSignInState> = runCatching {
        val body = request("GET", "/api/signin/$id")
        json.decodeFromString(NarcissusSignInState.serializer(), body)
    }

    fun submitSignInAnswer(id: String, value: String): Result<NarcissusSignInState> = runCatching {
        val v = json.encodeToString(kotlinx.serialization.serializer<String>(), value.trim())
        val body = request("POST", "/api/signin/$id", """{"value":$v}""")
        json.decodeFromString(NarcissusSignInState.serializer(), body)
    }

    fun cancelSignIn(id: String): Result<Unit> = runCatching {
        request("DELETE", "/api/signin/$id")
    }

    fun openBrowserSignInProxy(port: Int = 0): Result<String> = runCatching {
        val body = request("POST", "/api/signin/browser/proxy", """{"port":$port}""")
        val obj = json.parseToJsonElement(body).jsonObject
        obj["address"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: error("Missing address from sign-in proxy")
    }

    fun closeBrowserSignInProxy(): Result<Unit> = runCatching {
        request("DELETE", "/api/signin/browser/proxy")
    }

    fun getSettings(): Result<NarcissusCoreConfig> = runCatching {
        val body = request("GET", "/api/settings")
        json.decodeFromString(NarcissusSettingsEnvelope.serializer(), body).config
    }

    fun putSettings(config: NarcissusCoreConfig): Result<Unit> = runCatching {
        val payload = json.encodeToString(NarcissusSettingsEnvelope.serializer(), NarcissusSettingsEnvelope(config))
        request("PUT", "/api/settings", payload)
    }

    fun exitApp(): Result<Unit> = runCatching {
        request("POST", "/api/app/exit", "{}")
    }

    fun applyLocationAndTransport(profile: NarcissusProfile): Result<Unit> = runCatching {
        val current = getSettings().getOrThrow()
        val updated = current.copy(
            proxy = current.proxy.copy(
                country = profile.effectiveLocationParam(),
                server = "",
                transport = profile.transport.ifBlank { NarcissusProfile.TRANSPORT_H2 },
            ),
            network = current.network.copy(
                apiRelay = profile.apiRelay.ifBlank { current.network.apiRelay },
                apiRelayEnabled = if (profile.apiRelay.isNotBlank()) true else current.network.apiRelayEnabled,
                sharedRelayEnabled = profile.sharedRelayEnabled,
            ),
        )
        if (updated != current) {
            putSettings(updated).getOrThrow()
        }
        setLocation(profile.effectiveLocationParam()).getOrThrow()
    }

    private fun request(method: String, path: String, jsonBody: String? = null): String {
        val base = baseUrlProvider().trimEnd('/')
        if (base.isEmpty()) error("Narcissus daemon is not running")
        val conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5_000
            readTimeout = 20_000
            val tok = tokenProvider().trim()
            if (tok.isNotEmpty()) setRequestProperty("X-Local-Token", tok)
            setRequestProperty("Accept", "application/json")
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val text = stream?.use {
            BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
        }.orEmpty()
        if (code !in 200..299) {
            val apiError = runCatching {
                json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            throw IllegalStateException(apiError?.takeIf { it.isNotBlank() } ?: "HTTP $code: $text")
        }
        return text
    }

    companion object {
        fun parseRemoteSettingsCount(rawJson: String): Int = runCatching {
            val data: JsonArray = Json { ignoreUnknownKeys = true }
                .parseToJsonElement(rawJson).jsonObject["data"]?.jsonArray ?: return@runCatching 0
            data.count { el ->
                val o: JsonObject = el.jsonObject
                o["code"]?.jsonPrimitive?.contentOrNull != null &&
                    o["cities"]?.jsonArray?.isNotEmpty() == true &&
                    o["locked"]?.jsonPrimitive?.booleanOrNull != null
            }
        }.getOrDefault(0)
    }
}
