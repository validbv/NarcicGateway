package dev.valid7996.narcicgeteway.domain.softether

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * Constants and URI helpers for SoftEther SSL-VPN / VPN Gate public & custom servers.
 */
object SoftEtherBuiltInServers {
    const val SUBSCRIPTION_ID = "default-softether"
    const val SUBSCRIPTION_NAME = "SoftEther · VPN Gate"
    const val DEFAULT_HUB = "VPNGATE"
    const val DEFAULT_USER = "vpn"
    const val DEFAULT_PASSWORD = "vpn"
    const val DEFAULT_SSL_PORT = 443
    val ALT_SSL_PORTS: IntArray = intArrayOf(443, 992, 5555)

    fun profileIdFor(hostName: String): String {
        val clean = hostName.trim().lowercase().replace(Regex("[^a-z0-9._-]"), "_")
        return "vpngate_$clean"
    }
}

@Serializable
data class SoftEtherProfile(
    val hostName: String = "",
    val ip: String = "",
    val sslPort: Int = SoftEtherBuiltInServers.DEFAULT_SSL_PORT,
    val hub: String = SoftEtherBuiltInServers.DEFAULT_HUB,
    val username: String = SoftEtherBuiltInServers.DEFAULT_USER,
    val password: String = SoftEtherBuiltInServers.DEFAULT_PASSWORD,
    val countryCode: String = "XX",
    val countryLong: String = "",
    val remoteHost: String = "",
    val remotePort: Int = 0,
    val udpAcceleration: Boolean = false,
    val score: Long = 0L,
    val speedBps: Long = 0L,
    val numSessions: Int = 0,
    val operator: String = "",
    val officialRelay: Boolean = false,
) {
    val isValid: Boolean
        get() = dialHost().isNotBlank()

    fun dialHost(): String = ip.trim().ifEmpty { hostName.trim() }

    fun effectivePort(): Int = sslPort.takeIf { it in 1..65535 } ?: SoftEtherBuiltInServers.DEFAULT_SSL_PORT

    fun effectiveHub(): String = hub.trim().ifEmpty { SoftEtherBuiltInServers.DEFAULT_HUB }

    fun effectiveUsername(): String = username.ifEmpty { SoftEtherBuiltInServers.DEFAULT_USER }

    fun effectivePassword(): String = password.ifEmpty { SoftEtherBuiltInServers.DEFAULT_PASSWORD }

    fun displayHost(): String = hostName.trim().ifEmpty { ip.trim() }

    fun pingHost(): String = remoteHost.trim().ifEmpty { dialHost() }

    fun pingPort(): Int = remotePort.takeIf { it in 1..65535 } ?: effectivePort()
}

/**
 * Parses and encodes custom `softether://host:port?hub=...&user=...&pass=...&udp=1#Remark` links.
 */
object SoftEtherUri {
    const val SCHEME = "softether://"

