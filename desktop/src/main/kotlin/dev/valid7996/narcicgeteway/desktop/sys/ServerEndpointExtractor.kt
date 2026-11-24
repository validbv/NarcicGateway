package dev.valid7996.narcicgeteway.desktop.sys

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.Inet4Address
import java.net.InetAddress

object ServerEndpointExtractor {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val SKIP_PROTOCOLS = setOf("freedom", "blackhole", "dns", "direct", "block", "dns-out")
    private val HOST_KEYS = setOf("address", "server", "server_address", "host", "endpoint", "remote")

    fun extractHosts(configJson: String): Set<String> {
        val root = runCatching { json.parseToJsonElement(configJson) }.getOrNull() ?: return emptySet()
        val out = linkedSetOf<String>()
        collectHosts(root, out)
        return out
    }

    fun resolveBypassIpv4s(hosts: Collection<String>): List<String> {
        val ips = linkedSetOf<String>()
        for (raw in hosts) {
            val host = cleanHost(raw) ?: continue
            if (isLoopbackOrPrivate(host)) continue
            if (isIpv4Literal(host)) {
                ips += host
                continue
            }
            runCatching {
                InetAddress.getAllByName(host)
                    .filterIsInstance<Inet4Address>()
                    .mapNotNull { it.hostAddress }
                    .forEach { ip ->
                        if (!isLoopbackOrPrivate(ip)) ips += ip
                    }
            }
        }
        return ips.toList()
    }

    private fun collectHosts(element: JsonElement, out: MutableSet<String>) {
        when (element) {
            is JsonObject -> {
                val proto = (element["protocol"] as? JsonPrimitive)?.contentOrNull?.lowercase()
                    ?: (element["type"] as? JsonPrimitive)?.contentOrNull?.lowercase()
                if (proto in SKIP_PROTOCOLS) return

                for ((key, value) in element) {
                    if (key == "settings" || key == "config" || key == "outbounds" || key == "endpoints" ||
                        key == "vnext" || key == "servers" || key == "peers" || key == "streamSettings"
                    ) {
                        collectHosts(value, out)
                        continue
                    }
                    if (key in HOST_KEYS) {
                        when (value) {
                            is JsonPrimitive -> value.contentOrNull?.let { raw ->
                                if (raw.isNotBlank() && !isIgnoredDomainOrIp(raw)) out += raw
                            }
                            is JsonArray -> value.forEach { item ->
                                (item as? JsonPrimitive)?.contentOrNull?.let { raw ->
                                    if (raw.isNotBlank() && !isIgnoredDomainOrIp(raw)) out += raw
                                }
                            }
                            else -> Unit
                        }
                    } else if (value is JsonObject || value is JsonArray) {
                        collectHosts(value, out)
                    }
                }
            }
            is JsonArray -> element.forEach { collectHosts(it, out) }
            else -> Unit
        }
    }

    internal fun cleanHost(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (s.contains("://")) s = s.substringAfter("://")
        s = s.substringBefore('/')
        if (s.startsWith("[")) {
            s = s.substringAfter('[').substringBefore(']')
        } else if (s.count { it == ':' } == 1) {
            s = s.substringBefore(':')
        }
        return s.trim().takeIf { it.isNotEmpty() }
    }

    private fun isIgnoredDomainOrIp(value: String): Boolean {
        val h = cleanHost(value) ?: return true
        return h == "8.8.8.8" || h == "1.1.1.1" || h == "9.9.9.9" ||
            h.endsWith(".local") || isLoopbackOrPrivate(h)
    }

    private fun isIpv4Literal(s: String): Boolean {
        val parts = s.split('.')
        if (parts.size != 4) return false
        return parts.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }
    }

    private fun isLoopbackOrPrivate(host: String): Boolean {
        if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "0.0.0.0") return true
        if (host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.")) return true
        if (host.startsWith("172.")) {
            val second = host.removePrefix("172.").substringBefore('.').toIntOrNull()
            if (second != null && second in 16..31) return true
        }
        return false
    }
}
