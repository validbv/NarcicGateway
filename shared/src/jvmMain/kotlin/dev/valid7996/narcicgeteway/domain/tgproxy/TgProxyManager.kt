package dev.valid7996.narcicgeteway.domain.tgproxy

import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.domain.cloud.CloudAccount
import dev.valid7996.narcicgeteway.domain.cloud.CloudRuntime
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.net.InetAddress
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Orchestrates Cloudflare Workers / Pages Telegram WEB proxy creation, verification against real
 * Telegram DC2 (`TgWsProbe`), custom domains, orphan cleanup, and clean Cloudflare IP discovery.
 */
class JvmTgProxyManager(
    private val scope: CoroutineScope,
    private val socksPortProvider: () -> Int?,
    private val cleanIpCandidateProvider: () -> List<String> = { DEFAULT_CF_IPS },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val api = TgCfApiClient(
        socksPortProvider = { activeProxyPort() },
        now = clock,
    )
    private val running = AtomicBoolean(false)
    private val random = SecureRandom()

    @kotlin.concurrent.Volatile
    private var job: Job? = null

    fun installHooks() {
        TgProxyRuntime.createAction = ::create
        TgProxyRuntime.resumeAction = ::resume
        TgProxyRuntime.checkAction = ::check
        TgProxyRuntime.deleteAction = ::delete
        TgProxyRuntime.scanAction = ::scan
        TgProxyRuntime.deleteOrphanAction = ::deleteOrphan
        TgProxyRuntime.loadZonesAction = ::loadZones
        TgProxyRuntime.attachDomainAction = ::attachDomain
        TgProxyRuntime.detachDomainAction = ::detachDomain
        TgProxyRuntime.cancelAction = ::cancel
        TgProxyRuntime.pickCleanIpAction = ::pickCleanIps
    }

    fun cancel() {
        job?.cancel()
    }

    fun resume(id: String): Boolean = launchOp(TgOp.CREATE, id) {
        val service = TgProxyRuntime.getService(id) ?: return@launchOp
        if (service.state !in RESUMABLE) return@launchOp
        val account = accountFor(service) ?: return@launchOp
        build(account, id)
    }

    fun create(method: TgMethod, accountId: String): Boolean = launchOp(TgOp.CREATE, null) {
        val account = CloudRuntime.accounts.value.firstOrNull { it.id == accountId }
            ?: return@launchOp notice("no_account")
        if (account.accountId.isBlank()) return@launchOp notice("no_account")

        val mine = TgProxyRuntime.services.value.filter { it.accountId == accountId && it.method == method }
        val unfinished = mine.firstOrNull { it.state in RESUMABLE }
        if (unfinished == null && mine.size >= MAX_PER_METHOD) {
            return@launchOp notice("limit", MAX_PER_METHOD.toLong())
        }
        val service = unfinished ?: createServiceRecord(account, method)
        build(account, service.id)
    }

    fun check(id: String): Boolean = launchOp(TgOp.CHECK, id) {
        val service = TgProxyRuntime.getService(id) ?: return@launchOp
        val account = accountFor(service) ?: return@launchOp
        val wait = api.blockedUntil(account)
        if (wait > 0) return@launchOp notice("rate_limited", wait)

        setProgress(id, TgOp.CHECK, TgStep.ACCOUNT)
        try {
            val owner = ownerOf(account, service)
            if (owner != service.id) return@launchOp fail(id, TgState.LOST, "not_ours")

            val script = TgProxyWorkerScript.script
            val targetRev = TgProxyRuntime.bundledRev()
            if (service.rev != targetRev) {
                setProgress(id, TgOp.CHECK, TgStep.BUILD)
                if (updateRelay(account, service, script)) {
                    update(id) { it.copy(rev = targetRev, updatedAt = clock()) }
                }
            }
            var host = service.host
            if (service.method == TgMethod.PAGES) {
                host = pagesHostOf(account, service.resource).ifBlank { host }
                if (host != service.host) update(id) { it.copy(host = host) }
            }
            if (host.isBlank()) return@launchOp fail(id, TgState.PARTIAL, "not_verified")

            selfTest(id, host, service.secret, attempts = 2, op = TgOp.CHECK)
            val domain = TgProxyRuntime.getService(id)?.takeIf { it.state == TgState.READY }?.domain
            if (domain != null) verifyDomain(id, domain.host, service.secret, announce = !domain.ready)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TgApiException) {
            when (e.kind) {
                TgApiException.Kind.NOT_FOUND -> fail(id, TgState.LOST, "gone")
                TgApiException.Kind.RATE_LIMIT, TgApiException.Kind.NETWORK, TgApiException.Kind.SERVER -> noticeFor(e)
                else -> failApi(id, e, created = true)
            }
        }
    }

    fun delete(id: String): Boolean = launchOp(TgOp.DELETE, id) {
        val service = TgProxyRuntime.getService(id) ?: return@launchOp
        val account = accountFor(service, markLost = false) ?: return@launchOp notice("cannot_delete")
        setProgress(id, TgOp.DELETE, TgStep.CLEANUP)
        try {
            val owner = try {
                ownerOf(account, service)
            } catch (e: TgApiException) {
                if (e.kind == TgApiException.Kind.NOT_FOUND) service.id else throw e
            }
            if (owner != service.id) return@launchOp fail(id, TgState.LOST, "not_ours")
            service.domain?.let { removeDomain(account, service, it) }
            if (service.method == TgMethod.WORKERS) workersDelete(account, service.resource)
            else pagesDelete(account, service.resource)
            TgProxyRuntime.updateServices { list -> list.filterNot { it.id == id } }
            notice("deleted")
        } catch (e: CancellationException) {
            throw e
        } catch (e: TgApiException) {
            if (e.kind == TgApiException.Kind.RATE_LIMIT) notice("rate_limited", e.until)
            else notice("delete_failed", e.http.toLong())
        }
    }

    fun scan(accountId: String): Boolean = launchOp(TgOp.CHECK, null) {
        val account = CloudRuntime.accounts.value.firstOrNull { it.id == accountId }
            ?: return@launchOp notice("no_account")
        try {
            val known = TgProxyRuntime.services.value.map { it.resource }.toSet()
            val found = workersNames(account).filter { it !in known }.map { TgOrphan(accountId, TgMethod.WORKERS, it) } +
                pagesNames(account).filter { it !in known }.map { TgOrphan(accountId, TgMethod.PAGES, it) }
            TgProxyRuntime.setOrphans(
                TgProxyRuntime.orphans.value.filter { it.accountId != accountId } + found,
            )
            notice("scanned", found.size.toLong())
        } catch (e: CancellationException) {
            throw e
        } catch (e: TgApiException) {
            noticeFor(e)
        }
    }

    fun deleteOrphan(orphan: TgOrphan): Boolean = launchOp(TgOp.DELETE, null) {
        val account = CloudRuntime.accounts.value.firstOrNull { it.id == orphan.accountId }
            ?: return@launchOp notice("no_account")
        try {
            val owners = if (orphan.method == TgMethod.WORKERS) {
                workersOwner(account, orphan.resource)
            } else {
                pagesOwner(account, orphan.resource)
            }
            val owner = owners
            if (owner.isNullOrBlank()) return@launchOp notice("not_ours")
            if (orphan.method == TgMethod.WORKERS) workersDelete(account, orphan.resource)
            else pagesDelete(account, orphan.resource)
            TgProxyRuntime.setOrphans(TgProxyRuntime.orphans.value.filterNot { it == orphan })
            notice("deleted")
        } catch (e: CancellationException) {
            throw e
        } catch (e: TgApiException) {
            if (e.kind == TgApiException.Kind.NOT_FOUND) {
                TgProxyRuntime.setOrphans(TgProxyRuntime.orphans.value.filterNot { it == orphan })
            } else {
                noticeFor(e)
            }
        }
    }

    fun loadZones(serviceId: String): Boolean = launchOp(TgOp.DOMAIN, serviceId) {
        val service = TgProxyRuntime.getService(serviceId) ?: return@launchOp
        val account = accountFor(service, markLost = false) ?: return@launchOp notice("no_account")
        try {
            TgProxyRuntime.setZones(fetchZones(account))
        } catch (e: CancellationException) {
            throw e
        } catch (e: TgApiException) {
            TgProxyRuntime.setZones(emptyList())
            domainNotice(e)
        }
    }

    fun attachDomain(serviceId: String, zone: TgZone, label: String): Boolean = launchOp(TgOp.DOMAIN, serviceId) {
        val service = TgProxyRuntime.getService(serviceId) ?: return@launchOp
        val account = accountFor(service) ?: return@launchOp
        if (service.state != TgState.READY) return@launchOp notice("not_ready")
        val cleanLabel = label.trim().lowercase()
        val labelValid = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$").matches(cleanLabel)
        val host = if (labelValid) "$cleanLabel.${zone.name}" else ""
        if (!TgLink.isHost(host)) return@launchOp notice("bad_label")
        if (!zone.active) return@launchOp notice("zone_pending")
        val mine = service.domain?.takeIf { it.host == host }
        if (service.domain != null && mine == null) return@launchOp notice("domain_exists")

        setProgress(serviceId, TgOp.DOMAIN, TgStep.ACCOUNT)
        try {
            if (ownerOf(account, service) != service.id) return@launchOp fail(serviceId, TgState.LOST, "not_ours")
            val existing = fetchDnsRecords(account, zone.id, host)
            val ours = existing.firstOrNull { it.comment == DNS_COMMENT + service.id }
            if (existing.isNotEmpty() && ours == null && mine == null) return@launchOp notice("domain_taken")

            setProgress(serviceId, TgOp.DOMAIN, TgStep.BUILD)
            var domainId = mine?.domainId
            var recordId = mine?.recordId ?: ours?.id
            if (service.method == TgMethod.WORKERS) {
                domainId = attachWorkerDomain(account, host, service.resource, zone.id) ?: domainId
            } else {
                attachPagesDomain(account, service.resource, host)
                if (recordId == null) {
                    recordId = createPagesCname(
                        a = account,
                        zoneId = zone.id,
                        host = host,
                        target = service.host.ifBlank { "${service.resource}.pages.dev" },
                        serviceId = service.id,
                    )
                }
            }
            update(serviceId) {
                it.copy(domain = TgDomain(host, zone.id, domainId, recordId, ready = false), updatedAt = clock())
            }
            setProgress(serviceId, TgOp.DOMAIN, TgStep.ACTIVATE)
            if (service.method == TgMethod.PAGES) waitPagesDomain(account, service.resource, host)
            verifyDomain(serviceId, host, service.secret, announce = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TgApiException) {
            domainNotice(e)
        }
    }

    fun detachDomain(serviceId: String): Boolean = launchOp(TgOp.DOMAIN, serviceId) {
        val service = TgProxyRuntime.getService(serviceId) ?: return@launchOp
        val domain = service.domain ?: return@launchOp
        val account = accountFor(service, markLost = false) ?: return@launchOp notice("cannot_delete")
        setProgress(serviceId, TgOp.DOMAIN, TgStep.CLEANUP)
        try {
            if (ownerOf(account, service) != service.id) return@launchOp fail(serviceId, TgState.LOST, "not_ours")
            removeDomain(account, service, domain)
            update(serviceId) { it.copy(domain = null, updatedAt = clock()) }
            notice("domain_removed")
        } catch (e: CancellationException) {
            throw e
        } catch (e: TgApiException) {
            domainNotice(e)
        }
    }

    suspend fun pickCleanIps(host: String, secret: String): List<Pair<String, Long>> = withContext(Dispatchers.IO) {
        val socksPort = activeProxyPort()
        val dnsIps = runCatching {
            InetAddress.getAllByName(host).mapNotNull { it.hostAddress?.substringBefore('%') }
        }.getOrDefault(emptyList())
        val candidates = (cleanIpCandidateProvider() + dnsIps)
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("127.") && !it.startsWith("10.") }
            .distinct()
            .take(16)

        val gate = Semaphore(6)
        val quick = coroutineScope {
            candidates.map { ip ->
                async {
                    gate.withPermit {
                        val a = TgWsProbe.quickBridgeShot(host, secret, ip, socksPort) ?: return@withPermit null
                        val b = TgWsProbe.quickBridgeShot(host, secret, ip, socksPort)
                        ip to if (b != null) minOf(a, b) else a
                    }
                }
            }.awaitAll().filterNotNull().sortedBy { it.second }
        }
        val verified = coroutineScope {
            quick.take(4).map { (ip, _) ->
                async {
                    val outcome = runCatching {
                        TgWsProbe.probe(host, secret, socksPort = socksPort, pinnedIp = ip)
                    }.getOrNull()
                    if (outcome?.ok == true) ip to outcome.ms else null
                }
            }.awaitAll().filterNotNull().sortedBy { it.second }
        }
        verified.ifEmpty { quick.take(4) }
    }

    private fun createServiceRecord(account: CloudAccount, method: TgMethod): TgService {
        val secret = TgLink.newSecret(random)
        var id: String
        do {
            id = ByteArray(4).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        } while (TgProxyRuntime.getService(id) != null)
        val now = clock()
        val service = TgService(
            id = id,
            method = method,
            accountId = account.id,
            cfAccountId = account.accountId,
            resource = TgService.resourceName(id),
            secret = secret,
            state = TgState.BUILDING,
            createdAt = now,
            updatedAt = now,
        )
        TgProxyRuntime.updateServices { it + service }
        return service
    }

    private suspend fun build(account: CloudAccount, id: String) {
        setProgress(id, TgOp.CREATE, TgStep.ACCOUNT)
        update(id) { it.copy(state = TgState.BUILDING, reason = null, blockedUntil = 0L, updatedAt = clock()) }
        var created = false
        try {
            val service = TgProxyRuntime.getService(id) ?: return
            if (account.accountId != service.cfAccountId) return fail(id, TgState.LOST, "other_account")
            val script = TgProxyWorkerScript.script
            val rev = TgProxyRuntime.bundledRev()

            val existingNames = if (service.method == TgMethod.WORKERS) workersNames(account) else pagesNames(account)
            if (existingNames.count { it != service.resource } >= MAX_PER_METHOD + 2) {
                return fail(id, TgState.ACTION, "account_full")
            }

            setProgress(id, TgOp.CREATE, TgStep.BUILD)
            val host = when (service.method) {
                TgMethod.WORKERS -> {
                    val sub = workersSubdomain(account)
                        ?: account.workersSubdomain?.takeIf { it.isNotBlank() }
                        ?: return fail(id, TgState.ACTION, "no_subdomain")
                    created = true
                    workersUpload(account, service.resource, script, service.secret, service.id)
                    setProgress(id, TgOp.CREATE, TgStep.ACTIVATE)
                    workersEnableSubdomain(account, service.resource)
                    "${service.resource}.$sub.workers.dev"
                }
                TgMethod.PAGES -> {
                    created = true
                    pagesCreate(account, service.resource, service.secret, service.id)
                    val deployId = pagesDeploy(account, service.resource, script)
                    setProgress(id, TgOp.CREATE, TgStep.ACTIVATE)
                    if (!waitPagesDeployed(account, service.resource, deployId)) {
                        return fail(id, TgState.PARTIAL, "deploy_failed")
                    }
                    pagesHostOf(account, service.resource).ifBlank { "${service.resource}.pages.dev" }
                }
            }
            update(id) { it.copy(host = host, rev = rev, updatedAt = clock()) }
            selfTest(id, host, service.secret, attempts = TEST_ATTEMPTS, op = TgOp.CREATE)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { fail(id, if (created) TgState.PARTIAL else TgState.FAILED, "cancelled") }
            throw e
        } catch (e: TgApiException) {
            failApi(id, e, created)
        } catch (_: Exception) {
            fail(id, if (created) TgState.PARTIAL else TgState.FAILED, "internal")
        }
    }

    private suspend fun selfTest(id: String, host: String, secret: String, attempts: Int, op: TgOp) {
        setProgress(id, op, TgStep.TEST)
        val proxyPort = activeProxyPort()
        var viaAppOk: Boolean? = null
        var lastStep: String? = null
        var latency = 0L

        val ok = withTimeoutOrNull(TEST_WINDOW_MS) {
            for (i in 0 until attempts) {
                val res = TgWsProbe.probe(host, secret, socksPort = proxyPort)
                latency = res.ms
                if (res.ok) {
                    viaAppOk = true
                    lastStep = null
                    return@withTimeoutOrNull true
                }
                viaAppOk = false
                lastStep = res.step
                if (i < attempts - 1) delay(TEST_PAUSE_MS * (i + 1))
            }
            false
        } == true

        if (!ok) {
            update(id) {
                it.copy(
                    state = TgState.PARTIAL,
                    reason = "not_verified",
                    probe = TgProbeResult(viaApp = viaAppOk, direct = null, step = lastStep, latencyMs = latency, at = clock()),
                    updatedAt = clock(),
                )
            }
            return
        }

        update(id) {
            it.copy(
                state = TgState.READY,
                reason = null,
                blockedUntil = 0L,
                probe = TgProbeResult(viaApp = true, direct = null, step = null, latencyMs = latency, at = clock()),
                updatedAt = clock(),
            )
        }
        val directRes = if (proxyPort != null) {
            withTimeoutOrNull(18_000L) {
                runCatching { TgWsProbe.probe(host, secret, socksPort = null) }.getOrNull()
            }
        } else {
            TgProbeOutcome(true, null, latency)
        }
        update(id) {
            it.copy(
                probe = TgProbeResult(
                    viaApp = true,
                    direct = directRes?.ok,
                    step = if (directRes?.ok == false) directRes.step else null,
                    latencyMs = directRes?.takeIf { d -> d.ok }?.ms ?: latency,
                    at = clock(),
                ),
                updatedAt = clock(),
            )
        }
    }

    private suspend fun verifyDomain(id: String, host: String, secret: String, announce: Boolean) {
        setProgress(id, TgOp.DOMAIN, TgStep.TEST)
        val proxyPort = activeProxyPort()
        var latency = 0L
        val ok = withTimeoutOrNull(TEST_WINDOW_MS) {
            for (i in 0 until TEST_ATTEMPTS) {
                val res = TgWsProbe.probe(host, secret, socksPort = proxyPort)
                latency = res.ms
                if (res.ok) return@withTimeoutOrNull true
                if (i < TEST_ATTEMPTS - 1) delay(TEST_PAUSE_MS * (i + 1))
            }
            false
        } == true

        if (!ok) {
            val wasReady = TgProxyRuntime.getService(id)?.domain?.ready == true
            update(id) { s -> s.copy(domain = s.domain?.copy(ready = false), updatedAt = clock()) }
            if (announce || wasReady) notice("domain_pending")
            return
        }
        update(id) { s ->
            s.copy(
                domain = s.domain?.copy(ready = true),
                probe = TgProbeResult(viaApp = true, direct = null, step = null, latencyMs = latency, at = clock()),
                updatedAt = clock(),
            )
        }
        val directRes = if (proxyPort != null) {
            withTimeoutOrNull(18_000L) { runCatching { TgWsProbe.probe(host, secret, socksPort = null) }.getOrNull() }
        } else {
            TgProbeOutcome(true, null, latency)
        }
        update(id) { s ->
            s.copy(
                probe = TgProbeResult(
                    viaApp = true,
                    direct = directRes?.ok,
                    step = if (directRes?.ok == false) directRes.step else null,
                    latencyMs = directRes?.takeIf { d -> d.ok }?.ms ?: latency,
                    at = clock(),
                ),
                updatedAt = clock(),
            )
        }
        if (announce) notice("domain_ok")
    }

    // ---- Cloudflare REST helpers ----

    private suspend fun workersSubdomain(a: CloudAccount): String? =
        api.sendJson(a, "GET", "/accounts/${a.accountId}/workers/subdomain")
            .json.obj("result")?.str("subdomain")?.takeIf { it.isNotBlank() }

    private suspend fun workersUpload(a: CloudAccount, name: String, code: String, secret: String, serviceId: String) {
        val meta = buildJsonObject {
            put("main_module", "worker.js")
            put("compatibility_date", COMPATIBILITY_DATE)
            putJsonArray("bindings") {
                add(buildJsonObject {
                    put("type", "secret_text")
                    put("name", "PROXY_SECRET")
                    put("text", secret)
                })
                add(buildJsonObject {
                    put("type", "plain_text")
                    put("name", "MLM_TGP_ID")
                    put("text", serviceId)
                })
            }
        }.toString()
        api.sendMultipart(
            account = a,
            method = "PUT",
            path = "/accounts/${a.accountId}/workers/scripts/$name",
            parts = listOf(
                TgCfApiClient.MultipartPart("metadata", "metadata.json", "application/json", meta.toByteArray(Charsets.UTF_8)),
                TgCfApiClient.MultipartPart("worker.js", "worker.js", "application/javascript+module", code.toByteArray(Charsets.UTF_8)),
            ),
            retries = 2,
        )
    }

    private suspend fun workersEnableSubdomain(a: CloudAccount, name: String) {
        api.sendJson(a, "POST", "/accounts/${a.accountId}/workers/scripts/$name/subdomain", """{"enabled":true}""", retries = 2)
    }

    private suspend fun workersOwner(a: CloudAccount, name: String): String? {
        val r = api.sendJson(a, "GET", "/accounts/${a.accountId}/workers/scripts/$name/settings")
        val bindings = r.json.obj("result")?.arr("bindings") ?: return null
        return bindings.firstNotNullOfOrNull { item ->
            val o = item as? JsonObject ?: return@firstNotNullOfOrNull null
            if (o.str("name") == "MLM_TGP_ID") o.str("text").takeIf { it.isNotBlank() } else null
        }
    }

    private suspend fun workersDelete(a: CloudAccount, name: String) {
        try {
            api.sendJson(a, "DELETE", "/accounts/${a.accountId}/workers/scripts/$name?force=true")
        } catch (e: TgApiException) {
            if (e.kind != TgApiException.Kind.NOT_FOUND) throw e
        }
    }

    private suspend fun workersNames(a: CloudAccount): List<String> {
        val arr = api.sendJson(a, "GET", "/accounts/${a.accountId}/workers/scripts").json.arr("result") ?: return emptyList()
        return arr.mapNotNull { (it as? JsonObject)?.str("id") }.filter { it.startsWith(TgLink.PREFIX) }
    }

    private suspend fun pagesCreate(a: CloudAccount, name: String, secret: String, serviceId: String) {
        val body = buildJsonObject {
            put("name", name)
            put("production_branch", "main")
            val env = buildJsonObject {
                put("PROXY_SECRET", buildJsonObject {
                    put("type", "secret_text")
                    put("value", secret)
                })
                put("MLM_TGP_ID", buildJsonObject {
                    put("type", "plain_text")
                    put("value", serviceId)
                })
            }
            val cfg = buildJsonObject {
                put("env_vars", env)
                put("compatibility_date", COMPATIBILITY_DATE)
            }
            put("deployment_configs", buildJsonObject {
                put("production", cfg)
                put("preview", cfg)
            })
        }.toString()
        try {
            api.sendJson(a, "POST", "/accounts/${a.accountId}/pages/projects", body)
        } catch (e: TgApiException) {
            if (e.kind != TgApiException.Kind.CONFLICT) throw e
        }
    }

    private suspend fun pagesDeploy(a: CloudAccount, name: String, code: String): String {
        val r = api.sendMultipart(
            account = a,
            method = "POST",
            path = "/accounts/${a.accountId}/pages/projects/$name/deployments",
            parts = listOf(
                TgCfApiClient.MultipartPart("manifest", null, null, "{}".toByteArray(Charsets.UTF_8)),
                TgCfApiClient.MultipartPart("branch", null, null, "main".toByteArray(Charsets.UTF_8)),
                TgCfApiClient.MultipartPart("_worker.js", "_worker.js", "application/javascript", code.toByteArray(Charsets.UTF_8)),
            ),
            retries = 0,
        )
        return r.json.obj("result")?.str("id")?.takeIf { it.isNotBlank() }
            ?: throw TgApiException(TgApiException.Kind.OTHER, r.http, null)
    }

    private suspend fun waitPagesDeployed(a: CloudAccount, project: String, deployId: String): Boolean {
        repeat(DEPLOY_POLLS) { i ->
            val result = api.sendJson(a, "GET", "/accounts/${a.accountId}/pages/projects/$project/deployments/$deployId")
                .json.obj("result")
            val stages = result?.arr("stages")
            if (stages != null && stages.any { (it as? JsonObject)?.str("status") == "failure" }) return false
            val latest = result?.obj("latest_stage")
            if (latest?.str("name") == "deploy" && latest.str("status") == "success") return true
            if (i < DEPLOY_POLLS - 1) delay(DEPLOY_PAUSE_MS)
        }
        return false
    }

    private suspend fun pagesProject(a: CloudAccount, name: String): JsonObject =
        api.sendJson(a, "GET", "/accounts/${a.accountId}/pages/projects/$name").json.obj("result")
            ?: JsonObject(emptyMap())

    private suspend fun pagesHostOf(a: CloudAccount, name: String): String =
        pagesProject(a, name).str("subdomain").trim().lowercase()

    private suspend fun pagesOwner(a: CloudAccount, name: String): String? =
        pagesProject(a, name)
            .obj("deployment_configs")
            ?.obj("production")
            ?.obj("env_vars")
            ?.obj("MLM_TGP_ID")
            ?.str("value")
            ?.takeIf { it.isNotBlank() }

    private suspend fun pagesDelete(a: CloudAccount, name: String) {
        try {
            api.sendJson(a, "DELETE", "/accounts/${a.accountId}/pages/projects/$name")
        } catch (e: TgApiException) {
            if (e.kind != TgApiException.Kind.NOT_FOUND) throw e
        }
    }

    private suspend fun pagesNames(a: CloudAccount): List<String> {
        val arr = api.sendJson(a, "GET", "/accounts/${a.accountId}/pages/projects").json.arr("result") ?: return emptyList()
        return arr.mapNotNull { (it as? JsonObject)?.str("name") }.filter { it.startsWith(TgLink.PREFIX) }
    }

    private suspend fun fetchZones(a: CloudAccount): List<TgZone> {
        val arr = api.sendJson(a, "GET", "/zones?account.id=${a.accountId}&per_page=50").json.arr("result")
            ?: return emptyList()
        return arr.mapNotNull { el ->
            val z = el as? JsonObject ?: return@mapNotNull null
            val name = z.str("name").lowercase().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val ns = z.arr("name_servers")?.mapNotNull { (it as? JsonPrimitive)?.content?.takeIf { s -> s.isNotBlank() } }
                .orEmpty()
            TgZone(z.str("id"), name, z.str("status"), ns)
        }.sortedWith(compareByDescending<TgZone> { it.active }.thenBy { it.name })
    }

    private data class DnsRec(val id: String, val comment: String)

    private suspend fun fetchDnsRecords(a: CloudAccount, zoneId: String, host: String): List<DnsRec> {
        val arr = api.sendJson(a, "GET", "/zones/$zoneId/dns_records?name=$host&per_page=20").json.arr("result")
            ?: return emptyList()
        return arr.mapNotNull { el ->
            val r = el as? JsonObject ?: return@mapNotNull null
            DnsRec(r.str("id"), r.str("comment"))
        }
    }

    private suspend fun attachWorkerDomain(a: CloudAccount, host: String, script: String, zoneId: String): String? {
        val body = buildJsonObject {
            put("environment", "production")
            put("hostname", host)
            put("service", script)
            put("zone_id", zoneId)
        }.toString()
        return api.sendJson(a, "PUT", "/accounts/${a.accountId}/workers/domains", body, retries = 1)
            .json.obj("result")?.str("id")?.takeIf { it.isNotBlank() }
    }

    private suspend fun detachWorkerDomain(a: CloudAccount, domainId: String) {
        try {
            api.sendJson(a, "DELETE", "/accounts/${a.accountId}/workers/domains/$domainId")
        } catch (e: TgApiException) {
            if (e.kind != TgApiException.Kind.NOT_FOUND) throw e
        }
    }

    private suspend fun attachPagesDomain(a: CloudAccount, project: String, host: String) {
        val body = buildJsonObject { put("name", host) }.toString()
        try {
            api.sendJson(a, "POST", "/accounts/${a.accountId}/pages/projects/$project/domains", body)
        } catch (e: TgApiException) {
            if (e.kind != TgApiException.Kind.CONFLICT) throw e
        }
    }

    private suspend fun detachPagesDomain(a: CloudAccount, project: String, host: String) {
        try {
            api.sendJson(a, "DELETE", "/accounts/${a.accountId}/pages/projects/$project/domains/$host")
        } catch (e: TgApiException) {
            if (e.kind != TgApiException.Kind.NOT_FOUND) throw e
        }
    }

    private suspend fun waitPagesDomain(a: CloudAccount, project: String, host: String) {
        repeat(DEPLOY_POLLS) { i ->
            val status = try {
                api.sendJson(a, "GET", "/accounts/${a.accountId}/pages/projects/$project/domains/$host")
                    .json.obj("result")?.str("status").orEmpty()
            } catch (e: TgApiException) {
                if (e.kind == TgApiException.Kind.RATE_LIMIT) throw e
                ""
            }
            if (status == "active") return
            if (i < DEPLOY_POLLS - 1) delay(DEPLOY_PAUSE_MS)
        }
    }

    private suspend fun createPagesCname(a: CloudAccount, zoneId: String, host: String, target: String, serviceId: String): String? {
        val body = buildJsonObject {
            put("type", "CNAME")
            put("name", host)
            put("content", target)
            put("proxied", true)
            put("ttl", 1)
            put("comment", DNS_COMMENT + serviceId)
        }.toString()
        return api.sendJson(a, "POST", "/zones/$zoneId/dns_records", body)
            .json.obj("result")?.str("id")?.takeIf { it.isNotBlank() }
    }

    private suspend fun deleteOurDnsRecord(a: CloudAccount, zoneId: String, recordId: String, serviceId: String) {
        val rec = try {
            api.sendJson(a, "GET", "/zones/$zoneId/dns_records/$recordId").json.obj("result")
        } catch (e: TgApiException) {
            if (e.kind == TgApiException.Kind.NOT_FOUND) return
            throw e
        } ?: return
        if (rec.str("comment") != DNS_COMMENT + serviceId) return
        try {
            api.sendJson(a, "DELETE", "/zones/$zoneId/dns_records/$recordId")
        } catch (e: TgApiException) {
            if (e.kind != TgApiException.Kind.NOT_FOUND) throw e
        }
    }

    private suspend fun removeDomain(a: CloudAccount, service: TgService, domain: TgDomain) {
        if (service.method == TgMethod.WORKERS) {
            domain.domainId?.let { detachWorkerDomain(a, it) }
        } else {
            detachPagesDomain(a, service.resource, domain.host)
            domain.recordId?.let { deleteOurDnsRecord(a, domain.zoneId, it, service.id) }
        }
    }

    private suspend fun updateRelay(a: CloudAccount, service: TgService, script: String): Boolean =
        when (service.method) {
            TgMethod.WORKERS -> {
                workersUpload(a, service.resource, script, service.secret, service.id)
                true
            }
            TgMethod.PAGES -> waitPagesDeployed(a, service.resource, pagesDeploy(a, service.resource, script))
        }

    private suspend fun ownerOf(a: CloudAccount, service: TgService): String? =
        if (service.method == TgMethod.WORKERS) workersOwner(a, service.resource)
        else pagesOwner(a, service.resource)

    // ---- Helpers ----

    private fun accountFor(service: TgService, markLost: Boolean = true): CloudAccount? {
        val account = CloudRuntime.accounts.value.firstOrNull { it.id == service.accountId }
        if (account == null) {
            if (markLost) fail(service.id, TgState.LOST, "no_account")
            return null
        }
        if (account.accountId != service.cfAccountId) {
            if (markLost) fail(service.id, TgState.LOST, "other_account")
            return null
        }
        return account
    }

    private fun launchOp(op: TgOp, serviceId: String?, block: suspend () -> Unit): Boolean {
        if (!running.compareAndSet(false, true)) return false
        TgProxyRuntime.setProgress(TgProgress(serviceId, op, TgStep.ACCOUNT))
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice("unexpected")
            } finally {
                TgProxyRuntime.setProgress(null)
                running.set(false)
            }
        }
        return true
    }

    private fun setProgress(id: String?, op: TgOp, step: TgStep) {
        TgProxyRuntime.setProgress(TgProgress(id, op, step))
    }

    private fun update(id: String, change: (TgService) -> TgService) = TgProxyRuntime.putService(id, change)

    private fun fail(id: String, state: TgState, reason: String, until: Long = 0L) {
        update(id) { it.copy(state = state, reason = reason, blockedUntil = until, updatedAt = clock()) }
    }

    private fun failApi(id: String, e: TgApiException, created: Boolean) {
        val resumable = if (created) TgState.PARTIAL else TgState.FAILED
        when (e.kind) {
            TgApiException.Kind.RATE_LIMIT -> fail(id, TgState.ACTION, "rate_limited", until = e.until)
            TgApiException.Kind.PERMISSION -> fail(id, TgState.ACTION, "no_permission" + (e.cf?.let { ":$it" } ?: ""))
            TgApiException.Kind.AUTH -> fail(id, TgState.LOST, "auth")
            TgApiException.Kind.NETWORK -> fail(id, resumable, "network")
            TgApiException.Kind.SERVER -> fail(id, resumable, "server:${e.http}")
            else -> fail(id, resumable, "rejected:${e.http}" + (e.cf?.let { ":$it" } ?: ""))
        }
    }

    private fun domainNotice(e: TgApiException) {
        when (e.kind) {
            TgApiException.Kind.PERMISSION -> notice("domain_permission")
            TgApiException.Kind.CONFLICT -> notice("domain_taken")
            else -> noticeFor(e)
        }
    }

    private fun noticeFor(e: TgApiException) {
        when (e.kind) {
            TgApiException.Kind.RATE_LIMIT -> notice("rate_limited", e.until)
            TgApiException.Kind.PERMISSION -> notice("no_permission")
            TgApiException.Kind.AUTH -> notice("auth")
            TgApiException.Kind.NETWORK -> notice("network")
            else -> notice("failed", e.http.toLong())
        }
    }

    private fun notice(code: String, arg: Long = 0L) = TgProxyRuntime.emitNotice(code, arg)

    private fun activeProxyPort(): Int? =
        if (VpnManager.deviceVpnActive() || VpnManager.status.value.state == ConnectionState.Connected) {
            socksPortProvider()
        } else {
            null
        }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
    private fun JsonObject.str(key: String): String =
        runCatching { (this[key] as? JsonPrimitive)?.content }.getOrNull().orEmpty()

    companion object {
        const val MAX_PER_METHOD = 3
        private const val COMPATIBILITY_DATE = "2024-09-23"
        private const val DNS_COMMENT = "narcic-tgp:"
        private val RESUMABLE = setOf(TgState.BUILDING, TgState.PARTIAL, TgState.FAILED, TgState.ACTION)
        private const val DEPLOY_POLLS = 10
        private const val DEPLOY_PAUSE_MS = 3_000L
        private const val TEST_ATTEMPTS = 6
        private const val TEST_PAUSE_MS = 4_000L
        private const val TEST_WINDOW_MS = 90_000L

        private val DEFAULT_CF_IPS = listOf(
            "104.16.132.229",
            "104.17.147.22",
            "172.64.155.134",
            "188.114.96.3",
            "188.114.97.3",
            "162.159.135.42",
        )
    }
}
