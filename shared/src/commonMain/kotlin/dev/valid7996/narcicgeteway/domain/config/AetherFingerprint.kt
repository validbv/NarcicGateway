package dev.valid7996.narcicgeteway.domain.config

/**
 * The TLS ClientHello profiles of the Aether core, ported from PattNG's AetherFingerprint.
 * Each entry names every part of the hello the core can be told about, so a profile keeps
 * the same fingerprint whatever the core's defaults become.
 */
internal enum class AetherFingerprint(
    val type: String,
    val ciphers: String,
    val grease: Boolean,
    val groups: String,
    val sigalgs: String,
    val tls13Ciphers: String? = null,
    val keyShares: String? = null,
    val greaseSigalgs: Boolean = false,
    val certCompression: String? = null,
    val alps: String? = null,
    val trustAnchors: String? = null,
    val serverPadding: Int? = null,
    val echGrease: Boolean = false,
    val ocspStapling: Boolean = true,
    val sct: Boolean = true,
    val sessionTicket: Boolean = true,
    val permuteExtensions: Boolean = false,
) {
    CHROME(
        "chrome",
        "ALL:!aPSK:!ECDSA+SHA1:!3DES",
        true,
        "X25519MLKEM768:X25519:P-256:P-384",
        sigalgs = "mldsa44:mldsa65:mldsa87:$CHROME_EIGHT_SIGALGS",
        greaseSigalgs = true,
        certCompression = "brotli",
        alps = "new",
        trustAnchors = CHROME_TRUST_ANCHORS,
        serverPadding = 6000,
        echGrease = true,
    ),

    CHROME_120(
        "chrome-120",
        "ALL:!aPSK:!ECDSA+SHA1:!3DES",
        true,
        "X25519:P-256:P-384",
        sigalgs = CHROME_EIGHT_SIGALGS,
        certCompression = "brotli",
        alps = "old",
        echGrease = true,
    ),

    FIREFOX(
        "firefox",
        "ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256:ECDHE-ECDSA-CHACHA20-POLY1305:ECDHE-RSA-CHACHA20-POLY1305:" +
            "ECDHE-ECDSA-AES256-GCM-SHA384:ECDHE-RSA-AES256-GCM-SHA384:ECDHE-RSA-AES128-SHA:ECDHE-RSA-AES256-SHA:" +
            "AES128-GCM-SHA256:AES256-GCM-SHA384:AES128-SHA:AES256-SHA",
        false,
        "X25519MLKEM768:X25519:P-256:P-384:P-521",
        sigalgs = "ecdsa_secp256r1_sha256:ecdsa_secp384r1_sha384:ecdsa_secp521r1_sha512:rsa_pss_rsae_sha256:" +
            "rsa_pss_rsae_sha384:rsa_pss_rsae_sha512:rsa_pkcs1_sha256:rsa_pkcs1_sha384:rsa_pkcs1_sha512:ecdsa_sha1:" +
            "rsa_pkcs1_sha1",
        tls13Ciphers = "TLS_AES_128_GCM_SHA256:TLS_CHACHA20_POLY1305_SHA256:TLS_AES_256_GCM_SHA384",
        keyShares = "X25519MLKEM768:X25519:P-256",
        certCompression = "zlib:brotli:zstd",
        echGrease = true,
        sessionTicket = false,
    ),

    SEMI_PYTHON(
        "semi-python",
        "ECDHE-ECDSA-AES256-GCM-SHA384:ECDHE-RSA-AES256-GCM-SHA384:ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256:" +
            "ECDHE-ECDSA-CHACHA20-POLY1305:ECDHE-RSA-CHACHA20-POLY1305:ECDHE-ECDSA-AES256-SHA:ECDHE-RSA-AES256-SHA:" +
            "ECDHE-ECDSA-AES128-SHA256:ECDHE-RSA-AES128-SHA256",
        false,
        "X25519MLKEM768:X25519:P-256:P-384:P-521",
        sigalgs = "mldsa65:mldsa87:mldsa44:ecdsa_secp256r1_sha256:ecdsa_secp384r1_sha384:ecdsa_secp521r1_sha512:" +
            "ed25519:rsa_pss_rsae_sha256:rsa_pss_rsae_sha384:rsa_pss_rsae_sha512:rsa_pkcs1_sha256:rsa_pkcs1_sha384:" +
            "rsa_pkcs1_sha512",
        tls13Ciphers = "TLS_AES_256_GCM_SHA384:TLS_CHACHA20_POLY1305_SHA256:TLS_AES_128_GCM_SHA256",
        ocspStapling = false,
        sct = false,
    ),

    GO(
        "go",
        "ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256:ECDHE-ECDSA-AES256-GCM-SHA384:ECDHE-RSA-AES256-GCM-SHA384:" +
            "ECDHE-ECDSA-CHACHA20-POLY1305:ECDHE-RSA-CHACHA20-POLY1305:ECDHE-ECDSA-AES128-SHA:ECDHE-RSA-AES128-SHA:" +
            "ECDHE-ECDSA-AES256-SHA:ECDHE-RSA-AES256-SHA",
        false,
        "X25519MLKEM768:X25519:P-256:P-384:P-521",
        sigalgs = "mldsa44:mldsa65:mldsa87:rsa_pss_rsae_sha256:ecdsa_secp256r1_sha256:ed25519:rsa_pss_rsae_sha384:" +
            "rsa_pss_rsae_sha512:rsa_pkcs1_sha256:rsa_pkcs1_sha384:rsa_pkcs1_sha512:ecdsa_secp384r1_sha384:" +
            "ecdsa_secp521r1_sha512",
        sessionTicket = false,
    ),

    CHROME_SHUFFLE(CHROME),
    CHROME_120_SHUFFLE(CHROME_120),
    FIREFOX_SHUFFLE(FIREFOX),
    SEMI_PYTHON_SHUFFLE(SEMI_PYTHON),
    GO_SHUFFLE(GO);

    /** [plain] with its extensions in a new order on each handshake. */
    constructor(plain: AetherFingerprint) : this(
        "${plain.type}-shuffle",
        plain.ciphers,
        plain.grease,
        plain.groups,
        plain.sigalgs,
        tls13Ciphers = plain.tls13Ciphers,
        keyShares = plain.keyShares,
        greaseSigalgs = plain.greaseSigalgs,
        certCompression = plain.certCompression,
        alps = plain.alps,
        trustAnchors = plain.trustAnchors,
        serverPadding = plain.serverPadding,
        echGrease = plain.echGrease,
        ocspStapling = plain.ocspStapling,
        sct = plain.sct,
        sessionTicket = plain.sessionTicket,
        permuteExtensions = true,
    )

    /** The core's flags for this fingerprint. */
    val arguments: List<String>
        get() = buildList {
            addAll(listOf("--tls-ciphers", ciphers))
            tls13Ciphers?.let { addAll(listOf("--tls13-ciphers", it)) }
            addAll(listOf("--tls-groups", groups))
            keyShares?.let { addAll(listOf("--tls-key-shares", it)) }
            addAll(listOf("--tls-sigalgs", sigalgs))
            certCompression?.let { addAll(listOf("--tls-cert-compression", it)) }
            alps?.let { addAll(listOf("--tls-alps", it)) }
            trustAnchors?.let { addAll(listOf("--tls-trust-anchors", it)) }
            serverPadding?.let { addAll(listOf("--tls-server-padding", it.toString())) }
            if (!grease) add("--disable-grease")
            if (greaseSigalgs) add("--enable-grease-sigalgs")
            if (echGrease) add("--enable-ech-grease")
            if (!ocspStapling) add("--disable-ocsp-stapling")
            if (!sct) add("--disable-sct")
            if (!sessionTicket) add("--disable-session-ticket")
            if (!permuteExtensions) add("--disable-extension-permutation")
        }

    companion object {
        fun fromString(type: String?): AetherFingerprint =
            entries.firstOrNull { it.type == type } ?: CHROME
    }
}

private const val CHROME_EIGHT_SIGALGS =
    "ecdsa_secp256r1_sha256:rsa_pss_rsae_sha256:rsa_pkcs1_sha256:" +
        "ecdsa_secp384r1_sha384:rsa_pss_rsae_sha384:rsa_pkcs1_sha384:rsa_pss_rsae_sha512:rsa_pkcs1_sha512"

private const val CHROME_TRUST_ANCHORS =
    "44947.2.1:44947.2.6:44947.2.13:44947.2.14:44947.2.15:44947.2.18:44947.2.19:" +
        "44947.2.20:52580.200109.1.7:52580.200109.1.8:52580.200109.1.9:52580.200109.1.10:52580.200109.1.11:" +
        "52580.200109.1.12:52580.200109.1.13:52580.200109.1.18:52580.200109.1.19:11129.9.1:11129.9.4:11129.9.5:" +
        "11129.9.6:11129.9.7:11129.9.8:11129.9.10:11129.9.11:11129.9.12:11129.9.13:11129.9.15"
