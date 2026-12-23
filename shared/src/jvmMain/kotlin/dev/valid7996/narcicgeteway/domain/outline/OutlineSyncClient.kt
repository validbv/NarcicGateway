package dev.valid7996.narcicgeteway.domain.outline

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.data.net.WarpMasque
import dev.valid7996.narcicgeteway.domain.config.Protocol
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.platform.httpGetResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

/**
 * JVM/Android/Desktop synchronization & WARP carrier registration for Outline:
 *  - Fetches Shadowmere API (`/api/proxies/?is_active=true&page=...` + `/api/sub/` SIP008 fallback)
 *    and the 6 public GitHub Shadowsocks lists (raw GitHub + jsDelivr CDN + active tunnel SOCKS).
 *  - Imports user `ss://` and `ssconf://` dynamic keys.
 *  - Registers/caches a Cloudflare WARP carrier identity (`WarpMasque.register`) so blocked
 *    Shadowsocks servers can dial via `XrayJsonBuilder.buildChainHops` through WARP.
 */
class JvmOutlineActions(
    private val repository: ConfigRepository,
    private val socksPortProvider: () -> Int?,
) {
    private val syncMutex = Mutex()
    private val carrierMutex = Mutex()

    fun installHooks() {
        OutlineRuntime.syncAction = { force -> syncSources(force) }
        OutlineRuntime.ensureCarrierAction = { ensureWarpCarrier() }
        OutlineRuntime.importKeysAction = { raw -> importText(raw) }
        OutlineRuntime.viaCfUpdater = { profileId, viaCf, latencyMs ->
            repository.updateOutlineViaCf(profileId, viaCf, latencyMs)
        }
    }

    suspend fun syncSources(force: Boolean = true): Result<OutlineSyncOutcome> = syncMutex.withLock {
        if (OutlineRuntime.syncing.value) {
            return@withLock Result.failure(
                IllegalStateException(
                    trRuntime(
                        "Outline sync is already running",
                        "همگام‌سازی Outline از قبل در حال اجرا است",
                        "مزامنة Outline قيد التشغيل بالفعل",
                        "La sincronización de Outline ya está en curso",
                        "Синхронизация Outline уже выполняется",
                        "Outline 同步已在运行",
                    ),
                ),
            )
        }
        OutlineRuntime.setSyncing(true)
        try {
            val now = System.currentTimeMillis()
            val curSettings = OutlineRuntime.settings.value
            val tunnelUp = isTunnelUp()
            val socksPort = if (tunnelUp) socksPortProvider() else null

            val dueSources = OutlineSources.BUILT_IN.filter { src ->
                src.id !in curSettings.disabledSources &&
                    (src.site == null || tunnelUp) &&
                    (force || OutlineSources.due(
                        src = src,
                        now = now,
                        lastOk = curSettings.sourceStats[src.id]?.lastOkAt ?: 0L,
                        lastTry = curSettings.sourceStats[src.id]?.lastTryAt ?: 0L,
                    ))
            }

            if (dueSources.isEmpty()) {
                val total = repository.profiles.value.count { it.isOutline }
                return@withLock Result.success(
                    OutlineSyncOutcome(
                        fetchedSources = emptyList(),
                        addedCount = 0,
                        updatedCount = 0,
                        totalCount = total,
                        shadowmereAnswered = false,
                        usedTunnelProxy = socksPort != null,
                    ),
                )
            }

            // Record attempt timestamp per source cleanly
            OutlineRuntime.updateSettings { s ->
                val updated = s.sourceStats.toMutableMap()
                for (src in dueSources) {
                    val prev = updated[src.id] ?: OutlineSourceStat()
                    updated[src.id] = prev.copy(lastTryAt = now)
                }
                s.copy(sourceStats = updated)
            }

            val gate = Semaphore(3)
            val fetched = withContext(Dispatchers.IO) {
                coroutineScope {
                    dueSources.map { src ->
                        async {
                            if (src.site != null) {
                                runCatching { fetchShadowmere(src, socksPort, now) }.getOrNull()
                            } else {
                                gate.withPermit {
                                    runCatching {
                                        val etag = if (force) null else curSettings.sourceStats[src.id]?.etag
                                        fetchGitHubSource(src, etag, socksPort, now)
                                    }.getOrNull()
                                }
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
            }

            val incoming = fetched
                .sortedByDescending { it.source.prior }
                .flatMap { it.servers }

            val mergeStats = if (fetched.isNotEmpty()) {
                OutlineRuntime.updateSettings { s ->
                    val stats = s.sourceStats.toMutableMap()
                    for (item in fetched) {
                        val prev = stats[item.source.id] ?: OutlineSourceStat()
                        stats[item.source.id] = prev.copy(
                            lastOkAt = now,
                            serverCount = item.servers.size,
                            etag = item.etag ?: prev.etag,
                        )
                    }
                    s.copy(sourceStats = stats, lastRefreshAt = now)
                }
                repository.mergeOutlineServers(incoming, now)
            } else {
                Triple(0, 0, repository.profiles.value.count { it.isOutline })
            }

            val shadowmereAnswered = fetched.any { it.source.id == OutlineSources.SHADOWMERE }
            Result.success(
                OutlineSyncOutcome(
                    fetchedSources = fetched.map { it.source.id },
                    addedCount = mergeStats.first,
                    updatedCount = mergeStats.second,
                    totalCount = mergeStats.third,
                    shadowmereAnswered = shadowmereAnswered,
                    usedTunnelProxy = socksPort != null,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogBus.append("W/OutlineSync failed: ${e.message}")
            Result.failure(e)
        } finally {
            OutlineRuntime.setSyncing(false)
        }
    }

    suspend fun importText(rawText: String): Result<OutlineRuntime.OutlineImportOutcome> = runCatching {
        val now = System.currentTimeMillis()
        val socksPort = if (isTunnelUp()) socksPortProvider() else null
        val keys = OutlineParser.keysIn(rawText)
        if (keys.isEmpty()) {
            throw IllegalArgumentException(
                trRuntime(
                    "No valid ss:// or ssconf:// key found",
                    "کلید معتبر ss:// یا ssconf:// پیدا نشد",
                    "لم يتم العثور على مفتاح ss:// أو ssconf:// صالح",
                    "No se encontró ninguna clave ss:// o ssconf:// válida",
                    "Не найден действительный ключ ss:// или ssconf://",
                    "未找到有效的 ss:// 或 ssconf:// 密钥",
                ),
            )
        }
        val parsed = withContext(Dispatchers.IO) {
            keys.mapNotNull { key ->
                if (key.startsWith("ssconf://", ignoreCase = true)) {
                    val (url, customName) = OutlineParser.ssconfUrl(key) ?: return@mapNotNull null
                    val body = fetchUrlText(url, socksPort, maxBytes = 128 * 1024, etag = null)?.body
                        ?: return@mapNotNull null
                    OutlineParser.parseSsconfBody(body, key, now, customName)
                } else {
                    OutlineParser.parse(key, OutlineSources.USER_SOURCE, now)?.let { item ->
                        item.copy(profile = item.profile.copy(userAdded = true))
                    }
                }
            }.distinctBy { it.serverId }
        }
        if (parsed.isEmpty()) {
            throw IllegalArgumentException(
                trRuntime(
                    "Keys use an unsupported cipher or invalid host",
                    "کلیدها رمز پشتیبانی‌نشده یا آدرس نامعتبر داشتند",
                    "تحتوي المفاتيح على تشفير غير مدعوم أو عنوان غير صالح",
                    "Las claves tienen un cifrado no compatible o host inválido",
                    "Ключи содержат неподдерживаемый шифр или неверный адрес",
                    "密钥包含不支持的加密方式或无效地址",
                ),
            )
        }
        OutlineRuntime.removeTombstones(parsed.map { it.serverId } + parsed.map { OutlineBuiltInServers.profileIdFor(it.serverId) })
        val addedIds = repository.upsertUserOutlineServers(parsed, now)
        OutlineRuntime.OutlineImportOutcome(
            addedCount = addedIds.size,
            addedProfileIds = addedIds,
        )
    }

    suspend fun ensureWarpCarrier(forceRenew: Boolean = false): OutlineWarpCarrierConfig? = carrierMutex.withLock {
        val cached = OutlineRuntime.settings.value.cachedCarrier
        val now = System.currentTimeMillis()
        if (!forceRenew && cached != null && now - cached.registeredAt < CARRIER_TTL_MS) {
            return@withLock cached
        }
        val socksPort = if (isTunnelUp()) socksPortProvider() else null
        val registered = runCatching {
            val masque = WarpMasque.register(socksPort = socksPort)
            val v4 = masque.localAddresses.firstOrNull { !it.contains(':') } ?: "172.16.0.2/32"
            val v6 = masque.localAddresses.firstOrNull { it.contains(':') }
            OutlineWarpCarrierConfig(
                protocol = Protocol.MASQUE.name,
                address = masque.address,
                port = masque.port,
                publicKey = masque.peerPublicKey,
                privateKey = masque.secretKey,
                ipv4Address = v4,
                ipv6Address = v6,
                mtu = masque.wireguardMtu ?: 1280,
                registeredAt = now,
            )
        }.onFailure {
            LogBus.append("W/OutlineCarrier registration failed: ${it.message}")
        }.getOrNull() ?: return@withLock cached

        OutlineRuntime.updateSettings { it.copy(cachedCarrier = registered) }
        registered
    }

    private data class FetchedSource(
        val source: OutlineSource,
        val servers: List<OutlineParsedServer>,
        val etag: String? = null,
    )

    private suspend fun fetchShadowmere(
        src: OutlineSource,
        socksPort: Int?,
        now: Long,
    ): FetchedSource? {
        val base = "https://${src.site}/api"
        fun fetchPage(pageNum: Int): OutlineParser.Page? {
            val res = runCatching {
                httpGetResponse(
                    url = "$base/proxies/?is_active=true&page=$pageNum",
                    userAgent = USER_AGENT,
                    socksPort = socksPort,
                    connectTimeoutMs = 10_000,
                    readTimeoutMs = 25_000,
                )
            }.getOrNull() ?: return null
            if (res.code !in 200..299) return null
            return OutlineParser.parseShadowmerePage(res.body, src.id, now)
        }

        val first = fetchPage(1)
        val totalPages = (first?.pages ?: 1).coerceIn(1, SHADOWMERE_MAX_PAGES)
        val gate = Semaphore(4)
        val rest = if (totalPages >= 2) {
            coroutineScope {
                (2..totalPages).map { pageNum ->
                    async { gate.withPermit { fetchPage(pageNum) } }
                }.awaitAll()
            }
        } else {
            emptyList()
        }

        val collected = LinkedHashMap<String, OutlineParsedServer>()
        (listOfNotNull(first) + rest.filterNotNull()).forEach { page ->
            page.batch.servers.forEach { collected.putIfAbsent(it.serverId, it) }
        }
        if (first == null || rest.any { it == null } || collected.size < first.count) {
            val subBody = runCatching {
                httpGetResponse(
                    url = "$base/sub/",
                    userAgent = USER_AGENT,
                    socksPort = socksPort,
                    connectTimeoutMs = 10_000,
                    readTimeoutMs = 25_000,
                )
            }.getOrNull()?.takeIf { it.code in 200..299 }?.body
            subBody?.let { OutlineParser.parseSip008(it, src.id, now) }?.servers?.forEach {
                collected.putIfAbsent(it.serverId, it)
            }
        }
        if (collected.isEmpty()) return null
        return FetchedSource(src, collected.values.toList())
    }

    private fun fetchGitHubSource(
        src: OutlineSource,
        etag: String?,
        socksPort: Int?,
        now: Long,
    ): FetchedSource? {
        val attempts = listOfNotNull(
            src.rawUrl to null,
            src.mirrorUrl to null,
            socksPort?.let { src.rawUrl to it },
            socksPort?.let { src.mirrorUrl to it },
        )
        for ((url, port) in attempts) {
            val res = fetchUrlText(
                url = url,
                socksPort = port,
                maxBytes = src.maxBytes,
                etag = etag.takeIf { url == src.rawUrl },
            ) ?: continue
            if (res.notModified) {
                return FetchedSource(src, emptyList(), etag)
            }
            val parsed = OutlineParser.parseText(res.body, src.id, now)
            if (parsed.servers.isNotEmpty()) {
                return FetchedSource(src, parsed.servers, res.etag.takeIf { url == src.rawUrl })
            }
        }
        return null
    }

    private data class UrlBody(val body: String, val etag: String?, val notModified: Boolean)

    private fun fetchUrlText(
        url: String,
        socksPort: Int?,
        maxBytes: Int,
        etag: String?,
    ): UrlBody? = runCatching {
        val proxy = socksPort?.let { Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("127.0.0.1", it)) }
        val conn = (if (proxy != null) URL(url).openConnection(proxy) else URL(url).openConnection()) as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", USER_AGENT)
        etag?.let { conn.setRequestProperty("If-None-Match", it) }
        try {
            when (conn.responseCode) {
                304 -> UrlBody("", etag, notModified = true)
                in 200..299 -> {
                    val out = ByteArrayOutputStream()
                    conn.inputStream.use { input ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            if (out.size() > maxBytes) break
                        }
                    }
                    UrlBody(out.toString(Charsets.UTF_8.name()), conn.getHeaderField("ETag"), notModified = false)
                }
                else -> null
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun isTunnelUp(): Boolean =
        VpnManager.deviceVpnActive() || VpnManager.status.value.state == ConnectionState.Connected

    companion object {
        private const val USER_AGENT = "NarcicGetway-Outline"
        private const val SHADOWMERE_MAX_PAGES = 60
        private const val CARRIER_TTL_MS = 14L * 24 * 3_600_000L
    }
}
