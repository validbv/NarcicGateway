package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.config.WindscribeProfile
import dev.valid7996.narcicgeteway.domain.config.WindscribeProtocol
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import dev.valid7996.narcicgeteway.domain.tunnelbear.OpenVpnSplitRelay
import dev.valid7996.narcicgeteway.platform.tcpConnectMillis
import dev.valid7996.narcicgeteway.platform.udpProbeMillis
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.Socket

/**
 * Coordinates Windscribe authentication, 2FA/CAPTCHA challenge resolution, account/server sync,
 * credential provisioning (WireGuard X25519 registration & OpenVPN templates), runtime split relay
 * preparation, and latency probing across both Android and Desktop.
 */
object WindscribeSessionManager {
    private val authLock = Mutex()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private class PendingLogin(
        val username: String,
        val password: String,
        val twoFa: String,
        val token: String,
    )

    @Volatile
    private var pendingLogin: PendingLogin? = null

    suspend fun login(
        username: String,
        password: String,
        twoFa: String,
        syncServers: suspend (List<WindscribeProfile>) -> Unit,
    ): WindscribeAccount = authLock.withLock {
        val cleanUser = username.trim()
        if (cleanUser.isBlank() || password.isEmpty()) {
            val msg = WindscribeErrorMessages.localized(WindscribeError.AUTH)
            WindscribeRuntime.setError(msg)
            throw WindscribeException(WindscribeError.AUTH, msg)
        }
        WindscribeRuntime.setBusy(true)
        WindscribeRuntime.setError(null)
        WindscribeRuntime.setChallenge(null)
        try {
            val tok = WindscribeApiClient.authTokenLogin(cleanUser)
            if (!tok.asciiCaptcha.isNullOrBlank()) {
                pendingLogin = PendingLogin(cleanUser, password, twoFa.trim(), tok.token)
                WindscribeRuntime.setChallenge(
                    WindscribeLoginChallenge(asciiArt = tok.asciiCaptcha, token = tok.token, wrongPreviousAnswer = false),
                )
                throw WindscribeException(
                    WindscribeError.CAPTCHA,
                    "کد امنیتی (کپچا) را وارد کنید",
                )
            }
            val account = completeLogin(PendingLogin(cleanUser, password, twoFa.trim(), tok.token), "", syncServers)
            pendingLogin = null
            account
        } catch (e: WindscribeException) {
            if (e.error != WindscribeError.CAPTCHA || WindscribeRuntime.challenge.value == null) {
                WindscribeRuntime.setError(e.message)
            }
            throw e
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            val msg = e.message ?: WindscribeErrorMessages.localized(WindscribeError.NETWORK)
            WindscribeRuntime.setError(msg)
            throw WindscribeException(WindscribeError.NETWORK, msg)
        } finally {
            WindscribeRuntime.setBusy(false)
        }
    }

    suspend fun submitCaptcha(
        answer: String,
        syncServers: suspend (List<WindscribeProfile>) -> Unit,
    ): WindscribeAccount = authLock.withLock {
        val pending = pendingLogin ?: throw WindscribeException(
            WindscribeError.CAPTCHA,
            WindscribeErrorMessages.localized(WindscribeError.CAPTCHA),
        )
        WindscribeRuntime.setBusy(true)
        WindscribeRuntime.setError(null)
        try {
            val account = completeLogin(pending, answer.trim(), syncServers)
            pendingLogin = null
            WindscribeRuntime.setChallenge(null)
            account
        } catch (e: WindscribeException) {
            if (e.error == WindscribeError.CAPTCHA) {
                val fresh = runCatching { WindscribeApiClient.authTokenLogin(pending.username) }.getOrNull()
                if (fresh != null && !fresh.asciiCaptcha.isNullOrBlank()) {
                    pendingLogin = PendingLogin(pending.username, pending.password, pending.twoFa, fresh.token)
                    WindscribeRuntime.setChallenge(
                        WindscribeLoginChallenge(asciiArt = fresh.asciiCaptcha, token = fresh.token, wrongPreviousAnswer = true),
                    )
                } else {
                    WindscribeRuntime.setError(e.message)
                }
            } else {
                pendingLogin = null
                WindscribeRuntime.setChallenge(null)
                WindscribeRuntime.setError(e.message)
            }
            throw e
        } finally {
            WindscribeRuntime.setBusy(false)
        }
    }

