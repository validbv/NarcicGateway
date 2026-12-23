package dev.valid7996.narcicgeteway.domain.narcissus

import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Shared lossless builder for hosted `narcissus -app` `config.json` files on Android and Desktop.
 */
object NarcissusHostedConfig {
    fun buildConfigJson(
        existing: JsonObject?,
        socksPort: Int,
        apiPort: Int,
        profile: NarcissusProfile? = null,
        upstreamProxy: String? = null,
    ): JsonObject {
        val oldProxy = existing?.get("proxy") as? JsonObject
        val oldNetwork = existing?.get("network") as? JsonObject
        val oldAccounts = existing?.get("accounts") as? JsonObject
        val oldRouting = existing?.get("routing") as? JsonObject
        val oldDns = existing?.get("dns")
        val oldTun = existing?.get("tun")

        return buildJsonObject {
            put("version", 2)
            putJsonObject("proxy") {
                val hasExplicitTransport = profile != null &&
                    profile.transport.isNotBlank() &&
                    profile.transport != NarcissusProfile.TRANSPORT_H2
                oldProxy?.forEach { (k, v) ->
                    val overriddenByProfile = profile != null && (
                        k == "country" ||
                            k == "server" ||
                            (k == "transport" && hasExplicitTransport)
                        )
                    if (k != "listen" && !overriddenByProfile) {
                        put(k, v)
                    }
                }
                put("listen", "127.0.0.1:$socksPort")
                if (profile != null) {
                    put("country", profile.effectiveLocationParam())
                    put("server", "")
                    if (hasExplicitTransport || oldProxy?.containsKey("transport") != true) {
                        put("transport", profile.transport.ifBlank { NarcissusProfile.TRANSPORT_H2 })
                    }
                } else {
                    if (oldProxy?.containsKey("country") != true) put("country", JsonPrimitive(""))
                    if (oldProxy?.containsKey("server") != true) put("server", JsonPrimitive(""))
                    if (oldProxy?.containsKey("transport") != true) {
                        put("transport", JsonPrimitive(NarcissusProfile.TRANSPORT_H2))
                    }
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
                oldRouting?.forEach { (k, v) ->
                    if (k != "enabled") put(k, v)
                }
                put("enabled", false)
            }
            if (oldDns != null) put("dns", oldDns)
            if (oldTun != null) put("tun", oldTun)
            if (oldAccounts != null) put("accounts", oldAccounts)
            putJsonObject("network") {
                if (oldNetwork != null) {
                    oldNetwork.forEach { (k, v) ->
                        val overriddenByProfile = profile != null && (
                            (!profile.sharedRelayEnabled && k == "shared_relay_enabled") ||
                                (profile.apiRelay.isNotBlank() && (k == "api_relay" || k == "api_relay_enabled"))
                            )
                        if (!overriddenByProfile) put(k, v)
                    }
                }
                if (profile != null) {
                    if (profile.apiRelay.isNotBlank()) {
                        put("api_relay", profile.apiRelay.trim())
                        put("api_relay_enabled", true)
                    }
                    if (!profile.sharedRelayEnabled || oldNetwork?.containsKey("shared_relay_enabled") != true) {
                        put("shared_relay_enabled", profile.sharedRelayEnabled)
                    }
                } else if (oldNetwork == null) {
                    put("shared_relay_enabled", true)
                }
                if (upstreamProxy != null) {
                    put("upstream_proxy_enabled", true)
                    put("upstream_proxy", upstreamProxy)
                }
            }
        }
    }

    /**
     * Builds an initially-expired `server-list.json` cache compatible with `serverlist.LoadCache`.
     * Keeping `saved_at` in the past makes `narcissus-core` refresh live locations from Mozilla
     * whenever reachable while providing immediate offline/fallback servers when Remote Settings is filtered.
     */
    fun buildFallbackServerListCacheJson(
        locations: List<NarcissusBuiltInServers.BuiltInLocation> = NarcissusBuiltInServers.CURATED,
    ): JsonObject = buildJsonObject {
        put("saved_at", "2000-01-01T00:00:00Z")
        putJsonArray("countries") {
            val seenCodes = LinkedHashSet<String>()
            for (loc in locations) {
                val code = loc.code.trim().uppercase()
                if (code.isEmpty() || code.equals(NarcissusProfile.CODE_FASTEST, ignoreCase = true)) continue
                if (!seenCodes.add(code)) continue
                val host = loc.serverHost.trim()
                if (host.isEmpty()) continue
                val port = loc.serverPort.takeIf { it in 1..65535 } ?: NarcissusProfile.DEFAULT_SERVER_PORT
                addJsonObject {
                    put("name", loc.countryName.ifBlank { code })
                    put("code", code)
                    putJsonArray("cities") {
                        addJsonObject {
                            put("name", loc.cityName.ifBlank { loc.countryName.ifBlank { code } })
                            put("code", code.lowercase())
                            putJsonArray("servers") {
                                addJsonObject {
                                    put("hostname", host)
                                    put("port", port)
                                    put("quarantined", false)
                                    putJsonArray("protocols") {
                                        addJsonObject {
                                            put("name", "connect")
                                            put("host", host)
                                            put("port", port)
                                            put("scheme", "https")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
