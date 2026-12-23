package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.Serializable

/**
 * Carrier half of an engine chain: Cloudflare WARP connects first and the
 * selected exit (Proton or Windscribe) dials through it. Tor and Psiphon are
 * intentionally not part of this chain.
 */
@Serializable
data class CarrierChainSettings(
    val enabled: Boolean = false,
    /** [CARRIER_AETHER] or [CARRIER_FIREFOX]; the legacy masque/warp values migrate to Aether. */
    val carrier: String = CARRIER_AETHER,
    /** The Aether or Firefox profile that runs as the outer hop. */
    val carrierProfileId: String = "",
    /** MASQUE transport, see [MASQUE_METHODS]. Legacy WARP recipe setting. */
    val masqueMethod: String = MASQUE_H2,
    /** Plain WireGuard / WARP-in-WARP recipe, see [WARP_METHODS]. Legacy WARP recipe setting. */
    val warpMethod: String = WARP_DUAL,
    val scan: String = WarpProfile.SCAN_BALANCED,
    /** MASQUE IP family; WireGuard recipes carry their own family. Legacy WARP recipe setting. */
    val ipVersion: String = WarpProfile.MASQUE_IP_AUTO,
    /** MASQUE ClientHello fallbacks; the engine tries each line until one connects. Legacy WARP setting. */
    val masqueSni: String = WarpProfile.DEFAULT_MASQUE_SNI,
    val optimized: Boolean = true,
) {
    fun normalized(): CarrierChainSettings = copy(
        enabled = enabled && carrierProfileId.trim().isNotEmpty(),
        carrier = normalizeCarrier(carrier),
        carrierProfileId = carrierProfileId.trim(),
        masqueMethod = normalizeMasqueMethod(masqueMethod),
        warpMethod = normalizeWarpMethod(warpMethod),
        scan = WarpProfile.normalizeScanMode(scan),
        ipVersion = WarpProfile.normalizeIpVersion(ipVersion),
        masqueSni = WarpProfile.normalizedMasqueSniList(masqueSni),
    )

    val isAether: Boolean get() = normalizeCarrier(carrier) == CARRIER_AETHER
    val isFirefox: Boolean get() = normalizeCarrier(carrier) == CARRIER_FIREFOX

    /** Legacy WARP recipe toggle, kept so old persisted settings still decode. */
    val isMasque: Boolean get() = normalizeCarrier(carrier) == CARRIER_MASQUE

    /** The Cloudflare WARP recipe the carrier core is started with. */
    fun recipe(): String = if (isMasque) {
        when (normalizeMasqueMethod(masqueMethod)) {
            MASQUE_H3 -> WarpProfile.RECIPE_MASQUE_H3
            MASQUE_H3_OVER_H2 -> WarpProfile.RECIPE_MASQUE_H3_OVER_H2
            MASQUE_H2_SPLIT -> WarpProfile.RECIPE_MASQUE_H2_SPLIT
            MASQUE_H2_SAVED -> WarpProfile.RECIPE_MASQUE_H2_SAVED
            else -> WarpProfile.RECIPE_MASQUE_H2
        }
    } else {
        when (normalizeWarpMethod(warpMethod)) {
            WARP_IPV6 -> WarpProfile.RECIPE_WARP_V6
            WARP_IN_WARP -> WarpProfile.RECIPE_WOW_ANY
            WARP_IN_WARP_V6 -> WarpProfile.RECIPE_WOW_V6
            else -> WarpProfile.RECIPE_WARP_ANY
        }
    }

    /**
     * Synthetic Cloudflare WARP profile that the cross-chain runner starts as
     * the carrier. [WarpProfile.carrierOnly] keeps the WARP engine's own saved
     * settings from overriding the choices made here, and [WarpProfile.EXIT_WARP]
     * keeps the carrier from nesting Psiphon inside itself.
     */
    fun toWarpProfile(): WarpProfile {
        val clean = normalized()
        return WarpProfile(
            linkRecipe = clean.recipe(),
            scanMode = clean.scan,
            exitMode = WarpProfile.EXIT_WARP,
            exitCountryCode = "",
            masqueIpVersion = if (clean.isMasque) clean.ipVersion else WarpProfile.MASQUE_IP_AUTO,
            masqueSni = clean.masqueSni,
            optimizedMode = clean.optimized,
            carrierOnly = true,
        )
    }

    companion object {
        const val CARRIER_AETHER = "aether"
        const val CARRIER_FIREFOX = "firefox"
        const val CARRIER_MASQUE = "masque"
        const val CARRIER_WARP = "warp"

        const val MASQUE_H2 = "h2"
        const val MASQUE_H3 = "h3"
        const val MASQUE_H3_OVER_H2 = "h3-over-h2"
        const val MASQUE_H2_SPLIT = "h2-split"
        const val MASQUE_H2_SAVED = "h2-saved"

        const val WARP_DUAL = "dual"
        const val WARP_IPV6 = "ipv6"
        const val WARP_IN_WARP = "wow"
        const val WARP_IN_WARP_V6 = "wow-v6"

        val CARRIERS = setOf(CARRIER_AETHER, CARRIER_FIREFOX)
        val MASQUE_METHODS = setOf(MASQUE_H2, MASQUE_H3, MASQUE_H3_OVER_H2, MASQUE_H2_SPLIT, MASQUE_H2_SAVED)
        val WARP_METHODS = setOf(WARP_DUAL, WARP_IPV6, WARP_IN_WARP, WARP_IN_WARP_V6)

        fun normalizeCarrier(raw: String?): String =
            raw?.trim()?.lowercase()?.takeIf { it in CARRIERS } ?: CARRIER_AETHER

        fun normalizeMasqueMethod(raw: String?): String =
            raw?.trim()?.lowercase()?.takeIf { it in MASQUE_METHODS } ?: MASQUE_H2

        fun normalizeWarpMethod(raw: String?): String =
            raw?.trim()?.lowercase()?.takeIf { it in WARP_METHODS } ?: WARP_DUAL
    }
}