    suspend fun refreshCaptcha(): WindscribeLoginChallenge? = authLock.withLock {
        val pending = pendingLogin ?: return@withLock null
        WindscribeRuntime.setBusy(true)
        try {
            val fresh = WindscribeApiClient.authTokenLogin(pending.username)
            if (!fresh.asciiCaptcha.isNullOrBlank()) {
                pendingLogin = PendingLogin(pending.username, pending.password, pending.twoFa, fresh.token)
                val ch = WindscribeLoginChallenge(asciiArt = fresh.asciiCaptcha, token = fresh.token, wrongPreviousAnswer = false)
                WindscribeRuntime.setChallenge(ch)
                ch
            } else {
                WindscribeRuntime.setChallenge(null)
                null
            }
        } finally {
            WindscribeRuntime.setBusy(false)
        }
    }

    fun cancelChallenge() {
        pendingLogin = null
        WindscribeRuntime.setChallenge(null)
        WindscribeRuntime.setError(null)
    }

    private suspend fun completeLogin(
        pending: PendingLogin,
        captchaAnswer: String,
        syncServers: suspend (List<WindscribeProfile>) -> Unit,
    ): WindscribeAccount {
        val loggedIn = WindscribeApiClient.login(
            username = pending.username,
            password = pending.password,
            twoFa = pending.twoFa,
            secureToken = pending.token,
            captchaSolution = captchaAnswer,
        )
        WindscribeRuntime.upsertAccount(loggedIn, makeActive = true)
        WindscribeRuntime.setEmailSent(false)
        val synced = refreshAccountAndSync(loggedIn, syncServers)
        return synced.first
    }

    suspend fun refreshAccountAndSync(
        account: WindscribeAccount,
        syncServers: suspend (List<WindscribeProfile>) -> Unit,
    ): Pair<WindscribeAccount, Int> {
        if (!account.sessionValid || account.sessionAuthHash.isBlank()) {
            throw WindscribeException(WindscribeError.SESSION_EXPIRED, WindscribeErrorMessages.localized(WindscribeError.SESSION_EXPIRED))
        }
        val refreshed = try {
            WindscribeApiClient.session(account.sessionAuthHash)
        } catch (e: WindscribeException) {
            if (e.error == WindscribeError.SESSION_EXPIRED) {
                WindscribeRuntime.invalidateAccount(account.id)
            }
            throw e
        }
        WindscribeRuntime.upsertAccount(refreshed, makeActive = WindscribeRuntime.activeAccountId.value == account.id)
        val (servers, ports) = WindscribeApiClient.fetchCatalog(refreshed.sessionAuthHash, refreshed)
        WindscribeRuntime.updatePortMap(ports)
        if (servers.isNotEmpty()) {
            syncServers(servers)
        }
        return refreshed to servers.size
    }

    suspend fun logoutAccount(accountId: String) = authLock.withLock {
        val account = WindscribeRuntime.accounts.value.firstOrNull { it.id == accountId }
        if (account != null && account.sessionAuthHash.isNotBlank()) {
            runCatching { WindscribeApiClient.deleteSession(account.sessionAuthHash) }
        }
        WindscribeRuntime.removeAccount(accountId)
    }

