package dev.valid7996.narcicgeteway.domain.outline

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Pure Kotlin parser for Outline access keys (`ss://`, `ssconf://`), public Shadowsocks lists,
 * and Shadowmere JSON / SIP008 feeds. Ported from MLM's `OutlineParser`.
 */
object OutlineParser {
    val CIPHERS: Set<String> = setOf(
        "aes-128-gcm",
        "aes-256-gcm",
        "chacha20-ietf-poly1305",
        "chacha20-poly1305",
        "xchacha20-ietf-poly1305",
        "xchacha20-poly1305",
        "2022-blake3-aes-128-gcm",
        "2022-blake3-aes-256-gcm",
        "2022-blake3-chacha20-poly1305",
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val countries: Set<String> = Locale.getISOCountries().toHashSet()
    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    data class Batch(val servers: List<OutlineParsedServer>, val skipped: Int)

    data class Page(val batch: Batch, val pages: Int, val count: Int)

    fun parseText(text: String, sourceId: String, now: Long): Batch {
        val body = text.trim().removePrefix("\uFEFF")
        val lines = if (!body.contains("://") && body.length > 16) {
            decodeB64(body.replace(Regex("\\s"), ""))?.lines() ?: body.lines()
        } else {
            body.lines()
        }
        var skipped = 0
        val out = LinkedHashMap<String, OutlineParsedServer>()
        for (raw in lines) {
            val line = raw.trim()
            if (!line.startsWith("ss://", ignoreCase = true)) continue
            val parsed = parse(line, sourceId, now)
            if (parsed == null) skipped++ else out.putIfAbsent(parsed.serverId, parsed)
        }
        return Batch(out.values.toList(), skipped)
    }

    fun parse(uri: String, sourceId: String, now: Long): OutlineParsedServer? = runCatching {
        val link = uri.trim()
        if (!link.startsWith("ss://", ignoreCase = true)) return null
        val afterScheme = link.substring(5)
        val name = urlDecode(afterScheme.substringAfter('#', "")).trim()
        val noFrag = afterScheme.substringBefore('#')
        val query = noFrag.substringAfter('?', "")
        if (query.contains("plugin=", ignoreCase = true)) return null
        val main = noFrag.substringBefore('?').trimEnd('/')

        val credentials: String
        val endpoint: String
        val at = main.lastIndexOf('@')
        if (at < 0) {
            val decoded = decodeB64(main) ?: return null
            val split = decoded.lastIndexOf('@')
            if (split < 0) return null
            credentials = decoded.substring(0, split)
            endpoint = decoded.substring(split + 1)
        } else {
            val userInfo = urlDecode(main.substring(0, at))
            credentials = if (userInfo.contains(':')) userInfo else decodeB64(userInfo) ?: return null
            endpoint = main.substring(at + 1)
        }
        val colon = credentials.indexOf(':')
        if (colon <= 0) return null
        val method = credentials.substring(0, colon).trim().lowercase()
        val password = credentials.substring(colon + 1)
        if (method !in CIPHERS || password.isEmpty()) return null

        val (host, port) = splitHostPort(endpoint) ?: return null
        if (!usableHost(host) || port !in 1..65535) return null

        val prefix = query.split('&').any { it.startsWith("prefix=", ignoreCase = true) && it.length > 7 }
        build(method, password, host, port, name, sourceId, now, prefix)
    }.getOrNull()

    fun parseSsconfBody(body: String, keyUrl: String, now: Long, name: String? = null): OutlineParsedServer? {
        val text = body.trim()
        val parsed = if (text.startsWith("{")) {
            runCatching {
                val o = json.parseToJsonElement(text).jsonObject
                val method = o.str("method").lowercase()
                val password = o.str("password")
                val host = o.str("server").trim('[', ']')
                val port = o["server_port"]?.jsonPrimitive?.intOrNull
                    ?: o.str("server_port").toIntOrNull()
                    ?: 0
                if (method !in CIPHERS || password.isEmpty() || !usableHost(host) || port !in 1..65535) {
                    null
                } else {
                    build(
                        method = method,
                        password = password,
                        host = host,
                        port = port,
                        name = name ?: host,
                        sourceId = OutlineSources.USER_SOURCE,
                        now = now,
                        prefix = o.str("prefix").isNotEmpty(),
                    )
                }
            }.getOrNull()
        } else {
            text.lines()
                .map { it.trim() }
                .firstOrNull { it.startsWith("ss://", ignoreCase = true) }
                ?.let { parse(it, OutlineSources.USER_SOURCE, now) }
        } ?: return null
        val displayName = name?.takeIf { it.isNotBlank() } ?: parsed.profile.name
        val withMeta = parsed.profile.copy(
            ssconf = keyUrl,
            userAdded = true,
            sourceId = OutlineSources.USER_SOURCE,
        )
        return renamed(parsed.copy(profile = withMeta), displayName)
    }

    fun parseShadowmerePage(rawJson: String, sourceId: String, now: Long): Page? = runCatching {
        val o = json.parseToJsonElement(rawJson).jsonObject
        val results = o["results"]?.jsonArray ?: return null
        var skipped = 0
        val out = LinkedHashMap<String, OutlineParsedServer>()
        for (item in results) {
            val r = item as? JsonObject ?: continue
            val active = r["is_active"]?.jsonPrimitive?.booleanOrNull ?: true
            if (!active) continue
            val s = parse(r.str("url"), sourceId, now)
            if (s == null) {
                skipped++
                continue
            }
            val cc = r.str("location_country_code").uppercase().takeIf { it in countries }
            val checked = r["times_checked"]?.jsonPrimitive?.intOrNull ?: 0
            val passed = r["times_check_succeeded"]?.jsonPrimitive?.intOrNull ?: 0
            val display = tagged(sourceId, placeName(r.str("location")), s.profile)
            val taggedItem = renamed(s, display)
            val updated = taggedItem.profile.copy(
                countryCode = cc ?: taggedItem.profile.countryCode,
                checkedAt = isoTime(r.str("last_checked")),
                uptime = if (checked > 0) (passed * 100 / checked).coerceIn(0, 100) else null,
            )
            out.putIfAbsent(taggedItem.serverId, taggedItem.copy(profile = updated))
        }
        val totalPages = (o["total_pages"]?.jsonPrimitive?.intOrNull ?: 1).coerceAtLeast(1)
        val count = o["count"]?.jsonPrimitive?.intOrNull ?: out.size
        Page(Batch(out.values.toList(), skipped), totalPages, count)
    }.getOrNull()

    fun parseSip008(rawJson: String, sourceId: String, now: Long): Batch? = runCatching {
        val arr = json.parseToJsonElement(rawJson.trim()) as? JsonArray ?: return null
        var skipped = 0
        val out = LinkedHashMap<String, OutlineParsedServer>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val method = o.str("method").lowercase()
            val password = o.str("password")
            val host = o.str("server").trim('[', ']')
            val port = o["server_port"]?.jsonPrimitive?.intOrNull ?: o.str("server_port").toIntOrNull() ?: 0
            val plugin = o.str("plugin").takeIf { it != "null" }.orEmpty()
            if (plugin.isNotEmpty() || method !in CIPHERS || password.isEmpty() || !usableHost(host) || port !in 1..65535) {
                skipped++
                continue
            }
            val remarks = o.str("remarks").takeIf { it != "null" }.orEmpty()
            val built = build(method, password, host, port, remarks, sourceId, now, false)
            out.putIfAbsent(built.serverId, renamed(built, tagged(sourceId, placeName(remarks), built.profile)))
        }
        Batch(out.values.toList(), skipped)
    }.getOrNull()