    fun parse(raw: String): Pair<String?, SoftEtherProfile>? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(SCHEME, ignoreCase = true)) return null
        val body = trimmed.substring(SCHEME.length)
        val fragIdx = body.indexOf('#')
        val remark = if (fragIdx >= 0) percentDecode(body.substring(fragIdx + 1)).trim().takeIf { it.isNotEmpty() } else null
        val noFrag = if (fragIdx >= 0) body.substring(0, fragIdx) else body
        val queryIdx = noFrag.indexOf('?')
        val authority = if (queryIdx >= 0) noFrag.substring(0, queryIdx) else noFrag
        val query = if (queryIdx >= 0) noFrag.substring(queryIdx + 1) else ""

        val atIdx = authority.lastIndexOf('@')
        val credsPart = if (atIdx >= 0) authority.substring(0, atIdx) else ""
        val hostPortPart = (if (atIdx >= 0) authority.substring(atIdx + 1) else authority).substringBefore('/').trim()
        if (hostPortPart.isEmpty()) return null

        val (host, port) = parseHostPort(hostPortPart) ?: return null
        if (host.isEmpty()) return null

        var user = ""
        var pass = ""
        if (credsPart.isNotEmpty()) {
            val colon = credsPart.indexOf(':')
            if (colon >= 0) {
                user = percentDecode(credsPart.substring(0, colon))
                pass = percentDecode(credsPart.substring(colon + 1))
            } else {
                user = percentDecode(credsPart)
            }
        }

        val params = parseQueryParams(query)
        val hub = params["hub"]?.takeIf { it.isNotBlank() } ?: SoftEtherBuiltInServers.DEFAULT_HUB
        user = params["user"] ?: params["username"] ?: user
        pass = params["pass"] ?: params["password"] ?: pass
        val udp = params["udp"]?.let { it == "1" || it.equals("true", ignoreCase = true) } ?: false
        val cc = params["cc"]?.trim()?.uppercase()?.takeIf { it.length == 2 } ?: "XX"
        val country = params["country"]?.trim().orEmpty()

        val profile = SoftEtherProfile(
            hostName = host,
            ip = host,
            sslPort = port,
            hub = hub,
            username = user.ifEmpty { SoftEtherBuiltInServers.DEFAULT_USER },
            password = pass.ifEmpty { SoftEtherBuiltInServers.DEFAULT_PASSWORD },
            countryCode = cc,
            countryLong = country,
            udpAcceleration = udp,
        )
        return remark to profile
    }

    fun format(profile: SoftEtherProfile, remark: String? = null): String {
        val host = profile.dialHost()
        val hostFormatted = if (host.contains(':')) "[$host]" else host
        val queryParts = buildList {
            if (profile.effectiveHub() != SoftEtherBuiltInServers.DEFAULT_HUB) add("hub=${percentEncode(profile.effectiveHub())}")
            if (profile.effectiveUsername() != SoftEtherBuiltInServers.DEFAULT_USER) add("user=${percentEncode(profile.effectiveUsername())}")
            if (profile.effectivePassword() != SoftEtherBuiltInServers.DEFAULT_PASSWORD) add("pass=${percentEncode(profile.effectivePassword())}")
            if (profile.udpAcceleration) add("udp=1")
        }
        val qs = if (queryParts.isEmpty()) "" else "?" + queryParts.joinToString("&")
        val label = remark?.trim()?.takeIf { it.isNotEmpty() } ?: profile.displayHost()
        return "$SCHEME$hostFormatted:${profile.effectivePort()}$qs#${percentEncode(label)}"
    }

    private fun parseHostPort(input: String): Pair<String, Int>? {
        val cleaned = input.trim()
        return if (cleaned.startsWith("[")) {
            val end = cleaned.indexOf(']')
            if (end <= 1) return null
            val host = cleaned.substring(1, end).trim()
            val rest = cleaned.substring(end + 1)
            val port = if (rest.startsWith(":")) {
                rest.substring(1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            } else {
                SoftEtherBuiltInServers.DEFAULT_SSL_PORT
            }
            host to port
        } else {
            val colon = cleaned.lastIndexOf(':')
            if (colon > 0 && cleaned.indexOf(':') == colon) {
                val host = cleaned.substring(0, colon).trim()
                val port = cleaned.substring(colon + 1).trim().toIntOrNull()
                    ?.takeIf { it in 1..65535 } ?: return null
                host to port
            } else {
                cleaned to SoftEtherBuiltInServers.DEFAULT_SSL_PORT
            }
        }
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (part in query.split('&')) {
            if (part.isBlank()) continue
            val eq = part.indexOf('=')
            val k = (if (eq >= 0) part.substring(0, eq) else part).lowercase()
            val v = if (eq >= 0) percentDecode(part.substring(eq + 1)) else ""
            out[k] = v
        }
        return out
    }

    private fun percentDecode(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        val bytes = ArrayList<Byte>()
        fun flushBytes() {
            if (bytes.isNotEmpty()) {
                sb.append(bytes.toByteArray().decodeToString())
                bytes.clear()
            }
        }
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length) {
                val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    bytes.add(hex.toByte())
                    i += 3
                    continue
                }
            }
            flushBytes()
            sb.append(if (c == '+') ' ' else c)
            i++
        }
        flushBytes()
        return sb.toString()
    }

    private fun percentEncode(value: String): String {
        val out = StringBuilder(value.length)
        for (b in value.encodeToByteArray()) {
            val code = b.toInt() and 0xFF
            val safe = code in 'a'.code..'z'.code ||
                code in 'A'.code..'Z'.code ||
                code in '0'.code..'9'.code ||
                code == '-'.code || code == '_'.code || code == '.'.code || code == '~'.code
            if (safe) {
                out.append(code.toChar())
            } else {
                out.append('%')
                out.append("0123456789ABCDEF"[code ushr 4])
                out.append("0123456789ABCDEF"[code and 0x0F])
            }
        }
        return out.toString()
    }
}