    /**
     * Resolves an Xray configuration JSON for the selected Windscribe server & active account,
     * registering WireGuard X25519 keys or fetching OpenVPN credentials automatically as needed.
     */
    suspend fun prepareXrayConfig(
        profile: WindscribeProfile,
        options: XrayJsonBuilder.BuildOptions,
        availableServers: () -> List<WindscribeProfile> = { emptyList() },
        syncServers: suspend (List<WindscribeProfile>) -> Unit = {},
    ): String {
        val account = WindscribeRuntime.activeAccount()
            ?: throw WindscribeException(WindscribeError.AUTH, WindscribeErrorMessages.localized(WindscribeError.AUTH))
        if (!account.sessionValid || account.sessionAuthHash.isBlank()) {
            throw WindscribeException(WindscribeError.SESSION_EXPIRED, WindscribeErrorMessages.localized(WindscribeError.SESSION_EXPIRED))
        }
        if (account.status != 1) {
            throw WindscribeException(WindscribeError.ACCOUNT_UNAVAILABLE, WindscribeErrorMessages.localized(WindscribeError.ACCOUNT_UNAVAILABLE))
        }
        if (!account.premium && account.remainingBytes == 0L) {
            throw WindscribeException(WindscribeError.QUOTA, WindscribeErrorMessages.localized(WindscribeError.QUOTA))
        }

        // Resolve curated placeholder or stale node into a live datacenter server with real keys/IPs.
        var node = profile
        if (node.primaryEndpointIp(WindscribeRuntime.protocol.value).isBlank() ||
            (node.wgPublicKey.isBlank() && node.ovpnX509.isBlank())
        ) {
            val cachedMatch = findMatchingServer(node, availableServers())
            if (cachedMatch != null) {
                node = cachedMatch
            } else {
                val (refreshedAcc, _) = refreshAccountAndSync(account, syncServers)
                val syncedMatch = findMatchingServer(node, availableServers())
                if (syncedMatch != null) {
                    node = syncedMatch
                } else {
                    val liveCatalog = WindscribeApiClient.fetchCatalog(refreshedAcc.sessionAuthHash, refreshedAcc).first
                    node = findMatchingServer(node, liveCatalog) ?: liveCatalog.firstOrNull()
                        ?: throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG))
                }
            }
        }

        val globalProto = WindscribeRuntime.protocol.value
        val resolvedProto = node.resolvedProtocol(globalProto)
        val useAwg = resolvedProto == WindscribeProtocol.AMNEZIA_WG ||
            (resolvedProto == WindscribeProtocol.WIREGUARD && WindscribeRuntime.useAwgObfuscation.value)

        return when (resolvedProto) {
            WindscribeProtocol.WIREGUARD, WindscribeProtocol.AMNEZIA_WG, WindscribeProtocol.AUTO -> {
                if (!node.canRunWireGuard()) {
                    buildOpenVpnForNode(account, node, WindscribeProtocol.OPENVPN_TCP, options)
                } else {
                    val creds = ensureWireGuardCreds(account)
                    val wgPort = WindscribeRuntime.portMap.value.preferredPort(
                        WindscribeProtocol.WIREGUARD,
                        WindscribeRuntime.preferredWgPort.value,
                    )
                    WindscribeConfigBuilder.buildWireGuardXrayJson(
                        profile = node,
                        wgCreds = creds,
                        options = options,
                        useAmneziaObfuscation = useAwg,
                        portOverride = wgPort,
                    )
                }
            }
            WindscribeProtocol.OPENVPN_TCP, WindscribeProtocol.OPENVPN_UDP -> {
                buildOpenVpnForNode(account, node, resolvedProto, options)
            }
        }
    }

    private suspend fun buildOpenVpnForNode(
        account: WindscribeAccount,
        node: WindscribeProfile,
        protocol: WindscribeProtocol,
        options: XrayJsonBuilder.BuildOptions,
    ): String {
        val creds = ensureOpenVpnCreds(account)
        val port = WindscribeRuntime.portMap.value.preferredPort(protocol)
        return WindscribeConfigBuilder.buildOpenVpnXrayJson(
            profile = node,
            ovpnCreds = creds,
            protocol = protocol,
            options = options,
            targetHost = node.primaryEndpointIp(protocol),
            targetPort = port,
        )
    }

    private suspend fun ensureWireGuardCreds(account: WindscribeAccount): WindscribeWireGuardCredentials {
        val cached = WindscribeRuntime.wgCredentials(account.id)
        if (cached != null && cached.presharedKey.isNotBlank() && cached.hashedCidr.isNotEmpty()) {
            return cached
        }
        val fresh = try {
            WindscribeApiClient.initWireGuard(
                token = account.sessionAuthHash,
                existingPrivateKey = cached?.privateKey,
                deviceId = WindscribeRuntime.deviceInstallId(),
                forceInit = false,
            )
        } catch (_: Throwable) {
            WindscribeApiClient.initWireGuard(
                token = account.sessionAuthHash,
                existingPrivateKey = null,
                deviceId = WindscribeRuntime.deviceInstallId(),
                forceInit = true,
            )
        }
        WindscribeRuntime.saveWgCredentials(account.id, fresh)
        return fresh
    }

    private suspend fun ensureOpenVpnCreds(account: WindscribeAccount): WindscribeOvpnCredentials {
        val cached = WindscribeRuntime.ovpnCredentials(account.id)
        if (cached != null && cached.username.isNotBlank() && cached.password.isNotBlank() && cached.template.contains("<ca>")) {
            return cached
        }
        val fresh = WindscribeApiClient.fetchOpenVpnCredentialsAndTemplate(account.sessionAuthHash)
        WindscribeRuntime.saveOvpnCredentials(account.id, fresh)
        return fresh
    }

    private fun findMatchingServer(target: WindscribeProfile, candidates: List<WindscribeProfile>): WindscribeProfile? {
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { it.serverId == target.serverId && it.wgPublicKey.isNotBlank() }
            ?: candidates.firstOrNull { it.dcId.isNotBlank() && it.dcId == target.dcId && it.wgPublicKey.isNotBlank() }
            ?: candidates.firstOrNull {
                it.countryCode.equals(target.countryCode, ignoreCase = true) &&
                    it.cityName.equals(target.cityName, ignoreCase = true) &&
                    it.wgPublicKey.isNotBlank()
            }
            ?: candidates.firstOrNull { it.countryCode.equals(target.countryCode, ignoreCase = true) && it.wgPublicKey.isNotBlank() }
    }

    /**
     * Measures endpoint reachability/RTT for Windscribe servers:
     * - For WireGuard/AWG endpoints (`ip3`), sends a WireGuard-sized initiation UDP datagram probe
     *   and falls back to TCP on `ip2` (`ovpnTcpPort`) if filtered.
     * - For OpenVPN endpoints (`ip2`), measures TCP connect latency directly.
     */
    suspend fun probeServer(profile: VpnProfile): Long = withContext(Dispatchers.IO) {
        val ws = profile.windscribeSettings() ?: return@withContext -1L
        val activeProto = ws.resolvedProtocol(WindscribeRuntime.protocol.value)
        if (activeProto == WindscribeProtocol.OPENVPN_TCP) {
            val host = ws.ip2.ifBlank { ws.ip }.ifBlank { ws.hostname }
            if (host.isBlank()) return@withContext -1L
            return@withContext tcpConnectMillis(host, ws.ovpnTcpPort, 2_500)
        }
        val wgHost = ws.ip3.ifBlank { ws.hostname }
        val wgProbePayload = ByteArray(148).apply { this[0] = 1 }
        val udpMs = if (wgHost.isNotBlank()) udpProbeMillis(wgHost, ws.wgPort, wgProbePayload, 2_000) else -1L
        if (udpMs > 0L) return@withContext udpMs
        val tcpHost = ws.ip2.ifBlank { wgHost }
        if (tcpHost.isBlank()) -1L else tcpConnectMillis(tcpHost, ws.ovpnTcpPort, 2_200)
    }

    suspend fun probeBatch(
        profiles: List<VpnProfile>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Map<String, Long> = coroutineScope {
        val sem = Semaphore(10)
        val total = profiles.size
        val doneCounter = java.util.concurrent.atomic.AtomicInteger(0)
        profiles.map { p ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    val ms = runCatching { probeServer(p) }.getOrDefault(-1L)
                    val done = doneCounter.incrementAndGet()
                    onProgress(done, total)
                    p.id to ms
                }
            }
        }.awaitAll().toMap()
    }
}

