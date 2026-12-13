package dev.valid7996.narcicgeteway.domain.tor

import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import kotlinx.serialization.Serializable

@Serializable
data class TorEngineSettings(
    val bridgeLines: String = "",
    val socksPort: Int = SOCKS_PORT,
    val controlPort: Int = CONTROL_PORT,
    /** auto | on | off. Auto splits WebTunnel ClientHello unless PT refuses the local proxy. */
    val fragmentMode: String = FRAGMENT_AUTO,
    val fragmentPacket: String = "tlshello",
    val fragmentLength: Int = 5,
    val fragmentDelayMs: Int = 0,
    val exitCountryCode: String = "",
    val exitStrict: Boolean = false,
    /** Narrow automatic exits to fast European hubs (de/nl/ch/at/fr/se/pl/gb). */
    val fastExit: Boolean = false,
    /** Drop dead UDP sessions quickly (Tor SOCKS carries TCP only). */
    val blockUdp: Boolean = true,
    /** ReducedConnectionPadding 1: fewer padding cells and wake-ups. */
    val reducedPadding: Boolean = true,
    /** Single Tor process; swap bridge batches via ControlPort SETCONF. */
    val singleProcess: Boolean = true,
    /** Fast per-stage bootstrap deadlines so dead bridges drop early. */
    val stageTimeouts: Boolean = true,
    /** Periodic SOCKS probe + auto-recovery while active. */
    val watchdog: Boolean = true,
    /** Once daily, fetch fresh WebTunnel bridges through Tor itself (Moat or custom URL). */
    val bridgeRefresh: Boolean = false,
    /** Optional plain-text URL with `webtunnel ...` lines; blank uses Tor Project Moat. */
    val bridgeRefreshUrl: String = "",
    /** Mirror Tor notices into app/logcat logs. */
    val logcatMirror: Boolean = true,
    /** Two primary bridge guards + Conflux throughput UX. */
    val dualGuards: Boolean = true,
    /** Probe 256 KB download throughput per session to rank healthy bridges. */
    val throughputScoring: Boolean = true,
    /** 256 KB tunnel & fragment proxy socket buffers. */
    val bigBuffers: Boolean = true,
    /** Pin MiddleNodes to high-bandwidth Fast+Stable relays from ns/all consensus. */
    val fastRelays: Boolean = true,
    /** SocksPort IsolateDestAddr: parallel destinations use separate circuits. */
    val multiCircuit: Boolean = true,
    /** Issue SIGNAL NEWNYM when sustained load drops below threshold. */
    val slowCircuitSwap: Boolean = true,
    /** Optional Tor TUN MTU override (0 = app default). */
    val tunMtu: Int = 0,
) {
    val daemonSocksPort: Int get() = (socksPort + SOCKS_SPLIT_OFFSET).coerceAtMost(65_535)
    val fragmentEnabled: Boolean get() = fragmentMode != FRAGMENT_OFF

    fun effectiveMtu(appMtu: Int): Int = if (tunMtu in MTU_CHOICES) tunMtu else appMtu

    fun validated(): TorEngineSettings {
        val safeSocks = socksPort.coerceIn(1024, 65_535)
        val safeControl = controlPort.coerceIn(1024, 65_535).let { p ->
            if (p == safeSocks || p == safeSocks + SOCKS_SPLIT_OFFSET) {
                (safeSocks + SOCKS_SPLIT_OFFSET + 1).coerceAtMost(65_535)
            } else {
                p
            }
        }
        val normExit = exitCountryCode.trim().lowercase()
            .takeIf { it.length == 2 && it.all { ch -> ch in 'a'..'z' } }
            .orEmpty()
        return copy(
            bridgeLines = bridgeLines.trim(),
            socksPort = safeSocks,
            controlPort = safeControl,
            fragmentMode = fragmentMode.trim().lowercase().takeIf { it in FRAGMENT_MODES } ?: FRAGMENT_AUTO,
            fragmentPacket = fragmentPacket.trim().ifBlank { "tlshello" },
            fragmentLength = fragmentLength.coerceIn(1, 256),
            fragmentDelayMs = fragmentDelayMs.coerceIn(0, 1_000),
            exitCountryCode = normExit,
            bridgeRefreshUrl = bridgeRefreshUrl.trim(),
            tunMtu = if (tunMtu in MTU_CHOICES) tunMtu else 0,
        )
    }

    companion object {
        const val SOCKS_PORT = LocalPorts.TOR_SOCKS
        const val SOCKS_SPLIT_OFFSET = 10
        const val CONTROL_PORT = 19_051
        const val FRAGMENT_AUTO = "auto"
        const val FRAGMENT_ON = "on"
        const val FRAGMENT_OFF = "off"
        val FRAGMENT_MODES = setOf(FRAGMENT_AUTO, FRAGMENT_ON, FRAGMENT_OFF)
        val MTU_CHOICES = setOf(1280, 1350, 1400)
        val DEFAULT = TorEngineSettings()
    }
}
