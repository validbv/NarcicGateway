package dev.valid7996.narcicgeteway.domain.tgproxy

/**
 * Narcic TG — local Telegram gateway, Mirrly approach
 * (MirrlyDev/Mirrly-TG-Proxy + mirrlyengine, GPL-3.0; see NOTICE).
 * MTProto FakeTLS (ee) / padded (dd) on 127.0.0.1:1443 and SOCKS5 on
 * 127.0.0.1:10808, uplink via a warm WsPool to kws{dc}.web.telegram.org,
 * an optional Cloudflare Worker, or direct TCP. Telegram only, no account,
 * no system VPN. Secrets are never logged.
 */
enum class NarcicTgUplink { WsPool, Worker, Direct }

data class NarcicTgState(
    val running: Boolean = false,
    val mtprotoPort: Int = 1443,
    val socksPort: Int = 10808,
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
    /** dd (padded obfuscated) MTProto link. */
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
}

expect object NarcicTg {
    fun state(): NarcicTgState
    fun start(): NarcicTgState
    fun stop(): NarcicTgState
    fun pingDc(): Long?
    fun setUplink(uplink: NarcicTgUplink): NarcicTgState
    fun setWorkerHost(host: String): NarcicTgState
}
