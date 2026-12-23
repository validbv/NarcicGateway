package dev.valid7996.narcicgeteway.domain.outline

import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.Protocol
import dev.valid7996.narcicgeteway.domain.config.VpnProfile

/**
 * Built-in Outline catalog & MLM `OutlineBrain` merge/scoring rules over [VpnProfile]s.
 * Seeds Shadowmere's offline verified snapshot cleanly without shipping blocked subscription markers.
 */
object OutlineBuiltInServers {
    const val SUBSCRIPTION_ID = "outline-engine"
    const val SUBSCRIPTION_NAME = "Outline"
    const val TOMBSTONE_MS = 14L * 24 * 3_600_000L
    const val STALE_MS = 3L * 24 * 3_600_000L
    const val DROP_AFTER_FAILS = 4

    fun profileIdFor(serverId: String): String = "outline-$serverId"

    fun isOutlineProfile(profile: VpnProfile): Boolean =
        profile.source is ProfileSource.Outline || profile.subscriptionId == SUBSCRIPTION_ID

    fun toProfile(
        parsed: OutlineParsedServer,
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
        existing: VpnProfile? = null,
    ): VpnProfile {
        val oldOutline = existing?.outlineSettings()
        val nextOutline = parsed.profile.let { p ->
            if (oldOutline == null) p
            else if (oldOutline.userAdded) {
                oldOutline.copy(
                    uri = p.uri,
                    host = p.host,
                    port = p.port,
                    method = p.method,
                    countryCode = oldOutline.countryCode ?: p.countryCode,
                    seenAt = p.seenAt,
                )
            } else if (OutlineSources.prior(p.sourceId) >= OutlineSources.prior(oldOutline.sourceId)) {
                p.copy(
                    countryCode = oldOutline.countryCode ?: p.countryCode,
                    prefix = oldOutline.prefix || p.prefix,
                    checkedAt = if (p.checkedAt > 0) p.checkedAt else oldOutline.checkedAt,
                    uptime = p.uptime ?: oldOutline.uptime,
                    viaCf = oldOutline.viaCf || p.viaCf,
                    fails = oldOutline.fails,
                )
            } else {
                oldOutline.copy(
                    countryCode = oldOutline.countryCode ?: p.countryCode,
                    prefix = oldOutline.prefix || p.prefix,
                    seenAt = p.seenAt,
                )
            }
        }
        val transportTag = buildString {
            append(nextOutline.method)
            if (nextOutline.viaCf) append(" · WARP")
            else if (nextOutline.prefix) append(" · prefix")
        }
        return VpnProfile(
            id = existing?.id ?: profileIdFor(parsed.serverId),
            name = nextOutline.name,
            protocol = Protocol.SHADOWSOCKS.name,
            address = nextOutline.host,
            port = nextOutline.port,
            transportLabel = transportTag,
            source = ProfileSource.Outline(nextOutline),
            addedAt = existing?.addedAt ?: addedAt,
            lastPingMs = existing?.lastPingMs,
            bytesDown = existing?.bytesDown ?: 0L,
            bytesUp = existing?.bytesUp ?: 0L,
            subscriptionId = subscriptionId,
            countryCode = nextOutline.countryCode ?: existing?.countryCode,
        )
    }

    fun defaultProfiles(
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
    ): List<VpnProfile> = OutlineParser
        .parseSeedEntries(OutlineShadowmereSeed.entries, addedAt)
        .map { toProfile(it, addedAt, subscriptionId) }

    fun mergeProfiles(
        existingAll: List<VpnProfile>,
        incoming: List<OutlineParsedServer>,
        tombstones: Map<String, Long>,
        favorites: Set<String> = emptySet(),
        now: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
    ): List<VpnProfile> {
        val activeTombs = tombstones.filterValues { now - it < TOMBSTONE_MS }
        val nonOutline = existingAll.filterNot { it.source is ProfileSource.Outline }
        val existingOutline = existingAll.filter { it.source is ProfileSource.Outline }
        val byProfileId = LinkedHashMap<String, VpnProfile>(existingOutline.size + incoming.size)
        for (p in existingOutline) {
            byProfileId[p.id] = p
        }
        val answeredSources = HashSet<String>()
        for (item in incoming) {
            answeredSources += item.profile.sourceId
            val pid = profileIdFor(item.serverId)
            if (item.serverId in activeTombs || pid in activeTombs) continue
            val old = byProfileId[pid]
            byProfileId[pid] = toProfile(
                parsed = item,
                addedAt = now,
                subscriptionId = subscriptionId,
                existing = old,
            )
        }
        val keptOutline = byProfileId.values.filter { profile ->
            val o = profile.outlineSettings() ?: return@filter false
            if (o.userAdded || profile.id in favorites || (profile.lastPingMs ?: -1) > 0) return@filter true
            val deadTooMany = o.fails >= DROP_AFTER_FAILS && (profile.lastPingMs ?: 0) <= 0
            val stale = o.sourceId in answeredSources && o.seenAt > 0 && now - o.seenAt > STALE_MS
            !deadTooMany && !stale
        }
        return nonOutline + sortOutlineProfiles(keptOutline, favorites)
    }

    fun sortOutlineProfiles(
        list: List<VpnProfile>,
        favorites: Set<String> = emptySet(),
    ): List<VpnProfile> = list.sortedWith(
        compareBy<VpnProfile>(
            { if (it.id in favorites) 0 else 1 },
            {
                val ms = it.lastPingMs
                when {
                    ms != null && ms > 0 -> 0
                    ms == null -> 1
                    else -> 2
                }
            },
            { it.lastPingMs?.takeIf { ms -> ms > 0 } ?: Int.MAX_VALUE },
            { -(it.outlineSettings()?.let { o -> OutlineSources.prior(o.sourceId) } ?: 0.0) },
            { -(it.outlineSettings()?.uptime ?: 0) },
            { it.outlineSettings()?.fails ?: 0 },
        ),
    )
}
