package dev.valid7996.narcicgeteway.ui.servers

import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Shared X.509 / PKCS#12 / PEM certificate inspector for JVM platforms (Android & Desktop).
 */
@OptIn(ExperimentalEncodingApi::class)
object CertInspector {
    private val PEM_BLOCK_REGEX = Regex(
        "-----BEGIN\\s+(?:X509\\s+|TRUSTED\\s+)?CERTIFICATE-----(.*?)-----END\\s+(?:X509\\s+|TRUSTED\\s+)?CERTIFICATE-----",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )

    private val CERT_EXTENSIONS = setOf("crt", "cer", "pem", "der", "p7b", "p7c")
    private val PKCS12_EXTENSIONS = setOf("p12", "pfx")

    fun inspect(bytes: ByteArray, fileName: String): CertFile {
        if (bytes.isEmpty()) return CertFile(CertKind.Unknown, fileName, fileName)

        val cleaned = stripUtf8Bom(bytes)
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val head = cleaned.take(4096).toByteArray().decodeToString()

        if (ext !in CERT_EXTENSIONS && ext !in PKCS12_EXTENSIONS) {
            val trimmedHead = head.trimStart()
            if (trimmedHead.startsWith("{") ||
                trimmedHead.startsWith("[") ||
                head.contains("<ca>", ignoreCase = true) ||
                head.contains("<cert>", ignoreCase = true) ||
                head.contains("\ndev tun", ignoreCase = true) ||
                trimmedHead.startsWith("dev tun", ignoreCase = true) ||
                head.contains("\nremote ", ignoreCase = true) ||
                trimmedHead.startsWith("remote ", ignoreCase = true)
            ) {
                return CertFile(CertKind.Unknown, fileName, fileName)
            }
        }

        if (head.contains("PRIVATE KEY-----", ignoreCase = true) &&
            !head.contains("BEGIN CERTIFICATE", ignoreCase = true) &&
            !head.contains("BEGIN X509 CERTIFICATE", ignoreCase = true) &&
            !head.contains("BEGIN TRUSTED CERTIFICATE", ignoreCase = true)
        ) {
            return CertFile(CertKind.PrivateKey, fileName, fileName)
        }

        val certs = readCertificates(cleaned)
        if (certs.isNotEmpty()) {
            val pem = toPemChain(certs)
            return CertFile(
                kind = CertKind.Certificate,
                name = fileName,
                description = buildDescription(certs, fileName),
                pem = pem,
            )
        }

        val looksDer = cleaned.firstOrNull() == 0x30.toByte()
        if (ext in PKCS12_EXTENSIONS || (looksDer && ext !in CERT_EXTENSIONS)) {
            return CertFile(CertKind.Pkcs12, fileName, fileName)
        }

        return CertFile(CertKind.Unknown, fileName, fileName)
    }

    fun readCaCertPem(bytes: ByteArray): String? {
        val certs = readCertificates(bytes)
        if (certs.isEmpty()) return null
        return toPemChain(certs)
    }

    fun readCertificates(bytes: ByteArray): List<X509Certificate> {
        if (bytes.isEmpty()) return emptyList()
        val cleaned = stripUtf8Bom(bytes)
        val cf = CertificateFactory.getInstance("X.509")

        // 1) Extract explicit PEM blocks first so leading comments / Bag Attributes / CRLF never break parsing
        val text = runCatching { cleaned.decodeToString() }.getOrNull()
        if (text != null) {
            val matches = PEM_BLOCK_REGEX.findAll(text).toList()
            if (matches.isNotEmpty()) {
                val parsed = matches.mapNotNull { m ->
                    val b64 = m.groupValues[1].replace(Regex("\\s+"), "")
                    runCatching {
                        val der = Base64.decode(b64)
                        cf.generateCertificate(ByteArrayInputStream(der)) as? X509Certificate
                    }.getOrNull()
                }
                if (parsed.isNotEmpty()) return parsed
            }
        }

        // 2) Standard DER / X.509 / PKCS#7 chain stream
        runCatching {
            val certs = cf.generateCertificates(ByteArrayInputStream(cleaned))
                .mapNotNull { it as? X509Certificate }
            if (certs.isNotEmpty()) return certs
        }

        // 3) Bare Base64 certificate body without PEM header/footer markers
        if (text != null) {
            val compact = text.replace(Regex("\\s+"), "")
            if (compact.length >= 64 &&
                compact.length % 4 == 0 &&
                compact.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it in "+/=" }
            ) {
                runCatching {
                    val der = Base64.decode(compact)
                    val cert = cf.generateCertificate(ByteArrayInputStream(der)) as? X509Certificate
                    if (cert != null) return listOf(cert)
                }
            }
        }

        return emptyList()
    }

    fun subjectLabel(cert: X509Certificate): String? {
        val dn = cert.subjectX500Principal.name.takeIf { it.isNotBlank() } ?: return null
        val cn = dn.split(',')
            .map { it.trim() }
            .firstOrNull { it.startsWith("CN=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.trim()
        return cn?.takeIf { it.isNotEmpty() } ?: dn
    }

    fun toPem(cert: X509Certificate): String? = runCatching {
        val b64 = Base64.encode(cert.encoded)
        buildString {
            append("-----BEGIN CERTIFICATE-----\n")
            b64.chunked(64).forEach { append(it).append('\n') }
            append("-----END CERTIFICATE-----\n")
        }
    }.getOrNull()

    fun toPemChain(certs: List<X509Certificate>): String? {
        if (certs.isEmpty()) return null
        val pems = certs.mapNotNull { toPem(it) }
        if (pems.isEmpty()) return null
        return pems.joinToString(separator = "")
    }

    private fun buildDescription(certs: List<X509Certificate>, fileName: String): String {
        val firstLabel = subjectLabel(certs.first()) ?: return fileName
        return if (certs.size == 1) firstLabel else "$firstLabel (+${certs.size - 1})"
    }

    private fun stripUtf8Bom(bytes: ByteArray): ByteArray =
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            bytes.copyOfRange(3, bytes.size)
        } else {
            bytes
        }
}