    internal fun parseSeedEntries(entries: List<OutlineShadowmereSeed.SeedEntry>, now: Long): List<OutlineParsedServer> {
        val out = LinkedHashMap<String, OutlineParsedServer>()
        for (e in entries) {
            val s = parse(e.uri, OutlineSources.SHADOWMERE, now) ?: continue
            val cc = e.cc.uppercase().takeIf { it in countries }
            val taggedItem = renamed(s, tagged(OutlineSources.SHADOWMERE, placeName(e.location), s.profile))
            val updated = taggedItem.profile.copy(
                countryCode = cc ?: taggedItem.profile.countryCode,
                checkedAt = isoTime(e.checkedAt),
                uptime = if (e.checked > 0) (e.passed * 100 / e.checked).coerceIn(0, 100) else null,
                seenAt = now,
            )
            out.putIfAbsent(taggedItem.serverId, taggedItem.copy(profile = updated))
        }
        return out.values.toList()
    }

    fun placeName(location: String): String {
        val noFlag = buildString {
            var i = 0
            while (i < location.length) {
                val cp = location.codePointAt(i)
                val step = Character.charCount(cp)
                if (cp !in 0x1F1E6..0x1F1FF) appendCodePoint(cp)
                i += step
            }
        }
        val parts = noFlag.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return parts.firstOrNull().orEmpty()
        fun isRegionCode(p: String) =
            p.all { it.isDigit() } || (p.length <= 3 && p.all { it.isUpperCase() || it.isDigit() })
        val city = parts.first().takeIf { !isRegionCode(it) }
        return listOfNotNull(city, parts.last()).joinToString(", ")
    }

    private fun tagged(tag: String, place: String, p: OutlineProfile) =
        "$tag · " + place.ifBlank { "${p.host}:${p.port}" }

    fun renamed(s: OutlineParsedServer, name: String): OutlineParsedServer {
        val newUri = s.profile.uri.substringBefore('#') + "#" + urlEncode(name)
        return s.copy(profile = s.profile.copy(name = name, uri = newUri))
    }

    fun isoTime(text: String): Long = runCatching {
        val clean = text.trim().take(19)
        if (clean.length < 19) return 0L
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        f.parse(clean)?.time ?: 0L
    }.getOrDefault(0L)

