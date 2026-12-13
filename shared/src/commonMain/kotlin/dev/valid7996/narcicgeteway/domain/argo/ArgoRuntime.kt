package dev.valid7996.narcicgeteway.domain.argo

import dev.valid7996.narcicgeteway.domain.config.Protocol
import dev.valid7996.narcicgeteway.domain.config.SecurityConfig
import dev.valid7996.narcicgeteway.domain.config.ServerConfig
import dev.valid7996.narcicgeteway.domain.config.TransportConfig
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Persistent settings, live probe/refresh/scan state, action hooks, and VMess TLS Xray builder
 * for ArgoVPN across Android and Desktop.
 */
object ArgoRuntime {
    private const val STORE_KEY = "argo_settings_v1"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    @kotlin.concurrent.Volatile
    private var kvStore: KeyValueStore? = null

    private val _settings = MutableStateFlow(ArgoSettings())
    val settings: StateFlow<ArgoSettings> = _settings.asStateFlow()

    private val _job = MutableStateFlow(ArgoJobProgress())
    val job: StateFlow<ArgoJobProgress> = _job.asStateFlow()

    private val _cleanScan = MutableStateFlow(ArgoCleanScanProgress())
    val cleanScan: StateFlow<ArgoCleanScanProgress> = _cleanScan.asStateFlow()

    private val _events = MutableStateFlow<List<String>>(emptyList())
    val events: StateFlow<List<String>> = _events.asStateFlow()

    private val _activeSession = MutableStateFlow<ArgoActiveSession?>(null)
    val activeSession: StateFlow<ArgoActiveSession?> = _activeSession.asStateFlow()

    @kotlin.concurrent.Volatile
    var refreshSourcesAction: (suspend (onlyIds: List<String>?) -> Result<String>)? = null

    @kotlin.concurrent.Volatile
    var stopRefreshAction: (() -> Unit)? = null

    @kotlin.concurrent.Volatile
    var testServersAction: (suspend (mode: String, countryFilter: String?, ids: List<String>?) -> Result<String>)? = null

    @kotlin.concurrent.Volatile
    var stopTestAction: (() -> Unit)? = null

    @kotlin.concurrent.Volatile
    var scanCleanIpsAction: (suspend (count: Int, includeIpv6: Boolean) -> Result<String>)? = null

    @kotlin.concurrent.Volatile
    var stopCleanScanAction: (() -> Unit)? = null

    @kotlin.concurrent.Volatile
    var inspectCustomTextAction: ((rawText: String) -> ArgoInspectedText)? = null

    @kotlin.concurrent.Volatile
    var importCustomTextAction: (suspend (rawText: String, kindFilter: String?) -> Result<ArgoImportOutcome>)? = null

    @kotlin.concurrent.Volatile
    var addSourceAction: (suspend (input: String) -> Result<String>)? = null

    @kotlin.concurrent.Volatile
    var toggleSourceAction: ((sourceId: String, enabled: Boolean) -> Unit)? = null

    @kotlin.concurrent.Volatile
    var removeSourceAction: ((sourceId: String) -> Unit)? = null

    @kotlin.concurrent.Volatile
    var removeDeadAction: (suspend () -> Int)? = null

    @kotlin.concurrent.Volatile
    var probeProfileAction: (suspend (ArgoProfile) -> Long)? = null

    @kotlin.concurrent.Volatile
    var probeBatchAction: (suspend (profiles: List<ArgoProfile>, onEach: suspend (endpointId: String, ms: Long, cc: String) -> Unit) -> Unit)? = null

    @kotlin.concurrent.Volatile
    var prepareXrayConfigAction: (
        suspend (
            profile: ArgoProfile,
            options: XrayJsonBuilder.BuildOptions,
            availableFallback: List<ArgoProfile>,
        ) -> String
    )? = null

    @kotlin.concurrent.Volatile
    var sendKeepaliveAction: (suspend (socksPort: Int?) -> Boolean)? = null

    @kotlin.concurrent.Volatile
    var sendDisconnectAction: (suspend (socksPort: Int?) -> Unit)? = null

    fun install(store: KeyValueStore) {
        kvStore = store
        val decoded = store.getString(STORE_KEY)?.let { raw ->
            runCatching { json.decodeFromString(ArgoSettings.serializer(), raw) }.getOrNull()
        }
        _settings.value = decoded ?: ArgoSettings()
    }

    fun updateSettings(transform: (ArgoSettings) -> ArgoSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        kvStore?.putString(STORE_KEY, json.encodeToString(ArgoSettings.serializer(), next))
    }

    fun updateJob(value: ArgoJobProgress) {
        _job.value = value
    }

    fun updateCleanScan(value: ArgoCleanScanProgress) {
        _cleanScan.value = value
    }

    fun setActiveSession(session: ArgoActiveSession?) {
        _activeSession.value = session
    }

