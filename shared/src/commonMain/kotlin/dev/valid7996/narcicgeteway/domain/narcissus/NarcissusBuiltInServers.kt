package dev.valid7996.narcicgeteway.domain.narcissus

import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Curated ready-to-use Firefox VPN (Mozilla IP Protection over Fastly) server list
 * plus parser for live updates from Mozilla Remote Settings (`vpn-serverlist`).
 */
object NarcissusBuiltInServers {
    const val SUBSCRIPTION_ID = "default-firefox-vpn"
    const val SUBSCRIPTION_NAME = "Firefox VPN"
    const val REMOTE_SETTINGS_URL =
        "https://firefox.settings.services.mozilla.com/v1/buckets/main/collections/vpn-serverlist/records"

    data class BuiltInLocation(
        val code: String,
        val countryName: String,
        val cityName: String,
        val serverHost: String,
        val serverPort: Int = NarcissusProfile.DEFAULT_SERVER_PORT,
    )

    val CURATED: List<BuiltInLocation> = listOf(
        BuiltInLocation(NarcissusProfile.CODE_FASTEST, "Fastest (Auto)", "Auto Latency", "p.m1.fastly-masque.net"),
        BuiltInLocation(NarcissusProfile.CODE_RECOMMENDED_CODE, "Recommended (Anycast)", "Global Anycast", "p.m1.fastly-masque.net"),
        BuiltInLocation("DE", "Germany", "Munich", "muc139.m1.fastly-masque.net"),
        BuiltInLocation("NL", "Netherlands", "Rotterdam", "ehrd229.m1.fastly-masque.net"),
        BuiltInLocation("GB", "United Kingdom", "London", "eglc860.m1.fastly-masque.net"),
        BuiltInLocation("US", "United States", "United States", "us.m1.fastly-masque.net"),
        BuiltInLocation("FR", "France", "Paris", "lfpb115.m1.fastly-masque.net"),
        BuiltInLocation("CA", "Canada", "Canada", "ca.m1.fastly-masque.net"),
        BuiltInLocation("AT", "Austria", "Vienna", "vie63.m1.fastly-masque.net"),
        BuiltInLocation("BE", "Belgium", "Brussels", "bru148.m1.fastly-masque.net"),
        BuiltInLocation("SE", "Sweden", "Stockholm", "essb127.m1.fastly-masque.net"),
        BuiltInLocation("NO", "Norway", "Oslo", "osl65.m1.fastly-masque.net"),
        BuiltInLocation("DK", "Denmark", "Copenhagen", "cph232.m1.fastly-masque.net"),
        BuiltInLocation("FI", "Finland", "Helsinki", "hel141.m1.fastly-masque.net"),
        BuiltInLocation("IE", "Ireland", "Dublin", "dub43.m1.fastly-masque.net"),
        BuiltInLocation("ES", "Spain", "Madrid", "leto235.m1.fastly-masque.net"),
        BuiltInLocation("IT", "Italy", "Milan", "lime121.m1.fastly-masque.net"),
        BuiltInLocation("PT", "Portugal", "Lisbon", "lis149.m1.fastly-masque.net"),
        BuiltInLocation("BG", "Bulgaria", "Sofia", "sof151.m1.fastly-masque.net"),
        BuiltInLocation("JP", "Japan", "Tokyo", "rjtf770.m1.fastly-masque.net"),
        BuiltInLocation("SG", "Singapore", "Singapore", "wsat188.m1.fastly-masque.net"),
        BuiltInLocation("KR", "South Korea", "Seoul", "icn145.m1.fastly-masque.net"),
        BuiltInLocation("AU", "Australia", "Sydney", "ysbk106.m1.fastly-masque.net"),
        BuiltInLocation("NZ", "New Zealand", "Auckland", "akl103.m1.fastly-masque.net"),
        BuiltInLocation("BR", "Brazil", "Sao Paulo", "sbsp209.m1.fastly-masque.net"),
        BuiltInLocation("AR", "Argentina", "Buenos Aires", "eze223.m1.fastly-masque.net"),
        BuiltInLocation("MX", "Mexico", "Queretaro", "mmqt107.m1.fastly-masque.net"),
        BuiltInLocation("CO", "Colombia", "Bogota", "skbo234.m1.fastly-masque.net"),
        BuiltInLocation("CL", "Chile", "Santiago", "scl222.m1.fastly-masque.net"),
        BuiltInLocation("PE", "Peru", "Lima", "spjc128.m1.fastly-masque.net"),
        BuiltInLocation("ZA", "South Africa", "Johannesburg", "faor73.m1.fastly-masque.net"),
        BuiltInLocation("GH", "Ghana", "Accra", "acc96.m1.fastly-masque.net"),
        BuiltInLocation("MY", "Malaysia", "Kuala Lumpur", "kul98.m1.fastly-masque.net"),
        BuiltInLocation("PH", "Philippines", "Manila", "mnl215.m1.fastly-masque.net"),
        BuiltInLocation("TH", "Thailand", "Bangkok", "bkk228.m1.fastly-masque.net"),
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun defaultProfiles(
        idGenerator: () -> String,
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
        transport: String = NarcissusProfile.TRANSPORT_H2,
    ): List<VpnProfile> = buildProfiles(CURATED, idGenerator, addedAt, subscriptionId, transport)

    fun parseRemoteSettingsToProfiles(
        rawJson: String,
        idGenerator: () -> String,
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
        transport: String = NarcissusProfile.TRANSPORT_H2,
    ): List<VpnProfile> {
        val parsed = parseRemoteSettingsJson(rawJson)
        if (parsed.isEmpty()) return emptyList()
        val withFastest = listOf(
            BuiltInLocation(NarcissusProfile.CODE_FASTEST, "Fastest (Auto)", "Auto Latency", "p.m1.fastly-masque.net"),
        ) + parsed.sortedWith(
            compareBy<BuiltInLocation> { it.code != NarcissusProfile.CODE_RECOMMENDED_CODE }
                .thenBy { priorityRank(it.code) }
                .thenBy { it.countryName },
        )
        return buildProfiles(withFastest, idGenerator, addedAt, subscriptionId, transport)
    }

    fun parseRemoteSettingsJson(rawJson: String): List<BuiltInLocation> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
        val data = root["data"]?.jsonArray ?: return emptyList()
        val out = LinkedHashMap<String, BuiltInLocation>()
        for (item in data) {
            val obj = runCatching { item.jsonObject }.getOrNull() ?: continue
            val code = obj["code"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase().orEmpty()
            if (code.isEmpty()) continue
            val filterExpr = obj["filter_expression"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (filterExpr.contains("< 0") || filterExpr.contains("env.appinfo.OS")) continue
            val nameRaw = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (nameRaw.contains("CatchAll", ignoreCase = true)) continue
            val cities = obj["cities"]?.jsonArray ?: continue
            var pickedCityName = ""
            var pickedHost = ""
            var pickedPort = NarcissusProfile.DEFAULT_SERVER_PORT
            for (cityEl in cities) {
                val cityObj = runCatching { cityEl.jsonObject }.getOrNull() ?: continue
                val cName = cityObj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val servers = cityObj["servers"]?.jsonArray ?: continue
                for (srvEl in servers) {
                    val srvObj = runCatching { srvEl.jsonObject }.getOrNull() ?: continue
                    if (srvObj["quarantined"]?.jsonPrimitive?.booleanOrNull == true) continue
                    val host = srvObj["hostname"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (host.isEmpty()) continue
                    val port = srvObj["port"]?.jsonPrimitive?.intOrNull ?: NarcissusProfile.DEFAULT_SERVER_PORT
                    pickedCityName = cName
                    pickedHost = host
                    pickedPort = if (port in 1..65535) port else NarcissusProfile.DEFAULT_SERVER_PORT
                    break
                }
                if (pickedHost.isNotEmpty()) break
            }
            if (pickedHost.isEmpty()) continue
            val displayName = when {
                code == NarcissusProfile.CODE_RECOMMENDED_CODE -> "Recommended (Anycast)"
                code == "KR" && nameRaw == "Korea" -> "South Korea"
                nameRaw.isNotEmpty() -> nameRaw
                else -> code
            }
            if (!out.containsKey(code)) {
                out[code] = BuiltInLocation(
                    code = code,
                    countryName = displayName,
                    cityName = if (code == NarcissusProfile.CODE_RECOMMENDED_CODE) "Global Anycast" else pickedCityName,
                    serverHost = pickedHost,
                    serverPort = pickedPort,
                )
            }
        }
        return out.values.toList()
    }

    private fun buildProfiles(
        locations: List<BuiltInLocation>,
        idGenerator: () -> String,
        addedAt: Long,
        subscriptionId: String,
        transport: String,
    ): List<VpnProfile> = locations.map { loc ->
        val storedCode = if (loc.code == NarcissusProfile.CODE_RECOMMENDED_CODE) {
            NarcissusProfile.CODE_RECOMMENDED
        } else {
            loc.code
        }
        val settings = NarcissusProfile(
            countryCode = storedCode,
            countryName = loc.countryName,
            cityName = loc.cityName,
            serverHost = loc.serverHost,
            serverPort = loc.serverPort,
            transport = transport,
            sharedRelayEnabled = true,
        )
        val displayTitle = when (loc.code) {
            NarcissusProfile.CODE_FASTEST -> "Firefox VPN · Fastest"
            NarcissusProfile.CODE_RECOMMENDED_CODE -> "Firefox VPN · Recommended"
            else -> "${loc.countryName} · Firefox"
        }
        VpnProfile.fromNarcissus(
            settings = settings,
            id = idGenerator(),
            addedAt = addedAt,
            name = displayTitle,
            subscriptionId = subscriptionId,
            countryCode = if (loc.code.length == 2) loc.code else null,
        )
    }

    private val priorityCodes = listOf(
        "DE", "NL", "GB", "US", "FR", "CA", "AT", "BE", "SE", "NO", "DK", "FI", "IE",
        "ES", "IT", "PT", "BG", "JP", "SG", "KR", "AU", "NZ",
    )

    private fun priorityRank(code: String): Int {
        val idx = priorityCodes.indexOf(code)
        return if (idx >= 0) idx else priorityCodes.size
    }
}
