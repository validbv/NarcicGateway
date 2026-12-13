package dev.valid7996.narcicgeteway.domain.geph

import dev.valid7996.narcicgeteway.domain.config.GephProfile
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.tor.TorExitCountry
import dev.valid7996.narcicgeteway.platform.currentTimeMillis
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Port of Blackdey's `GephExits` + `GephAccount` helpers and built-in exit catalog seeding.
 */
object GephBuiltInServers {
    const val SUBSCRIPTION_ID = "engine-geph"
    const val SUBSCRIPTION_NAME = "Geph"
    const val ACCOUNT_URL = "https://geph.io"
    const val AUTO_PROFILE_ID = "geph-auto"

    private val json = Json { ignoreUnknownKeys = true }

    fun profileIdFor(countryCode: String): String {
        val clean = countryCode.trim().lowercase()
        return if (clean.isEmpty()) AUTO_PROFILE_ID else "geph-$clean"
    }

    /** Digits only, Persian/Arabic digits accepted: people paste Geph codes with spaces or dashes. */
    fun normalizeSecret(input: String): String? =
        input.map { c ->
            when (c) {
                in '۰'..'۹' -> '0' + (c - '۰')
                in '٠'..'٩' -> '0' + (c - '٠')
                else -> c
            }
        }
            .filter { it.isDigit() }
            .joinToString("")
            .takeIf { it.length in 16..40 }

    /** `1234 5678 ...` formatted secret preview matching official Geph UI. */
    fun formatSecret(secret: String): String = secret.chunked(4).joinToString(" ")