    fun ssconfUrl(key: String): Pair<String, String?>? {
        val k = key.trim()
        if (!k.startsWith("ssconf://", ignoreCase = true)) return null
        val rest = k.substring(9)
        val name = rest.substringAfter('#', "").takeIf { it.isNotEmpty() }?.let(::urlDecode)
        val addr = rest.substringBefore('#')
        if (addr.isBlank()) return null
        return "https://$addr" to name
    }

    fun keysIn(text: String): List<String> =
        Regex("(?i)(ssconf|ss)://[^\\s\"'<>]+")
            .findAll(text)
            .map { it.value.trimEnd(',', '.', ')', ']') }
            .distinct()
            .toList()

    private fun build(
        method: String,
        password: String,
        host: String,
        port: Int,
        name: String,
        sourceId: String,
        now: Long,
        prefix: Boolean,
    ): OutlineParsedServer {
        val normalizedHost = host.lowercase()
        val hostPart = if (normalizedHost.contains(':')) "[$normalizedHost]" else normalizedHost
        val userInfo = encodeB64Url("$method:$password")
        val shown = name.ifBlank { "$normalizedHost:$port" }
        val uri = "ss://$userInfo@$hostPart:$port#" + urlEncode(shown)
        val id = idOf(method, password, normalizedHost, port)
        return OutlineParsedServer(
            serverId = id,
            profile = OutlineProfile(
                uri = uri,
                name = shown,
                host = normalizedHost,
                port = port,
                method = method,
                countryCode = countryFromName(shown),
                sourceId = sourceId,
                prefix = prefix,
                seenAt = now,
                userAdded = sourceId == OutlineSources.USER_SOURCE,
            ),
        )
    }

    fun idOf(method: String, password: String, host: String, port: Int): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("$method|$password|${host.lowercase()}|$port".toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun splitHostPort(endpoint: String): Pair<String, Int>? {
        val e = endpoint.trim()
        if (e.startsWith("[")) {
            val close = e.indexOf(']')
            if (close < 0) return null
            val port = e.substring(close + 1).removePrefix(":").toIntOrNull() ?: return null
            return e.substring(1, close) to port
        }
        val sep = e.lastIndexOf(':')
        if (sep <= 0) return null
        val port = e.substring(sep + 1).toIntOrNull() ?: return null
        return e.substring(0, sep) to port
    }

    fun usableHost(host: String): Boolean {
        val h = host.trim().lowercase()
        if (h.isEmpty() || h == "localhost" || h.contains(' ')) return false
        val v4 = h.split('.').takeIf { it.size == 4 }?.map { it.toIntOrNull() ?: return true }
        if (v4 != null) {
            val a = v4[0]
            val b = v4[1]
            if (a == 0 || a == 10 || a == 127 || a >= 224) return false
            if (a == 169 && b == 254) return false
            if (a == 172 && b in 16..31) return false
            if (a == 192 && b == 168) return false
            if (a == 100 && b in 64..127) return false
        }
        if (h == "::" || h == "::1" || h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd")) return false
        return true
    }

    fun countryFromName(name: String): String? {
        var i = 0
        val cps = ArrayList<Int>(name.length)
        while (i < name.length) {
            val cp = name.codePointAt(i)
            cps += cp
            i += Character.charCount(cp)
        }
        for (j in 0 until cps.size - 1) {
            val a = cps[j]
            val b = cps[j + 1]
            if (a in 0x1F1E6..0x1F1FF && b in 0x1F1E6..0x1F1FF) {
                val cc = "${'A' + (a - 0x1F1E6)}${'A' + (b - 0x1F1E6)}"
                if (cc in countries) return cc
            }
        }
        return Regex("(?<![A-Za-z])([A-Z]{2})(?![A-Za-z])")
            .findAll(name)
            .map { it.groupValues[1] }
            .firstOrNull { it in countries }
    }

    fun decodeB64(raw: String): String? {
        val s = raw.trim().replace('-', '+').replace('_', '/').replace(Regex("\\s"), "").trimEnd('=')
        if (s.isEmpty() || s.any { it !in B64_ALPHABET }) return null
        val out = ByteArrayOutputStream(s.length * 3 / 4)
        var buf = 0
        var bits = 0
        for (c in s) {
            buf = (buf shl 6) or B64_ALPHABET.indexOf(c)
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buf shr bits) and 0xFF)
            }
        }
        val text = String(out.toByteArray(), Charsets.UTF_8)
        return if (text.contains('\uFFFD')) null else text
    }

    fun encodeB64Url(text: String): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder()
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            val n = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(B64_ALPHABET[(n shr 18) and 63]).append(B64_ALPHABET[(n shr 12) and 63])
            if (i + 1 < bytes.size) sb.append(B64_ALPHABET[(n shr 6) and 63])
            if (i + 2 < bytes.size) sb.append(B64_ALPHABET[n and 63])
            i += 3
        }
        return sb.toString().replace('+', '-').replace('/', '_')
    }

    private fun JsonObject.str(key: String): String =
        runCatching { this[key]?.jsonPrimitive?.content }.getOrNull().orEmpty()

    private fun urlDecode(s: String): String = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    private fun urlEncode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
