package dev.valid7996.narcicgeteway.data.net

import dev.valid7996.narcicgeteway.domain.config.ConfigParser
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.Protocol
import dev.valid7996.narcicgeteway.domain.config.SingBoxJson
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.platform.HttpStatusException
import dev.valid7996.narcicgeteway.platform.httpCheck204
import dev.valid7996.narcicgeteway.platform.probeWireGuardTunnelHandshake
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class TunnelProtocol(val label: String) {
    OPENVPN("OpenVPN"),
    WIREGUARD("WireGuard"),
    AMNEZIAWG("AmneziaWG"),
    IKEV2("IKEv2"),
}

sealed interface RealTestResult {
    data class Success(val latencyMs: Long, val urlUsed: String = RealTestUrls.PRIMARY) : RealTestResult
    data class Timeout(val reason: String? = null) : RealTestResult
    data class Failed(val reason: String) : RealTestResult

    fun toPingMs(): Int = when (this) {
        is Success -> latencyMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        is Timeout -> PingService.TIMEOUT_PING
        is Failed -> PingService.FAILED_PING
    }

    fun shortLabel(): String = when (this) {
        is Success -> "${latencyMs} ms"
        is Timeout -> reason?.takeIf { it.isNotBlank() }?.let { "Timeout ($it)" } ?: "Timeout"
        is Failed -> if (reason.isNotBlank()) "Failed: $reason" else "Failed"
    }
}

object RealTestUrls {
    const val PRIMARY = "https://cp.cloudflare.com/generate_204"
    const val FALLBACK_1 = "https://www.google.com/generate_204"
    const val FALLBACK_2 = "https://connectivitycheck.gstatic.com/generate_204"

    val ORDERED: List<String> = listOf(PRIMARY, FALLBACK_1, FALLBACK_2)

    const val TIMEOUT_MS: Long = 5_000L
    const val HANDSHAKE_TIMEOUT_MS: Int = 2_500
}

/**
 * Platform-provided runner that brings up the real tunnel for [profile] (performing protocol-specific
 * startup/auth/TLS pre-checks), executes [runHttpTest] through the live tunnel, and tears down the
 * tunnel cleanly before returning.
 */
fun interface TunnelTestExecutor {
    suspend fun runWithTunnel(
        profile: VpnProfile,
        protocol: TunnelProtocol,
        runHttpTest: suspend (socksPort: Int?) -> RealTestResult,
    ): RealTestResult
}

object RealTestRunner {
    private val tunnelMutex = Mutex()

    fun classifyProtocol(profile: VpnProfile): TunnelProtocol? {
        val effective = profile.resolveUnsealed() ?: profile
        if (effective.isIkev2) return TunnelProtocol.IKEV2
        if (effective.isOpenVpn) return TunnelProtocol.OPENVPN

        val proto = effective.protocol.uppercase()
        if (proto == Protocol.AMNEZIAWG.name) return TunnelProtocol.AMNEZIAWG
        if (proto == Protocol.WIREGUARD.name) {
            val parsed = effective.standardLink?.let { runCatching { ConfigParser.parse(it) }.getOrNull() }
            return if (parsed != null && !parsed.awg.isEmpty) TunnelProtocol.AMNEZIAWG else TunnelProtocol.WIREGUARD
        }

        val sbJson = when (val src = effective.source) {
            is ProfileSource.SingBox -> src.json
            is ProfileSource.SingBoxConfig -> src.json
            else -> null
        }
        if (sbJson != null && containsWireGuardConfig(sbJson)) {
            val hasAwg = sbJson.contains("\"awg\"", ignoreCase = true) ||
                sbJson.contains("junk_packet_count", ignoreCase = true)
            return if (hasAwg) TunnelProtocol.AMNEZIAWG else TunnelProtocol.WIREGUARD
        }
        return null
    }

    internal fun containsWireGuardConfig(json: String): Boolean {
        val root = runCatching { SingBoxJson.parse(json) as? JsonObject }.getOrNull() ?: return false
        val sections = listOfNotNull(
            root["outbounds"] as? JsonArray,
            root["endpoints"] as? JsonArray,
        ).flatten().mapNotNull { it as? JsonObject }
        return sections.any { obj ->
            (obj["type"] as? JsonPrimitive)?.contentOrNull.equals("wireguard", ignoreCase = true)
        }
    }

