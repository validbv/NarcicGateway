package dev.valid7996.narcicgeteway.ui.servers

object CertImport {
    var installToKeyChain: (suspend (bytes: ByteArray, suggestedName: String) -> CertInstallResult)? = null

    var inspect: ((bytes: ByteArray, fileName: String) -> CertFile)? = null

    var canInstallCaCert: (() -> Boolean)? = null

    /** Installs a CA PEM bundle into the OS trusted root store when supported (Desktop). */
    var installCaToSystem: (suspend (pem: String, suggestedName: String) -> Boolean)? = null

    /** Returns true when every X.509 certificate in [pem] is already trusted by the OS store. */
    var isCaTrustedInSystem: ((pem: String) -> Boolean)? = null

    /** Returns the built-in Surfshark IKEv2 Root CA PEM bundled with Desktop builds, or null if absent. */
    var builtInIkev2CaPem: (() -> String?)? = null
}

enum class CertKind {
    Pkcs12,

    Certificate,

    PrivateKey,

    Unknown,
}

data class CertFile(
    val kind: CertKind,
    val name: String,
    val description: String,

    val pem: String? = null,
)

enum class CertInstallResult {
    Installed,

    Cancelled,

    Unsupported,
}
