package dev.valid7996.narcicgeteway.domain.tgproxy

import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.serialization.Serializable

/**
 * Narcic TG — local Telegram gateway, Mirrly approach
 * (MirrlyDev/Mirrly-TG-Proxy + mirrlyengine, GPL-3.0; see NOTICE).
 * MTProto FakeTLS (ee) / padded (dd) and SOCKS5 on 127.0.0.1, uplink via a
 * warm WsPool to kws{dc}.web.telegram.org, an optional Cloudflare Worker, or
 * direct TCP. Telegram only, no account, no system VPN tunnel: connecting
 * it from Home runs it proxy-only inside the foreground service.
 *
 * Ports are the ACTUAL bound ports: the preferred SOCKS5 port (10808) is
 * also the Xray/sing-box mixed inbound, so the gateway falls back to the
 * next free port and every tg:// link carries the real port. The secret and
 * SOCKS5 password are persisted (see [NarcicTg.configure]) so links copied
 * into Telegram keep working across restarts. Secrets are never logged.
 */
enum class NarcicTgUplink { WsPool, Worker, Direct }

/** Which local gateway a server-list entry connects through. */
enum class NarcicTgMode { FakeTls, Padded, Socks5 }

/** Per-server settings stored in the profile (mode + uplink choice). */
@Serializable
data class NarcicTgProfile(
    val mode: String = NarcicTgMode.FakeTls.name,
    val uplink: String = NarcicTgUplink.WsPool.name,
    val workerHost: String = "",
) {
    val modeEnum: NarcicTgMode
        get() = NarcicTgMode.entries.firstOrNull { it.name == mode } ?: NarcicTgMode.FakeTls
    val uplinkEnum: NarcicTgUplink
        get() = NarcicTgUplink.entries.firstOrNull { it.name == uplink } ?: NarcicTgUplink.WsPool
}

data class NarcicTgState(
    val running: Boolean = false,
    val mtprotoPort: Int = 1443,
    val socksPort: Int = 10818,
    val secretHex: String = "",
    val fakeTlsDomain: String = "www.google.com",
    val socksUser: String = "",
    val socksPass: String = "",
    val uplink: NarcicTgUplink = NarcicTgUplink.WsPool,
    val workerHost: String = "",
    val connections: Int = 0,
    val lastDc: Int? = null,
    val lastRoute: String = "",
    val pingMs: Long? = null,
    val poolWarm: Int = 0,
    val log: List<String> = emptyList(),
) {
    /** dd (padded obfuscated) MTProto link, with the actual bound port. */
    val link: String
        get() = "tg://proxy?server=127.0.0.1&port=$mtprotoPort&secret=dd$secretHex"

    /** ee (FakeTLS) MTProto link: ee + secret + hex(domain). */
    val fakeTlsLink: String
        get() {
            val domainHex = fakeTlsDomain.encodeToByteArray()
                .joinToString("") { byte -> (byte.toInt() and 0xff).toString(16).padStart(2, '0') }
            return "tg://proxy?server=127.0.0.1&port=$mtprotoPort&secret=ee$secretHex$domainHex"
        }

    val socksLink: String
        get() = "tg://socks?server=127.0.0.1&port=$socksPort&user=$socksUser&pass=$socksPass"

    fun linkFor(mode: NarcicTgMode): String = when (mode) {
        NarcicTgMode.FakeTls -> fakeTlsLink
        NarcicTgMode.Padded -> link
        NarcicTgMode.Socks5 -> socksLink
    }
}

/**
 * Panel start/stop hook: the platform installs the exact same toggle
 * path the Home connect button uses, so the Narcic TG detail panel can
 * start/stop the gateway itself (device feedback 2026-12-29: user
 * opened the panel, set the Worker host, and the gateway never started
 * because connecting was only discoverable from Home).
 */
object NarcicTgRuntime {
    @kotlin.concurrent.Volatile
    var toggleAction: (() -> Unit)? = null

    /**
     * Local SOCKS5 port of an underlying free-engine tunnel (Lantern
     * carrier started by the service) that the gateway dials its uplink
     * through when direct DC TCP and WsPool are filtered/poisoned on the
     * user's network (device log 2026-12-30, Iran: DC ECONNREFUSED,
     * kws*.web.telegram.org poisoned to 10.10.34.35, direct DoH timeout).
     * Null = dial direct as before. Set/cleared by the service only.
     */
    @kotlin.concurrent.Volatile
    var tunnelSocksPort: Int? = null
}

expect object NarcicTg {
    /** Loads/persists secret + SOCKS5 password + worker host in [store]. */
    fun configure(store: KeyValueStore?)
    fun state(): NarcicTgState
    fun start(): NarcicTgState
    fun stop(): NarcicTgState
    fun pingDc(): Long?

    /**
     * Real uplink check used by the connect stages: performs an actual
     * WebSocket handshake to a Telegram DC (or a TCP connect in Direct
     * mode) and returns its latency, or null when unreachable.
     */
    fun validateUplink(): Long?
    fun setUplink(uplink: NarcicTgUplink): NarcicTgState
    fun setWorkerHost(host: String): NarcicTgState
}
