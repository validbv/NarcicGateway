package dev.valid7996.narcicgeteway.domain.argo

import kotlinx.serialization.Serializable

@Serializable
data class ArgoProfile(
    val host: String,
    val port: Int = 443,
    val kind: String = KIND_PUBLIC, // "bridge" | "public" | "falcon"
    val protocol: String = "A", // "A" (WebSocket+TLS) | "B" (gRPC/WS+TLS)
    val src: String = "",
    val from: String = "",
    val seen: Long = 0L,
    val userAdded: Boolean = false,
    val profileScope: String = "global", // "ir" | "global"
    val cc0: String = "",
    val v0: Long = 0L,
    val ip0: String = "",
    val headers: Map<String, String> = emptyMap(),
) {
    fun normalized(): ArgoProfile {
        val cleanHost = host.trim().lowercase()
        val cleanPort = port.coerceIn(1, 65535)
        val cleanKind = when (kind.lowercase()) {
            KIND_BRIDGE, KIND_FALCON, KIND_PUBLIC -> kind.lowercase()
            else -> KIND_PUBLIC
        }
        val cleanProto = if (protocol.equals("B", ignoreCase = true)) "B" else "A"
        return copy(
            host = cleanHost,
            port = cleanPort,
            kind = cleanKind,
            protocol = cleanProto,
            src = src.trim(),
            from = from.trim(),
            cc0 = cc0.trim().uppercase(),
            ip0 = ip0.trim(),
        )
    }

    val endpointId: String
        get() = endpointIdOf(kind, host, port)

    val profileId: String
        get() = "argo-$kind-${host.replace(':', '_')}-$port"

    val displayName: String
        get() = if (port == 443) host else "$host:$port"

    val kindLabelFa: String
        get() = when (kind) {
            KIND_BRIDGE -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Bridge",
                fa = "پل",
                ar = "جسر",
                es = "Puente",
                ru = "Мост",
                zh = "桥接",
            )
            KIND_FALCON -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Falcon",
                fa = "فالکن",
                ar = "فالكون",
                es = "Falcon",
                ru = "Falcon",
                zh = "Falcon",
            )
            else -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Public server",
                fa = "سرور عمومی",
                ar = "خادم عام",
                es = "Servidor público",
                ru = "Публичный сервер",
                zh = "公共服务器",
            )
        }

    val kindLabelEn: String
        get() = when (kind) {
            KIND_BRIDGE -> "bridge"
            KIND_FALCON -> "falcon"
            else -> "public server"
        }

    companion object {
        const val KIND_BRIDGE = "bridge"
        const val KIND_FALCON = "falcon"
        const val KIND_PUBLIC = "public"

        fun endpointIdOf(kind: String, host: String, port: Int): String {
            val cleanHost = host.trim().lowercase()
            val cleanKind = kind.trim().lowercase()
            return if (port == 443) "$cleanKind:$cleanHost" else "$cleanKind:$cleanHost:$port"
        }
    }
}

@Serializable
data class ArgoFalconOrigin(
    val ip: String,
    val cc: String = "??",
    val load: Double = 0.0,
)

@Serializable
data class ArgoCleanIpEntry(
    val ip: String,
    val tlsMs: Long = 0L,
    val authMs: Long = 0L,
    val kbps: Long = 0L,
    val loc: String = "",
)

@Serializable
data class ArgoProbeResult(
    val id: String,
    val ok: Boolean = false,
    val frozen: Boolean = false, // Auth succeeded, but 256KB download stalled (CF path cut)
    val ms: Long = -1L,
    val cc: String = "",
    val exitIp: String = "",
    val error: String = "",
    val fails: Int = 0,
    val at: Long = 0L,
)

@Serializable
data class ArgoSource(
    val id: String,
    val type: String, // "argo:config" | "argo:falcon" | "telegram" | "url"
    val value: List<String>,
    val label: String,
    val builtin: Boolean = false,
    val enabled: Boolean = true,
    val userAdded: Boolean = false,
    val addedAt: Long = 0L,
    val lastAt: Long = 0L,
    val lastFound: Int = 0,
    val lastTotal: Int = 0,
    val lastError: String = "",
)

@Serializable
data class ArgoSettings(
    val cleanIp: String = "",
    val autoCleanIp: Boolean = false,
    val cleanIps: List<ArgoCleanIpEntry> = emptyList(),
    val cleanScanAt: Long = 0L,
    val cleanScanRef: String = "",
    val cleanScanNote: String = "",
    val preferProtocol: String = "auto", // "auto" | "A" | "B"
    val falconOrigins: List<ArgoFalconOrigin> = emptyList(),
    val customSources: List<ArgoSource> = emptyList(),
    val sourceStates: Map<String, ArgoSourceRuntimeState> = emptyMap(),
    val results: Map<String, ArgoProbeResult> = emptyMap(),
    val removedIds: Set<String> = emptySet(),
) {
    fun effectiveCleanIp(): String = cleanIp.trim()
}

@Serializable
data class ArgoSourceRuntimeState(
    val enabled: Boolean = true,
    val lastAt: Long = 0L,
    val lastFound: Int = 0,
    val lastTotal: Int = 0,
    val lastError: String = "",
)

data class ArgoSessionInfo(
    val uuid: String,
    val token: String,
    val wsPath: String = "/",
    val grpcServiceName: String = "",
    val headers: Map<String, String> = emptyMap(),
    val clockOffsetSec: Long = 0L,
)

data class ArgoActiveSession(
    val profile: ArgoProfile,
    val session: ArgoSessionInfo,
    val connectIp: String = "",
    val ms: Long = 0L,
    val exitIp: String = "",
    val exitCc: String = "",
    val lost: Boolean = false,
)

data class ArgoJobProgress(
    val running: Boolean = false,
    val kind: String = "", // "test" | "update"
    val what: String = "", // "all" | "untested" | "cut" | "country" | "one"
    val cc: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val alive: Int = 0,
    val frozen: Int = 0,
    val found: Int = 0,
    val label: String = "",
    val via: String = "",
    val errors: List<String> = emptyList(),
    val endedAt: Long = 0L,
)

data class ArgoCleanScanProgress(
    val running: Boolean = false,
    val phase: String = "", // "tls" | "auth" | "speed"
    val done: Int = 0,
    val total: Int = 0,
    val found: List<ArgoCleanIpEntry> = emptyList(),
    val refHost: String = "",
    val error: String = "",
    val note: String = "",
    val endedAt: Long = 0L,
)

data class ArgoInspectedItem(
    val host: String,
    val port: Int,
    val kind: String,
    val protocol: String,
    val sigOk: Boolean,
    val note: String,
)

data class ArgoInspectedText(
    val items: List<ArgoInspectedItem>,
    val invalidBlocks: Int,
)

data class ArgoImportOutcome(
    val bridges: Int,
    val falcons: Int,
    val invalidBlocks: Int,
    val firstProfileId: String? = null,
)
