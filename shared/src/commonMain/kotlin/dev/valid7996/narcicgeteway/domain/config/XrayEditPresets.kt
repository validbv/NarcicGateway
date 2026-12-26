package dev.valid7996.narcicgeteway.domain.config

/**
 * The fixed choices the edit screens offer for the PattNG Xray options.
 * Values are exactly as the core reads them; "default" is the empty value,
 * which leaves the option out of the generated config entirely.
 */
object XrayEditPresets {
    val dialModes = listOf(
        "" to "default",
        "oob.0" to "oob.0",
        ")2o2Nv6yPt?ed=2560" to ")2o2Nv6yPt?ed=2560",
        "oob.0,0" to "oob.0,0",
        "ttl.10" to "ttl.10",
        "Decoy222.auto.chatgpt.com" to "Decoy222.auto.chatgpt.com",
    )

    val curvePreferences = listOf(
        "" to "default",
        "X25519MLKEM768" to "X25519MLKEM768",
        "X25519" to "X25519",
        "X25519MLKEM768,X25519" to "X25519MLKEM768,X25519",
    )

    const val SEMI_PYTHON_CIPHER_SUITES =
        "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384:TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384:" +
            "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256:TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256:" +
            "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256:TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256:" +
            "TLS_ECDHE_ECDSA_WITH_AES_256_CBC_SHA:TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA:" +
            "TLS_ECDHE_ECDSA_WITH_AES_128_CBC_SHA256:TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA256"

    const val REAL_FIREFOX_CIPHER_SUITES =
        "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256:TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256:" +
            "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256:TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256:" +
            "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384:TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384:" +
            "TLS_ECDHE_ECDSA_WITH_AES_128_CBC_SHA:TLS_ECDHE_ECDSA_WITH_AES_256_CBC_SHA:" +
            "TLS_RSA_WITH_AES_128_GCM_SHA256:TLS_RSA_WITH_AES_256_GCM_SHA384:" +
            "TLS_RSA_WITH_AES_128_CBC_SHA:TLS_RSA_WITH_AES_256_CBC_SHA"

    val cipherSuites = listOf(
        "" to "default",
        SEMI_PYTHON_CIPHER_SUITES to "semi-python-cipherSuites",
        REAL_FIREFOX_CIPHER_SUITES to "real-firefox-cipherSuites",
    )

    /** Label first, then the FinalMaskObject JSON a pick puts in the field. */
    val finalMasks: List<Pair<String, String>> =
        listOf("default" to "") + AetherProfile.finalMaskPresets

    /**
     * PattNG's TlsSettingsCheck: under TLS, cipherSuites and
     * curvePreferences only take effect with the "unsafe" fingerprint,
     * which builds the ClientHello with Go's crypto/tls; any other
     * fingerprint is uTLS and the core passes it neither. True when the
     * picks would silently do nothing, so the editor refuses them.
     * REALITY and no security keep the values without this check, as
     * PattNG's editor does.
     */
    fun tlsPicksNeedUnsafe(security: String, fingerprint: String?, cipherSuites: String?, curvePreferences: String?): Boolean =
        security.equals("tls", ignoreCase = true) &&
            fingerprint?.trim()?.lowercase() != "unsafe" &&
            (!cipherSuites.isNullOrBlank() || !curvePreferences.isNullOrBlank())
}
