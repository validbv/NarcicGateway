package dev.valid7996.narcicgeteway.domain.config

import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Curated ready-made URnetwork server list plus live `/network/provider-locations` parser,
 * mirroring [dev.valid7996.narcicgeteway.domain.narcissus.NarcissusBuiltInServers] so users see
 * URnetwork ("Best (Automatic)" + one entry per country) immediately on startup even before
 * creating an account or fetching live locations.
 *
 * The profile ids are stable (`urnetwork-best`, `urnetwork-<location id>`), so a live refresh
 * updates existing entries cleanly while preserving ping and traffic history.
 */
object UrnetworkBuiltInServers {
    const val SUBSCRIPTION_ID = "default-urnetwork"
    const val SUBSCRIPTION_NAME = "URnetwork"
    const val REMOTE_LOCATIONS_URL = "https://api.bringyour.com/network/provider-locations"

    /** The profile id of the "Best (Automatic)" server. */
    const val BEST_PROFILE_ID = "urnetwork-best"

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Top URnetwork countries with their canonical `location_id` UUIDs so the Servers and Home
     * lists always show country servers out of the box before the first live sync.
     */
    val CURATED: List<UrnetworkLocation> = listOf(
        UrnetworkLocation("018bab1d-60e8-27a7-3757-6b11fd7e747c", "us", "United States", 19900),
        UrnetworkLocation("018bab1d-6bf9-39cb-6503-0c129a3a29ba", "fr", "France", 1119),
        UrnetworkLocation("018bab1d-5b38-1698-e335-d5ad3a486f25", "de", "Germany", 759),
        UrnetworkLocation("018bab1d-6148-7905-b87f-0f9a95d31cac", "gb", "United Kingdom", 260),
        UrnetworkLocation("018bab1d-78d0-299a-c4d7-ea9f8610ae7e", "nl", "The Netherlands", 90),
        UrnetworkLocation("018bab1d-4ea0-4bd2-d15a-683802e0873e", "se", "Sweden", 186),
        UrnetworkLocation("018bab1d-5338-7ce4-1756-9b0e006d5a3c", "fi", "Finland", 56),
        UrnetworkLocation("018bab1d-72ce-3373-16b8-99bb0c4a4fea", "sg", "Singapore", 137),
        UrnetworkLocation("018bab1d-7c56-ce30-3029-b57965555c68", "ca", "Canada", 25),
        UrnetworkLocation("018bab1d-4d84-c5fa-b0e8-6930d2f6b75f", "es", "Spain", 53),
        UrnetworkLocation("018bab1d-4c7c-60fa-38dc-0d98b581208a", "it", "Italy", 11),
        UrnetworkLocation("018bab1d-4dac-9275-4a8e-bb6c1c1679f7", "pt", "Portugal", 13),
        UrnetworkLocation("018bab1d-7b34-eb4b-d0b8-9c0f5b5b8d4e", "ch", "Switzerland", 3),
        UrnetworkLocation("018bab1d-7e36-2087-8fca-cacd903711bf", "at", "Austria", 3),
        UrnetworkLocation("018bab1d-7754-5656-3316-7100d2a0636b", "be", "Belgium", 7),
        UrnetworkLocation("018bab1d-4e8f-2869-3251-3d127cba71f7", "no", "Norway", 5),
        UrnetworkLocation("018bab1d-5bad-685d-fe11-87e3d15e5983", "dk", "Denmark", 1),
        UrnetworkLocation("018bab1d-7bbe-afb4-b7a5-828fed714836", "ie", "Ireland", 2),
        UrnetworkLocation("018bab1d-510f-72dc-732b-ca31394aec00", "pl", "Poland", 3),
        UrnetworkLocation("018bab1d-4f52-dabb-3c13-f03d6be22ff9", "bg", "Bulgaria", 12),
        UrnetworkLocation("018bab1d-76a7-9627-01de-fd59804b3150", "ro", "Romania", 17),
        UrnetworkLocation("018bab1d-5443-b043-e6db-2e20417a326a", "cz", "Czechia", 6),
        UrnetworkLocation("018bab1d-56ab-8752-4723-727505d7bfcd", "hu", "Hungary", 10),
        UrnetworkLocation("018bab1d-602c-3952-cc71-7573a687fe34", "jp", "Japan", 6),
        UrnetworkLocation("018bab1d-7a47-a10d-1f45-a2b4e6459a4a", "kr", "South Korea", 23),
        UrnetworkLocation("018bab1d-7f43-4aa4-662e-fc393d0546a6", "hk", "Hong Kong", 100),
        UrnetworkLocation("018bab1d-5794-57ff-bc30-f35d2b9b5df3", "tw", "Taiwan", 29),
        UrnetworkLocation("018bab1d-55f4-7c77-f942-7ad368a7f17e", "au", "Australia", 15),
        UrnetworkLocation("018bab1d-67a0-c88e-cba6-a7fff9c39055", "nz", "New Zealand", 3),
        UrnetworkLocation("018bab1d-6551-2409-247a-0fe165f37f9b", "ae", "United Arab Emirates", 11),
        UrnetworkLocation("018bab1d-4dc7-e509-5691-e8462f7182e0", "tr", "Türkiye", 12),
        UrnetworkLocation("018bab1d-5a4c-8651-be1e-c9f3fd4aa2ad", "sa", "Saudi Arabia", 9),
        UrnetworkLocation("018bab1d-6d7a-aa78-e7ef-960cf3d2e5bc", "br", "Brazil", 25),
        UrnetworkLocation("018bab1d-67de-3ca9-6546-40930d820382", "in", "India", 12),
        UrnetworkLocation("018bab1d-57f6-3da9-cfa0-59229a1985a8", "th", "Thailand", 46),
        UrnetworkLocation("018bab1d-5c2d-4a18-a7c5-6d4cecb5b1de", "my", "Malaysia", 22),
        UrnetworkLocation("018bab1d-70af-218d-a73f-9f388f03a11a", "vn", "Vietnam", 229),
        UrnetworkLocation("018bab1d-63c9-1fe4-a870-30cf6bce95b4", "id", "Indonesia", 123),
        UrnetworkLocation("018bab1d-79bf-4e49-4e17-96bdba773a47", "za", "South Africa", 12),
    )

