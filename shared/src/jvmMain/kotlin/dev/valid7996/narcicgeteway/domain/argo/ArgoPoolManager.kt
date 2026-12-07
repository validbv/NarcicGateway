package dev.valid7996.narcicgeteway.domain.argo

import dev.valid7996.narcicgeteway.core.CoreProbe
import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.Inet6Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Full JVM runtime coordinator for ArgoVPN:
 * - Official `snowcfg` + `lib.br` + Telegram `t.me/s/` + GitHub issue/blob/repo harvesters
 * - Multi-stage batch verifier (`ArgoNetClient.authenticate` -> multi-inbound Xray SOCKS -> `trace` + 256 KB carry)
 * - Cloudflare clean IPv4/IPv6 scanner (`tls` -> `auth` -> 256 KB download throughput)
 * - Custom bridge block / falcon importer and live connection session preparation + keepalive
 */
class JvmArgoActions(
    private val repository: ConfigRepository,
    private val socksPortProvider: () -> Int?,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val random = SecureRandom()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Volatile
    private var cancelTest = false

    @Volatile
    private var cancelRefresh = false

    @Volatile
    private var cancelScan = false

    private val CF_V4 = listOf(
        "173.245.48.0/20",
        "103.21.244.0/22",
        "103.22.200.0/22",
        "103.31.4.0/22",
        "141.101.64.0/18",
        "108.162.192.0/18",
        "190.93.240.0/20",
        "188.114.96.0/20",
        "197.234.240.0/22",
        "198.41.128.0/17",
        "162.158.0.0/15",
        "104.16.0.0/13",
        "104.24.0.0/14",
        "172.64.0.0/13",
        "131.0.72.0/22",
    )

    private val CF_V6 = listOf(
        "2606:4700:3030",
        "2606:4700:3031",
        "2606:4700:3032",
        "2606:4700:3033",
        "2606:4700:3034",
        "2606:4700:3035",
        "2606:4700:3036",
        "2606:4700:3037",
        "2606:4700:10",
        "2606:4700:20",
        "2606:4700:7",
        "2606:4700:4400",
        "2803:f800:50",
        "2a06:98c1:3120",
        "2a06:98c1:3121",
        "2400:cb00:2049",
    )

    private val TG_MSG_TEXT_RE = Regex(
        """<div class="tgme_widget_message_text[^"]*"[^>]*>([\s\S]*?)</div>""",
        RegexOption.IGNORE_CASE,
    )
    private val TG_BEFORE_RE = Regex("""data-before="(\d+)"""")
    private val HTML_BR_RE = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val HTML_TAG_RE = Regex("<[^>]+>")
    private val HTML_DEC_RE = Regex("&#(\\d+);")
    private val BINARY_EXT_RE = Regex("\\.(png|jpe?g|gif|webp|zip|apk|exe|pdf)$", RegexOption.IGNORE_CASE)
    private val GITHUB_BLOB_RE = Regex("^https?://github\\.com/([^/]+)/([^/]+)/(?:blob|raw)/(.+)$")
    private val GITHUB_REPO_RE = Regex("^https?://github\\.com/([^/]+)/([^/#?]+)/?$")
    private val GITHUB_ISSUES_RE = Regex("^https?://github\\.com/([^/]+)/([^/#?]+)/(issues|discussions)")

    fun installHooks() {
        ArgoRuntime.refreshSourcesAction = { onlyIds -> refreshSources(onlyIds) }
        ArgoRuntime.stopRefreshAction = { cancelRefresh = true }
        ArgoRuntime.testServersAction = { mode, cc, ids -> testServers(mode, cc, ids) }
        ArgoRuntime.stopTestAction = { cancelTest = true }
        ArgoRuntime.scanCleanIpsAction = { count, v6 -> scanCleanIps(count, v6) }
        ArgoRuntime.stopCleanScanAction = { cancelScan = true }
        ArgoRuntime.inspectCustomTextAction = { text -> inspectCustomText(text) }
        ArgoRuntime.importCustomTextAction = { text, kindFilter -> importCustomText(text, kindFilter) }
        ArgoRuntime.addSourceAction = { input -> addSource(input) }
        ArgoRuntime.toggleSourceAction = { id, on -> toggleSource(id, on) }
        ArgoRuntime.removeSourceAction = { id -> removeSource(id) }
        ArgoRuntime.removeDeadAction = { removeDeadServers() }
        ArgoRuntime.probeProfileAction = { argo -> probeSingleForPing(argo) }
        ArgoRuntime.probeBatchAction = { profiles, onEach -> probeBatchForPing(profiles, onEach) }
        ArgoRuntime.prepareXrayConfigAction = { profile, opts, fallback ->
            prepareXrayConfig(profile, opts, fallback)
        }
        ArgoRuntime.sendKeepaliveAction = { port -> sendSessionRequest("keepalive", port) }
        ArgoRuntime.sendDisconnectAction = { port -> sendSessionRequest("disconnect", port) }
    }

    private fun log(msg: String) {
        val stamp = synchronized(timeFmt) { timeFmt.format(Date()) }
        ArgoRuntime.appendEvent("[$stamp] $msg")
        LogBus.append("D/ARGO: $msg")
    }

    private fun activeProxyPort(): Int? {
        if (VpnManager.activeKind.value == null) return null
        return socksPortProvider()?.takeIf { it in 1..65535 }
    }

    fun inspectCustomText(raw: String): ArgoInspectedText {
        val out = ArrayList<ArgoInspectedItem>()
        var bad = 0
        for (block in ArgoBuiltInServers.extractBridgeRawBlocks(raw)) {
            val decoded = runCatching { ArgoProtocol.decodeBridgeBlock(block) }.getOrNull()
            if (decoded == null) {
                bad++
                continue
            }
            out += ArgoInspectedItem(
                host = decoded.host,
                port = decoded.port,
                kind = ArgoProfile.KIND_BRIDGE,
                protocol = decoded.protocol,
                sigOk = decoded.sigOk,
                note = if (decoded.sigOk) {
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "Argo signature is valid",
                        fa = "امضای آرگو درست است",
                        ar = "توقيع Argo صالح",
                        es = "La firma de Argo es válida",
                        ru = "Подпись Argo действительна",
                        zh = "Argo 签名有效",
                    )
                } else {
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "Invalid Argo signature — rejected",
                        fa = "امضای آرگو نادرست است — پذیرفته نمی‌شود",
                        ar = "توقيع Argo غير صالح — مرفوض",
                        es = "Firma de Argo no válida — rechazada",
                        ru = "Недействительная подпись Argo — отклонено",
                        zh = "Argo 签名无效 — 已拒绝",
                    )
                },
            )
        }
        val stripped = ArgoBuiltInServers.BRIDGE_BLOCK_STRIP_RE.replace(raw, "")
        for (host in ArgoBuiltInServers.extractFalconHosts(stripped, allowUrls = true)) {
            if (out.any { it.host.equals(host, ignoreCase = true) }) continue
            out += ArgoInspectedItem(
                host = host,
                port = 443,
                kind = ArgoProfile.KIND_FALCON,
                protocol = "A",
                sigOk = true,
                note = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Cloudflare-fronted Argo domain — test to check if alive",
                    fa = "دامنه‌ای روی کلادفلر جلوی سرور آرگو — با سنجش معلوم می‌شود زنده است یا نه",
                    ar = "نطاق خلف Cloudflare لخادم Argo — افحصه للتحقق من عمله",
                    es = "Dominio detrás de Cloudflare para Argo — pruébalo para verificar si responde",
                    ru = "Домен за Cloudflare перед Argo — проверьте для оценки доступности",
                    zh = "Cloudflare 前置的 Argo 域名 — 测试以确认是否可用",
                ),
            )
        }
        return ArgoInspectedText(items = out, invalidBlocks = bad)
    }

    suspend fun importCustomText(raw: String, kindFilter: String? = null): Result<ArgoImportOutcome> =
        withContext(Dispatchers.IO) {
            runCatching {
                val nowSec = System.currentTimeMillis() / 1000L
                val absorbed = absorbText(
                    text = raw,
                    sourceId = "user",
                    from = "manual",
                    seenSec = nowSec,
                    userAdded = true,
                    extractFalcons = true,
                    kindFilter = kindFilter,
                )
                if (absorbed.added.isNotEmpty()) {
                    repository.ensureBuiltInArgoServers()
                    repository.upsertArgoServers(absorbed.added)
                    ArgoRuntime.updateSettings { st ->
                        st.copy(removedIds = st.removedIds - absorbed.added.map { it.endpointId }.toSet())
                    }
                    log(
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = "Added: ${absorbed.bridges} bridges, ${absorbed.falcons} falcons",
                            fa = "افزوده شد: ${absorbed.bridges} پل و ${absorbed.falcons} فالکن",
                            ar = "تمت الإضافة: ${absorbed.bridges} جسور و ${absorbed.falcons} فالكون",
                            es = "Añadidos: ${absorbed.bridges} puentes y ${absorbed.falcons} falcons",
                            ru = "Добавлено: ${absorbed.bridges} мостов и ${absorbed.falcons} falcons",
                            zh = "已添加：${absorbed.bridges} 个网桥和 ${absorbed.falcons} 个 Falcon",
                        ),
                    )
                }
                ArgoImportOutcome(
                    bridges = absorbed.bridges,
                    falcons = absorbed.falcons,
                    invalidBlocks = absorbed.bad,
                    firstProfileId = absorbed.added.firstOrNull()?.profileId,
                )
            }
        }

    suspend fun addSource(rawInput: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = rawInput.trim()
            require(trimmed.isNotEmpty()) {
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Address or channel name is empty",
                    fa = "نشانی یا نام کانال خالی است",
                    ar = "العنوان أو اسم القناة فارغ",
                    es = "La dirección o el nombre del canal está vacío",
                    ru = "Адрес или имя канала пусты",
                    zh = "地址或频道名称为空",
                )
            }
            val source = parseUserSource(trimmed)
            val existing = ArgoRuntime.settings.value.customSources
            if (existing.none { it.id == source.id }) {
                ArgoRuntime.updateSettings { st ->
                    st.copy(customSources = st.customSources + source)
                }
            }
            refreshSources(onlyIds = listOf(source.id)).getOrThrow()
        }
    }

    private fun toggleSource(sourceId: String, enabled: Boolean) {
        ArgoRuntime.updateSettings { st ->
            val prev = st.sourceStates[sourceId] ?: ArgoSourceRuntimeState()
            st.copy(sourceStates = st.sourceStates + (sourceId to prev.copy(enabled = enabled)))
        }
    }

    private fun removeSource(sourceId: String) {
        ArgoRuntime.updateSettings { st ->
            st.copy(
                customSources = st.customSources.filterNot { it.id == sourceId },
                sourceStates = st.sourceStates - sourceId,
            )
        }
    }

    private suspend fun removeDeadServers(): Int = withContext(Dispatchers.IO) {
        val current = repository.profiles.value.filter { it.isArgo }
        val results = ArgoRuntime.settings.value.results
        val dead = current.filter { p ->
            val argo = p.argoSettings() ?: return@filter false
            val r = results[argo.endpointId]
            r != null && !r.ok && !r.frozen && r.fails >= 2
        }
        val deadEpIds = dead.mapNotNull { it.argoSettings()?.endpointId }.toSet()
        if (deadEpIds.isEmpty()) return@withContext 0
        ArgoRuntime.updateSettings { st ->
            st.copy(
                removedIds = st.removedIds + deadEpIds,
                results = st.results - deadEpIds,
            )
        }
        dead.forEach { repository.remove(it.id) }
        log(
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Removed ${dead.size} dead item(s).",
                fa = "${dead.size} مورد مرده حذف شد.",
                ar = "تمت إزالة ${dead.size} عناصر معطلة.",
                es = "Se eliminaron ${dead.size} elementos inactivos.",
                ru = "Удалено ${dead.size} неработающих элементов.",
                zh = "已移除 ${dead.size} 个失效项。",
            ),
        )
        dead.size
    }

    suspend fun refreshSources(onlyIds: List<String>? = null): Result<String> = withContext(Dispatchers.IO) {
        if (ArgoRuntime.job.value.running) {
            return@withContext Result.failure(
                IllegalStateException(
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "An operation is already running",
                        fa = "یک عملیات در حال اجراست",
                        ar = "هناك عملية قيد التشغيل بالفعل",
                        es = "Ya hay una operación en curso",
                        ru = "Операция уже выполняется",
                        zh = "已有操作正在运行",
                    ),
                ),
            )
        }
        cancelRefresh = false
        val proxyPort = activeProxyPort()
        val viaLabel = if (proxyPort != null) {
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Active tunnel (SOCKS :$proxyPort)",
                fa = "تونل فعال (SOCKS :$proxyPort)",
                ar = "نفق نشط (SOCKS :$proxyPort)",
                es = "Túnel activo (SOCKS :$proxyPort)",
                ru = "Активный туннель (SOCKS :$proxyPort)",
                zh = "活动隧道 (SOCKS :$proxyPort)",
            )
        } else {
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Direct (no tunnel)",
                fa = "مستقیم (بدون تونل)",
                ar = "مباشر (بدون نفق)",
                es = "Directo (sin túnel)",
                ru = "Напрямую (без туннеля)",
                zh = "直连（无隧道）",
            )
        }
        val sources = ArgoRuntime.effectiveSources()
            .filter { src -> src.enabled && (onlyIds == null || src.id in onlyIds) }
        if (sources.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException(
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "No active source selected",
                        fa = "منبع فعالی انتخاب نشده",
                        ar = "لم يتم تحديد مصدر نشط",
                        es = "No hay ninguna fuente activa seleccionada",
                        ru = "Нет выбранного активного источника",
                        zh = "未选择有效来源",
                    ),
                ),
            )
        }

        val collected = ArrayList<ArgoProfile>()
        val collectedOrigins = ArrayList<ArgoFalconOrigin>()
        val errors = ArrayList<String>()
        var newCount = 0

        ArgoRuntime.updateJob(
            ArgoJobProgress(
                running = true,
                kind = "update",
                done = 0,
                total = sources.size,
                via = viaLabel,
                label = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Fetching from ${sources.size} source(s)…",
                    fa = "دریافت از ${sources.size} منبع…",
                    ar = "جارٍ الجلب من ${sources.size} مصدر…",
                    es = "Obteniendo de ${sources.size} fuente(s)…",
                    ru = "Загрузка из ${sources.size} источников…",
                    zh = "正在从 ${sources.size} 个来源获取…",
                ),
            ),
        )
        log(
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Source refresh started ($viaLabel)",
                fa = "به‌روزرسانی منابع شروع شد ($viaLabel)",
                ar = "بدأ تحديث المصادر ($viaLabel)",
                es = "Actualización de fuentes iniciada ($viaLabel)",
                ru = "Обновление источников началось ($viaLabel)",
                zh = "来源刷新已开始 ($viaLabel)",
            ),
        )

        try {
            for ((idx, src) in sources.withIndex()) {
                if (cancelRefresh) break
                ArgoRuntime.updateJob(
                    ArgoRuntime.job.value.copy(
                        done = idx,
                        label = src.label,
                    ),
                )
                val now = System.currentTimeMillis()
                try {
                    var foundInSource = 0
                    when (src.type) {
                        "argo:config" -> {
                            var decoded: ArgoProtocol.DecodedSnowcfg? = null
                            for (u in src.value) {
                                val res = ArgoNetClient.fetchText(u, socksPort = proxyPort, readTimeoutMs = 15_000)
                                if (res.ok) {
                                    val candidate = runCatching { ArgoProtocol.decodeSnowcfg(res.body) }.getOrNull()
                                    if (candidate != null && candidate.sigOk) {
                                        decoded = candidate
                                        break
                                    }
                                }
                            }
                            if (decoded == null) {
                                error(
                                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                                        en = "None of the official directory endpoints responded",
                                        fa = "هیچ‌کدام از نشانی‌های فهرست رسمی جواب نداد",
                                        ar = "لم يستجب أي من عناوين القائمة الرسمية",
                                        es = "Ninguna de las direcciones de la lista oficial respondió",
                                        ru = "Ни один официальный адрес списка не ответил",
                                        zh = "所有官方目录地址均无响应",
                                    ),
                                )
                            }
                            val issuedSec = (decoded.issuedMs / 1000L).coerceAtLeast(0L)
                            val pub = ArgoProtocol.publicServersOf(decoded.params).map { ps ->
                                ArgoProfile(
                                    host = ps.host,
                                    port = ps.port,
                                    kind = ArgoProfile.KIND_PUBLIC,
                                    protocol = "A",
                                    src = src.id,
                                    from = "snowcfg-${decoded.serial}",
                                    seen = issuedSec,
                                    profileScope = ps.profileScope,
                                ).normalized()
                            }
                            collected += pub
                            foundInSource = pub.size
                        }

                        "argo:falcon" -> {
                            var origins: List<ArgoFalconOrigin>? = null
                            for (u in src.value) {
                                val res = ArgoNetClient.fetchText(u, socksPort = proxyPort, readTimeoutMs = 15_000)
                                if (res.ok) {
                                    val parsed = runCatching { ArgoProtocol.decodeFalconServers(res.body) }.getOrNull()
                                    if (!parsed.isNullOrEmpty()) {
                                        origins = parsed
                                        break
                                    }
                                }
                            }
                            if (origins.isNullOrEmpty()) {
                                error(
                                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                                        en = "Could not fetch Falcon server list",
                                        fa = "فهرست سرورهای فالکن گرفته نشد",
                                        ar = "تعذّر جلب قائمة خوادم Falcon",
                                        es = "No se pudo obtener la lista de servidores Falcon",
                                        ru = "Не удалось получить список серверов Falcon",
                                        zh = "无法获取 Falcon 服务器列表",
                                    ),
                                )
                            }
                            collectedOrigins += origins
                            foundInSource = origins.size
                        }

                        "telegram" -> {
                            val ch = src.value.firstOrNull().orEmpty().trim()
                            val parsed = harvestTelegramChannel(ch, proxyPort)
                            collected += parsed
                            foundInSource = parsed.size
                        }

                        else -> {
                            val u = src.value.firstOrNull().orEmpty()
                            val parsed = harvestGenericUrl(src.id, u, proxyPort)
                            collected += parsed
                            foundInSource = parsed.size
                        }
                    }
                    ArgoRuntime.updateSettings { st ->
                        val prev = st.sourceStates[src.id] ?: ArgoSourceRuntimeState(enabled = true)
                        st.copy(
                            sourceStates = st.sourceStates + (
                                src.id to prev.copy(
                                    lastAt = now,
                                    lastFound = foundInSource,
                                    lastTotal = foundInSource,
                                    lastError = "",
                                )
                                ),
                        )
                    }
                } catch (t: Throwable) {
                    val err = t.message.orEmpty().ifBlank {
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime("Failed", "ناموفق", "فشل", "Fallido", "Ошибка", "失败")
                    }
                    errors += "${src.label}: $err"
                    ArgoRuntime.updateSettings { st ->
                        val prev = st.sourceStates[src.id] ?: ArgoSourceRuntimeState(enabled = true)
                        st.copy(
                            sourceStates = st.sourceStates + (
                                src.id to prev.copy(lastAt = now, lastError = err)
                                ),
                        )
                    }
                }
            }

            if (collectedOrigins.isNotEmpty()) {
                ArgoRuntime.updateSettings { st -> st.copy(falconOrigins = collectedOrigins) }
            }

            if (collected.isNotEmpty()) {
                repository.ensureBuiltInArgoServers()
                val existingEps = repository.profiles.value
                    .mapNotNull { it.argoSettings()?.endpointId }
                    .toSet()
                val filtered = collected.filter { it.endpointId !in ArgoRuntime.settings.value.removedIds }
                newCount = filtered.count { it.endpointId !in existingEps }
                repository.upsertArgoServers(filtered)
            }

            val summaryMsg = buildString {
                append(
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "$newCount new item(s)",
                        fa = "$newCount مورد تازه",
                        ar = "$newCount عنصر جديد",
                        es = "$newCount elemento(s) nuevo(s)",
                        ru = "$newCount новых элементов",
                        zh = "新增 $newCount 项",
                    ),
                )
                if (collectedOrigins.isNotEmpty()) {
                    append(
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = " · ${collectedOrigins.size} Falcon origins",
                            fa = " · ${collectedOrigins.size} سرور فالکن",
                            ar = " · ${collectedOrigins.size} خادم Falcon",
                            es = " · ${collectedOrigins.size} servidores Falcon",
                            ru = " · ${collectedOrigins.size} серверов Falcon",
                            zh = " · ${collectedOrigins.size} 个 Falcon 服务器",
                        ),
                    )
                }
                if (errors.isNotEmpty()) {
                    append(
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = " — ${errors.size} source(s) failed",
                            fa = " — ${errors.size} منبع جواب نداد",
                            ar = " — ${errors.size} مصادر لم تستجب",
                            es = " — ${errors.size} fuente(s) no respondieron",
                            ru = " — ${errors.size} источников не ответили",
                            zh = " — ${errors.size} 个来源无响应",
                        ),
                    )
                }
            }
            log(
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Refresh complete: $summaryMsg",
                    fa = "پایان به‌روزرسانی: $summaryMsg",
                    ar = "اكتمل التحديث: $summaryMsg",
                    es = "Actualización completada: $summaryMsg",
                    ru = "Обновление завершено: $summaryMsg",
                    zh = "刷新完成：$summaryMsg",
                ),
            )
            ArgoRuntime.updateJob(
                ArgoJobProgress(
                    running = false,
                    kind = "update",
                    done = sources.size,
                    total = sources.size,
                    found = newCount,
                    via = viaLabel,
                    errors = errors,
                    endedAt = System.currentTimeMillis(),
                ),
            )
            Result.success(summaryMsg)
        } finally {
            if (ArgoRuntime.job.value.running) {
                ArgoRuntime.updateJob(ArgoRuntime.job.value.copy(running = false, endedAt = System.currentTimeMillis()))
            }
        }
    }

    private fun harvestTelegramChannel(channel: String, proxyPort: Int?): List<ArgoProfile> {
        val clean = channel.removePrefix("@").trim()
        require(clean.isNotEmpty()) {
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Invalid channel name",
                fa = "نام کانال نامعتبر",
                ar = "اسم القناة غير صالح",
                es = "Nombre de canal no válido",
                ru = "Недопустимое имя канала",
                zh = "频道名称无效",
            )
        }
        val url = "https://t.me/s/$clean"
        var page = fetchTelegramWithRetry(url, proxyPort)
        if (!page.ok) {
            if (proxyPort == null) {
                error(
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "Telegram is blocked on this network — connect another engine (or Argo) first, then tap Refresh",
                        fa = "تلگرام روی این اینترنت فیلتر است — اول یکی از موتورها (یا خود آرگو) را وصل کنید و دوباره «به‌روزرسانی» را بزنید",
                        ar = "تيليجرام محجوب على هذه الشبكة — اتصل بأحد المحركات (أو Argo نفسه) ثم أعد التحديث",
                        es = "Telegram está bloqueado en esta red — conecta otro motor (o Argo) primero y vuelve a actualizar",
                        ru = "Telegram заблокирован в этой сети — сначала подключите любой движок (или Argo) и обновите снова",
                        zh = "此网络封锁了 Telegram — 请先连接一个引擎（或 Argo 本身），然后再次刷新",
                    ),
                )
            }
            error(
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Telegram did not respond (HTTP ${page.code})",
                    fa = "تلگرام جواب نداد (کد ${page.code})",
                    ar = "تيليجرام لم يستجب (رمز ${page.code})",
                    es = "Telegram no respondió (código ${page.code})",
                    ru = "Telegram не ответил (код ${page.code})",
                    zh = "Telegram 无响应（状态码 ${page.code}）",
                ),
            )
        }
        val out = LinkedHashMap<String, ArgoProfile>()
        val nowSec = System.currentTimeMillis() / 1000L
        var html = page.body
        repeat(2) { pageIdx ->
            val msgs = TG_MSG_TEXT_RE.findAll(html).toList()
            for (m in msgs) {
                val decoded = decodeHtml(m.groupValues[1])
                val hasFalconWord = decoded.contains("فالکن", ignoreCase = true) ||
                    decoded.contains("falcon", ignoreCase = true)
                val absorbed = absorbText(
                    text = decoded,
                    sourceId = "tg:$clean",
                    from = clean,
                    seenSec = nowSec - (pageIdx * 3600L),
                    userAdded = false,
                    extractFalcons = hasFalconWord || ArgoBuiltInServers.isArgoBridgeText(decoded).not(),
                )
                for (item in absorbed.added) out[item.endpointId] = item
            }
            if (pageIdx == 0) {
                val before = TG_BEFORE_RE.find(html)?.groupValues?.getOrNull(1)
                if (before != null) {
                    val prevPage = fetchTelegramWithRetry("https://t.me/s/$clean?before=$before", proxyPort)
                    if (prevPage.ok && prevPage.body.isNotEmpty()) {
                        html = prevPage.body
                    } else {
                        return out.values.toList()
                    }
                } else {
                    return out.values.toList()
                }
            }
        }
        return out.values.toList()
    }

    private fun fetchTelegramWithRetry(url: String, proxyPort: Int?): ArgoNetClient.FetchResult {
        var first = ArgoNetClient.fetchText(url, socksPort = proxyPort, readTimeoutMs = 15_000)
        if (!first.ok && proxyPort != null) {
            first = ArgoNetClient.fetchText(url, socksPort = proxyPort, readTimeoutMs = 18_000)
        }
        return first
    }

    private fun harvestGenericUrl(sourceId: String, rawUrl: String, proxyPort: Int?): List<ArgoProfile> {
        val nowSec = System.currentTimeMillis() / 1000L
        val out = LinkedHashMap<String, ArgoProfile>()

        GITHUB_ISSUES_RE.find(rawUrl)?.let { m ->
            val owner = m.groupValues[1]
            val repo = m.groupValues[2]
            val issuesUrl = "https://api.github.com/repos/$owner/$repo/issues?state=all&per_page=100&page=1"
            val commentsUrl = "https://api.github.com/repos/$owner/$repo/issues/comments?per_page=100&page=1"
            for (apiUrl in listOf(issuesUrl, commentsUrl)) {
                val res = ArgoNetClient.fetchText(apiUrl, socksPort = proxyPort, readTimeoutMs = 18_000)
                if (res.ok && res.body.trimStart().startsWith("[")) {
                    val arr = runCatching { json.parseToJsonElement(res.body).jsonArray }.getOrNull()
                    arr?.forEach { el ->
                        val obj = el.jsonObject
                        val body = (obj["body"] as? JsonPrimitive)?.content.orEmpty()
                        if (body.isNotEmpty()) {
                            absorbText(body, sourceId, "$owner/$repo", nowSec, userAdded = false, extractFalcons = true)
                                .added.forEach { out[it.endpointId] = it }
                        }
                    }
                }
            }
            if (out.isEmpty()) {
                val res = ArgoNetClient.fetchText(issuesUrl, socksPort = proxyPort)
                if (!res.ok) {
                    error(
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = "GitHub repository unreadable (HTTP ${res.code})",
                            fa = "مخزن گیت‌هاب خوانده نشد (کد ${res.code})",
                            ar = "تعذّرت قراءة مستودع GitHub (رمز ${res.code})",
                            es = "No se pudo leer el repositorio de GitHub (código ${res.code})",
                            ru = "Не удалось прочитать репозиторий GitHub (код ${res.code})",
                            zh = "无法读取 GitHub 仓库（状态码 ${res.code}）",
                        ),
                    )
                }
            }
            return out.values.toList()
        }

        GITHUB_REPO_RE.find(rawUrl)?.let { m ->
            val owner = m.groupValues[1]
            val repo = m.groupValues[2]
            val contentsUrl = "https://api.github.com/repos/$owner/$repo/contents"
            val res = ArgoNetClient.fetchText(contentsUrl, socksPort = proxyPort, readTimeoutMs = 15_000)
            if (!res.ok) {
                error(
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "GitHub repository unreadable (HTTP ${res.code})",
                        fa = "مخزن گیت‌هاب خوانده نشد (کد ${res.code})",
                        ar = "تعذّرت قراءة مستودع GitHub (رمز ${res.code})",
                        es = "No se pudo leer el repositorio de GitHub (código ${res.code})",
                        ru = "Не удалось прочитать репозиторий GitHub (код ${res.code})",
                        zh = "无法读取 GitHub 仓库（状态码 ${res.code}）",
                    ),
                )
            }
            val files = runCatching { json.parseToJsonElement(res.body).jsonArray }.getOrNull() ?: JsonArray(emptyList())
            for (f in files) {
                val obj = f.jsonObject
                if ((obj["type"] as? JsonPrimitive)?.content != "file") continue
                val name = (obj["name"] as? JsonPrimitive)?.content.orEmpty()
                if (BINARY_EXT_RE.containsMatchIn(name)) continue
                val size = (obj["size"] as? JsonPrimitive)?.intOrNull ?: 0
                if (size > 512 * 1024) continue
                val dl = (obj["download_url"] as? JsonPrimitive)?.content.orEmpty()
                if (dl.isNotEmpty()) {
                    val textRes = ArgoNetClient.fetchText(dl, socksPort = proxyPort, readTimeoutMs = 15_000)
                    if (textRes.ok) {
                        absorbText(textRes.body, sourceId, name, nowSec, userAdded = false, extractFalcons = true)
                            .added.forEach { out[it.endpointId] = it }
                    }
                }
            }
            return out.values.toList()
        }

        val normalizedUrl = GITHUB_BLOB_RE.find(rawUrl)?.let { m ->
            "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]}"
        } ?: rawUrl
        val res = ArgoNetClient.fetchText(normalizedUrl, socksPort = proxyPort, readTimeoutMs = 15_000)
        if (!res.ok) {
            error(
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "URL did not respond (HTTP ${res.code})",
                    fa = "نشانی جواب نداد (کد ${res.code})",
                    ar = "العنوان لم يستجب (رمز ${res.code})",
                    es = "La URL no respondió (código ${res.code})",
                    ru = "URL не ответил (код ${res.code})",
                    zh = "链接无响应（状态码 ${res.code}）",
                ),
            )
        }
        absorbText(res.body, sourceId, normalizedUrl, nowSec, userAdded = false, extractFalcons = true)
            .added.forEach { out[it.endpointId] = it }
        return out.values.toList()
    }

    private data class AbsorbedBatch(
        val added: List<ArgoProfile>,
        val bridges: Int,
        val falcons: Int,
        val bad: Int,
    )

    private fun absorbText(
        text: String,
        sourceId: String,
        from: String,
        seenSec: Long,
        userAdded: Boolean,
        extractFalcons: Boolean,
        kindFilter: String? = null,
    ): AbsorbedBatch {
        val out = LinkedHashMap<String, ArgoProfile>()
        var bridgeCount = 0
        var falconCount = 0
        var bad = 0
        if (kindFilter == null || kindFilter == ArgoProfile.KIND_BRIDGE) {
            for (block in ArgoBuiltInServers.extractBridgeRawBlocks(text)) {
                val b = runCatching { ArgoProtocol.decodeBridgeBlock(block) }.getOrNull()
                if (b == null || !b.sigOk) {
                    bad++
                    continue
                }
                val item = ArgoProfile(
                    host = b.host,
                    port = b.port,
                    kind = ArgoProfile.KIND_BRIDGE,
                    protocol = b.protocol,
                    src = sourceId,
                    from = from,
                    seen = seenSec,
                    userAdded = userAdded,
                    headers = b.headers,
                ).normalized()
                if (out.put(item.endpointId, item) == null) bridgeCount++
            }
        }
        if (extractFalcons && (kindFilter == null || kindFilter == ArgoProfile.KIND_FALCON)) {
            val stripped = ArgoBuiltInServers.BRIDGE_BLOCK_STRIP_RE.replace(text, "")
            for (host in ArgoBuiltInServers.extractFalconHosts(stripped, allowUrls = userAdded)) {
                val item = ArgoProfile(
                    host = host,
                    port = 443,
                    kind = ArgoProfile.KIND_FALCON,
                    protocol = "A",
                    src = sourceId,
                    from = from,
                    seen = seenSec,
                    userAdded = userAdded,
                ).normalized()
                if (out.put(item.endpointId, item) == null) falconCount++
            }
        }
        return AbsorbedBatch(out.values.toList(), bridgeCount, falconCount, bad)
    }

    suspend fun testServers(
        mode: String,
        countryFilter: String? = null,
        ids: List<String>? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (ArgoRuntime.cleanScan.value.running) {
            return@withContext Result.failure(
                IllegalStateException(
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "Wait for clean IP scan to finish first",
                        fa = "اول اسکن آی‌پی تمیز تمام شود",
                        ar = "انتظر انتهاء فحص IP النظيف أولاً",
                        es = "Espera primero a que termine el escaneo de IP limpias",
                        ru = "Сначала дождитесь завершения сканирования чистых IP",
                        zh = "请先等待干净 IP 扫描完成",
                    ),
                ),
            )
        }
        if (ArgoRuntime.job.value.running) {
            return@withContext Result.failure(
                IllegalStateException(
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "A test is already running",
                        fa = "یک سنجش در حال اجراست",
                        ar = "هناك فحص قيد التشغيل بالفعل",
                        es = "Ya hay una prueba en ejecución",
                        ru = "Проверка уже выполняется",
                        zh = "已有测试正在运行",
                    ),
                ),
            )
        }
        cancelTest = false

        val allArgo = repository.profiles.value.mapNotNull { vp -> vp.argoSettings()?.let { vp to it } }
        val resultsSnapshot = ArgoRuntime.settings.value.results
        val cleanIp = ArgoRuntime.settings.value.effectiveCleanIp()

        val sortedCandidates = allArgo.sortedWith(
            compareByDescending<Pair<dev.valid7996.narcicgeteway.domain.config.VpnProfile, ArgoProfile>> { it.second.userAdded }
                .thenByDescending { it.second.seen }
                .thenByDescending { it.second.v0 > 0L }
                .thenByDescending { it.second.kind != ArgoProfile.KIND_PUBLIC },
        )

        val targets = sortedCandidates.filter { (vp, ep) ->
            when {
                !ids.isNullOrEmpty() -> vp.id in ids || ep.endpointId in ids
                mode == "untested" -> resultsSnapshot[ep.endpointId] == null
                mode == "verified" -> ep.v0 > 0L
                mode == "cut" -> resultsSnapshot[ep.endpointId]?.frozen == true
                mode == "country" && !countryFilter.isNullOrBlank() -> {
                    val resCc = resultsSnapshot[ep.endpointId]?.cc?.takeIf { it.isNotBlank() }
                        ?: ep.cc0.takeIf { it.isNotBlank() }
                    resCc.equals(countryFilter, ignoreCase = true)
                }
                else -> true
            }
        }
        if (targets.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException(
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "Nothing to test",
                        fa = "موردی برای سنجش نیست",
                        ar = "لا يوجد ما يمكن فحصه",
                        es = "No hay elementos para probar",
                        ru = "Нет элементов для проверки",
                        zh = "没有可测试的项目",
                    ),
                ),
            )
        }

        val doneCount = AtomicInteger(0)
        val aliveCount = AtomicInteger(0)
        val frozenCount = AtomicInteger(0)

        ArgoRuntime.updateJob(
            ArgoJobProgress(
                running = true,
                kind = "test",
                what = mode,
                cc = countryFilter.orEmpty(),
                done = 0,
                total = targets.size,
                label = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Authenticating & testing data transfer (256 KB)…",
                    fa = "احراز هویت و آزمون عبور داده (۲۵۶ کیلوبایت)…",
                    ar = "المصادقة واختبار نقل البيانات (256 كيلوبايت)…",
                    es = "Autenticando y probando transferencia de datos (256 KB)…",
                    ru = "Авторизация и проверка передачи данных (256 КБ)…",
                    zh = "正在认证并测试数据传输（256 KB）…",
                ),
            ),
        )
        log(
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Testing ${targets.size} Argo servers" + if (cleanIp.isNotEmpty()) " with clean IP $cleanIp" else "",
                fa = "سنجش ${targets.size} سرور آرگو شروع شد" + if (cleanIp.isNotEmpty()) " با آی‌پی تمیز $cleanIp" else "",
                ar = "بدأ فحص ${targets.size} من خوادم Argo" + if (cleanIp.isNotEmpty()) " عبر IP النظيف $cleanIp" else "",
                es = "Iniciando prueba de ${targets.size} servidores Argo" + if (cleanIp.isNotEmpty()) " con IP limpia $cleanIp" else "",
                ru = "Запуск проверки ${targets.size} серверов Argo" + if (cleanIp.isNotEmpty()) " через чистый IP $cleanIp" else "",
                zh = "开始测试 ${targets.size} 台 Argo 服务器" + if (cleanIp.isNotEmpty()) "（使用干净 IP $cleanIp）" else "",
            ),
        )

        try {
            val authGate = Semaphore(6)
            val ready = java.util.Collections.synchronizedList(ArrayList<Pair<ArgoProfile, ArgoNetClient.AuthResult>>())
            val immediateResults = java.util.Collections.synchronizedList(ArrayList<ArgoProbeResult>())

            coroutineScope {
                targets.map { (_, ep) ->
                    async {
                        if (cancelTest) return@async
                        authGate.withPermit {
                            if (cancelTest) return@withPermit
                            val auth = ArgoNetClient.authenticate(
                                host = ep.host,
                                port = ep.port,
                                protocol = ArgoRuntime.resolveProtocol(ep),
                                connectIp = cleanIp,
                                timeoutMs = 8_000,
                            )
                            if (auth.ok && auth.session != null) {
                                ready += (ep to auth)
                            } else {
                                val prevFails = ArgoRuntime.settings.value.results[ep.endpointId]?.fails ?: 0
                                immediateResults += ArgoProbeResult(
                                    id = ep.endpointId,
                                    ok = false,
                                    frozen = false,
                                    ms = -1L,
                                    error = auth.error,
                                    fails = prevFails + 1,
                                    at = System.currentTimeMillis(),
                                )
                                val done = doneCount.incrementAndGet()
                                ArgoRuntime.updateJob(
                                    ArgoRuntime.job.value.copy(
                                        done = done,
                                        alive = aliveCount.get(),
                                        frozen = frozenCount.get(),
                                    ),
                                )
                            }
                        }
                    }
                }.awaitAll()
            }

            if (immediateResults.isNotEmpty()) {
                persistProbeBatch(immediateResults)
            }

            // Stage 2: measure real exit & 256 KB HTTPS download in batches of 4 via CoreProbe.startSocksCore
            for (batch in ready.chunked(4)) {
                if (cancelTest) break
                val batchResults = verifyExitAndCarryBatch(batch, cleanIp)
                for (r in batchResults) {
                    if (r.ok) aliveCount.incrementAndGet() else if (r.frozen) frozenCount.incrementAndGet()
                    doneCount.incrementAndGet()
                }
                persistProbeBatch(batchResults)
                ArgoRuntime.updateJob(
                    ArgoRuntime.job.value.copy(
                        done = doneCount.get(),
                        alive = aliveCount.get(),
                        frozen = frozenCount.get(),
                    ),
                )
            }

            val summaryText = buildString {
                append(
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "${doneCount.get()} tested — ${aliveCount.get()} healthy",
                        fa = "${doneCount.get()} سنجیده شد — ${aliveCount.get()} سالم",
                        ar = "تم فحص ${doneCount.get()} — ${aliveCount.get()} صالح",
                        es = "${doneCount.get()} probados — ${aliveCount.get()} saludables",
                        ru = "Проверено ${doneCount.get()} — рабочих ${aliveCount.get()}",
                        zh = "已测试 ${doneCount.get()} 台 — ${aliveCount.get()} 台可用",
                    ),
                )
                if (frozenCount.get() > 0) {
                    append(
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = " (${frozenCount.get()} stalled mid-download)",
                            fa = " (${frozenCount.get()} وسط دانلود قطع شد)",
                            ar = " (${frozenCount.get()} انقطع أثناء التنزيل)",
                            es = " (${frozenCount.get()} se cortó durante la descarga)",
                            ru = " (${frozenCount.get()} оборвалось при загрузке)",
                            zh = "（${frozenCount.get()} 台下载中途中断）",
                        ),
                    )
                }
            }
            log(
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Test finished: $summaryText",
                    fa = "سنجش تمام شد: $summaryText",
                    ar = "انتهى الفحص: $summaryText",
                    es = "Prueba finalizada: $summaryText",
                    ru = "Проверка завершена: $summaryText",
                    zh = "测试完成：$summaryText",
                ),
            )
            ArgoRuntime.updateJob(
                ArgoJobProgress(
                    running = false,
                    kind = "test",
                    what = mode,
                    cc = countryFilter.orEmpty(),
                    done = doneCount.get(),
                    total = targets.size,
                    alive = aliveCount.get(),
                    frozen = frozenCount.get(),
                    endedAt = System.currentTimeMillis(),
                ),
            )
            Result.success(summaryText)
        } finally {
            if (ArgoRuntime.job.value.running) {
                ArgoRuntime.updateJob(ArgoRuntime.job.value.copy(running = false, endedAt = System.currentTimeMillis()))
            }
        }
    }

    private suspend fun verifyExitAndCarryBatch(
        batch: List<Pair<ArgoProfile, ArgoNetClient.AuthResult>>,
        connectIp: String,
    ): List<ArgoProbeResult> {
        val now = System.currentTimeMillis()
        val starter = CoreProbe.startSocksCore
        if (starter == null) {
            return batch.map { (ep, auth) ->
                val session = auth.session ?: return@map ArgoProbeResult(id = ep.endpointId, ok = false, at = now)
                val cfg = ArgoRuntime.buildXrayConfigJson(ep, session, connectIp = connectIp, forSpeedtest = true)
                val ms = CoreProbe.measureOutboundDelay(cfg, ArgoNetClient.TRACE_URL)
                if (ms > 0L) {
                    ArgoProbeResult(
                        id = ep.endpointId,
                        ok = true,
                        ms = auth.ms,
                        cc = ep.cc0,
                        at = now,
                    )
                } else {
                    ArgoProbeResult(
                        id = ep.endpointId,
                        ok = false,
                        frozen = true,
                        error = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = "Responded but stalled mid-download — try Clean IP",
                            fa = "جواب داد ولی وسط دانلود قطع شد — «آی‌پی تمیز» را امتحان کنید",
                            ar = "استجاب لكن انقطع أثناء التنزيل — جرّب «IP النظيف»",
                            es = "Respondió pero se cortó al descargar — prueba «IP limpia»",
                            ru = "Ответил, но оборвался при загрузке — попробуйте Чистый IP",
                            zh = "有响应但下载中途断开 — 请尝试「干净 IP」",
                        ),
                        at = now,
                    )
                }
            }
        }

        val ports = batch.map { freePort() }
        val batchJson = buildBatchXrayJson(batch, ports, connectIp)
        var stop: (() -> Unit)? = null
        return try {
            stop = starter(batchJson, ports.first())
            if (stop == null) {
                return batch.map { (ep, _) ->
                    ArgoProbeResult(
                        id = ep.endpointId,
                        ok = false,
                        frozen = true,
                        error = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = "Authenticated, but test core failed to start",
                            fa = "احراز هویت شد ولی هسته آزمایشی بالا نیامد",
                            ar = "تمت المصادقة لكن تعذّر تشغيل نواة الاختبار",
                            es = "Autenticado, pero el núcleo de prueba no inició",
                            ru = "Авторизация прошла, но тестовое ядро не запустилось",
                            zh = "认证成功，但测试内核未能启动",
                        ),
                        at = now,
                    )
                }
            }
            coroutineScope {
                batch.mapIndexed { idx, (ep, auth) ->
                    async(Dispatchers.IO) {
                        val port = ports[idx]
                        val session = auth.session!!
                        val trace = ArgoNetClient.traceViaSocks(port, timeoutMs = 12_000)
                        val carry = ArgoNetClient.carryViaSocks(port, timeoutMs = 20_000)
                        runCatching {
                            ArgoNetClient.sessionRequest("disconnect", ep.host, ep.port, session, socksPort = port, timeoutMs = 4_000)
                        }
                        if (carry.carried) {
                            ArgoProbeResult(
                                id = ep.endpointId,
                                ok = true,
                                frozen = false,
                                ms = auth.ms,
                                cc = trace.loc.ifBlank { ep.cc0 },
                                exitIp = trace.ip,
                                fails = 0,
                                at = System.currentTimeMillis(),
                            )
                        } else if (trace.ok) {
                            ArgoProbeResult(
                                id = ep.endpointId,
                                ok = false,
                                frozen = true,
                                cc = trace.loc,
                                exitIp = trace.ip,
                                error = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                                    en = "Responded but stalled mid-download — try Clean IP",
                                    fa = "جواب داد ولی وسط دانلود قطع شد — «آی‌پی تمیز» را امتحان کنید",
                                    ar = "استجاب لكن انقطع أثناء التنزيل — جرّب «IP النظيف»",
                                    es = "Respondió pero se cortó al descargar — prueba «IP limpia»",
                                    ru = "Ответил, но оборвался при загрузке — попробуйте Чистый IP",
                                    zh = "有响应但下载中途断开 — 请尝试「干净 IP」",
                                ),
                                at = System.currentTimeMillis(),
                            )
                        } else {
                            ArgoProbeResult(
                                id = ep.endpointId,
                                ok = false,
                                frozen = true,
                                error = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                                    en = "Authenticated, but no data carried through",
                                    fa = "احراز هویت شد ولی داده‌ای از داخلش رد نشد",
                                    ar = "تمت المصادقة لكن لم يمر أي اتصال بيانات عبره",
                                    es = "Autenticado, pero no pasó tráfico a través",
                                    ru = "Авторизация прошла, но трафик не прошёл",
                                    zh = "认证成功，但无法传输数据",
                                ),
                                at = System.currentTimeMillis(),
                            )
                        }
                    }
                }.awaitAll()
            }
        } finally {
            runCatching { stop?.invoke() }
        }
    }

    private suspend fun persistProbeBatch(batch: List<ArgoProbeResult>) {
        if (batch.isEmpty()) return
        ArgoRuntime.updateSettings { st ->
            val nextResults = st.results.toMutableMap()
            batch.forEach { nextResults[it.id] = it }
            st.copy(results = nextResults)
        }
        val currentMap = ArgoRuntime.settings.value.results
        val updatedVps = repository.profiles.value.mapNotNull { vp ->
            val argo = vp.argoSettings() ?: return@mapNotNull null
            val probe = currentMap[argo.endpointId] ?: return@mapNotNull null
            ArgoBuiltInServers.toVpnProfile(argo, probe, existing = vp)
        }
        if (updatedVps.isNotEmpty()) {
            repository.updateArgoProbeStates(updatedVps)
        }
    }

    suspend fun probeSingleForPing(argo: ArgoProfile): Long = withContext(Dispatchers.IO) {
        val cleanIp = ArgoRuntime.settings.value.effectiveCleanIp()
        val auth = ArgoNetClient.authenticate(
            host = argo.host,
            port = argo.port,
            protocol = ArgoRuntime.resolveProtocol(argo),
            connectIp = cleanIp,
            timeoutMs = 8_000,
        )
        if (!auth.ok || auth.session == null) {
            val prevFails = ArgoRuntime.settings.value.results[argo.endpointId]?.fails ?: 0
            persistProbeBatch(
                listOf(
                    ArgoProbeResult(
                        id = argo.endpointId,
                        ok = false,
                        error = auth.error,
                        fails = prevFails + 1,
                        at = System.currentTimeMillis(),
                    ),
                ),
            )
            return@withContext -1L
        }
        val batchRes = verifyExitAndCarryBatch(listOf(argo to auth), cleanIp)
        persistProbeBatch(batchRes)
        val first = batchRes.firstOrNull()
        if (first != null && first.ok) first.ms.coerceAtLeast(1L) else -1L
    }

    suspend fun probeBatchForPing(
        profiles: List<ArgoProfile>,
        onEach: suspend (endpointId: String, ms: Long, cc: String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        if (profiles.isEmpty()) return@withContext
        val cleanIp = ArgoRuntime.settings.value.effectiveCleanIp()
        val authGate = Semaphore(6)
        val ready = java.util.Collections.synchronizedList(ArrayList<Pair<ArgoProfile, ArgoNetClient.AuthResult>>())
        val failedBatch = java.util.Collections.synchronizedList(ArrayList<ArgoProbeResult>())
        val prevResults = ArgoRuntime.settings.value.results

        coroutineScope {
            profiles.map { ep ->
                async {
                    val auth = authGate.withPermit {
                        ArgoNetClient.authenticate(
                            host = ep.host,
                            port = ep.port,
                            protocol = ArgoRuntime.resolveProtocol(ep),
                            connectIp = cleanIp,
                            timeoutMs = 8_000,
                        )
                    }
                    if (auth.ok && auth.session != null) {
                        ready += (ep to auth)
                    } else {
                        val prevFails = prevResults[ep.endpointId]?.fails ?: 0
                        failedBatch += ArgoProbeResult(
                            id = ep.endpointId,
                            ok = false,
                            frozen = false,
                            ms = -1L,
                            error = auth.error,
                            fails = prevFails + 1,
                            at = System.currentTimeMillis(),
                        )
                        onEach(ep.endpointId, -1L, ep.cc0)
                    }
                }
            }.awaitAll()
        }

        if (failedBatch.isNotEmpty()) {
            persistProbeBatch(failedBatch)
        }

        for (chunk in ready.chunked(4)) {
            val batchResults = verifyExitAndCarryBatch(chunk, cleanIp)
            persistProbeBatch(batchResults)
            for (r in batchResults) {
                onEach(r.id, if (r.ok && r.ms > 0L) r.ms.coerceAtLeast(1L) else -1L, r.cc)
            }
        }
    }

    suspend fun scanCleanIps(count: Int = 80, includeIpv6: Boolean = true): Result<String> =
        withContext(Dispatchers.IO) {
            if (ArgoRuntime.cleanScan.value.running) {
                return@withContext Result.failure(
                    IllegalStateException(
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = "Clean IP scan is already running",
                            fa = "اسکن آی‌پی تمیز در حال اجراست",
                            ar = "فحص IP النظيف قيد التشغيل بالفعل",
                            es = "El escaneo de IP limpias ya está en curso",
                            ru = "Сканирование чистых IP уже выполняется",
                            zh = "干净 IP 扫描已在运行",
                        ),
                    ),
                )
            }
            if (ArgoRuntime.job.value.running) {
                return@withContext Result.failure(
                    IllegalStateException(
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = "Wait for list test to finish first",
                            fa = "اول سنجش فهرست تمام شود",
                            ar = "انتظر انتهاء فحص القائمة أولاً",
                            es = "Espera primero a que termine la prueba de la lista",
                            ru = "Сначала дождитесь завершения проверки списка",
                            zh = "请先等待列表测试完成",
                        ),
                    ),
                )
            }
            cancelScan = false
            val refs = selectReferenceHosts(3)
            if (refs.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException(
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = "No Argo server available to scan — tap Refresh first",
                            fa = "هیچ سرور آرگویی برای اسکن نیست — اول «به‌روزرسانی» را بزنید",
                            ar = "لا يوجد خادم Argo للفحص — اضغط تحديث أولاً",
                            es = "No hay servidores Argo para escanear — pulsa Actualizar primero",
                            ru = "Нет серверов Argo для сканирования — сначала нажмите Обновить",
                            zh = "没有可用于扫描的 Argo 服务器 — 请先点击刷新",
                        ),
                    ),
                )
            }
            val v6Available = includeIpv6 && hasGlobalV6()
            val v4List = sampleV4(count.coerceIn(20, 200))
            val v6List = if (v6Available) sampleV6((count / 2).coerceIn(12, 80)) else emptyList()
            val candidates = (v4List + v6List).distinct()
            val primaryRef = refs.first()

            ArgoRuntime.updateCleanScan(
                ArgoCleanScanProgress(
                    running = true,
                    phase = "tls",
                    done = 0,
                    total = candidates.size,
                    refHost = primaryRef.host,
                ),
            )
            log(
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Scanning ${candidates.size} Cloudflare IPs with ${primaryRef.host}",
                    fa = "اسکن ${candidates.size} آی‌پی کلادفلر با ${primaryRef.host} شروع شد",
                    ar = "بدأ فحص ${candidates.size} عنوان Cloudflare باستخدام ${primaryRef.host}",
                    es = "Escaneando ${candidates.size} IPs de Cloudflare con ${primaryRef.host}",
                    ru = "Сканирование ${candidates.size} IP Cloudflare через ${primaryRef.host}",
                    zh = "正使用 ${primaryRef.host} 扫描 ${candidates.size} 个 Cloudflare IP",
                ),
            )

            try {
                // Stage 1: direct TLS SNI handshake
                val gate1 = Semaphore(12)
                val done1 = AtomicInteger(0)
                val tlsPassed = coroutineScope {
                    candidates.map { ip ->
                        async {
                            if (cancelScan) return@async null
                            gate1.withPermit {
                                if (cancelScan) return@withPermit null
                                val tlsMs = ArgoNetClient.tlsProbe(ip, primaryRef.host, primaryRef.port, 4_000)
                                val d = done1.incrementAndGet()
                                if (d % 4 == 0 || d == candidates.size) {
                                    ArgoRuntime.updateCleanScan(ArgoRuntime.cleanScan.value.copy(done = d))
                                }
                                if (tlsMs > 0L) ip to tlsMs else null
                            }
                        }
                    }.awaitAll().filterNotNull().sortedBy { it.second }.take(18)
                }

                if (tlsPassed.isEmpty() || cancelScan) {
                    val note = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "No Cloudflare IP responded on this network",
                        fa = "هیچ آی‌پی کلادفلری از این اینترنت جواب نداد",
                        ar = "لم يستجب أي عنوان IP من Cloudflare على هذه الشبكة",
                        es = "Ninguna IP de Cloudflare respondió en esta red",
                        ru = "Ни один IP Cloudflare не ответил в этой сети",
                        zh = "当前网络下没有 Cloudflare IP 响应",
                    )
                    ArgoRuntime.updateCleanScan(
                        ArgoCleanScanProgress(
                            running = false,
                            phase = "tls",
                            done = done1.get(),
                            total = candidates.size,
                            refHost = primaryRef.host,
                            error = if (cancelScan) "" else note,
                            endedAt = System.currentTimeMillis(),
                        ),
                    )
                    return@withContext Result.failure(IllegalStateException(note))
                }

                // Stage 2: Argo auth handshake through TLS survivors
                ArgoRuntime.updateCleanScan(
                    ArgoRuntime.cleanScan.value.copy(phase = "auth", done = 0, total = tlsPassed.size),
                )
                val gate2 = Semaphore(6)
                val done2 = AtomicInteger(0)
                data class AuthSurvivor(
                    val ip: String,
                    val tlsMs: Long,
                    val authMs: Long,
                    val ref: ArgoProfile,
                    val session: ArgoSessionInfo,
                )
                val authPassed = coroutineScope {
                    tlsPassed.map { (ip, tlsMs) ->
                        async {
                            if (cancelScan) return@async null
                            gate2.withPermit {
                                if (cancelScan) return@withPermit null
                                var okSurvivor: AuthSurvivor? = null
                                for (r in refs) {
                                    val a = ArgoNetClient.authenticate(
                                        host = r.host,
                                        port = r.port,
                                        protocol = ArgoRuntime.resolveProtocol(r),
                                        connectIp = ip,
                                        timeoutMs = 6_000,
                                    )
                                    if (a.ok && a.session != null) {
                                        okSurvivor = AuthSurvivor(ip, tlsMs, a.ms, r, a.session)
                                        break
                                    }
                                }
                                ArgoRuntime.updateCleanScan(
                                    ArgoRuntime.cleanScan.value.copy(done = done2.incrementAndGet()),
                                )
                                okSurvivor
                            }
                        }
                    }.awaitAll().filterNotNull().sortedBy { it.authMs }.take(8)
                }

                if (authPassed.isEmpty() || cancelScan) {
                    val note = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "IPs completed TLS, but Argo handshake was rejected",
                        fa = "آی‌پی‌هایی TLS دادند اما دست‌دهی آرگو نپذیرفت",
                        ar = "نجح TLS لبعض العناوين لكن مصافحة Argo رُفضت",
                        es = "Las IPs respondieron a TLS, pero se rechazó el handshake de Argo",
                        ru = "IP прошли TLS, но рукопожатие Argo отклонено",
                        zh = "部分 IP 完成 TLS，但 Argo 握手被拒绝",
                    )
                    ArgoRuntime.updateCleanScan(
                        ArgoCleanScanProgress(
                            running = false,
                            phase = "auth",
                            done = done2.get(),
                            total = tlsPassed.size,
                            refHost = primaryRef.host,
                            error = note,
                            endedAt = System.currentTimeMillis(),
                        ),
                    )
                    return@withContext Result.failure(IllegalStateException(note))
                }

                // Stage 3: 256 KB real HTTPS download throughput via ephemeral Xray SOCKS core
                ArgoRuntime.updateCleanScan(
                    ArgoRuntime.cleanScan.value.copy(phase = "speed", done = 0, total = authPassed.size),
                )
                val cleanEntries = ArrayList<ArgoCleanIpEntry>()
                var v4HadTimeout = false
                var v6Succeeded = false
                for ((idx, cand) in authPassed.withIndex()) {
                    if (cancelScan) break
                    val starter = CoreProbe.startSocksCore
                    if (starter != null) {
                        val port = freePort()
                        val cfg = ArgoRuntime.buildXrayConfigJson(
                            profile = cand.ref,
                            session = cand.session,
                            connectIp = cand.ip,
                            options = XrayJsonBuilder.BuildOptions(),
                            forSpeedtest = true,
                        )
                        val stop = starter(cfg, port)
                        if (stop != null) {
                            try {
                                val trace = ArgoNetClient.traceViaSocks(port, timeoutMs = 10_000)
                                val carry = ArgoNetClient.carryViaSocks(port, timeoutMs = 15_000)
                                runCatching {
                                    ArgoNetClient.sessionRequest(
                                        "disconnect",
                                        cand.ref.host,
                                        cand.ref.port,
                                        cand.session,
                                        socksPort = port,
                                        timeoutMs = 3_000,
                                    )
                                }
                                if (carry.carried) {
                                    if (cand.ip.contains(':')) v6Succeeded = true
                                    cleanEntries += ArgoCleanIpEntry(
                                        ip = cand.ip,
                                        tlsMs = cand.tlsMs,
                                        authMs = cand.authMs,
                                        kbps = carry.kbps,
                                        loc = trace.loc,
                                    )
                                } else if (!cand.ip.contains(':')) {
                                    v4HadTimeout = true
                                }
                            } finally {
                                runCatching { stop() }
                            }
                        }
                    } else {
                        // Unit test / headless fallback
                        cleanEntries += ArgoCleanIpEntry(
                            ip = cand.ip,
                            tlsMs = cand.tlsMs,
                            authMs = cand.authMs,
                            kbps = 1_000L,
                        )
                    }
                    val sortedNow = cleanEntries.sortedByDescending { it.kbps }
                    ArgoRuntime.updateCleanScan(
                        ArgoRuntime.cleanScan.value.copy(done = idx + 1, found = sortedNow),
                    )
                }

                val sortedFound = cleanEntries.sortedByDescending { it.kbps }
                val note = when {
                    sortedFound.isNotEmpty() && v4HadTimeout && v6Succeeded ->
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = "Cloudflare IPv4 stalls mid-download on this network; only IPv6 carries data.",
                            fa = "روی این اینترنت لبهٔ IPv4 کلادفلر وسط دانلود قطع می‌شود؛ فقط IPv6 داده رد می‌کند.",
                            ar = "يتوقف IPv4 الخاص بـ Cloudflare أثناء التنزيل على هذه الشبكة؛ فقط IPv6 ينقل البيانات.",
                            es = "IPv4 de Cloudflare se corta al descargar en esta red; solo IPv6 transporta datos.",
                            ru = "Cloudflare IPv4 обрывается при загрузке в этой сети; работает только IPv6.",
                            zh = "当前网络 Cloudflare IPv4 下载中途断开；仅 IPv6 可正常传输数据。",
                        )
                    sortedFound.isEmpty() && v4HadTimeout && !v6Available ->
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = "IPv4 IPs stalled mid-download and IPv6 is unavailable on this system",
                            fa = "آی‌پی‌های IPv4 جواب دادند ولی وسط دانلود قطع شدند، و این سیستم IPv6 ندارد — روی این اینترنت فعلاً راهی از کلادفلر نیست",
                            ar = "استجابت عناوين IPv4 لكنها انقطعت أثناء التنزيل و IPv6 غير متاح على هذا النظام",
                            es = "Las IPs IPv4 se cortaron al descargar y este sistema no tiene IPv6",
                            ru = "IPv4 адреса оборвались при загрузке, а IPv6 на этом устройстве недоступен",
                            zh = "IPv4 下载中途断开，且此设备没有 IPv6 — 暂无可用 Cloudflare 节点",
                        )
                    sortedFound.isEmpty() ->
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = "IPs responded, but none carried data — try scanning more",
                            fa = "آی‌پی‌هایی جواب دادند ولی هیچ‌کدام داده رد نکرد — دوباره با تعداد بیشتر امتحان کنید",
                            ar = "استجابت العناوين لكن لم يمر بيانات عبر أي منها — حاول فحص عدد أكبر",
                            es = "Las IPs respondieron pero ninguna transfirió datos — prueba escanear más",
                            ru = "IP ответили, но ни один не передал данные — попробуйте увеличить выборку",
                            zh = "有 IP 响应但均无法传输数据 — 请尝试扫描更多数量",
                        )
                    else -> ""
                }
                val now = System.currentTimeMillis()
                ArgoRuntime.updateSettings { st ->
                    val nextCleanIp = if (st.autoCleanIp && sortedFound.isNotEmpty()) {
                        sortedFound.first().ip
                    } else {
                        st.cleanIp
                    }
                    st.copy(
                        cleanIp = nextCleanIp,
                        cleanIps = sortedFound,
                        cleanScanAt = now,
                        cleanScanRef = primaryRef.host,
                        cleanScanNote = note,
                    )
                }
                ArgoRuntime.updateCleanScan(
                    ArgoCleanScanProgress(
                        running = false,
                        phase = "speed",
                        done = authPassed.size,
                        total = authPassed.size,
                        found = sortedFound,
                        refHost = primaryRef.host,
                        error = if (sortedFound.isEmpty()) note else "",
                        note = note,
                        endedAt = now,
                    ),
                )
                log(
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "Clean IP scan finished: ${sortedFound.size} healthy IPs",
                        fa = "اسکن آی‌پی تمیز تمام شد: ${sortedFound.size} آی‌پی سالم",
                        ar = "انتهى فحص IP النظيف: ${sortedFound.size} عناوين صالحة",
                        es = "Escaneo de IP limpias finalizado: ${sortedFound.size} IPs saludables",
                        ru = "Сканирование чистых IP завершено: ${sortedFound.size} рабочих IP",
                        zh = "干净 IP 扫描完成：共 ${sortedFound.size} 个可用 IP",
                    ),
                )
                Result.success(
                    if (sortedFound.isNotEmpty()) {
                        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                            en = "${sortedFound.size} clean IPs found",
                            fa = "${sortedFound.size} آی‌پی تمیز سالم",
                            ar = "${sortedFound.size} عناوين IP نظيفة",
                            es = "${sortedFound.size} IPs limpias saludables",
                            ru = "${sortedFound.size} чистых IP найдено",
                            zh = "发现 ${sortedFound.size} 个干净 IP",
                        )
                    } else note,
                )
            } finally {
                if (ArgoRuntime.cleanScan.value.running) {
                    ArgoRuntime.updateCleanScan(
                        ArgoRuntime.cleanScan.value.copy(running = false, endedAt = System.currentTimeMillis()),
                    )
                }
            }
        }

    suspend fun prepareXrayConfig(
        profile: ArgoProfile,
        options: XrayJsonBuilder.BuildOptions,
        availableFallback: List<ArgoProfile>,
    ): String = withContext(Dispatchers.IO) {
        val cleanIp = ArgoRuntime.settings.value.effectiveCleanIp()
        val ordered = buildList {
            add(profile)
            for (alt in availableFallback) {
                if (alt.endpointId != profile.endpointId && none { it.endpointId == alt.endpointId }) {
                    add(alt)
                }
                if (size >= 5) break
            }
        }
        var lastError = ""
        for (candidate in ordered) {
            val auth = ArgoNetClient.authenticate(
                host = candidate.host,
                port = candidate.port,
                protocol = ArgoRuntime.resolveProtocol(candidate),
                connectIp = cleanIp,
                timeoutMs = 8_000,
            )
            if (auth.ok && auth.session != null) {
                ArgoRuntime.setActiveSession(
                    ArgoActiveSession(
                        profile = candidate,
                        session = auth.session,
                        connectIp = cleanIp,
                        ms = auth.ms,
                        exitCc = ArgoRuntime.settings.value.results[candidate.endpointId]?.cc
                            ?: candidate.cc0,
                    ),
                )
                log(
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "Argo session established with ${candidate.displayName} (${auth.ms}ms)",
                        fa = "نشست آرگو با ${candidate.displayName} برقرار شد (${auth.ms}ms)",
                        ar = "تم إنشاء جلسة Argo مع ${candidate.displayName} (${auth.ms}ms)",
                        es = "Sesión de Argo establecida con ${candidate.displayName} (${auth.ms}ms)",
                        ru = "Сессия Argo установлена с ${candidate.displayName} (${auth.ms}ms)",
                        zh = "已与 ${candidate.displayName} 建立 Argo 会话 (${auth.ms}ms)",
                    ),
                )
                return@withContext ArgoRuntime.buildXrayConfigJson(
                    profile = candidate,
                    session = auth.session,
                    connectIp = cleanIp.takeIf { it.isNotEmpty() },
                    options = options,
                )
            }
            lastError = auth.error
        }
        throw IllegalStateException(
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Argo authentication failed: ${lastError.ifBlank { "No response" }}",
                fa = "احراز هویت با آرگو ناموفق بود: ${lastError.ifBlank { "پاسخی دریافت نشد" }}",
                ar = "فشلت مصادقة Argo: ${lastError.ifBlank { "لم يتم تلقي رد" }}",
                es = "Falló la autenticación de Argo: ${lastError.ifBlank { "Sin respuesta" }}",
                ru = "Ошибка авторизации Argo: ${lastError.ifBlank { "Нет ответа" }}",
                zh = "Argo 认证失败：${lastError.ifBlank { "无响应" }}",
            ),
        )
    }

    suspend fun sendSessionRequest(kind: String, socksPort: Int?): Boolean = withContext(Dispatchers.IO) {
        val active = ArgoRuntime.activeSession.value ?: return@withContext false
        val port = socksPort ?: return@withContext false
        val (ok, code) = ArgoNetClient.sessionRequest(
            kind = kind,
            host = active.profile.host,
            port = active.profile.port,
            session = active.session,
            socksPort = port,
            timeoutMs = 8_000,
        )
        if (kind == "keepalive") {
            log(
                if (ok) {
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "Session renewed with server.",
                        fa = "نشست با سرور تمدید شد.",
                        ar = "تم تجديد الجلسة مع الخادم.",
                        es = "Sesión renovada con el servidor.",
                        ru = "Сессия продлена на сервере.",
                        zh = "已向服务器续期会话。",
                    )
                } else {
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "Session renewal failed (HTTP $code).",
                        fa = "تمدید نشست جواب نداد (کد $code).",
                        ar = "فشل تجديد الجلسة (رمز $code).",
                        es = "Falló la renovación de sesión (código $code).",
                        ru = "Не удалось продлить сессию (код $code).",
                        zh = "会话续期失败（状态码 $code）。",
                    )
                },
            )
        }
        ok
    }

    private fun selectReferenceHosts(limit: Int): List<ArgoProfile> {
        val all = repository.profiles.value.mapNotNull { it.argoSettings() }
            .ifEmpty { ArgoBuiltInServers.bundledSnapshot.profiles }
            .filter { it.kind != ArgoProfile.KIND_FALCON }
        val results = ArgoRuntime.settings.value.results
        val alive = all.filter { results[it.endpointId]?.ok == true }
            .sortedBy { results[it.endpointId]?.ms ?: Long.MAX_VALUE }
        val verified = all.filter { it.v0 > 0L && results[it.endpointId]?.ok != true }
            .sortedByDescending { it.v0 }
        val publicRest = all.filter { it.kind == ArgoProfile.KIND_PUBLIC && it.v0 == 0L }
            .sortedByDescending { it.seen }
        return (alive + verified + publicRest).take(limit)
    }

    private fun hasGlobalV6(): Boolean = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().any { ni ->
            !ni.name.startsWith("tun", ignoreCase = true) && ni.inetAddresses.toList().any { addr ->
                addr is Inet6Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress && !addr.isSiteLocalAddress
            }
        }
    }.getOrDefault(false)

    private fun sampleV4(count: Int): List<String> = List(count) {
        val cidr = CF_V4[random.nextInt(CF_V4.size)]
        val parts = cidr.split('/')
        val octets = parts[0].split('.').map { it.toInt() }.toMutableList()
        val prefix = parts[1].toInt()
        val hostBits = (32 - prefix).coerceIn(1, 24)
        val extraMask = (1 shl hostBits) - 1
        val hostOffset = random.nextInt(maxOf(2, extraMask - 1)) + 1
        val base = ((octets[0] shl 24) or (octets[1] shl 16) or (octets[2] shl 8) or octets[3]) and
            (extraMask.inv())
        val ipInt = base or hostOffset
        "${(ipInt ushr 24) and 0xFF}.${(ipInt ushr 16) and 0xFF}.${(ipInt ushr 8) and 0xFF}.${ipInt and 0xFF}"
    }.distinct()

    private fun sampleV6(count: Int): List<String> = List(count) { i ->
        val prefix = CF_V6[i % CF_V6.size]
        val existingGroups = prefix.split(':').size
        val missingGroups = (8 - existingGroups).coerceAtLeast(1)
        val suffix = (0 until missingGroups).joinToString(":") {
            Integer.toHexString(random.nextInt(65536))
        }
        "$prefix:$suffix"
    }.distinct()

    private fun parseUserSource(input: String): ArgoSource {
        val now = System.currentTimeMillis()
        if (input.startsWith("http://", ignoreCase = true) || input.startsWith("https://", ignoreCase = true)) {
            val tgMatch = Regex("^https?://(?:t\\.me|telegram\\.me)/(?:s/)?([A-Za-z0-9_]{3,})", RegexOption.IGNORE_CASE)
                .find(input)
            if (tgMatch != null) {
                val ch = tgMatch.groupValues[1]
                return ArgoSource(
                    id = "tg:$ch",
                    type = "telegram",
                    value = listOf(ch),
                    label = "@$ch",
                    userAdded = true,
                    addedAt = now,
                )
            }
            val hash = ArgoProtocol.sha256Hex(input).take(10)
            return ArgoSource(
                id = "url:$hash",
                type = "url",
                value = listOf(input),
                label = input.removePrefix("https://").removePrefix("http://").take(42),
                userAdded = true,
                addedAt = now,
            )
        }
        val channel = input.removePrefix("@").trim()
        require(channel.matches(Regex("^[A-Za-z0-9_]{3,}\$"))) {
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Invalid Telegram channel name or URL",
                fa = "نام کانال تلگرام یا نشانی معتبر نیست",
                ar = "اسم قناة تيليجرام أو الرابط غير صالح",
                es = "El nombre del canal de Telegram o URL no es válido",
                ru = "Недопустимое имя канала Telegram или URL",
                zh = "Telegram 频道名称或链接无效",
            )
        }
        return ArgoSource(
            id = "tg:$channel",
            type = "telegram",
            value = listOf(channel),
            label = "@$channel",
            userAdded = true,
            addedAt = now,
        )
    }

    private fun decodeHtml(html: String): String {
        var text = html
            .replace(HTML_BR_RE, "\n")
            .replace(HTML_TAG_RE, "")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
        text = HTML_DEC_RE.replace(text) { m ->
            val cp = m.groupValues[1].toIntOrNull() ?: return@replace ""
            runCatching { String(Character.toChars(cp)) }.getOrDefault("")
        }
        return text.replace("&amp;", "&")
    }

    private fun buildBatchXrayJson(
        batch: List<Pair<ArgoProfile, ArgoNetClient.AuthResult>>,
        ports: List<Int>,
        connectIp: String,
    ): String {
        val outbounds = JsonArray(
            batch.mapIndexed { idx, (ep, auth) ->
                buildArgoOutbound(
                    ep = ep,
                    session = auth.session!!,
                    tag = "out-$idx",
                    connectIp = connectIp,
                )
            } + buildJsonObject {
                put("tag", "block")
                put("protocol", "blackhole")
            },
        )
        val inbounds = JsonArray(
            ports.mapIndexed { idx, port ->
                buildJsonObject {
                    put("tag", "in-$idx")
                    put("listen", "127.0.0.1")
                    put("port", port)
                    put("protocol", "socks")
                    putJsonObject("settings") { put("udp", false) }
                }
            },
        )
        val rules = JsonArray(
            ports.indices.map { idx ->
                buildJsonObject {
                    put("type", "field")
                    putJsonArray("inboundTag") { add("in-$idx") }
                    put("outboundTag", "out-$idx")
                }
            },
        )
        return buildJsonObject {
            putJsonObject("log") { put("loglevel", "none") }
            put("inbounds", inbounds)
            put("outbounds", outbounds)
            putJsonObject("routing") {
                put("domainStrategy", "AsIs")
                put("rules", rules)
            }
        }.toString()
    }

    private fun buildArgoOutbound(
        ep: ArgoProfile,
        session: ArgoSessionInfo,
        tag: String,
        connectIp: String,
    ): JsonObject {
        val useGrpc = ArgoRuntime.resolveProtocol(ep) == "B" && session.grpcServiceName.isNotBlank()
        val effectiveAddr = connectIp.trim().ifEmpty { ep.host }
        return buildJsonObject {
            put("tag", tag)
            put("protocol", "vmess")
            putJsonObject("settings") {
                putJsonArray("vnext") {
                    addJsonObject {
                        put("address", effectiveAddr)
                        put("port", ep.port)
                        putJsonArray("users") {
                            addJsonObject {
                                put("id", session.uuid)
                                put("security", "auto")
                                put("alterId", 0)
                            }
                        }
                    }
                }
            }
            putJsonObject("streamSettings") {
                if (useGrpc) {
                    put("network", "grpc")
                    putJsonObject("grpcSettings") {
                        put("serviceName", session.grpcServiceName)
                    }
                } else {
                    put("network", "ws")
                    putJsonObject("wsSettings") {
                        put("path", session.wsPath.ifBlank { "/" })
                        put("host", ep.host)
                        putJsonObject("headers") {
                            put("Host", ep.host)
                            session.headers.forEach { (k, v) ->
                                if (!k.equals("host", ignoreCase = true)) put(k, v)
                            }
                            ep.headers.forEach { (k, v) ->
                                if (!k.equals("host", ignoreCase = true)) put(k, v)
                            }
                        }
                    }
                }
                put("security", "tls")
                putJsonObject("tlsSettings") {
                    put("serverName", ep.host)
                    put("fingerprint", "chrome")
                    putJsonArray("alpn") { add(if (useGrpc) "h2" else "http/1.1") }
                }
            }
        }
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }
}
