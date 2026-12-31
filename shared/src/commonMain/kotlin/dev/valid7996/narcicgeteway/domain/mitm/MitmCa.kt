package dev.valid7996.narcicgeteway.domain.mitm

import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.Calendar
import java.util.Date
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * Local MITM certificate authority. Generated on first use on the device,
 * stored only in the app-private MITM directory, and installed into the
 * Android user trust store only by the user's own system-dialog consent.
 * Certificates are DER-encoded here so no extra crypto dependency ships.
 */
class MitmCa private constructor(
    val caCert: X509Certificate,
    private val caKey: PrivateKey,
    private val leafKeyPair: KeyPair,
    val certPem: String,
    val certDer: ByteArray,
) {
    private val leafCache = ConcurrentHashMap<String, X509Certificate>()
    private val contextCache = ConcurrentHashMap<String, SSLContext>()
    private val random = SecureRandom()

    val fingerprintHex: String
        get() = MessageDigest.getInstance("SHA-256").digest(certDer)
            .joinToString(":") { "%02X".format(it) }

    private fun serverContextFor(host: String): SSLContext {
        val clean = host.trim().trim('[', ']').lowercase()
        contextCache[clean]?.let { return it }
        val leaf = leafFor(clean)
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
        keyStore.load(null, null)
        val password = "narcic-mitm".toCharArray()
        keyStore.setKeyEntry(
            "leaf",
            leafKeyPair.private,
            password,
            arrayOf<java.security.cert.Certificate>(leaf, caCert),
        )
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(keyStore, password)
        val context = SSLContext.getInstance("TLS")
        context.init(kmf.keyManagers, null, random)
        contextCache[clean] = context
        return context
    }

    /** Server-side TLS socket terminating [host] with a leaf signed by this CA. */
    fun terminate(plain: java.net.Socket, host: String, timeoutMs: Int): SSLSocket {
        val context = serverContextFor(host)
        // autoClose=false so a failed handshake does not close the raw socket
        // before the caller replays the ClientHello into a plain tunnel.
        val tls = context.socketFactory.createSocket(plain, host, plain.port, false) as SSLSocket
        tls.useClientMode = false
        tls.soTimeout = timeoutMs
        runCatching {
            val params = tls.sslParameters
            params.applicationProtocols = arrayOf("http/1.1")
            tls.sslParameters = params
        }
        tls.startHandshake()
        tls.soTimeout = 0
        return tls
    }

    fun leafFor(host: String): X509Certificate {
        val clean = host.trim().trim('[', ']').lowercase()
        leafCache[clean]?.let { return it }
        val now = System.currentTimeMillis()
        val cert = buildCertificate(
            subjectCn = clean,
            subjectKey = leafKeyPair,
            issuerCn = CA_CN,
            issuerKey = caKey,
            serial = BigInteger(64, random).abs().add(BigInteger.ONE),
            notBefore = Date(now - 86_400_000L),
            notAfter = Date(now + 825L * 86_400_000L),
            isCa = false,
            sanDns = clean.takeIf { !isIpLiteral(it) },
            sanIp = clean.takeIf { isIpLiteral(it) },
        )
        leafCache[clean] = cert
        return cert
    }

    companion object {
        const val CA_CN = "narcic.ca"
        const val EXPORT_FILE = "narcic.ca.crt"
        const val CERT_FILE = "ca.crt"
        const val KEY_FILE = "ca.key"

        fun loadOrCreate(dir: File): MitmCa {
            dir.mkdirs()
            val certFile = File(dir, CERT_FILE)
            val keyFile = File(dir, KEY_FILE)
            if (certFile.isFile && keyFile.isFile) {
                runCatching {
                    val pem = certFile.readText()
                    val der = pemToDer(pem)
                    val cert = parseCert(der)
                    val keyBytes = Base64.getDecoder().decode(keyFile.readText().trim())
                    val key = KeyFactory.getInstance("RSA")
                        .generatePrivate(PKCS8EncodedKeySpec(keyBytes))
                    // A CA minted under the old name must be replaced, not
                    // reused: its subject would not match the leaf issuer.
                    if (hasExpectedName(cert)) {
                        return MitmCa(cert, key, generateRsa(), pem, der)
                    }
                }
            }
            return create(dir)
        }

        fun create(dir: File): MitmCa {
            dir.mkdirs()
            val caKeys = generateRsa()
            val now = System.currentTimeMillis()
            val cert = buildCertificate(
                subjectCn = CA_CN,
                subjectKey = caKeys,
                issuerCn = CA_CN,
                issuerKey = caKeys.private,
                serial = BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE),
                notBefore = Date(now - 86_400_000L),
                notAfter = Date(now + 3_650L * 86_400_000L),
                isCa = true,
                sanDns = null,
                sanIp = null,
            )
            val der = cert.encoded
            val pem = derToPem(der)
            File(dir, CERT_FILE).writeText(pem)
            File(dir, KEY_FILE).writeText(
                Base64.getEncoder().encodeToString(caKeys.private.encoded),
            )
            runCatching { File(dir, KEY_FILE).setReadable(false, false) }
            runCatching { File(dir, KEY_FILE).setReadable(true, true) }
            return MitmCa(cert, caKeys.private, generateRsa(), pem, der)
        }

        fun delete(dir: File) {
            runCatching { File(dir, CERT_FILE).delete() }
            runCatching { File(dir, KEY_FILE).delete() }
        }

        fun status(dir: File, installed: Boolean): MitmCaStatus {
            val certFile = File(dir, CERT_FILE)
            if (!certFile.isFile) return MitmCaStatus(exists = false, installed = false)
            return runCatching {
                val der = pemToDer(certFile.readText())
                val cert = parseCert(der)
                MitmCaStatus(
                    exists = true,
                    installed = installed,
                    fingerprint = MessageDigest.getInstance("SHA-256").digest(der)
                        .joinToString(":") { "%02X".format(it) },
                    subject = cert.subjectX500Principal.name,
                )
            }.getOrDefault(MitmCaStatus(exists = true, installed = installed))
        }

        private fun hasExpectedName(cert: X509Certificate): Boolean =
            cert.subjectX500Principal.name.split(',').any {
                it.trim().equals("CN=$CA_CN", ignoreCase = true)
            }

        private fun generateRsa(): KeyPair =
            KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

        private fun parseCert(der: ByteArray): X509Certificate =
            CertificateFactory.getInstance("X.509")
                .generateCertificate(der.inputStream()) as X509Certificate

        private fun pemToDer(pem: String): ByteArray = Base64.getDecoder().decode(
            pem.substringAfter("-----BEGIN CERTIFICATE-----")
                .substringBefore("-----END CERTIFICATE-----")
                .replace(Regex("\\s+"), ""),
        )

        private fun derToPem(der: ByteArray): String {
            val body = Base64.getEncoder().encodeToString(der).chunked(64).joinToString("\n")
            return "-----BEGIN CERTIFICATE-----\n$body\n-----END CERTIFICATE-----\n"
        }

        private fun isIpLiteral(host: String): Boolean =
            host.matches(Regex("[0-9.]+")) || host.contains(':')

        // ---- minimal DER encoder -------------------------------------------

        private fun buildCertificate(
            subjectCn: String,
            subjectKey: KeyPair,
            issuerCn: String,
            issuerKey: PrivateKey,
            serial: BigInteger,
            notBefore: Date,
            notAfter: Date,
            isCa: Boolean,
            sanDns: String?,
            sanIp: String?,
        ): X509Certificate {
            val algId = seq(oid(1, 2, 840, 113549, 1, 1, 11), derNull()) // sha256WithRSAEncryption
            val extensions = ArrayList<ByteArray>()
            // basicConstraints
            extensions += extension(
                oidBytes(2, 5, 29, 19),
                critical = true,
                value = if (isCa) seq(derBoolean(true), derInteger(BigInteger.ZERO)) else seq(),
            )
            // keyUsage: CA = digitalSignature+certSign+cRLSign (0x86), leaf = digitalSignature+keyEncipherment (0xA0)
            extensions += extension(
                oidBytes(2, 5, 29, 15),
                critical = true,
                value = derBitString(if (isCa) byteArrayOf(0x86.toByte()) else byteArrayOf(0xA0.toByte())),
            )
            if (!isCa) {
                // extendedKeyUsage = serverAuth
                extensions += extension(
                    oidBytes(2, 5, 29, 37),
                    critical = false,
                    value = seq(oid(1, 3, 6, 1, 5, 5, 7, 3, 1)),
                )
                if (sanDns != null || sanIp != null) {
                    val names = ArrayList<ByteArray>()
                    if (sanDns != null) {
                        names += tlv(0x82, sanDns.toByteArray(Charsets.US_ASCII))
                    }
                    if (sanIp != null) {
                        val bytes = runCatching {
                            java.net.InetAddress.getByName(sanIp).address
                        }.getOrNull()
                        if (bytes != null) names += tlv(0x87, bytes)
                    }
                    if (names.isNotEmpty()) {
                        extensions += extension(
                            oidBytes(2, 5, 29, 17),
                            critical = false,
                            value = seq(*names.toTypedArray()),
                        )
                    }
                }
            }
            val tbs = seq(
                tlv(0xA0, derInteger(BigInteger.valueOf(2))), // version v3
                derInteger(serial),
                algId,
                name(issuerCn),
                seq(generalizedTime(notBefore), generalizedTime(notAfter)),
                name(subjectCn),
                subjectKey.public.encoded, // SubjectPublicKeyInfo, already DER
                tlv(0xA3, seq(*extensions.toTypedArray())),
            )
            val signer = Signature.getInstance("SHA256withRSA")
            signer.initSign(issuerKey)
            signer.update(tbs)
            val signature = signer.sign()
            val certDer = seq(tbs, algId, derBitString(signature))
            return parseCert(certDer)
        }

        private fun name(cn: String): ByteArray {
            val rdn = setOf(seq(oid(2, 5, 4, 3), tlv(0x0C, cn.toByteArray(Charsets.UTF_8))))
            val org = setOf(seq(oid(2, 5, 4, 10), tlv(0x0C, "NarcicGateway".toByteArray(Charsets.UTF_8))))
            return seq(org, rdn)
        }

        private fun extension(oidDer: ByteArray, critical: Boolean, value: ByteArray): ByteArray =
            if (critical) {
                seq(oidDer, derBoolean(true), tlv(0x04, value))
            } else {
                seq(oidDer, tlv(0x04, value))
            }

        private fun generalizedTime(date: Date): ByteArray {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
            cal.time = date
            val text = "%04d%02d%02d%02d%02d%02dZ".format(
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
                cal.get(Calendar.HOUR_OF_DAY),
                cal.get(Calendar.MINUTE),
                cal.get(Calendar.SECOND),
            )
            return tlv(0x18, text.toByteArray(Charsets.US_ASCII))
        }

        private fun derInteger(value: BigInteger): ByteArray = tlv(0x02, value.toByteArray())

        private fun derBoolean(value: Boolean): ByteArray =
            tlv(0x01, byteArrayOf(if (value) 0xFF.toByte() else 0))

        private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)

        private fun derBitString(bytes: ByteArray): ByteArray =
            tlv(0x03, byteArrayOf(0) + bytes)

        private fun oidBytes(vararg parts: Int): ByteArray = oid(*parts)

        private fun oid(vararg parts: Int): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(parts[0] * 40 + parts[1])
            for (part in parts.drop(2)) {
                if (part == 0) {
                    out.write(0)
                    continue
                }
                val stack = ArrayList<Int>()
                var value = part
                while (value > 0) {
                    stack += value and 0x7F
                    value = value shr 7
                }
                for (i in stack.size - 1 downTo 0) {
                    out.write(stack[i] or if (i == 0) 0 else 0x80)
                }
            }
            return tlv(0x06, out.toByteArray())
        }

        private fun seq(vararg items: ByteArray): ByteArray = tlv(0x30, concat(items))

        private fun setOf(vararg items: ByteArray): ByteArray = tlv(0x31, concat(items))

        private fun concat(items: Array<out ByteArray>): ByteArray {
            val out = ByteArrayOutputStream()
            items.forEach { out.write(it) }
            return out.toByteArray()
        }

        private fun tlv(tag: Int, content: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(tag)
            val len = content.size
            when {
                len < 0x80 -> out.write(len)
                len < 0x100 -> {
                    out.write(0x81)
                    out.write(len)
                }
                len < 0x10000 -> {
                    out.write(0x82)
                    out.write(len shr 8)
                    out.write(len and 0xFF)
                }
                else -> {
                    out.write(0x83)
                    out.write(len shr 16)
                    out.write((len shr 8) and 0xFF)
                    out.write(len and 0xFF)
                }
            }
            out.write(content)
            return out.toByteArray()
        }
    }
}
