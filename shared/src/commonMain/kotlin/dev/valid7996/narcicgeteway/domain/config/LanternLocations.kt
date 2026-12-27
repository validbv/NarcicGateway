package dev.valid7996.narcicgeteway.domain.config

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * One selectable Lantern server, as reported by the core's
 * `Mobile.getAvailableServers()` (Radiance IPC `GET /servers`).
 *
 * Wire shape (pinned getlantern/lantern d7a2419b / radiance 12674b81):
 * a JSON array of `servers.Server` objects
 * `{tag, type, isLantern, outbound|endpoint, location:{country, city,
 * latitude, longitude, country_code}, ...}` where `type` is the sing-box
 * outbound type (hysteria2x, shadowsocks, samizdat, ...). The outbound
 * options carry server credentials and are deliberately never parsed,
 * stored, or logged here — only the fields the picker shows.
 */
data class LanternLocation(
    val tag: String,
    val type: String,
    val city: String,
    val country: String,
    val countryCode: String,
    /**
     * Real probe RTT in ms from the core's own URL tests
     * (`selection_history.last_success_delay_ms`, lantern-box TagHistory),
     * or null when the core has not probed this server successfully yet.
     * This is measured by Radiance against each outbound, so every
     * location has an honest ping without connecting to it first.
     */
    val pingMs: Int? = null,
) {
    /** "Amsterdam, NL · Hysteria2" style label for the picker. */
    val label: String
        get() {
            val place = listOf(city, country.ifBlank { countryCode })
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(", ")
                .ifBlank { tag }
            val protocol = when (type.lowercase()) {
                "hysteria2x", "hysteria2" -> "Hysteria2"
                "shadowsocks" -> "Shadowsocks"
                "samizdat" -> "Samizdat"
                "anytls" -> "AnyTLS"
                "naive" -> "NaïveProxy"
                "tuic" -> "TUIC"
                "vless" -> "VLESS"
                else -> type.replaceFirstChar { it.uppercase() }
            }
            return if (protocol.isBlank()) place else "$place · $protocol"
        }

    /**
     * Stable profile id for this location in the servers list. Keyed by
     * city+country+protocol, not by [tag]: tags carry a per-config uuid and
     * rotate between fetches, while the place a user picked must keep its
     * identity (selection, ping) across syncs.
     */
    val profileId: String
        get() = "lantern-loc-" + listOf(city, countryCode.ifBlank { country }, type)
            .joinToString("-") { part ->
                part.lowercase().map { if (it.isLetterOrDigit()) it else '-' }
                    .joinToString("").trim('-')
            }
            .replace(Regex("-+"), "-")
}

/**
 * Parses the core's server list into picker locations.
 *
 * Only Lantern's own servers are offered (private/personal servers are not
 * locations), entries without a tag are dropped, and duplicates of the same
 * city+country+protocol collapse to the first tag — the config can carry
 * several equivalent servers per city and the picker is about place, not
 * about individual machines. Sorted by city, then protocol.
 */
fun parseLanternLocations(json: String): List<LanternLocation> {
    val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return emptyList()
    val array = root as? JsonArray ?: return emptyList()
    val seen = mutableSetOf<String>()
    val out = mutableListOf<LanternLocation>()
    for (element in array) {
        val obj = element as? JsonObject ?: continue
        if (obj["isLantern"]?.jsonPrimitive?.contentOrNull == "false") continue
        val tag = obj["tag"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (tag.isBlank() || tag == "auto" || tag == "manual") continue
        val type = obj["type"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val location = runCatching { obj["location"]?.jsonObject }.getOrNull()
        val countryCode = location?.get("country_code")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val country = location?.get("country")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        var city = location?.get("city")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (city.isBlank()) city = cityFromTag(tag)
        val pingMs = runCatching {
            obj["selection_history"]?.jsonObject?.get("last_success_delay_ms")
                ?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        }.getOrNull()?.takeIf { it > 0 }
        val candidate = LanternLocation(tag, type, city, country, countryCode, pingMs)
        val key = "${city.lowercase()}|${countryCode.lowercase()}|${type.lowercase()}"
        if (!seen.add(key)) {
            // Same place+protocol: keep the fastest probed server, so the
            // entry's tag and ping describe the same machine.
            val idx = out.indexOfFirst {
                "${it.city.lowercase()}|${it.countryCode.lowercase()}|${it.type.lowercase()}" == key
            }
            if (idx >= 0 && pingMs != null &&
                (out[idx].pingMs == null || pingMs < out[idx].pingMs!!)
            ) {
                out[idx] = candidate
            }
            continue
        }
        out += candidate
    }
    return out.sortedWith(compareBy({ it.city.lowercase() }, { it.type.lowercase() }, { it.tag }))
}

/** City-code segment of tags like `hysteria2x-out-...-linode-ams-47751-ir-free-...`. */
private fun cityFromTag(tag: String): String {
    val codes = mapOf(
        "ams" to "Amsterdam", "par" to "Paris", "mil" to "Milan",
        "fra" to "Frankfurt", "sto" to "Stockholm", "dub" to "Dublin",
        "lon" to "London", "nyc" to "New York", "sfo" to "San Francisco",
        "lax" to "Los Angeles", "ord" to "Chicago", "iad" to "Ashburn",
        "sin" to "Singapore", "nrt" to "Tokyo", "syd" to "Sydney",
        "waw" to "Warsaw", "vie" to "Vienna", "zrh" to "Zurich",
        "mad" to "Madrid", "bcn" to "Barcelona", "lis" to "Lisbon",
        "cph" to "Copenhagen", "osl" to "Oslo", "hel" to "Helsinki",
        "prg" to "Prague", "bud" to "Budapest", "ath" to "Athens",
        "ist" to "Istanbul", "dxb" to "Dubai", "bom" to "Mumbai",
        "hkg" to "Hong Kong", "sel" to "Seoul", "tpe" to "Taipei",
        "gru" to "São Paulo", "yyz" to "Toronto", "yvr" to "Vancouver",
    )
    return tag.split('-').firstNotNullOfOrNull { codes[it.lowercase()] }.orEmpty()
}

/**
 * Last locations reported by the running core, shared with the UI.
 *
 * The VPN service and the UI live in the same process (the same arrangement
 * [dev.valid7996.narcicgeteway.core.VpnManager] and LogBus rely on), so a
 * plain StateFlow is the cross-boundary plumbing: `LanternController`
 * publishes after each successful connect, `LanternSheet` observes. The list
 * is only known once the core has fetched a config, so it starts empty and
 * the sheet says to connect once if it is still empty.
 */
object LanternLocationStore {
    private val _locations = MutableStateFlow<List<LanternLocation>>(emptyList())
    val locations: StateFlow<List<LanternLocation>> = _locations.asStateFlow()

    fun update(locations: List<LanternLocation>) {
        if (locations.isNotEmpty()) _locations.value = locations
    }
}