/**
 * One row of the VPN Gate public server list (`*vpn_servers` CSV).
 */
@Serializable
data class VpnGateServer(
    val hostName: String,
    val ip: String,
    val score: Long,
    val ping: Int,
    val speedBps: Long,
    val countryLong: String,
    val countryShort: String,
    val numSessions: Int,
    val uptimeMs: Long,
    val totalUsers: Long,
    val totalTraffic: Long,
    val logType: String,
    val operator: String,
    val message: String,
    val configBase64: String = "",
    val remoteHost: String = ip,
    val remotePort: Int = 0,
) {
    val id: String get() = SoftEtherBuiltInServers.profileIdFor(hostName)

    fun speedMbps(): Double = speedBps * 8.0 / 1_000_000.0

    val isOfficialRelay: Boolean get() = hostName.startsWith("public-vpn-")

    fun toProfile(udpAcceleration: Boolean = false, overridePort: Int? = null): SoftEtherProfile =
        SoftEtherProfile(
            hostName = hostName,
            ip = ip,
            sslPort = overridePort ?: SoftEtherBuiltInServers.DEFAULT_SSL_PORT,
            hub = SoftEtherBuiltInServers.DEFAULT_HUB,
            username = SoftEtherBuiltInServers.DEFAULT_USER,
            password = SoftEtherBuiltInServers.DEFAULT_PASSWORD,
            countryCode = countryShort,
            countryLong = countryLong,
            remoteHost = remoteHost,
            remotePort = remotePort,
            udpAcceleration = udpAcceleration,
            score = score,
            speedBps = speedBps,
            numSessions = numSessions,
            operator = operator,
            officialRelay = isOfficialRelay,
        )
}

@Serializable
data class VpnGatePoolEntry(
    val server: VpnGateServer,
    val lastSeen: Long,
)

/** Outcome of the 4-step SoftEther SSL-VPN handshake probe (`/vpnsvc/connect.cgi` + WATERMARK + PropertyPack). */
sealed interface SoftEtherProbeResult {
    enum class Failure {
        UNREACHABLE,
        TLS_BLOCKED,
        NOT_SOFTETHER,
        REFUSED,
        TIMEOUT,
    }

    data class Ok(
        val ms: Int,
        val port: Int = SoftEtherBuiltInServers.DEFAULT_SSL_PORT,
    ) : SoftEtherProbeResult

    data class Failed(val reason: Failure) : SoftEtherProbeResult
}

enum class VpnGateListSource {
    LIVE,
    CACHE,
    BUNDLED,
}

enum class VpnGateSweepKind {
    PING,
    PROBE,
}

