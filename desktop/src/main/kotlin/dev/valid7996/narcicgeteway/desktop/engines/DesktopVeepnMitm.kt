package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.domain.mitm.MitmCa
import dev.valid7996.narcicgeteway.domain.mitm.MitmCaStatus
import java.io.BufferedInputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory

/**
 * Desktop side of the engines that arrived after 4.3.9 (VeePN guest, MITM).
 * The engines themselves live in shared/commonMain and already run on the
 * JVM (VeepnSocksServer / MitmSocksServer); this file only supplies the
 * platform pieces Android had in app/: encrypted guest-state storage, the
 * MITM CA location/install flow, and the hard traffic verify through the
 * local SOCKS front before Connected is reported.
 */
object DesktopVeepnSecureStore {
    private fun keyFile(): File = File(HostOs.dataDir(), "veepn.key")

    @Synchronized
    private fun key(): SecretKeySpec {
        val file = keyFile()
        val raw = if (file.isFile) {
            runCatching { Base64.getDecoder().decode(file.readText().trim()) }.getOrNull()
        } else {
            null
        }
        if (raw != null && raw.size == 32) return SecretKeySpec(raw, "AES")
        val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
        file.parentFile?.mkdirs()
        file.writeText(Base64.getEncoder().encodeToString(fresh))
        runCatching { file.setReadable(false, false) }
        runCatching { file.setReadable(true, true) }
        runCatching { file.setWritable(false, false) }
        runCatching { file.setWritable(true, true) }
        return SecretKeySpec(fresh, "AES")
    }

    fun encrypt(plain: String): String? = runCatching {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(128, iv))
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.getEncoder().encodeToString(iv + body)
    }.getOrNull()

    fun decrypt(cipherText: String): String? = runCatching {
        val raw = Base64.getDecoder().decode(cipherText.trim())
        require(raw.size > 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(),
            GCMParameterSpec(128, raw.copyOfRange(0, 12)),
        )
        String(cipher.doFinal(raw.copyOfRange(12, raw.size)), Charsets.UTF_8)
    }.getOrNull()
}

object DesktopMitmCa {
    fun dir(): File = File(HostOs.dataDir(), "mitm").apply { mkdirs() }

    fun status(): MitmCaStatus {
        val base = MitmCa.status(dir(), installed = false)
        if (!base.exists) return base
        val ca = runCatching { MitmCa.loadOrCreate(dir()) }.getOrNull() ?: return base
        return MitmCa.status(dir(), installed = isInstalled(ca))
    }

    fun isInstalled(ca: MitmCa): Boolean {
        if (HostOs.current != HostOs.WINDOWS) return false
        return runCatching {
            val store = KeyStore.getInstance("Windows-ROOT")
            store.load(null, null)
            val mine = MessageDigest.getInstance("SHA-256").digest(ca.certDer)
            store.aliases().toList().any { alias ->
                val cert = store.getCertificate(alias) as? X509Certificate ?: return@any false
                MessageDigest.getInstance("SHA-256").digest(cert.encoded).contentEquals(mine)
            }
        }.getOrDefault(false)
    }

    private fun exportFile(): File {
        val ca = MitmCa.loadOrCreate(dir())
        return File(dir(), MitmCa.EXPORT_FILE).apply {
            writeText(ca.certPem, Charsets.US_ASCII)
        }
    }

    /** Windows: per-user Root store via certutil (Windows shows its own
     *  confirmation). Other OSes: open the exported certificate file. */
    fun install() {
        val file = exportFile()
        val opened = runCatching {
            when (HostOs.current) {
                HostOs.WINDOWS -> ProcessBuilder(
                    "certutil", "-user", "-addstore", "-f", "Root", file.absolutePath,
                ).inheritIO().start().waitFor() == 0
                HostOs.MACOS -> ProcessBuilder("open", file.absolutePath).start().waitFor() == 0
                HostOs.LINUX -> ProcessBuilder("xdg-open", file.absolutePath).start().waitFor() == 0
            }
        }.getOrDefault(false)
        LogBus.append(
            "I/Mitm CA install ${if (opened) "done" else "not confirmed"}; " +
                "exported copy at ${file.absolutePath}",
        )
    }

    fun export() {
        val file = exportFile()
        runCatching {
            when (HostOs.current) {
                HostOs.WINDOWS -> ProcessBuilder("explorer.exe", "/select,", file.absolutePath).start()
                HostOs.MACOS -> ProcessBuilder("open", "-R", file.absolutePath).start()
                HostOs.LINUX -> ProcessBuilder("xdg-open", file.parentFile.absolutePath).start()
            }
        }
        LogBus.append("I/Mitm CA exported to ${file.absolutePath}")
    }

    fun regenerate() {
        MitmCa.create(dir())
        LogBus.append("I/Mitm CA regenerated; install it again from the MITM panel")
    }