    /**
     * Unified real test entrypoint:
     * 1. Pre-check config & protocol handshake (fail fast).
     * 2. Bring up tunnel sequentially (1 tunnel at a time).
     * 3. Run HTTP(S) GET to generate_204 URLs in order within 5s timeout through the live tunnel.
     * 4. Tear down tunnel cleanly.
     */
    suspend fun realTest(
        profile: VpnProfile,
        executor: TunnelTestExecutor?,
        urls: List<String> = RealTestUrls.ORDERED,
        timeoutMs: Long = RealTestUrls.TIMEOUT_MS,
        httpChecker: suspend (url: String, socksPort: Int?, requestTimeoutMs: Int) -> Long = ::httpCheck204,
        handshakeChecker: suspend (VpnProfile, Int) -> RealTestResult? = ::probeWireGuardTunnelHandshake,
    ): RealTestResult {
        val effective = profile.resolveUnsealed() ?: profile
        val proto = classifyProtocol(effective)
            ?: return RealTestResult.Failed("Unsupported tunnel protocol")

        validateStaticPrecheck(effective, proto)?.let { return it }

        return tunnelMutex.withLock {
            if (proto == TunnelProtocol.WIREGUARD || proto == TunnelProtocol.AMNEZIAWG) {
                val hs = handshakeChecker(effective, RealTestUrls.HANDSHAKE_TIMEOUT_MS)
                if (hs != null && hs !is RealTestResult.Success) {
                    return@withLock hs
                }
            }

            if (executor == null) {
                return@withLock RealTestResult.Failed("Tunnel runner unavailable")
            }

            executor.runWithTunnel(effective, proto) { socksPort ->
                runGenerate204Urls(
                    socksPort = socksPort,
                    urls = urls,
                    totalTimeoutMs = timeoutMs,
                    httpChecker = httpChecker,
                )
            }
        }
    }

    internal fun validateStaticPrecheck(profile: VpnProfile, proto: TunnelProtocol): RealTestResult.Failed? {
        return when (proto) {
            TunnelProtocol.IKEV2 -> {
                val ike = profile.ikev2Settings()
                    ?: return RealTestResult.Failed("Invalid IKEv2 config")
                if (ike.server.isBlank()) return RealTestResult.Failed("Missing server")
                if (ike.username.isBlank() || ike.plainPassword().isBlank()) {
                    if (ike.effectiveAuth.name != "PSK") {
                        return RealTestResult.Failed("Missing credentials")
                    }
                }
                null
            }
            TunnelProtocol.OPENVPN -> {
                val hasConfig = (profile.source as? ProfileSource.SingBox)?.json?.isNotBlank() == true ||
                    (profile.source as? ProfileSource.SingBoxConfig)?.json?.isNotBlank() == true ||
                    !profile.rawPayload().isNullOrBlank()
                if (!hasConfig) RealTestResult.Failed("Invalid OpenVPN config") else null
            }
            TunnelProtocol.WIREGUARD, TunnelProtocol.AMNEZIAWG -> null
        }
    }

    /**
     * Tries [urls] strictly in order (`cp.cloudflare.com` -> `www.google.com` -> `connectivitycheck.gstatic.com`),
     * moving to the next URL ONLY if the previous URL fails, all bounded by [totalTimeoutMs] (5s default).
     */
    suspend fun runGenerate204Urls(
        socksPort: Int?,
        urls: List<String> = RealTestUrls.ORDERED,
        totalTimeoutMs: Long = RealTestUrls.TIMEOUT_MS,
        httpChecker: suspend (url: String, socksPort: Int?, requestTimeoutMs: Int) -> Long = ::httpCheck204,
    ): RealTestResult {
        if (urls.isEmpty()) return RealTestResult.Failed("No test URLs")
        val deadlineNanos = System.nanoTime() + totalTimeoutMs * 1_000_000L
        var sawTimeout = false
        var lastError: String? = null

        val result = withTimeoutOrNull(totalTimeoutMs + 250L) {
            for ((idx, url) in urls.withIndex()) {
                val remainingMs = ((deadlineNanos - System.nanoTime()) / 1_000_000L)
                if (remainingMs <= 0L) {
                    sawTimeout = true
                    break
                }
                // Reserve modest budget for fallback URLs if primary hangs while Cloudflare is blocked.
                val hasMore = idx < urls.lastIndex
                val attemptBudget = if (hasMore && remainingMs > 3_500L) {
                    minOf(remainingMs, 3_500L)
                } else {
                    remainingMs
                }.coerceIn(250L, Int.MAX_VALUE.toLong()).toInt()

                try {
                    val ms = httpChecker(url, socksPort, attemptBudget)
                    if (ms > 0L) {
                        return@withTimeoutOrNull RealTestResult.Success(ms, url)
                    }
                    lastError = "No response"
                } catch (_: TimeoutCancellationException) {
                    sawTimeout = true
                } catch (_: SocketTimeoutException) {
                    sawTimeout = true
                } catch (_: InterruptedIOException) {
                    sawTimeout = true
                } catch (t: Throwable) {
                    lastError = summarizeError(t)
                }
            }
            null
        }

        if (result != null) return result
        return if (sawTimeout || (lastError == null && System.nanoTime() >= deadlineNanos)) {
            RealTestResult.Timeout()
        } else {
            RealTestResult.Failed(lastError ?: "No 204 response")
        }
    }

    internal fun summarizeError(t: Throwable): String = when (t) {
        is HttpStatusException -> "HTTP ${t.statusCode}"
        is UnknownHostException -> "DNS error"
        is ConnectException -> "Connection refused"
        is SSLException -> "TLS failed"
        is SocketTimeoutException, is InterruptedIOException -> "Timeout"
        else -> t.message?.trim()?.takeIf { it.isNotEmpty() }?.take(42) ?: t::class.simpleName ?: "Error"
    }
}
