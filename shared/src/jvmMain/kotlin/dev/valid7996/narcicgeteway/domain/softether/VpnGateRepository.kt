package dev.valid7996.narcicgeteway.domain.softether

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import dev.valid7996.narcicgeteway.platform.VpnNet
import dev.valid7996.narcicgeteway.platform.permissiveHostnameVerifier
import dev.valid7996.narcicgeteway.platform.permissiveSslSocketFactory
import dev.valid7996.narcicgeteway.platform.rawHttpViaSocks
import dev.valid7996.narcicgeteway.shared.resources.Res
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

/**
 * Pure-JVM repository and 3,000-entry rolling archive for VPN Gate SoftEther servers.
 *
 * Load tiers:
 * 1. Live fetch (default source: jsDelivr mirror of the VPN Gate list; then the official
 *    `www.vpngate.net` API as fallback via `active tunnel SOCKS`, `direct` with private-IP poison
 *    guard, `resolved` DoH IP with `Host: www.vpngate.net`, optional user relay/mirror URL,
 *    public CORS/text relays).
 * 2. Atomic on-disk CSV cache (`servers.csv`).
 * 3. Bundled offline CSV (`composeResources/.../files/vpngate/default_servers.csv`).
 */
class VpnGateRepository(
    private val dataDir: File,
    private val store: KeyValueStore,
    private val activeSocksPortProvider: () -> Int? = { VpnManager.activeSocksPort },
    private val customRelayUrlsProvider: () -> List<String> = { emptyList() },
    private val onMyListUpdated: ((List<VpnGateServer>, Long) -> Unit)? = null,
) {
    companion object {
        // Default main source: jsDelivr mirror of the VPN Gate server list (same CSV format as
        // the official API, harder to block than www.vpngate.net). The official API stays as
        // the fallback route below.
        const val DEFAULT_API_URL =
            "https://cdn.jsdelivr.net/gh/GeorgeXie2333/vpngate-list-mirror@latest/data/vpngate.csv"
        const val OFFICIAL_API_URL = "http://www.vpngate.net/api/iphone/"
        private const val CACHE_FILE = "servers.csv"
        private const val POOL_FILE = "pool.json"
        private const val MAX_POOL = 3000

        private const val KEY_KEPT = "vpngate_kept_hosts_v1"
        private const val KEY_HIDDEN = "vpngate_hidden_hosts_v1"
        private const val KEY_UDP = "vpngate_udp_accel_v1"
        private const val KEY_CUSTOM_SOURCE = "vpngate_custom_source_v1"

        private const val RESOURCE_PREFIX = "composeResources/dev.valid7996.narcicgeteway.shared.resources/"
        private const val ASSET_CSV_REL = "files/vpngate/default_servers.csv"
        private const val ASSET_STAMP_REL = "files/vpngate/default_servers.fetched"

        private const val CONNECT_TIMEOUT_MS = 18_000
        private const val READ_TIMEOUT_MS = 40_000

        private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

        @kotlin.concurrent.Volatile
        var defaultInstance: VpnGateRepository? = null
            private set

        fun install(repo: VpnGateRepository): VpnGateRepository {
            defaultInstance = repo
            repo.installIntoRuntime()
            return repo
        }

        internal fun fetchRoutes(userRelays: List<String>, customApiUrl: String? = null): List<Pair<String, String>> {
            val apiUrl = customApiUrl?.trim()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            val targetUrl = apiUrl ?: DEFAULT_API_URL
            // Public relays wrap the official API (the mirror is already on a CDN).
            val enc = URLEncoder.encode(OFFICIAL_API_URL, "UTF-8")
            val encHttps = URLEncoder.encode(OFFICIAL_API_URL.replaceFirst("http://", "https://"), "UTF-8")
            return buildList {
                add("socks" to targetUrl)
                if (apiUrl != null) {
                    add("custom" to apiUrl)
                } else {
                    // Default main source first, official VPN Gate API as fallback.
                    add("mirror" to DEFAULT_API_URL)
                    add("official" to OFFICIAL_API_URL)
                }
                add("resolved" to "")
                userRelays.forEachIndexed { idx, url ->
                    if (url.isNotBlank()) add("relay${idx + 1}" to url.trim())
                }
                add("allorigins" to "https://api.allorigins.win/raw?url=$enc")
                add("codetabs" to "https://api.codetabs.com/v1/proxy?quest=$enc")
                add("jina" to "https://r.jina.ai/$OFFICIAL_API_URL")
                add("allorigins-tls" to "https://api.allorigins.win/raw?url=$encHttps")
            }
        }
    }

    @Serializable
    private data class HostListPayload(val hosts: List<String> = emptyList())

    private val lock = Mutex()
    private val cacheFile: File get() = File(dataDir.apply { mkdirs() }, CACHE_FILE)
    private val poolFile: File get() = File(dataDir.apply { mkdirs() }, POOL_FILE)
    private var poolLoaded = false

    @kotlin.concurrent.Volatile
    private var lastLoadedServers: List<VpnGateServer> = emptyList()

    fun getCustomSourceUrl(): String = store.getString(KEY_CUSTOM_SOURCE).orEmpty()

    fun setCustomSourceUrl(url: String) {
        val trimmed = url.trim()
        store.putString(KEY_CUSTOM_SOURCE, trimmed.ifEmpty { null })
    }

    fun isUdpAccelerationEnabled(): Boolean = store.getBoolean(KEY_UDP, false)

    fun setUdpAccelerationEnabled(enabled: Boolean) {
        store.putBoolean(KEY_UDP, enabled)
        SoftEtherRuntime.publishUdpAccelerationSetting(enabled)
    }

    fun installIntoRuntime() {
        SoftEtherRuntime.publishUdpAccelerationSetting(isUdpAccelerationEnabled())
        SoftEtherRuntime.publishCustomSourceUrl(getCustomSourceUrl())
        SoftEtherRuntime.ensureLoadedAction = { refresh(force = false) }
        SoftEtherRuntime.refreshAction = { force -> refresh(force = force) }
        SoftEtherRuntime.probeAllAction = { list ->
            val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
            VpnGateSweepController.startProbeSweep(scope, list)
            // Keep suspending while the sweep runs if awaited directly
            while (SoftEtherRuntime.sweep.value != null) {
                kotlinx.coroutines.delay(150)
            }
        }
        SoftEtherRuntime.probeSingleAction = { host, port -> SoftEtherProbe.probe(host, port) }
        SoftEtherRuntime.pingAllAction = { list ->
            val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
            VpnGateSweepController.startPingSweep(scope, list)
            while (SoftEtherRuntime.sweep.value != null) {
                kotlinx.coroutines.delay(150)
            }
        }
        SoftEtherRuntime.cancelSweepAction = { VpnGateSweepController.cancel() }
        SoftEtherRuntime.keepAction = { hosts -> keep(hosts) }
        SoftEtherRuntime.dropAction = { hosts -> drop(hosts) }
        SoftEtherRuntime.banAndPurgeAction = { hosts -> banAndPurge(hosts) }
        SoftEtherRuntime.purgeArchiveAction = { hosts -> purge(hosts) }
        SoftEtherRuntime.clearHiddenAction = { clearHidden() }
        SoftEtherRuntime.setUdpAccelerationAction = { enabled -> setUdpAccelerationEnabled(enabled) }
        SoftEtherRuntime.setCustomSourceUrlAction = { url -> setCustomSourceUrl(url) }
        SoftEtherRuntime.ovpnTextLookup = { hostName -> ovpnTextForHost(hostName) }
    }

    suspend fun loadOfflineOnly(): Result<Int> = withContext(Dispatchers.IO) {
        lock.withLock {
            loadPoolLocked()
            val live = SoftEtherRuntime.servers.value
            if (live.isNotEmpty()) {
                return@withLock Result.success(live.size)
            }
            if (publishOfflineLocked()) {
                Result.success(SoftEtherRuntime.servers.value.size)
            } else {
                Result.failure(IllegalStateException("No offline VPN Gate server list available"))
            }
        }
    }

    suspend fun refresh(force: Boolean = false): Result<Int> = withContext(Dispatchers.IO) {
        lock.withLock {
            loadPoolLocked()
            if (!force && SoftEtherRuntime.servers.value.isNotEmpty()) {
                return@withLock Result.success(SoftEtherRuntime.servers.value.size)
            }
            if (!force && publishOfflineLocked()) {
                return@withLock Result.success(SoftEtherRuntime.servers.value.size)
            }

            SoftEtherRuntime.setLoading(true)
            SoftEtherRuntime.setError(null)
            try {
                var liveError: String? = null
                val relays = runCatching { customRelayUrlsProvider() }.getOrDefault(emptyList())
                val routes = fetchRoutes(relays, getCustomSourceUrl())
                val activeSocks = activeSocksPortProvider()?.takeIf { it > 0 }

                for ((label, url) in routes) {
                    try {
                        val csv = when (label) {
                            "socks" -> {
                                val port = activeSocks ?: continue
                                val resp = rawHttpViaSocks(
                                    method = "GET",
                                    url = url,
                                    headers = mapOf("User-Agent" to "Mozilla/5.0"),
                                    body = null,
                                    socksPort = port,
                                    connectTimeoutMs = CONNECT_TIMEOUT_MS,
                                    readTimeoutMs = READ_TIMEOUT_MS,
                                )
                                if (resp.code !in 200..299) throw IllegalStateException("HTTP ${resp.code}")
                                resp.body
                            }
                            "direct", "custom", "mirror", "official" -> {
                                if (resolvesToPrivate(url)) {
                                    throw IllegalStateException("DNS poisoned ($label points to private address)")
                                }
                                fetchUrlText(url)
                            }
                            "resolved" -> fetchViaResolvedIp()
                            else -> fetchUrlText(url)
                        }

                        val parsed = VpnGateCsvParser.parse(csv)
                        if (parsed.isNotEmpty()) {
                            writeCacheAtomically(csv)
                            val now = System.currentTimeMillis()
                            publishLocked(parsed, VpnGateListSource.LIVE, now, route = label)
                            LogBus.append("I/VpnGate fetched ${parsed.size} servers via $label")
                            return@withLock Result.success(parsed.size)
                        }
                        liveError = "$label: empty list"
                    } catch (e: Exception) {
                        liveError = "$label: ${e.message ?: e.javaClass.simpleName}"
                        LogBus.append("W/VpnGate route $liveError")
                    }
                }

                // Fallback to offline cache or bundled seed if live routes all failed
                if (publishOfflineLocked(fallbackRoute = liveError)) {
                    SoftEtherRuntime.setError(liveError)
                    return@withLock Result.failure(IllegalStateException(liveError ?: "Refresh failed"))
                }

                val err = liveError ?: "No VPN Gate source reachable"
                SoftEtherRuntime.setError(err)
                Result.failure(IllegalStateException(err))
            } finally {
                SoftEtherRuntime.setLoading(false)
            }
        }
    }

    fun ovpnTextFor(server: VpnGateServer): String = VpnGateCsvParser.decodeOvpn(server.configBase64)

    fun ovpnTextForHost(hostName: String): String? {
        val liveMatch = lastLoadedServers.firstOrNull { it.hostName.equals(hostName, ignoreCase = true) }
            ?: SoftEtherRuntime.servers.value.firstOrNull { it.hostName.equals(hostName, ignoreCase = true) }
        if (liveMatch != null && liveMatch.configBase64.isNotBlank()) {
            return ovpnTextFor(liveMatch).takeIf { it.isNotBlank() }
        }
        val cache = cacheFile
        if (cache.exists()) {
            val found = runCatching {
                VpnGateCsvParser.parse(cache.readText(Charsets.UTF_8))
                    .firstOrNull { it.hostName.equals(hostName, ignoreCase = true) }
            }.getOrNull()
            if (found != null && found.configBase64.isNotBlank()) {
                return ovpnTextFor(found).takeIf { it.isNotBlank() }
            }
        }
        val bundled = readBundledCsv()?.let { VpnGateCsvParser.parse(it) }
            ?.firstOrNull { it.hostName.equals(hostName, ignoreCase = true) }
        if (bundled != null && bundled.configBase64.isNotBlank()) {
            return ovpnTextFor(bundled).takeIf { it.isNotBlank() }
        }
        val poolCfg = SoftEtherRuntime.pool.value[hostName]?.server?.configBase64.orEmpty()
        return if (poolCfg.isNotBlank()) VpnGateCsvParser.decodeOvpn(poolCfg).takeIf { it.isNotBlank() } else null
    }

    fun keep(hosts: Collection<String>) {
        if (hosts.isEmpty()) return
        val next = SoftEtherRuntime.kept.value + hosts
        persistStringSet(KEY_KEPT, next)
        SoftEtherRuntime.setPoolState(SoftEtherRuntime.pool.value, next, SoftEtherRuntime.hidden.value)
        notifyMyList()
    }

    fun drop(hosts: Collection<String>) {
        if (hosts.isEmpty()) return
        val doomed = hosts.toSet()
        val next = SoftEtherRuntime.kept.value - doomed
        persistStringSet(KEY_KEPT, next)
        SoftEtherRuntime.setPoolState(SoftEtherRuntime.pool.value, next, SoftEtherRuntime.hidden.value)
        notifyMyList()
    }

    suspend fun purge(hosts: Collection<String>): Int = withContext(Dispatchers.IO) {
        if (hosts.isEmpty()) return@withContext 0
        lock.withLock {
            loadPoolLocked()
            val doomed = hosts.toSet()
            val map = HashMap(SoftEtherRuntime.pool.value)
            val removed = doomed.count { map.remove(it) != null }
            val nextKept = SoftEtherRuntime.kept.value - doomed
            persistStringSet(KEY_KEPT, nextKept)
            savePoolLocked(map)
            SoftEtherRuntime.setPoolState(map, nextKept, SoftEtherRuntime.hidden.value)
            SoftEtherRuntime.forgetMeasurements(doomed)
            notifyMyList()
            removed
        }
    }

    suspend fun banAndPurge(hosts: Collection<String>): Int = withContext(Dispatchers.IO) {
        if (hosts.isEmpty()) return@withContext 0
        val doomed = hosts.toSet()
        lock.withLock {
            loadPoolLocked()
            val nextHidden = SoftEtherRuntime.hidden.value + doomed
            val nextKept = SoftEtherRuntime.kept.value - doomed
            persistStringSet(KEY_HIDDEN, nextHidden)
            persistStringSet(KEY_KEPT, nextKept)
            val map = HashMap(SoftEtherRuntime.pool.value)
            doomed.forEach { map.remove(it) }
            savePoolLocked(map)
            SoftEtherRuntime.setPoolState(map, nextKept, nextHidden)
            SoftEtherRuntime.forgetMeasurements(doomed)
            notifyMyList()
        }
        doomed.size
    }

    fun clearHidden() {
        persistStringSet(KEY_HIDDEN, emptySet())
        SoftEtherRuntime.setPoolState(SoftEtherRuntime.pool.value, SoftEtherRuntime.kept.value, emptySet())
        notifyMyList()
    }

    private fun publishOfflineLocked(fallbackRoute: String? = null): Boolean {
        val f = cacheFile
        if (f.exists()) {
            val parsed = runCatching { VpnGateCsvParser.parse(f.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) {
                publishLocked(parsed, VpnGateListSource.CACHE, f.lastModified(), route = fallbackRoute)
                return true
            }
        }
        val bundledCsv = readBundledCsv()
        if (!bundledCsv.isNullOrBlank()) {
            val parsed = VpnGateCsvParser.parse(bundledCsv)
            if (parsed.isNotEmpty()) {
                val stamp = readBundledStamp()
                publishLocked(parsed, VpnGateListSource.BUNDLED, stamp, route = fallbackRoute ?: "bundled")
                return true
            }
        }
        return false
    }

    private fun publishLocked(
        servers: List<VpnGateServer>,
        source: VpnGateListSource,
        fetchedAt: Long,
        route: String?,
    ) {
        lastLoadedServers = servers
        val added = mergePoolLocked(servers)
        SoftEtherRuntime.setServersState(
            servers = servers,
            source = source,
            fetchedAt = fetchedAt,
            newlyDiscovered = added,
            route = route,
        )
        notifyMyList()
    }

    private fun notifyMyList() {
        val myList = SoftEtherRuntime.currentMyList()
        val fetchedAt = SoftEtherRuntime.fetchedAt.value
        onMyListUpdated?.invoke(myList, fetchedAt)
    }

    private fun loadPoolLocked() {
        if (poolLoaded) return
        poolLoaded = true
        val kept = loadStringSet(KEY_KEPT)
        val hidden = loadStringSet(KEY_HIDDEN)
        val map = if (poolFile.exists()) {
            runCatching {
                val list = json.decodeFromString(
                    ListSerializer(VpnGatePoolEntry.serializer()),
                    poolFile.readText(Charsets.UTF_8),
                )
                list.associateByTo(HashMap(list.size)) { it.server.hostName }
            }.getOrDefault(HashMap())
        } else {
            HashMap()
        }
        SoftEtherRuntime.setPoolState(map, kept, hidden)
    }

    private fun mergePoolLocked(servers: List<VpnGateServer>): Int {
        loadPoolLocked()
        if (servers.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val map = HashMap(SoftEtherRuntime.pool.value)
        var added = 0
        for (s in servers) {
            if (!map.containsKey(s.hostName)) added++
            // Strip bulky 13 KB base64 from pool.json so the archive remains compact and fast
            map[s.hostName] = VpnGatePoolEntry(server = s.copy(configBase64 = ""), lastSeen = now)
        }
        val kept = SoftEtherRuntime.kept.value
        if (map.size > MAX_POOL) {
            map.values
                .filter { it.server.hostName !in kept }
                .sortedBy { it.lastSeen }
                .take(map.size - MAX_POOL)
                .forEach { map.remove(it.server.hostName) }
        }
        savePoolLocked(map)
        SoftEtherRuntime.setPoolState(map, kept, SoftEtherRuntime.hidden.value)
        return added
    }

    private fun savePoolLocked(map: Map<String, VpnGatePoolEntry>) {
        runCatching {
            val encoded = json.encodeToString(
                ListSerializer(VpnGatePoolEntry.serializer()),
                map.values.toList(),
            )
            val tmp = File(poolFile.parentFile, "$POOL_FILE.tmp")
            tmp.writeText(encoded, Charsets.UTF_8)
            if (poolFile.exists()) poolFile.delete()
            if (!tmp.renameTo(poolFile)) tmp.delete()
        }
    }

    private fun writeCacheAtomically(csv: String) {
        runCatching {
            val target = cacheFile
            val tmp = File(target.parentFile, "$CACHE_FILE.tmp")
            tmp.writeText(csv, Charsets.UTF_8)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) tmp.delete()
        }
    }

    private fun loadStringSet(key: String): Set<String> {
        val raw = store.getString(key) ?: return emptySet()
        return runCatching {
            json.decodeFromString(HostListPayload.serializer(), raw).hosts.toSet()
        }.getOrDefault(emptySet())
    }

    private fun persistStringSet(key: String, hosts: Set<String>) {
        store.putString(key, json.encodeToString(HostListPayload.serializer(), HostListPayload(hosts.toList())))
    }

    private fun readBundledCsv(): String? = readBundledText(ASSET_CSV_REL)

    private fun readBundledStamp(): Long =
        readBundledText(ASSET_STAMP_REL)?.trim()?.toLongOrNull() ?: 0L

    private fun readBundledText(relPath: String): String? {
        val cl = VpnGateRepository::class.java.classLoader
        val byClassLoader = cl?.getResourceAsStream(RESOURCE_PREFIX + relPath)
            ?: cl?.getResourceAsStream(relPath)
        if (byClassLoader != null) {
            return runCatching { byClassLoader.bufferedReader(Charsets.UTF_8).use { it.readText() } }.getOrNull()
        }
        return runCatching {
            kotlinx.coroutines.runBlocking { Res.readBytes(relPath).decodeToString() }
        }.getOrNull()
    }

    private fun resolvesToPrivate(url: String): Boolean = runCatching {
        val host = URI(url).host ?: return false
        val all = InetAddress.getAllByName(host)
        all.filterIsInstance<Inet4Address>().any {
            val s = it.hostAddress.orEmpty()
            it.isSiteLocalAddress || it.isLoopbackAddress || it.isAnyLocalAddress || s.startsWith("10.10.34.")
        }
    }.getOrDefault(false)

    private fun fetchViaResolvedIp(): String {
        val ips = resolveOverHttps("www.vpngate.net")
        if (ips.isEmpty()) throw IllegalStateException("DoH returned no address")
        var lastErr: Exception? = null
        for (ip in ips) {
            try {
                return fetchUrlText(
                    url = "http://$ip/api/iphone/",
                    extraHeaders = mapOf("Host" to "www.vpngate.net"),
                )
            } catch (e: Exception) {
                lastErr = e
            }
        }
        throw lastErr ?: IllegalStateException("All resolved IPs failed")
    }

    private fun resolveOverHttps(host: String): List<String> {
        val endpoints = listOf(
            "https://8.8.8.8/resolve?name=$host&type=A",
            "https://cloudflare-dns.com/dns-query?name=$host&type=A",
            "https://dns.google/resolve?name=$host&type=A",
        )
        for (url in endpoints) {
            try {
                val body = fetchUrlText(
                    url = url,
                    extraHeaders = mapOf("Accept" to "application/dns-json"),
                )
                val obj = json.parseToJsonElement(body) as? JsonObject ?: continue
                val answers = obj["Answer"] as? JsonArray ?: continue
                val ips = buildList {
                    for (el in answers) {
                        val a = el as? JsonObject ?: continue
                        val type = (a["type"] as? JsonPrimitive)?.intOrNull ?: continue
                        if (type != 1) continue
                        val ip = (a["data"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                        if (ip.isNotEmpty() && !ip.startsWith("10.10.34.")) add(ip)
                    }
                }
                if (ips.isNotEmpty()) return ips
            } catch (_: Exception) {
            }
        }
        return emptyList()
    }

    private fun fetchUrlText(
        url: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): String {
        val target = URL(url)
        val deviceVpn = VpnManager.deviceVpnActive()
        val conn = (
            if (deviceVpn && VpnNet.urlOpener != null) VpnNet.urlOpener!!.invoke(target)
            else target.openConnection()
        ) as HttpURLConnection

        if (conn is HttpsURLConnection) {
            conn.sslSocketFactory = permissiveSslSocketFactory
            conn.hostnameVerifier = permissiveHostnameVerifier
        }
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = READ_TIMEOUT_MS
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
        extraHeaders.forEach { (k, v) -> conn.setRequestProperty(k, v) }

        return try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (text.isBlank()) throw IllegalStateException("Empty HTTP body")
            text
        } finally {
            runCatching { conn.disconnect() }
        }
    }
}
