package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.Serializable

/**
 * Settings for the built-in Lantern (Radiance) engine.
 *
 * Unlike Psiphon there is no client-side server list or config builder here:
 * the Radiance core fetches its own config from Lantern's API and creates an
 * anonymous free account on first run, storing the user id/token in its data
 * directory on the device. Nothing secret belongs in this profile, so it is
 * safe to share through NrgLink like a Psiphon profile.
 */
@Serializable
data class LanternProfile(

    /**
     * Tag of a specific Lantern server to connect to, as returned by the
     * core's GetAvailableServers(). Empty means automatic selection
     * (the core's auto location), which is the recommended default because
     * tags can disappear between config fetches.
     */
    val serverTag: String = "",

    /** Display/filter hint for the server picker; not sent to the core. */
    val country: String = "",

    /** Radiance "smart routing" toggle (SetSmartRoutingEnabled). */
    val smartRouting: Boolean = false,

    /** Radiance ad-block toggle (SetBlockAdsEnabled). */
    val blockAds: Boolean = false,
)

object LanternDefaults {
    /** Mixed SOCKS/HTTP inbound of the novpn Radiance build. See LocalPorts. */
    const val SOCKS_PORT = LocalPorts.LANTERN_SOCKS

    /** Radiance environment: only production reaches real proxies. */
    const val ENV = "prod"

    /** Data directory name under filesDir (Android) / workDir (desktop). */
    const val DATA_DIR_NAME = "lantern"
}