    fun appendEvent(line: String) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return
        val current = _events.value
        _events.value = (listOf(trimmed) + current).take(80)
    }

    fun resolveProtocol(profile: ArgoProfile, settings: ArgoSettings = _settings.value): String =
        when (settings.preferProtocol.uppercase()) {
            "A", "B" -> settings.preferProtocol.uppercase()
            else -> if (profile.protocol.equals("B", ignoreCase = true)) "B" else "A"
        }

    fun effectiveSources(settings: ArgoSettings = _settings.value): List<ArgoSource> {
        val base = ArgoBuiltInServers.defaultSources() + settings.customSources
        return base.map { src ->
            val st = settings.sourceStates[src.id]
            if (st == null) {
                src
            } else {
                src.copy(
                    enabled = st.enabled,
                    lastAt = st.lastAt,
                    lastFound = st.lastFound,
                    lastTotal = st.lastTotal,
                    lastError = st.lastError,
                )
            }
        }
    }

    fun buildXrayConfigJson(
        profile: ArgoProfile,
        session: ArgoSessionInfo? = null,
        connectIp: String? = null,
        options: XrayJsonBuilder.BuildOptions = XrayJsonBuilder.BuildOptions(),
        forSpeedtest: Boolean = false,
        fingerprint: String = "chrome",
    ): String {
        val norm = profile.normalized()
        val effectiveProto = resolveProtocol(norm)
        val effectiveIp = connectIp?.trim()?.takeIf { it.isNotEmpty() }
            ?: _settings.value.effectiveCleanIp().takeIf { it.isNotEmpty() }
            ?: norm.host
        val useGrpc = effectiveProto == "B" && (session?.grpcServiceName?.isNotBlank() == true)
        val transport = if (useGrpc) {
            TransportConfig(
                network = "grpc",
                serviceName = session?.grpcServiceName.orEmpty(),
                authority = norm.host,
            )
        } else {
            TransportConfig(
                network = "ws",
                host = norm.host,
                path = session?.wsPath?.takeIf { it.isNotBlank() } ?: "/",
            )
        }
        val tls = SecurityConfig(
            security = "tls",
            sni = norm.host,
            fingerprint = fingerprint.ifBlank { "chrome" },
            alpn = if (useGrpc) "h2" else "http/1.1",
        )
        val server = ServerConfig(
            protocol = Protocol.VMESS,
            remark = norm.displayName,
            address = effectiveIp,
            port = norm.port,
            userId = session?.uuid?.takeIf { it.isNotBlank() } ?: "00000000-0000-0000-0000-000000000000",
            alterId = 0,
            vmessSecurity = "auto",
            transport = transport,
            tls = tls,
        )
        val baseJson = XrayJsonBuilder.build(server, options = options, forSpeedtest = forSpeedtest)
        val extraHeaders = buildMap {
            norm.headers.forEach { (k, v) -> if (!k.equals("host", ignoreCase = true)) put(k, v) }
            session?.headers?.forEach { (k, v) -> if (!k.equals("host", ignoreCase = true)) put(k, v) }
        }
        if (useGrpc || extraHeaders.isEmpty()) return baseJson
        return mergeWsHeaders(baseJson, norm.host, extraHeaders)
    }

    private fun mergeWsHeaders(
        rawJson: String,
        host: String,
        extraHeaders: Map<String, String>,
    ): String {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val outbounds = root["outbounds"]?.jsonArray ?: return rawJson
        if (outbounds.isEmpty()) return rawJson
        val first = outbounds[0].jsonObject
        val stream = first["streamSettings"]?.jsonObject ?: return rawJson
        val ws = stream["wsSettings"]?.jsonObject ?: return rawJson
        val mergedHeaders = buildJsonObject {
            put("Host", host)
            extraHeaders.forEach { (k, v) -> put(k, v) }
        }
        val newWs = buildJsonObject {
            ws.forEach { (k, v) -> if (k != "headers") put(k, v) }
            put("headers", mergedHeaders)
        }
        val newStream = buildJsonObject {
            stream.forEach { (k, v) -> if (k != "wsSettings") put(k, v) }
            put("wsSettings", newWs)
        }
        val newFirst = buildJsonObject {
            first.forEach { (k, v) -> if (k != "streamSettings") put(k, v) }
            put("streamSettings", newStream)
        }
        val newOutbounds = JsonArray(listOf(newFirst) + outbounds.drop(1))
        val updated = buildJsonObject {
            root.forEach { (k, v) -> if (k != "outbounds") put(k, v) }
            put("outbounds", newOutbounds)
        }
        return updated.toString()
    }

    fun normalizeStateLabel(state: ConnectionState): String = when (state) {
        ConnectionState.Connected -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime("Connected", "وصل است", "متصل", "Conectado", "Подключено", "已连接")
        ConnectionState.Connecting -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime("Connecting", "در حال اتصال", "جارٍ الاتصال", "Conectando", "Подключение", "连接中")
        ConnectionState.Reconnecting -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime("Reconnecting", "در حال اتصال مجدد", "إعادة الاتصال", "Reconectando", "Переподключение", "重新连接")
        ConnectionState.Disconnecting -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime("Disconnecting", "در حال قطع", "جارٍ قطع الاتصال", "Desconectando", "Отключение", "断开中")
        ConnectionState.Error -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime("Failed", "ناموفق", "فشل", "Fallido", "Ошибка", "失败")
        ConnectionState.Idle -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime("Offline", "آفلاین", "غير متصل", "Desconectado", "Не в сети", "离线")
    }
}
