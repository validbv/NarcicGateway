package dev.valid7996.narcicgeteway.core

object CoreProbe {
    @Volatile
    var measureDelay: (url: String) -> Long = { -1L }

    data class DelayOutcome(val ms: Long, val error: String?) {
        val ok: Boolean get() = ms > 0
    }

    @Volatile
    var measureDelayDetailed: (url: String) -> DelayOutcome = { DelayOutcome(measureDelay(it), null) }

    @Volatile
    var measureOutboundDelay: (configJson: String, url: String) -> Long = { _, _ -> -1L }

    /**
     * Starts an ephemeral Xray core instance listening on loopback SOCKS5 [port] for the given
     * [configJson], returning a stop callback once the SOCKS port is accepting TCP, or null on failure.
     */
    @Volatile
    var startSocksCore: ((configJson: String, port: Int) -> (() -> Unit)?)? = null
}
