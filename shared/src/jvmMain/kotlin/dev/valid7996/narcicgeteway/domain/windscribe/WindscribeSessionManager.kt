package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.config.WindscribeProfile
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Coordinates Windscribe auth (with 2FA & ASCII CAPTCHA), `assets/serverlist/mob-v2` live inventory sync,
 * X25519 WireGuard key registration (`WgConfigs/init` + `HashedCIDR`), `WgXrayConfig` generation,
 * and Blackdey-style real WireGuard tunnel ping probing (`WgProbe` + `LivePing`).
 */
object WindscribeSessionManager {
    private val authLock = Mutex()
    private val wgCredsLock = Mutex()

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
    ): WindscribeAccount = authLock.withLock(null) {
        val cleanUser = username.trim()
        if (cleanUser.isBlank() || password.isEmpty()) {
            val msg = trRuntime(
                "Enter username and password.",
                "نام کاربری و رمز را وارد کنید.",
                "أدخل اسم المستخدم وكلمة المرور.",
                "Introduce usuario y contraseña.",
                "Введите логин и пароль.",
                "请输入用户名和密码。",
            )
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
                    trRuntime(
                        "Enter the characters shown in the ASCII challenge.",
                        "کد داخل تصویر متنی را وارد کنید.",
                        "أدخل الرمز الظاهر في صورة النص.",
                        "Introduce el código de la imagen de texto.",
                        "Введите код с текстовой капчи.",
                        "请输入字符验证码内容。",
                    ),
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
            val msg = e.message ?: WindscribeErrorMessages.UNREACHABLE_FA
            WindscribeRuntime.setError(msg)
            throw WindscribeException(WindscribeError.NETWORK, msg)
        } finally {
            WindscribeRuntime.setBusy(false)
        }
    }

    suspend fun submitCaptcha(
        answer: String,
        syncServers: suspend (List<WindscribeProfile>) -> Unit,
    ): WindscribeAccount = authLock.withLock(null) {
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

    suspend fun refreshCaptcha(): WindscribeLoginChallenge? = authLock.withLock(null) {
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

    /** Lightweight quota/status check on page open (matches Blackdey `Windscribe.refresh`). */
    suspend fun refreshSessionOnly(): WindscribeAccount? {
        val active = WindscribeRuntime.activeAccount() ?: return null
        if (!active.sessionValid || active.sessionAuthHash.isBlank()) return active
        return try {
            val refreshed = WindscribeApiClient.session(active.sessionAuthHash)
            WindscribeRuntime.upsertAccount(refreshed, makeActive = true)
            refreshed
        } catch (e: WindscribeException) {
            if (e.error == WindscribeError.SESSION_EXPIRED) {
                WindscribeRuntime.invalidateAccount(active.id)
            }
            throw e
        }
    }

    /** Full sync: refreshes Session quota -> fetches `assets/serverlist/mob-v2` -> registers `WgConfigs/init`. */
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
        if (refreshed.status != 0 && refreshed.status != 1) {
            throw WindscribeException(WindscribeError.QUOTA, WindscribeErrorMessages.localized(WindscribeError.QUOTA))
        }
        val servers = WindscribeApiClient.fetchServerList(
            premium = refreshed.premium,
            locHash = refreshed.locHash,
            alc = refreshed.alc.toSet(),
        )
        if (servers.isEmpty()) {
            throw WindscribeException(
                WindscribeError.PROTOCOL,
                trRuntime(
                    "Windscribe returned no free locations.",
                    "Windscribe مکان رایگانی برنگرداند.",
                    "لم يُرجع Windscribe أي مواقع مجانية.",
                    "Windscribe no devolvió ubicaciones gratuitas.",
                    "Windscribe не вернул бесплатных локаций.",
                    "Windscribe 未返回免费节点。",
                ),
            )
        }
        // Provision WireGuard key & PSK immediately so connect and real ping work without extra roundtrips.
        ensureWireGuardCreds(refreshed)
        syncServers(servers)
        return refreshed to servers.size
    }

    /** Unsigned `assets/serverlist/mob-v2/0/0` sync usable even before signing in. */
    suspend fun syncPublicFreeServers(syncServers: suspend (List<WindscribeProfile>) -> Unit): Int {
        val servers = WindscribeApiClient.fetchServerList(premium = false, locHash = "0")
        if (servers.isNotEmpty()) syncServers(servers)
        return servers.size
    }

    suspend fun logoutAccount(accountId: String) = authLock.withLock(null) {
        val account = WindscribeRuntime.accounts.value.firstOrNull { it.id == accountId }
        if (account != null && account.sessionAuthHash.isNotBlank()) {
            runCatching { WindscribeApiClient.deleteSession(account.sessionAuthHash) }
        }
        WindscribeRuntime.removeAccount(accountId)
    }

    suspend fun prepareXrayConfig(
        profile: WindscribeProfile,
        options: XrayJsonBuilder.BuildOptions,
        socksPort: Int = LocalPorts.XRAY_SOCKS,
        availableServers: () -> List<WindscribeProfile> = { emptyList() },
        syncServers: suspend (List<WindscribeProfile>) -> Unit = {},
    ): String {
        val useJunk = WindscribeRuntime.isIranJunkEnabled()
        if (profile.hasInlineWireGuard()) {
            val params = WindscribeConfigBuilder.resolveParams(
                profile = profile,
                wgCreds = null,
                portOverride = profile.resolvedWgPort(),
            )
            return WindscribeConfigBuilder.buildWireGuardXrayJson(
                params = params,
                socksPort = socksPort,
                options = options,
                useJunkPackets = useJunk,
            )
        }

        val account = WindscribeRuntime.activeAccount()
            ?: throw WindscribeException(WindscribeError.AUTH, WindscribeErrorMessages.localized(WindscribeError.AUTH))
        if (!account.sessionValid || account.sessionAuthHash.isBlank()) {
            throw WindscribeException(WindscribeError.SESSION_EXPIRED, WindscribeErrorMessages.localized(WindscribeError.SESSION_EXPIRED))
        }
        if (account.status != 0 && account.status != 1) {
            throw WindscribeException(WindscribeError.QUOTA, WindscribeErrorMessages.localized(WindscribeError.QUOTA))
        }
        if (!account.premium && account.remainingBytes == 0L) {
            throw WindscribeException(WindscribeError.QUOTA, WindscribeErrorMessages.localized(WindscribeError.QUOTA))
        }

        var node = profile
        if (!node.canRunWireGuard()) {
            val cachedMatch = findMatchingServer(node, availableServers())
            if (cachedMatch != null) {
                node = cachedMatch
            } else {
                val (refreshedAcc, _) = refreshAccountAndSync(account, syncServers)
                val syncedMatch = findMatchingServer(node, availableServers())
                node = syncedMatch ?: WindscribeApiClient.fetchServerList(
                    premium = refreshedAcc.premium,
                    locHash = refreshedAcc.locHash,
                    alc = refreshedAcc.alc.toSet(),
                ).let { live -> findMatchingServer(node, live) ?: live.firstOrNull() }
                    ?: throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG))
            }
        }

        val wgCreds = ensureWireGuardCreds(account)
        val params = resolveTunnelParamsWithConnectFallback(account, node, wgCreds)
        return WindscribeConfigBuilder.buildWireGuardXrayJson(
            params = params,
            socksPort = socksPort,
            options = options,
            useJunkPackets = useJunk,
        )
    }

    private suspend fun resolveTunnelParamsWithConnectFallback(
        account: WindscribeAccount,
        node: WindscribeProfile,
        wgCreds: WindscribeWireGuardCredentials,
    ): WindscribeConfigBuilder.TunnelParams {
        val wgPort = WindscribeRuntime.portMap.value.preferredPort(
            dev.valid7996.narcicgeteway.domain.config.WindscribeProtocol.WIREGUARD,
            WindscribeRuntime.preferredWgPort.value,
        )
        val derived = wgCreds.hashedCidr.firstOrNull()?.let { cidr ->
            runCatching { WindscribeApiClient.deriveWireGuardAddress(wgCreds.publicKey, cidr) }.getOrNull()
        }
        val (address, dns) = if (derived != null) {
            derived to WindscribeApiClient.DEFAULT_DNS
        } else {
            WindscribeApiClient.wgConnectAddress(
                token = account.sessionAuthHash,
                publicKey = wgCreds.publicKey,
                hostname = node.hostname,
                deviceId = WindscribeRuntime.deviceInstallId(),
            )
        }
        return WindscribeConfigBuilder.resolveParams(
            profile = node,
            wgCreds = wgCreds,
            derivedAddress = address,
            dnsOverride = dns,
            portOverride = wgPort,
        )
    }

    private suspend fun ensureWireGuardCreds(account: WindscribeAccount): WindscribeWireGuardCredentials = wgCredsLock.withLock(null) {
        val cached = WindscribeRuntime.wgCredentials(account.id)
        if (cached != null && WindscribeApiClient.isWgKey(cached.privateKey) && WindscribeApiClient.isWgKey(cached.presharedKey)) {
            return@withLock cached
        }
        val fresh = WindscribeApiClient.initWireGuard(
            token = account.sessionAuthHash,
            existingPrivateKey = cached?.privateKey?.takeIf { WindscribeApiClient.isWgKey(it) }
                ?: account.wgPrivateKey.takeIf { WindscribeApiClient.isWgKey(it) },
            deviceId = WindscribeRuntime.deviceInstallId(),
            forceInit = false,
        )
        WindscribeRuntime.saveWgCredentials(account.id, fresh)
        return@withLock fresh
    }

    private fun findMatchingServer(target: WindscribeProfile, candidates: List<WindscribeProfile>): WindscribeProfile? {
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { it.serverId == target.serverId && it.canRunWireGuard() }
            ?: candidates.firstOrNull { it.dcId.isNotBlank() && it.dcId == target.dcId && it.canRunWireGuard() }
            ?: candidates.firstOrNull {
                it.countryCode.equals(target.countryCode, ignoreCase = true) &&
                    it.cityName.equals(target.cityName, ignoreCase = true) &&
                    it.canRunWireGuard()
            }
            ?: candidates.firstOrNull { it.countryCode.equals(target.countryCode, ignoreCase = true) && it.canRunWireGuard() }
    }

    /**
     * Real WireGuard latency through an ephemeral Xray userspace WireGuard tunnel (`WgProbe` + `LivePing`).
     * Requires either an imported `.conf` tunnel OR a signed-in Windscribe account (`wgCreds`).
     */
    suspend fun probeServer(profile: VpnProfile): Long {
        val ws = profile.windscribeSettings() ?: return -1L
        if (!ws.canRunWireGuard()) return -1L
        val params = if (ws.hasInlineWireGuard()) {
            WindscribeConfigBuilder.resolveParams(ws, wgCreds = null, portOverride = ws.resolvedWgPort())
        } else {
            val account = WindscribeRuntime.activeAccount()?.takeIf { it.sessionValid && it.sessionAuthHash.isNotBlank() }
                ?: return -1L
            val creds = runCatching { ensureWireGuardCreds(account) }.getOrNull() ?: return -1L
            runCatching { resolveTunnelParamsWithConnectFallback(account, ws, creds) }.getOrNull() ?: return -1L
        }
        val useJunk = WindscribeRuntime.isIranJunkEnabled()
        return WindscribeLatencyProbe.measureRealTunnelDelay(
            buildProbeJson = { port ->
                WindscribeConfigBuilder.buildProbeXrayJson(
                    params = params,
                    probeSocksPort = port,
                    useJunkPackets = useJunk,
                )
            },
        )
    }

    suspend fun probeBatch(
        profiles: List<VpnProfile>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Map<String, Long> = coroutineScope {
        val sem = Semaphore(3) // matches Blackdey WgProbe.measureAll(parallel = 3)
        val total = profiles.size
        val doneCounter = AtomicInteger(0)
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
