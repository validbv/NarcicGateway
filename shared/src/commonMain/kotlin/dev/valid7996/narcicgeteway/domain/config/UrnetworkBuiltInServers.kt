package dev.valid7996.narcicgeteway.domain.config

/**
 * The ready-made URnetwork server list: one profile per country URnetwork has
 * providers in right now, plus a "Best (Automatic)" profile on top — the same shape
 * as the Firefox VPN list in [dev.valid7996.narcicgeteway.domain.narcissus.NarcissusBuiltInServers],
 * but built from the live `/network/provider-locations` answer instead of a curated
 * list, because URnetwork's countries and their location ids change as providers
 * come and go.
 *
 * The profile ids are stable (`urnetwork-best`, `urnetwork-<location id>`), so a
 * refresh updates the same profiles instead of piling up duplicates, and the active
 * profile survives a refresh.
 */
object UrnetworkBuiltInServers {
    const val SUBSCRIPTION_ID = "default-urnetwork"
    const val SUBSCRIPTION_NAME = "URnetwork"

    /** The profile id of the "Best (Automatic)" server. */
    const val BEST_PROFILE_ID = "urnetwork-best"

    /** The stable profile id of one country's server. */
    fun profileIdFor(locationId: String): String = "urnetwork-$locationId"

    /**
     * One [VpnProfile] per location, best first. The profiles are locked like the
     * other built-in subscription servers: ready-made, not editable, but removable.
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
            name = "URnetwork · خودکار",
            subscriptionId = subscriptionId,
        ).copy(isLocked = true)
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
            ).copy(isLocked = true)
        }
        return listOf(best) + countries
    }
}
