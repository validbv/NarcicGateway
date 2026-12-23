package dev.valid7996.narcicgeteway.domain.tunnelbear

import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.SingBoxJson
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Helpers for adapting TunnelBear OpenVPN configs to Narcic's `sing-box` `openvpn-client`
 * schema and rewriting runtime outbound configs to point at a local split relay or UDP 443.
 */
object TunnelBearConfig {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val compactJson = Json { encodeDefaults = false }

    data class TargetInfo(
        val host: String,
        val port: Int,
        val network: String,
        val hasCredentials: Boolean,
    )

    fun hasInlineCredentials(profile: VpnProfile): Boolean {
        val effective = profile.resolveUnsealed() ?: profile
        val raw = (effective.source as? ProfileSource.SingBox)?.json
            ?: (effective.source as? ProfileSource.SingBoxConfig)?.json
            ?: return false
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return false
        val endpoints = (root["endpoints"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        return endpoints.any { ep ->
            isOpenVpnType(ep) &&
                !ep.str("username").isNullOrBlank() &&
                !ep.str("password").isNullOrBlank()
        }
    }

    fun inspectXrayConfig(xrayConfigJson: String): TargetInfo? {
        val root = runCatching { json.parseToJsonElement(xrayConfigJson) as? JsonObject }.getOrNull() ?: return null
        val outbounds = (root["outbounds"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        for (ob in outbounds) {
            if (ob.str("protocol")?.lowercase() != "singbox") continue
            val cfg = (ob["settings"] as? JsonObject)?.get("config") as? JsonObject ?: continue
            val endpoints = (cfg["endpoints"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            for (ep in endpoints) {
                if (!isOpenVpnType(ep)) continue
                val host = extractHost(ep) ?: continue
                if (!TunnelBearBuiltInServers.isTunnelBearHost(host)) continue
                val port = extractPort(ep) ?: TunnelBearBuiltInServers.TCP_PORT
                val network = ep.str("network")?.lowercase()?.ifBlank { "tcp" } ?: "tcp"
                val hasCreds = !ep.str("username").isNullOrBlank() && !ep.str("password").isNullOrBlank()
                return TargetInfo(host = host, port = port, network = network, hasCredentials = hasCreds)
            }
        }
        return null
    }

    fun rewriteXrayConfigJson(
        xrayConfigJson: String,
        targetHost: String,
        targetPort: Int,
        network: String,
        username: String?,
        password: String?,
    ): String {
        val root = json.parseToJsonElement(xrayConfigJson) as? JsonObject ?: return xrayConfigJson
        val outbounds = root["outbounds"] as? JsonArray ?: return xrayConfigJson
        var changed = false
        val newOutbounds = buildJsonArray {
            for (el in outbounds) {
                val ob = el as? JsonObject
                if (ob == null || ob.str("protocol")?.lowercase() != "singbox") {
                    add(el)
                    continue
                }
                val settings = ob["settings"] as? JsonObject
                val cfg = settings?.get("config") as? JsonObject
                val endpoints = cfg?.get("endpoints") as? JsonArray
                if (cfg == null || endpoints == null) {
                    add(el)
                    continue
                }
                var cfgChanged = false
                val newEndpoints = buildJsonArray {
                    for (epEl in endpoints) {
                        val ep = epEl as? JsonObject
                        val host = ep?.let(::extractHost)
                        if (ep == null || !isOpenVpnType(ep) || host == null || !TunnelBearBuiltInServers.isTunnelBearHost(host)) {
                            add(epEl)
                            continue
                        }
                        cfgChanged = true
                        add(
                            rewriteOpenVpnEndpoint(
                                ep = ep,
                                targetHost = targetHost,
                                targetPort = targetPort,
                                network = network,
                                username = username,
                                password = password,
                            ),
                        )
                    }
                }
                if (!cfgChanged) {
                    add(el)
                    continue
                }
                changed = true
                val newCfg = JsonObject(cfg + ("endpoints" to newEndpoints))
                val newSettings = JsonObject(settings + ("config" to newCfg))
                add(JsonObject(ob + ("settings" to newSettings)))
            }
        }
        if (!changed) return xrayConfigJson
        return compactJson.encodeToString(JsonObject.serializer(), JsonObject(root + ("outbounds" to newOutbounds)))
    }

    private fun rewriteOpenVpnEndpoint(
        ep: JsonObject,
        targetHost: String,
        targetPort: Int,
        network: String,
        username: String?,
        password: String?,
    ): JsonObject {
        val filtered = ep.filterKeys { it != "servers" && it != "cipher" }.toMutableMap()
        filtered["type"] = JsonPrimitive(SingBoxJson.OPENVPN_TYPE)
        filtered["server"] = JsonPrimitive(targetHost)
        filtered["server_port"] = JsonPrimitive(targetPort)
        filtered["network"] = JsonPrimitive(network)
        if ("domain_resolver" !in filtered) {
            filtered["domain_resolver"] = JsonPrimitive("dns-direct")
        }
        val existingUser = (filtered["username"] as? JsonPrimitive)?.contentOrNull
        val existingPass = (filtered["password"] as? JsonPrimitive)?.contentOrNull
        if (existingUser.isNullOrBlank() && !username.isNullOrBlank()) {
            filtered["username"] = JsonPrimitive(username)
        }
        if (existingPass.isNullOrBlank() && !password.isNullOrBlank()) {
            filtered["password"] = JsonPrimitive(password)
        }
        filtered["data_ciphers"] = buildJsonArray { add(TunnelBearBuiltInServers.DATA_CIPHER) }
        if ((filtered["data_ciphers_fallback"] as? JsonPrimitive)?.contentOrNull.isNullOrBlank()) {
            filtered["data_ciphers_fallback"] = JsonPrimitive(TunnelBearBuiltInServers.DATA_CIPHER)
        }
        if ((filtered["auth"] as? JsonPrimitive)?.contentOrNull.isNullOrBlank()) {
            filtered["auth"] = JsonPrimitive(TunnelBearBuiltInServers.AUTH_DIGEST)
        }
        if ("allow_compression" !in filtered) {
            filtered["allow_compression"] = JsonPrimitive("asym")
        }
        if ("renegotiate_disabled" !in filtered && "renegotiate_interval" !in filtered) {
            filtered["renegotiate_disabled"] = JsonPrimitive(true)
        }
        if ("redirect_gateway" !in filtered) {
            filtered["redirect_gateway"] = JsonPrimitive(true)
        }
        val tlsObj = (filtered["tls"] as? JsonObject) ?: buildJsonObject {}
        val tlsMap = tlsObj.toMutableMap()
        val certs = (tlsMap["certificate"] as? JsonArray)
        if (certs == null || certs.isEmpty()) {
            tlsMap["certificate"] = buildJsonArray { TunnelBearBuiltInServers.CA_CERT_LINES.forEach { add(it) } }
        }
        if ("remote_certificate_tls" !in tlsMap) {
            tlsMap["remote_certificate_tls"] = JsonPrimitive("server")
        }
        filtered["tls"] = JsonObject(tlsMap)
        return JsonObject(filtered)
    }

    private fun isOpenVpnType(ep: JsonObject): Boolean {
        val type = ep.str("type")?.lowercase() ?: return false
        return type == SingBoxJson.OPENVPN_TYPE || type == "openvpn"
    }

    private fun extractHost(ep: JsonObject): String? =
        ep.str("server")?.takeIf { it.isNotBlank() }
            ?: ((ep["servers"] as? JsonArray)?.firstOrNull() as? JsonObject)?.str("server")?.takeIf { it.isNotBlank() }

    private fun extractPort(ep: JsonObject): Int? =
        (ep["server_port"] as? JsonPrimitive)?.intOrNull
            ?: ((ep["servers"] as? JsonArray)?.firstOrNull() as? JsonObject)?.let { (it["server_port"] as? JsonPrimitive)?.intOrNull }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}
