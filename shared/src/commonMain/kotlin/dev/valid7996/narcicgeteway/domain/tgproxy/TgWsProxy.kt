package dev.valid7996.narcicgeteway.domain.tgproxy

/** TG WS Proxy (Flowseal/tg-ws-proxy concept, MIT): local MTProto proxy for Telegram only. */
data class TgWsProxyState(
    val running: Boolean = false,
    val port: Int = 1443,
    val secretHex: String = "",
    val connections: Int = 0,
    val lastDc: Int? = null,
    val lastRoute: String = "",
    val pingMs: Long? = null,
    val log: List<String> = emptyList(),
) {
    val link: String get() = "tg://proxy?server=127.0.0.1&port=$port&secret=dd$secretHex"
}

expect object TgWsProxy {
    fun state(): TgWsProxyState
    fun start(): TgWsProxyState
    fun stop(): TgWsProxyState
    fun pingDc(): Long?
}