    fun delete() {
        MitmCa.delete(dir())
        runCatching { File(dir(), MitmCa.EXPORT_FILE).delete() }
        LogBus.append(
            "I/Mitm CA deleted from the app; remove it from the OS trust store too if installed",
        )
    }
}

/** Hard verify shared by VeePN/MITM on desktop: a real HTTPS GET through the
 *  local SOCKS front must answer 204. SOCKS success alone once showed
 *  Connected with zero traffic on Android, so desktop keeps the same bar. */
object DesktopSocksVerify {
    fun https204ThroughSocks(socksPort: Int, ca: MitmCa? = null): Boolean {
        for (host in listOf("cp.cloudflare.com", "www.google.com")) {
            val ok = runCatching {
                val plain = socksConnect(socksPort, host, 443) ?: return@runCatching false
                plain.use { socket ->
                    val tls = tlsOver(socket, host, ca)
                    tls.use { ssl ->
                        ssl.startHandshake()
                        val out = ssl.outputStream
                        out.write(
                            (
                                "GET /generate_204 HTTP/1.1\r\nHost: $host\r\n" +
                                    "User-Agent: NarcicGetway\r\nConnection: close\r\n\r\n"
                                ).toByteArray(Charsets.US_ASCII),
                        )
                        out.flush()
                        isHttp204(readHead(ssl.inputStream))
                    }
                }
            }.getOrDefault(false)
            LogBus.append("I/DesktopVerify https://$host/generate_204 through socks=$socksPort ok=$ok")
            if (ok) return true
        }
        return false
    }

    private fun tlsOver(socket: Socket, host: String, ca: MitmCa?): SSLSocket {
        val context = if (ca == null) {
            SSLContext.getDefault()
        } else {
            val store = KeyStore.getInstance(KeyStore.getDefaultType())
            store.load(null, null)
            store.setCertificateEntry("narcic-ca", ca.caCert)
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            tmf.init(store)
            SSLContext.getInstance("TLS").apply { init(null, tmf.trustManagers, SecureRandom()) }
        }
        val tls = context.socketFactory.createSocket(socket, host, socket.port, false) as SSLSocket
        tls.soTimeout = 10_000
        val params = tls.sslParameters
        params.serverNames = listOf(SNIHostName(host))
        params.endpointIdentificationAlgorithm = "HTTPS"
        tls.sslParameters = params
        return tls
    }

    private fun socksConnect(socksPort: Int, host: String, targetPort: Int): Socket? {
        val socket = Socket()
        socket.connect(InetSocketAddress("127.0.0.1", socksPort), 5_000)
        socket.soTimeout = 10_000
        val input = BufferedInputStream(socket.inputStream)
        val output = socket.outputStream
        output.write(byteArrayOf(5, 1, 0))
        output.flush()
        val greeting = ByteArray(2)
        if (!readFully(input, greeting) || greeting[1].toInt() != 0) {
            socket.close()
            return null
        }
        val hostBytes = host.toByteArray(Charsets.US_ASCII)
        val request = ByteArrayOutputStreamCompat().apply {
            write(byteArrayOf(5, 1, 0, 3, hostBytes.size.toByte()))
            write(hostBytes)
            write(byteArrayOf((targetPort shr 8).toByte(), targetPort.toByte()))
        }.toByteArray()
        output.write(request)
        output.flush()
        val head = ByteArray(4)
        if (!readFully(input, head) || head[1].toInt() != 0) {
            socket.close()
            return null
        }
        val addrLen = when (head[3].toInt()) {
            1 -> 4
            4 -> 16
            3 -> {
                val len = input.read()
                if (len < 0) {
                    socket.close()
                    return null
                }
                len
            }
            else -> {
                socket.close()
                return null
            }
        }
        if (!readFully(input, ByteArray(addrLen + 2))) {
            socket.close()
            return null
        }
        return socket
    }

    private class ByteArrayOutputStreamCompat : java.io.ByteArrayOutputStream()

    private fun isHttp204(head: String): Boolean =
        head.lineSequence().firstOrNull()?.contains(" 204") == true

    private fun readHead(input: java.io.InputStream): String {
        val buf = StringBuilder()
        var prev = 0
        while (buf.length < 8192) {
            val b = input.read()
            if (b < 0) break
            buf.append(b.toChar())
            if (prev == '\r'.code && b == '\n'.code && buf.endsWith("\r\n\r\n")) break
            prev = b
        }
        return buf.toString()
    }

    private fun readFully(input: java.io.InputStream, buffer: ByteArray): Boolean {
        var read = 0
        while (read < buffer.size) {
            val n = input.read(buffer, read, buffer.size - read)
            if (n < 0) return false
            read += n
        }
        return true
    }
}