/**
 * Wraps Windscribe TCP OpenVPN outbounds inside [OpenVpnSplitRelay] on runtime session startup
 * when `WindscribeRuntime.useSplitTcp` is enabled, without modifying stored profile configs.
 */
object WindscribeSessionHelper {
    data class PreparedSession(
        val configJson: String,
        val relay: OpenVpnSplitRelay?,
        val upstreamHosts: Set<String>,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val compactJson = Json { encodeDefaults = false }

    fun prepareSession(
        xrayConfigJson: String,
        protectSocket: (Socket) -> Boolean = { true },
    ): PreparedSession {
        if (!WindscribeRuntime.useSplitTcp.value) return PreparedSession(xrayConfigJson, null, emptySet())
        val root = runCatching { json.parseToJsonElement(xrayConfigJson) as? JsonObject }.getOrNull()
            ?: return PreparedSession(xrayConfigJson, null, emptySet())
        val outbounds = root["outbounds"] as? JsonArray ?: return PreparedSession(xrayConfigJson, null, emptySet())

        var targetHost: String? = null
        var targetPort: Int? = null
        for (el in outbounds) {
            val ob = el as? JsonObject ?: continue
            if ((ob["protocol"] as? JsonPrimitive)?.contentOrNull != "singbox") continue
            val cfg = (ob["settings"] as? JsonObject)?.get("config") as? JsonObject ?: continue
            val eps = (cfg["endpoints"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            for (ep in eps) {
                val type = (ep["type"] as? JsonPrimitive)?.contentOrNull
                val tag = (ep["tag"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val net = (ep["network"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                if (type == "openvpn-client" && tag.contains("Windscribe", ignoreCase = true) && net.equals("tcp", ignoreCase = true)) {
                    targetHost = (ep["server"] as? JsonPrimitive)?.contentOrNull
                    targetPort = (ep["server_port"] as? JsonPrimitive)?.intOrNull
                    break
                }
            }
        }
        if (targetHost.isNullOrBlank() || targetPort == null || targetHost == "127.0.0.1") {
            return PreparedSession(xrayConfigJson, null, emptySet())
        }

        val relay = OpenVpnSplitRelay(
            hosts = listOf(targetHost),
            port = targetPort,
            protectSocket = protectSocket,
        )
        return try {
            relay.start()
            val rewrittenOutbounds = buildJsonArray {
                for (el in outbounds) {
                    val ob = el as? JsonObject
                    if (ob == null || (ob["protocol"] as? JsonPrimitive)?.contentOrNull != "singbox") {
                        add(el)
                        continue
                    }
                    val settings = ob["settings"] as? JsonObject
                    val cfg = settings?.get("config") as? JsonObject
                    val eps = cfg?.get("endpoints") as? JsonArray
                    if (cfg == null || eps == null) {
                        add(el)
                        continue
                    }
                    val newEps = buildJsonArray {
                        for (epEl in eps) {
                            val ep = epEl as? JsonObject
                            val tag = (ep?.get("tag") as? JsonPrimitive)?.contentOrNull.orEmpty()
                            if (ep != null && tag.contains("Windscribe", ignoreCase = true)) {
                                add(
                                    buildJsonObject {
                                        ep.forEach { (k, v) ->
                                            when (k) {
                                                "server" -> put("server", "127.0.0.1")
                                                "server_port" -> put("server_port", relay.localPort)
                                                else -> put(k, v)
                                            }
                                        }
                                    },
                                )
                            } else {
                                add(epEl)
                            }
                        }
                    }
                    val newCfg = buildJsonObject {
                        cfg.forEach { (k, v) -> if (k == "endpoints") put("endpoints", newEps) else put(k, v) }
                    }
                    val newSettings = buildJsonObject {
                        settings.forEach { (k, v) -> if (k == "config") put("config", newCfg) else put(k, v) }
                    }
                    add(
                        buildJsonObject {
                            ob.forEach { (k, v) -> if (k == "settings") put("settings", newSettings) else put(k, v) }
                        },
                    )
                }
            }
            val rewritten = buildJsonObject {
                root.forEach { (k, v) -> if (k == "outbounds") put("outbounds", rewrittenOutbounds) else put(k, v) }
            }
            LogBus.append("I/windscribe OpenVPN TCP split relay active -> $targetHost:$targetPort via 127.0.0.1:${relay.localPort}")
            PreparedSession(
                configJson = compactJson.encodeToString(JsonObject.serializer(), rewritten),
                relay = relay,
                upstreamHosts = setOf(targetHost),
            )
        } catch (t: Throwable) {
            runCatching { relay.close() }
            throw t
        }
    }
}
