package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.Serializable

/**
 * Configuration profile for the upgraded Cloudflare WARP engine (`tools/warp-core`, Aether v1.6.0),
 * covering Blackdey's PoW recipes (MASQUE H2/H3/H3-over-H2, WireGuard, WARP-in-WARP),
 * carrier firewall profiles, H2 obfuscation/fragmentation/TLS fingerprint, and WARP -> Psiphon chaining.
 */
@Serializable
data class WarpProfile(
    val linkRecipe: String = RECIPE_MASQUE_H2,
    val scanMode: String = SCAN_BALANCED,
    val firewallProfile: String = FIREWALL_AUTO,
    val exitMode: String = EXIT_WARP,
    val exitCountryCode: String = "",
    val keyFetch: String = KEY_AUTO,
    val obfuscationProfile: String = OBF_BALANCED,
    val h2Obfuscation: String = H2_OBFS_UNCHANGED,
    val h2FragmentMode: String = H2_FRAG_AUTO,
    val h2Fingerprint: String = H2_FP_DEFAULT,
    val masqueIpVersion: String = MASQUE_IP_AUTO,
    /**
     * Server names the MASQUE ClientHello may carry, one per line. The core tries
     * them in order until one completes the tunnel; `chatgpt.com` is still the
     * core's built-in default, but Iran blocks white names one by one, so a fresh
     * profile starts with the full fallback list.
     */
    val masqueSni: String = DEFAULT_MASQUE_SNI,
    val optimizedMode: Boolean = true,
    val quicTuned: Boolean = false,
    val h2LargeWindows: Boolean = true,
    val h2SocketTuning: Boolean = true,
    val h2SpeedPick: Boolean = true,
    /**
     * True only on the synthetic profile an engine chain starts as its carrier:
     * the recipe and scan fields above then come from the chain UI instead of
     * the WARP engine's saved settings, and the core never nests Psiphon.
     */
    val carrierOnly: Boolean = false,
) {
    fun validated(): WarpProfile = copy(
        linkRecipe = normalizeRecipe(linkRecipe),
        scanMode = normalizeScanMode(scanMode),
        firewallProfile = normalizeFirewall(firewallProfile),
        exitMode = normalizeExitMode(exitMode),
        exitCountryCode = normalizeCountryCode(exitCountryCode),
        keyFetch = normalizeKeyFetch(keyFetch),
        obfuscationProfile = obfuscationProfile.trim().lowercase().ifEmpty { OBF_BALANCED },
        h2Obfuscation = normalizeH2Obfuscation(h2Obfuscation),
        h2FragmentMode = normalizeH2Fragment(h2FragmentMode),
        h2Fingerprint = normalizeH2Fingerprint(h2Fingerprint),
        masqueIpVersion = normalizeIpVersion(masqueIpVersion),
        masqueSni = normalizedMasqueSniList(masqueSni),
    )

    val isChainExit: Boolean
        get() = normalizeExitMode(exitMode) == EXIT_CHAIN

    val usesCleanH2: Boolean
        get() = normalizeRecipe(linkRecipe) in CLEAN_H2_RECIPES

    fun normalizedCountry(): String = normalizeCountryCode(exitCountryCode)

    fun outerPlan(carrierClass: String = "other"): WarpOuterPlan {
        val recipe = normalizeRecipe(linkRecipe)
        val mciFirewall = when (normalizeFirewall(firewallProfile)) {
            FIREWALL_MCI -> true
            FIREWALL_IRANCELL -> false
            else -> carrierClass != "irancell"
        }
        return when (recipe) {
            RECIPE_WARP_V6 -> WarpOuterPlan(listOf(PROTO_WIREGUARD), "v6", "h3", fragment = false, fixedOrder = true, summary = "WARP IPv6")
            RECIPE_WARP_ANY -> WarpOuterPlan(listOf(PROTO_WIREGUARD), "both", "h3", fragment = false, fixedOrder = true, summary = "WARP any IP")
            RECIPE_WOW_V6 -> WarpOuterPlan(listOf(PROTO_GOOL), "v6", "h3", fragment = false, fixedOrder = true, summary = "WARP-in-WARP IPv6")
            RECIPE_WOW_ANY -> WarpOuterPlan(listOf(PROTO_GOOL), "both", "h3", fragment = false, fixedOrder = true, summary = "WARP-in-WARP any IP")
            RECIPE_MASQUE_H2 -> WarpOuterPlan(listOf(PROTO_MASQUE), "both", "h2", fragment = false, fixedOrder = true, summary = "MASQUE HTTP/2")
            RECIPE_MASQUE_H3 -> WarpOuterPlan(listOf(PROTO_MASQUE), "v4", "h3", fragment = false, fixedOrder = true, summary = "MASQUE HTTP/3")
            RECIPE_MASQUE_H3_EXPERIMENTAL -> WarpOuterPlan(listOf(PROTO_MASQUE), "v4", TRANSPORT_H3_EXPERIMENTAL, fragment = false, fixedOrder = true, summary = "MASQUE HTTP/3 experimental")
            RECIPE_MASQUE_H3_OVER_H2 -> WarpOuterPlan(listOf(PROTO_MASQUE), "v4", TRANSPORT_H3_OVER_H2, fragment = false, fixedOrder = true, summary = H3_NEW_METHOD_LABEL)
            RECIPE_MASQUE_H2_SPLIT -> WarpOuterPlan(listOf(PROTO_MASQUE), "v4", "h2", fragment = true, fixedOrder = true, summary = "MASQUE HTTP/2 split hello")
            RECIPE_MASQUE_H2_SAVED -> WarpOuterPlan(listOf(PROTO_MASQUE), "both", "h2", fragment = false, fixedOrder = true, summary = "MASQUE HTTP/2 saved IPs")
            else -> if (mciFirewall) {
                WarpOuterPlan(listOf(PROTO_MASQUE), "both", "h2", fragment = false, fixedOrder = true, summary = "MASQUE HTTP/2")
            } else {
                WarpOuterPlan(OUTER_LADDER, "v4", "h3", fragment = false, fixedOrder = false, summary = "Irancell ladder")
            }
        }
    }

    fun ipScanStrict(protocol: String): Boolean =
        protocol == PROTO_MASQUE && normalizeIpVersion(masqueIpVersion) != MASQUE_IP_AUTO

    fun ipScanFor(plan: WarpOuterPlan, protocol: String): String =
        if (ipScanStrict(protocol)) normalizeIpVersion(masqueIpVersion) else plan.ipFor(protocol)

    fun effectiveObfuscation(protocol: String, plan: WarpOuterPlan): String {
        val h2 = protocol == PROTO_MASQUE && plan.masqueTransport == "h2"
        val override = normalizeH2Obfuscation(h2Obfuscation)
        return if (h2 && override != H2_OBFS_UNCHANGED) override else obfuscationProfile.ifBlank { OBF_BALANCED }
    }

    fun effectiveH2Fragment(protocol: String, plan: WarpOuterPlan): Boolean {
        if (protocol != PROTO_MASQUE || plan.masqueTransport != "h2") return false
        return when (normalizeH2Fragment(h2FragmentMode)) {
            H2_FRAG_ON -> true
            H2_FRAG_OFF -> false
            else -> plan.fragment
        }
    }

    fun recipeShortLabel(): String = when (normalizeRecipe(linkRecipe)) {
        RECIPE_MASQUE_H2 -> "MASQUE HTTP/2"
        RECIPE_MASQUE_H3 -> "MASQUE HTTP/3"
        RECIPE_MASQUE_H3_OVER_H2 -> H3_NEW_METHOD_LABEL
        RECIPE_MASQUE_H3_EXPERIMENTAL -> "MASQUE H3 Exp"
        RECIPE_MASQUE_H2_SPLIT -> "MASQUE H2 Split"
        RECIPE_MASQUE_H2_SAVED -> "MASQUE H2 Saved"
        RECIPE_WOW_ANY -> "WARP-in-WARP"
        RECIPE_WOW_V6 -> "WARP-in-WARP IPv6"
        RECIPE_WARP_ANY -> "WireGuard"
        RECIPE_WARP_V6 -> "WireGuard IPv6"
        else -> "Auto"
    }

    companion object {
        const val PROTO_MASQUE = "masque"
        const val PROTO_WIREGUARD = "wireguard"
        const val PROTO_GOOL = "gool"

        val OUTER_LADDER = listOf(PROTO_MASQUE, PROTO_GOOL, PROTO_WIREGUARD)

        const val TRANSPORT_H3_EXPERIMENTAL = "h3-experimental"
        const val TRANSPORT_H3_OVER_H2 = "h3-over-h2"
        const val H3_NEW_METHOD_LABEL = "H3 New Method"

        const val RECIPE_AUTO = "auto"
        const val RECIPE_WARP_V6 = "warp-v6"
        const val RECIPE_WARP_ANY = "warp-any"
        const val RECIPE_WOW_V6 = "wow-v6"
        const val RECIPE_WOW_ANY = "wow-any"
        const val RECIPE_MASQUE_H2 = "masque-h2"
        const val RECIPE_MASQUE_H3 = "masque-h3"
        const val RECIPE_MASQUE_H3_EXPERIMENTAL = "masque-h3-experimental"
        const val RECIPE_MASQUE_H3_OVER_H2 = "masque-h3-over-h2"
        const val RECIPE_MASQUE_H2_SPLIT = "masque-h2-split"
        const val RECIPE_MASQUE_H2_SAVED = "masque-h2-saved"

        val CLEAN_H2_RECIPES = setOf(
            RECIPE_AUTO,
            RECIPE_MASQUE_H2,
            RECIPE_MASQUE_H2_SAVED,
            RECIPE_MASQUE_H2_SPLIT,
        )

        val RECIPES = setOf(
            RECIPE_AUTO,
            RECIPE_WARP_V6,
            RECIPE_WARP_ANY,
            RECIPE_WOW_V6,
            RECIPE_WOW_ANY,
            RECIPE_MASQUE_H2,
            RECIPE_MASQUE_H3,
            RECIPE_MASQUE_H3_EXPERIMENTAL,
            RECIPE_MASQUE_H3_OVER_H2,
            RECIPE_MASQUE_H2_SPLIT,
            RECIPE_MASQUE_H2_SAVED,
        )

        const val SCAN_TURBO = "turbo"
        const val SCAN_BALANCED = "balanced"
        const val SCAN_THOROUGH = "thorough"
        const val SCAN_STEALTH = "stealth"
        const val SCAN_IRONCLAD = "ironclad"

        const val FIREWALL_AUTO = "auto"
        const val FIREWALL_IRANCELL = "irancell"
        const val FIREWALL_MCI = "mci"
        val FIREWALLS = setOf(FIREWALL_AUTO, FIREWALL_IRANCELL, FIREWALL_MCI)

        const val EXIT_WARP = "warp"
        const val EXIT_CHAIN = "chain"
        val EXIT_MODES = setOf(EXIT_WARP, EXIT_CHAIN)

        const val KEY_AUTO = "auto"
        const val KEY_OOB = "oob"
        const val KEY_ECH = "ech"
        const val KEY_FRAGMENT = "fragment"
        const val KEY_EXTERNAL = "external"
        val KEY_FETCHES = setOf(KEY_AUTO, KEY_OOB, KEY_ECH, KEY_FRAGMENT, KEY_EXTERNAL)

        const val OBF_OFF = "off"
        const val OBF_LIGHT = "light"
        const val OBF_FIREWALL = "firewall"
        const val OBF_BALANCED = "balanced"
        const val OBF_GFW = "gfw"
        const val OBF_AGGRESSIVE = "aggressive"

        const val H2_OBFS_UNCHANGED = "unchanged"
        val H2_OBFS_CHOICES = setOf(H2_OBFS_UNCHANGED, "light", "off")

        const val H2_FRAG_AUTO = "auto"
        const val H2_FRAG_ON = "on"
        const val H2_FRAG_OFF = "off"
        val H2_FRAG_MODES = setOf(H2_FRAG_AUTO, H2_FRAG_ON, H2_FRAG_OFF)

        const val H2_FP_DEFAULT = "default"
        val H2_FINGERPRINTS = setOf(H2_FP_DEFAULT, "chrome", "firefox", "safari", "android", "random")

        const val MASQUE_IP_AUTO = "auto"
        val MASQUE_IP_VERSIONS = setOf(MASQUE_IP_AUTO, "v4", "v6", "both")

        /**
         * Names used for the MASQUE ClientHello. The first working one wins; Iran filters
         * different hosts at different times, so the core is retried with the next name
         * instead of failing the whole carrier on one blocked domain.
         */
        val MASQUE_SNI_SUGGESTIONS = listOf(
            "tgju.org",
            "grok.com",
            "hcaptcha.com",
            "github.com",
            "sciencedirect.com",
            "elsevier.com",
            "researchgate.net",
            "hyundai.com",
            "verizon.com",
            "scopus.com",
            "sourceforge.net",
            "speedtest.net",
            "npmjs.com",
            "tandfonline.com",
            "speedtest.org",
            "qaraati.ir",
            "iranva.ir",
            "yahoo.com",
        )

        /** The core's built-in name; setting it explicitly would disable its endpoint pinning. */
        const val CORE_DEFAULT_MASQUE_SNI = "chatgpt.com"

        /**
         * Default ClientHello list. Empty/old `chatgpt.com` settings are migrated to this
         * list by [validated], so existing profiles also get the fallback behaviour.
         */
        val DEFAULT_MASQUE_SNI: String = MASQUE_SNI_SUGGESTIONS.joinToString("\n")

        private const val MAX_MASQUE_SNIS = 64

        /**
         * A bare host name, lowercase, or empty. The MASQUE edge answers a different
         * certificate per SNI, so anything that is not a plausible host name would only
         * break the handshake.
         */
        fun normalizeMasqueSni(raw: String?): String {
            val host = raw?.trim()?.trimEnd('.')?.lowercase().orEmpty()
            val valid = host.length in 3..253 &&
                '.' in host &&
                host.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' || it == '_' }
            return if (valid) host else ""
        }

        /** Every valid name in a comma/newline/semicolon-separated SNI list. */
        fun masqueSniCandidates(raw: String?): List<String> =
            raw.orEmpty()
                .split(',', '\n', ';', ' ')
                .asSequence()
                .map { normalizeMasqueSni(it) }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(MAX_MASQUE_SNIS)
                .toList()

        /** Canonical storage form: one host per line, invalid entries removed. */
        fun normalizeMasqueSniList(raw: String?): String =
            masqueSniCandidates(raw).joinToString("\n")

        /** A blank list, or the old built-in name, becomes the full fallback list. */
        fun normalizedMasqueSniList(raw: String?): String {
            val list = normalizeMasqueSniList(raw)
            return if (list.isEmpty() || list == CORE_DEFAULT_MASQUE_SNI) DEFAULT_MASQUE_SNI else list
        }

        fun normalizeRecipe(raw: String?): String =
            raw?.trim()?.lowercase()?.takeIf { it in RECIPES } ?: RECIPE_MASQUE_H2

        fun normalizeScanMode(raw: String?): String = when (raw?.trim()?.lowercase()) {
            "fast", SCAN_TURBO -> SCAN_TURBO
            "deep", SCAN_THOROUGH -> SCAN_THOROUGH
            SCAN_STEALTH -> SCAN_STEALTH
            SCAN_IRONCLAD -> SCAN_IRONCLAD
            else -> SCAN_BALANCED
        }

        fun normalizeFirewall(raw: String?): String =
            raw?.trim()?.lowercase()?.takeIf { it in FIREWALLS } ?: FIREWALL_AUTO

        fun normalizeExitMode(raw: String?): String =
            raw?.trim()?.lowercase()?.takeIf { it in EXIT_MODES } ?: EXIT_WARP

        fun normalizeCountryCode(raw: String?): String {
            val cleaned = raw?.trim()?.uppercase().orEmpty()
            return if (cleaned.length == 2 && cleaned.all { it in 'A'..'Z' }) cleaned else ""
        }

        fun normalizeKeyFetch(raw: String?): String =
            raw?.trim()?.lowercase()?.takeIf { it in KEY_FETCHES } ?: KEY_AUTO

        fun normalizeH2Obfuscation(raw: String?): String =
            raw?.trim()?.lowercase()?.takeIf { it in H2_OBFS_CHOICES } ?: H2_OBFS_UNCHANGED

        fun normalizeH2Fragment(raw: String?): String =
            raw?.trim()?.lowercase()?.takeIf { it in H2_FRAG_MODES } ?: H2_FRAG_AUTO

        fun normalizeH2Fingerprint(raw: String?): String =
            raw?.trim()?.lowercase()?.takeIf { it in H2_FINGERPRINTS } ?: H2_FP_DEFAULT

        fun normalizeIpVersion(raw: String?): String =
            raw?.trim()?.lowercase()?.takeIf { it in MASQUE_IP_VERSIONS } ?: MASQUE_IP_AUTO

        fun outerLabel(protocol: String): String = when (protocol) {
            PROTO_MASQUE -> "MASQUE"
            PROTO_WIREGUARD -> "WireGuard"
            PROTO_GOOL -> "WoW"
            else -> protocol.uppercase()
        }

        fun outerBudgetMs(protocol: String, scanMode: String = SCAN_BALANCED): Long {
            val (masque, wireguard, gool) = when (normalizeScanMode(scanMode)) {
                SCAN_TURBO -> Triple(90_000L, 28_000L, 38_000L)
                SCAN_THOROUGH, SCAN_IRONCLAD -> Triple(180_000L, 60_000L, 75_000L)
                else -> Triple(120_000L, 40_000L, 52_000L)
            }
            return when (protocol) {
                PROTO_MASQUE -> masque
                PROTO_WIREGUARD -> wireguard
                else -> gool
            }
        }
    }
}

data class WarpOuterPlan(
    val protocols: List<String>,
    val ipMode: String,
    val masqueTransport: String,
    val fragment: Boolean,
    val fixedOrder: Boolean,
    val summary: String,
) {
    fun ipFor(protocol: String): String = when (ipMode) {
        "v6-warp" -> if (protocol == WarpProfile.PROTO_WIREGUARD || protocol == WarpProfile.PROTO_GOOL) "v6" else "v4"
        "v6", "v4", "both" -> ipMode
        else -> "v4"
    }
}