    /** The stable profile id of one country's server. */
    fun profileIdFor(locationId: String): String = "urnetwork-$locationId"

    fun defaultProfiles(
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
    ): List<VpnProfile> = buildProfiles(CURATED, addedAt, subscriptionId)

    /** Parses `/network/provider-locations` JSON into active country locations sorted by provider count. */
    fun parseLocationsJson(rawJson: String): List<UrnetworkLocation> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
        val arr = root["locations"]?.jsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            if (obj["location_type"]?.jsonPrimitive?.contentOrNull != "country") return@mapNotNull null
            val id = obj["location_id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val code = obj["country_code"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
            if (id.isBlank() || code.length != 2) return@mapNotNull null
            val providers = obj["provider_count"]?.jsonPrimitive?.intOrNull ?: 0
            if (providers <= 0) return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                .ifBlank { code.uppercase() }
            UrnetworkLocation(
                id = id,
                code = code,
                name = name,
                providers = providers,
            )
        }.distinctBy { it.id }.sortedByDescending { it.providers }
    }

    /**
     * One [VpnProfile] per location, best first. Like [NarcissusBuiltInServers], built-in country
     * profiles belong to [SUBSCRIPTION_ID] (`isDefaultSubscription`) so they update cleanly and
     * preserve country flags and URnetwork settings shortcuts.
     */
    fun buildProfiles(
        locations: List<UrnetworkLocation>,
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
    ): List<VpnProfile> {
        val best = VpnProfile.fromUrnetwork(
            settings = UrnetworkProfile(),
            id = BEST_PROFILE_ID,
            addedAt = addedAt,
            name = trRuntime(
                "URnetwork · Auto",
                "URnetwork · خودکار",
                "URnetwork · تلقائي",
                "URnetwork · Auto",
                "URnetwork · Авто",
                "URnetwork · 自动",
            ),
            subscriptionId = subscriptionId,
        )
        val countries = locations.map { loc ->
            VpnProfile.fromUrnetwork(
                settings = UrnetworkProfile(
                    countryCode = loc.code,
                    countryName = loc.name,
                    locationJson = loc.locationJson,
                ),
                id = profileIdFor(loc.id),
                addedAt = addedAt,
                name = "${loc.name} · URnetwork",
                subscriptionId = subscriptionId,
                countryCode = loc.code,
            )
        }
        return listOf(best) + countries
    }
}
