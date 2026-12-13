package dev.valid7996.narcicgeteway.domain.tgproxy

import kotlinx.serialization.Serializable

@Serializable
enum class TgMethod(val id: String, val titleFa: String) {
    WORKERS("workers", "Cloudflare Workers"),
    PAGES("pages", "Cloudflare Pages"),
    ;

    companion object {
        fun of(id: String?): TgMethod? = entries.firstOrNull { it.id == id }
    }
}

@Serializable
enum class TgState {
    BUILDING,
    READY,
    PARTIAL,
    FAILED,
    ACTION,
    LOST,
}

@Serializable
data class TgProbeResult(
    val viaApp: Boolean? = null,
    val direct: Boolean? = null,
    val step: String? = null,
    val latencyMs: Long = 0L,
    val at: Long = 0L,
)

@Serializable
data class TgDomain(
    val host: String,
    val zoneId: String,
    val domainId: String? = null,
    val recordId: String? = null,
    val ready: Boolean = false,
)

@Serializable
data class TgZone(
    val id: String,
    val name: String,
    val status: String,
    val nameServers: List<String> = emptyList(),
) {
    val active: Boolean get() = status == "active"
}

@Serializable
data class TgService(
    val id: String,
    val method: TgMethod,
    val accountId: String,
    val cfAccountId: String,
    val resource: String,
    val host: String = "",
    val domain: TgDomain? = null,
    val secret: String,
    val state: TgState = TgState.BUILDING,
    val reason: String? = null,
    val blockedUntil: Long = 0L,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val probe: TgProbeResult? = null,
    val rev: String = "",
) {
    val shownHost: String get() = domain?.takeIf { it.ready }?.host ?: host

    companion object {
        fun resourceName(id: String) = TgLink.PREFIX + id
    }
}

data class TgOrphan(
    val accountId: String,
    val method: TgMethod,
    val resource: String,
)

enum class TgOp { CREATE, CHECK, DELETE, DOMAIN }

enum class TgStep { ACCOUNT, BUILD, ACTIVATE, TEST, CLEANUP }

data class TgProgress(
    val serviceId: String?,
    val op: TgOp,
    val step: TgStep,
)

data class TgNotice(
    val code: String,
    val arg: Long = 0L,
)

@Serializable
data class TgProxyStorePayload(
    val services: List<TgService> = emptyList(),
    val warnedTerms: Boolean = false,
)