data class VpnGateSweepState(
    val kind: VpnGateSweepKind,
    val done: Int,
    val total: Int,
) {
    val percent: Int get() = if (total > 0) (done * 100 / total).coerceIn(0, 100) else 0
    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/**
 * Shared reactive state & platform bridge for VPN Gate server catalog, SoftEther handshake testing,
 * TCP ping sweep, and UDP acceleration toggle across Android and Desktop UIs.
 */
object SoftEtherRuntime {
    private val _servers = MutableStateFlow<List<VpnGateServer>>(emptyList())
    val servers: StateFlow<List<VpnGateServer>> = _servers.asStateFlow()

    private val _pool = MutableStateFlow<Map<String, VpnGatePoolEntry>>(emptyMap())
    val pool: StateFlow<Map<String, VpnGatePoolEntry>> = _pool.asStateFlow()

    private val _kept = MutableStateFlow<Set<String>>(emptySet())
    val kept: StateFlow<Set<String>> = _kept.asStateFlow()

    private val _hidden = MutableStateFlow<Set<String>>(emptySet())
    val hidden: StateFlow<Set<String>> = _hidden.asStateFlow()

    private val _pings = MutableStateFlow<Map<String, Int>>(emptyMap())
    val pings: StateFlow<Map<String, Int>> = _pings.asStateFlow()

    private val _handshakes = MutableStateFlow<Map<String, SoftEtherProbeResult>>(emptyMap())
    val handshakes: StateFlow<Map<String, SoftEtherProbeResult>> = _handshakes.asStateFlow()

    private val _sweep = MutableStateFlow<VpnGateSweepState?>(null)
    val sweep: StateFlow<VpnGateSweepState?> = _sweep.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _source = MutableStateFlow<VpnGateListSource?>(null)
    val source: StateFlow<VpnGateListSource?> = _source.asStateFlow()

    private val _fetchedAt = MutableStateFlow(0L)
    val fetchedAt: StateFlow<Long> = _fetchedAt.asStateFlow()

    private val _lastRoute = MutableStateFlow<String?>(null)
    val lastRoute: StateFlow<String?> = _lastRoute.asStateFlow()

    private val _newlyDiscovered = MutableStateFlow(0)
    val newlyDiscovered: StateFlow<Int> = _newlyDiscovered.asStateFlow()

    private val _udpAcceleration = MutableStateFlow(false)
    val udpAcceleration: StateFlow<Boolean> = _udpAcceleration.asStateFlow()

    private val _udpChannelActive = MutableStateFlow(false)
    val udpChannelActive: StateFlow<Boolean> = _udpChannelActive.asStateFlow()

    private val _customSourceUrl = MutableStateFlow("")
    val customSourceUrl: StateFlow<String> = _customSourceUrl.asStateFlow()

    @kotlin.concurrent.Volatile
    var ensureLoadedAction: (suspend () -> Unit)? = null

    @kotlin.concurrent.Volatile
    var refreshAction: (suspend (force: Boolean) -> Result<Int>)? = null

    @kotlin.concurrent.Volatile
    var probeAllAction: (suspend (List<VpnGateServer>) -> Unit)? = null

    @kotlin.concurrent.Volatile
    var probeSingleAction: (suspend (host: String, port: Int) -> SoftEtherProbeResult)? = null

    @kotlin.concurrent.Volatile
    var pingAllAction: (suspend (List<VpnGateServer>) -> Unit)? = null

    @kotlin.concurrent.Volatile
    var cancelSweepAction: (() -> Unit)? = null

    @kotlin.concurrent.Volatile
    var keepAction: ((Collection<String>) -> Unit)? = null

    @kotlin.concurrent.Volatile
    var dropAction: ((Collection<String>) -> Unit)? = null

    @kotlin.concurrent.Volatile
    var banAndPurgeAction: (suspend (Collection<String>) -> Int)? = null

    @kotlin.concurrent.Volatile
    var purgeArchiveAction: (suspend (Collection<String>) -> Int)? = null

    @kotlin.concurrent.Volatile
    var clearHiddenAction: (() -> Unit)? = null

    @kotlin.concurrent.Volatile
    var setUdpAccelerationAction: ((Boolean) -> Unit)? = null

    @kotlin.concurrent.Volatile
    var setCustomSourceUrlAction: ((String) -> Unit)? = null

    @kotlin.concurrent.Volatile
    var ovpnTextLookup: ((hostName: String) -> String?)? = null

    fun setServersState(
        servers: List<VpnGateServer>,
        source: VpnGateListSource?,
        fetchedAt: Long,
        newlyDiscovered: Int = _newlyDiscovered.value,
        route: String? = _lastRoute.value,
    ) {
        _servers.value = servers
        _source.value = source
        _fetchedAt.value = fetchedAt
        _newlyDiscovered.value = newlyDiscovered
        _lastRoute.value = route
    }

    fun setPoolState(
        pool: Map<String, VpnGatePoolEntry>,
        kept: Set<String>,
        hidden: Set<String>,
    ) {
        _pool.value = pool
        _kept.value = kept
        _hidden.value = hidden
    }

    fun setLoading(loading: Boolean) {
        _loading.value = loading
    }

    fun setError(error: String?) {
        _error.value = error
    }

    fun setSweep(state: VpnGateSweepState?) {
        _sweep.value = state
    }

    fun putPing(hostName: String, rtt: Int) {
        _pings.update { it + (hostName to rtt) }
    }

    fun putHandshake(hostName: String, result: SoftEtherProbeResult) {
        _handshakes.update { it + (hostName to result) }
    }

    fun forgetMeasurements(hostNames: Collection<String>) {
        if (hostNames.isEmpty()) return
        val doomed = hostNames.toSet()
        _handshakes.update { it - doomed }
        _pings.update { it - doomed }
    }

    fun setUdpAcceleration(enabled: Boolean) {
        _udpAcceleration.value = enabled
        setUdpAccelerationAction?.invoke(enabled)
    }

    fun publishUdpAccelerationSetting(enabled: Boolean) {
        _udpAcceleration.value = enabled
    }

    fun setUdpChannelActive(active: Boolean) {
        _udpChannelActive.value = active
    }

    fun setCustomSourceUrl(url: String) {
        val trimmed = url.trim()
        _customSourceUrl.value = trimmed
        setCustomSourceUrlAction?.invoke(trimmed)
    }

    fun publishCustomSourceUrl(url: String) {
        _customSourceUrl.value = url.trim()
    }

    fun currentMyList(): List<VpnGateServer> {
        val live = _servers.value
        val keptHosts = _kept.value
        val hiddenHosts = _hidden.value
        val poolMap = _pool.value
        val keptServers = keptHosts.mapNotNull { poolMap[it]?.server }
        return (live + keptServers)
            .distinctBy { it.hostName }
            .filter { it.hostName !in hiddenHosts }
    }

    fun workingPortFor(hostName: String, fallbackPort: Int = SoftEtherBuiltInServers.DEFAULT_SSL_PORT): Int {
        val hs = _handshakes.value[hostName] as? SoftEtherProbeResult.Ok
        return hs?.port ?: fallbackPort
    }

    suspend fun ensureLoaded() {
        ensureLoadedAction?.invoke()
    }

    suspend fun refresh(force: Boolean = true): Result<Int> =
        refreshAction?.invoke(force) ?: Result.failure(IllegalStateException("VPN Gate source manager is not initialized"))

    suspend fun probeAll(servers: List<VpnGateServer>) {
        probeAllAction?.invoke(servers)
    }

    suspend fun pingAll(servers: List<VpnGateServer>) {
        pingAllAction?.invoke(servers)
    }

    suspend fun probeServer(server: VpnGateServer): SoftEtherProbeResult? {
        val action = probeSingleAction ?: return null
        val dialHost = server.ip.trim().ifEmpty { server.hostName.trim() }
        val port = workingPortFor(server.hostName)
        val result = action.invoke(dialHost, port)
        putHandshake(server.hostName, result)
        return result
    }

    fun cancelSweep() {
        cancelSweepAction?.invoke()
    }

    fun keep(hosts: Collection<String>) {
        keepAction?.invoke(hosts)
    }

    fun drop(hosts: Collection<String>) {
        dropAction?.invoke(hosts)
    }

    suspend fun banAndPurge(hosts: Collection<String>): Int =
        banAndPurgeAction?.invoke(hosts) ?: 0

    suspend fun purgeArchive(hosts: Collection<String>): Int =
        purgeArchiveAction?.invoke(hosts) ?: 0

    fun clearHidden() {
        clearHiddenAction?.invoke()
    }

    fun ovpnTextFor(hostName: String): String? = ovpnTextLookup?.invoke(hostName)

    fun handshakeRank(result: SoftEtherProbeResult?): Int = when (result) {
        is SoftEtherProbeResult.Ok -> abs(result.ms)
        null -> 1_000_000
        is SoftEtherProbeResult.Failed -> 2_000_000
    }
}