    /** Parses broker `net_status`: `{exits: {key: [pubkey, ExitDescriptor, ExitMetadata]}}`. */
    fun parseNetStatus(rawJson: String): List<GephExit> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
        return parseNetStatus(root)
    }

    fun parseNetStatus(netStatus: JsonObject?): List<GephExit> {
        val exits = netStatus?.get("exits")?.jsonObjectOrNull() ?: return emptyList()
        val out = ArrayList<GephExit>(exits.size)
        for ((key, value) in exits) {
            val tuple = value.jsonArrayOrNull() ?: continue
            val desc = tuple.getOrNull(1)?.jsonObjectOrNull() ?: continue
            val meta = tuple.getOrNull(2)?.jsonObjectOrNull()
            val country = desc["country"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase().orEmpty()
            if (country.length != 2) continue
            val city = desc["city"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val load = desc["load"]?.jsonPrimitive?.doubleOrNull?.takeIf { !it.isNaN() } ?: 0.0
            val category = meta?.get("category")?.jsonPrimitive?.contentOrNull?.ifBlank { "core" } ?: "core"
            val levels = meta?.get("allowed_levels")?.jsonArrayOrNull()
                ?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { s -> s.isNotBlank() } }
                ?.toSet()
                .orEmpty()
            out += GephExit(
                key = key,
                country = country,
                city = city,
                load = load,
                category = category,
                levels = levels,
            )
        }
        return out
    }

    /** Groups exits by country sorted by lightest server load, matching Blackdey `GephExits.countries`. */
    fun countries(exits: List<GephExit>, level: GephLevel): List<GephCountryGroup> =
        exits.filter { it.allows(level) }
            .groupBy { it.country }
            .map { (code, list) -> GephCountryGroup(code, list.sortedBy { it.load }) }
            .sortedWith(compareBy<GephCountryGroup> { it.lightestLoad }.thenBy { it.code })

    /** Picks the lowest recently measured exit country allowed for this account level. */
    fun fastestMeasured(
        pings: Map<String, GephExitPing>,
        allowed: Set<String>?,
        nowMs: Long = currentTimeMillis(),
        maxAgeMs: Long = 3L * 24 * 3600 * 1000L,
    ): String? = pings.entries
        .filter { (code, p) ->
            p.ok && p.ms != null && (nowMs - p.atMs) <= maxAgeMs && (allowed == null || code in allowed)
        }
        .minByOrNull { it.value.ms!! }
        ?.key

    fun defaultProfiles(
        addedAt: Long = currentTimeMillis(),
        subscriptionId: String = SUBSCRIPTION_ID,
        allowDirect: Boolean = true,
    ): List<VpnProfile> = listOf(
        toAutoProfile(addedAt = addedAt, subscriptionId = subscriptionId, allowDirect = allowDirect),
    )

    fun toAutoProfile(
        addedAt: Long = currentTimeMillis(),
        subscriptionId: String = SUBSCRIPTION_ID,
        allowDirect: Boolean = true,
    ): VpnProfile {
        val settings = GephProfile(
            countryCode = GephProfile.CODE_AUTO,
            countryName = trRuntime("Auto (Fastest)", "خودکار (سریع‌ترین)", "تلقائي (الأسرع)", "Auto (Más rápido)", "Авто (Быстрейший)", "自动 (最快)"),
            cityName = "",
            allowDirect = allowDirect,
        )
        return VpnProfile(
            id = AUTO_PROFILE_ID,
            name = trRuntime(
                "Auto (Fastest) · Geph",
                "خودکار (سریع‌ترین) · Geph",
                "تلقائي (الأسرع) · Geph",
                "Auto (Más rápido) · Geph",
                "Авто (Быстрейший) · Geph",
                "自动 (最快) · Geph",
            ),
            protocol = "GEPH",
            address = "auto.geph.io",
            port = 443,
            transportLabel = "Geph5 · Auto",
            source = ProfileSource.Geph(settings),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
            countryCode = null,
        )
    }

    fun toCountryProfile(
        group: GephCountryGroup,
        addedAt: Long = currentTimeMillis(),
        subscriptionId: String = SUBSCRIPTION_ID,
        allowDirect: Boolean = true,
    ): VpnProfile {
        val citiesLabel = group.cities.take(3).joinToString(", ")
        val loadPct = (group.lightestLoad * 100.0).toInt().coerceIn(0, 100)
        val settings = GephProfile(
            countryCode = group.code,
            countryName = countryDisplayName(group.code),
            cityName = "",
            allowDirect = allowDirect,
        )
        val displayName = countryDisplayName(group.code)
        val detail = buildString {
            append("Geph5")
            if (citiesLabel.isNotBlank()) append(" · ").append(citiesLabel)
            append(
                trRuntime(
                    " · load $loadPct%",
                    " · بار $loadPct٪",
                    " · الحمل $loadPct%",
                    " · carga $loadPct%",
                    " · нагрузка $loadPct%",
                    " · 负载 $loadPct%",
                ),
            )
        }
        return VpnProfile(
            id = profileIdFor(group.code),
            name = "$displayName · Geph",
            protocol = "GEPH",
            address = "exit-${group.code.lowercase()}.geph.io",
            port = 443,
            transportLabel = detail,
            source = ProfileSource.Geph(settings),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
            countryCode = group.code.lowercase(),
        )
    }

    fun countryDisplayName(code: String): String {
        val clean = code.trim().uppercase()
        val iso = if (clean == "UK") "GB" else clean
        return TorExitCountry.displayName(iso).ifBlank { COUNTRY_NAMES[clean] ?: clean }
    }

    private fun JsonElement.jsonObjectOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement.jsonArrayOrNull(): JsonArray? = this as? JsonArray

    private val COUNTRY_NAMES = mapOf(
        "NL" to "Netherlands",
        "DE" to "Germany",
        "GB" to "United Kingdom",
        "UK" to "United Kingdom",
        "FR" to "France",
        "CH" to "Switzerland",
        "PL" to "Poland",
        "FI" to "Finland",
        "SE" to "Sweden",
        "NO" to "Norway",
        "RO" to "Romania",
        "BG" to "Bulgaria",
        "CZ" to "Czechia",
        "AT" to "Austria",
        "ES" to "Spain",
        "IT" to "Italy",
        "US" to "United States",
        "CA" to "Canada",
        "JP" to "Japan",
        "SG" to "Singapore",
        "HK" to "Hong Kong",
        "TW" to "Taiwan",
        "AU" to "Australia",
        "KR" to "South Korea",
    )
}
