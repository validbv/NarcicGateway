package dev.valid7996.narcicgeteway.domain.golenarges

import dev.valid7996.narcicgeteway.domain.config.VpnProfile

/**
 * The engine has no per-server config, so the seed list is just one entry per
 * region: Europe, Americas, Asia and the fastest-exit Auto entry.
 */
object GoleNargesBuiltInServers {
    const val SUBSCRIPTION_ID = "builtin-gole-narges"
    const val SUBSCRIPTION_NAME = "Gole Narges"

    const val ENTRY_ID = "builtin-gole-narges"

    private val regions = listOf(
        GoleNargesRegion.Europe,
        GoleNargesRegion.Americas,
        GoleNargesRegion.Asia,
        GoleNargesRegion.Auto,
    )

    fun entryId(region: GoleNargesRegion): String = "$ENTRY_ID-${region.cliValue}"

    fun defaultProfiles(addedAt: Long, subscriptionId: String = SUBSCRIPTION_ID): List<VpnProfile> =
        regions.map { region ->
            VpnProfile.fromGoleNarges(
                id = entryId(region),
                addedAt = addedAt,
                name = "Gole Narges · ${region.label()}",
                region = region,
                subscriptionId = subscriptionId,
            )
        }
}
