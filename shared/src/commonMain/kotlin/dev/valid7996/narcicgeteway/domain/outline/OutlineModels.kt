package dev.valid7996.narcicgeteway.domain.outline

import dev.valid7996.narcicgeteway.domain.i18n.trRuntime

data class OutlineSource(
    val id: String,
    val label: String,
    val repo: String = "",
    val branch: String = "",
    val path: String = "",
    val prior: Double,
    val everyHours: Int = 1,
    val everyMinutes: Int = everyHours * 60,
    val maxBytes: Int = 3 * 1024 * 1024,
    val site: String? = null,
) {
    val rawUrl: String get() = "https://raw.githubusercontent.com/$repo/$branch/$path"
    val mirrorUrl: String get() = "https://cdn.jsdelivr.net/gh/$repo@$branch/$path"
    val where: String get() = site ?: repo
}

object OutlineSources {
    const val SHADOWMERE = "shadowmere"
    const val USER_SOURCE = "user"
    private const val RETRY_MS = 10 * 60_000L

    val BUILT_IN: List<OutlineSource> = listOf(
        OutlineSource(SHADOWMERE, "Shadowmere", prior = 0.9, everyMinutes = 30, site = "shadowmere.xyz"),
        OutlineSource("openray", "OpenRay", "sakha1370/OpenRay", "main", "output/kind/ss.txt", 0.85),
        OutlineSource("forcerun", "F0rc3Run", "F0rc3Run/F0rc3Run", "main", "splitted-by-protocol/shadowsocks.txt", 0.8, everyHours = 3),
        OutlineSource("barryfar", "barry-far", "barry-far/V2ray-Config", "main", "Splitted-By-Protocol/ss.txt", 0.6),
        OutlineSource("epodonios", "Epodonios", "Epodonios/v2ray-configs", "main", "Splitted-By-Protocol/ss.txt", 0.55),
        OutlineSource("ebrasha", "EbraSha", "ebrasha/free-v2ray-public-list", "main", "ss_configs.txt", 0.5),
        OutlineSource("mahdibland", "ShadowsocksAggregator", "mahdibland/ShadowsocksAggregator", "master", "sub/splitted/ss.txt", 0.45, everyHours = 6),
    )

    fun byId(id: String): OutlineSource? = BUILT_IN.firstOrNull { it.id == id }

    fun prior(id: String): Double = when (id) {
        USER_SOURCE -> 1.0
        else -> byId(id)?.prior ?: 0.3
    }

    fun label(id: String): String = when (id) {
        USER_SOURCE -> trRuntime("Personal", "شخصی", "شخصي", "Personal", "Личный", "个人")
        else -> byId(id)?.label ?: id
    }

    fun due(src: OutlineSource, now: Long, lastOk: Long, lastTry: Long): Boolean =
        now - lastTry >= RETRY_MS && now - lastOk >= src.everyMinutes * 60_000L
}

data class OutlineParsedServer(
    val serverId: String,
    val profile: OutlineProfile,
)

data class OutlineSyncOutcome(
    val fetchedSources: List<String>,
    val addedCount: Int,
    val updatedCount: Int,
    val totalCount: Int,
    val shadowmereAnswered: Boolean,
    val usedTunnelProxy: Boolean,
)

data class OutlineTestProgress(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val alive: Int = 0,
    val viaWarpCount: Int = 0,
)
