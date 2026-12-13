package dev.valid7996.narcicgeteway.core

import android.net.VpnService
import android.system.Os
import android.system.OsConstants
import android.util.Base64
import dev.valid7996.narcicgeteway.core.AppLog as Log
import dev.valid7996.narcicgeteway.domain.warp.WarpRuntime
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.x509.X509V3CertificateGenerator
import org.json.JSONObject
import javax.security.auth.x500.X500Principal
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Security
import java.security.spec.ECGenParameterSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509ExtendedTrustManager

/**
 * Android SslSocket + TCP urgent-byte (MSG_OOB) Cloudflare WARP registration lane
 * adapted from Blackdey's `OobKeyFetch`. BoringSSL on bionic often hangs on POST /reg
 * with OOB; Java SslSocket completes enrollment reliably and writes `warp-identity.toml`.
 */
internal object WarpOobKeyFetch {
    private const val TAG = "WarpOob"
    private const val HOST = "api.cloudflareclient.com"
    private const val API = "/v0a4471/reg"
    private val DEFAULT_IPS = listOf("104.16.24.84", "104.16.192.82")

    private data class Method(val name: String, val mode: String, val sniRel: Int)

    private val METHODS = listOf(
        Method("oob-byte0-nottl", "oob", -1),
        Method("disoob-byte0-ttl1-plain", "disoobplain", -1),
        Method("disoob-byte0-ttl1-andr", "disoobandr", -1),
        Method("disoob-byte0-ttl1-split", "disoobsplit", -1),
        Method("disoob-byte0-ttl1", "disoob", -1),
        Method("oob-insni+5-ttl1", "oobttl", 5),
    )

    private val fetchLock = Any()

    @Volatile
    private var vpnService: VpnService? = null

    fun bindVpn(service: VpnService?) {
        vpnService = service
    }

    init {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
    }

    fun tryFetch(identityFile: File): Boolean = synchronized(fetchLock) {
        note("Key: java-oob lane starting (SslSocket + MSG_OOB)")
        val ips = DEFAULT_IPS
        val masque = try {
            MasqueCred.generate()
        } catch (e: Exception) {
            note("Key: MASQUE cred generate failed: ${e.javaClass.simpleName}: ${e.message}")
            return false
        }
        var fails = 0
        for (method in METHODS) {
            val ip = ips.first()
            note("Key: java-oob ${method.name} registering via $ip")
            val wg = makeWgKey()
            val tos = utcNow()
            val serial = UUID.randomUUID().toString().replace("-", "").take(16)
            val regBody =
                """{"key":"$wg","install_id":"","fcm_token":"","tos":"$tos","model":"PC","serial_number":"$serial","os_version":"","key_type":"curve25519","tunnel_type":"wireguard","locale":"en_US"}"""
            val r1 = http(ip, method, "POST", API, regBody, null)
            if (r1.code == 429) {
                note("Key: java-oob ${method.name} rate limited (429)")
                return false
            }
            if (r1.code != 200) {
                note("Key: java-oob ${method.name} register=${r1.code}")
                fails += 1
                if (fails >= 3) {
                    note("Key: java-oob handing off to native core after $fails attempts")
                    return false
                }
                Thread.sleep(400)
                continue
            }
            val j0 = runCatching { JSONObject(r1.body) }.getOrNull()
            val id = j0?.optString("id").orEmpty()
            val token = j0?.optString("token").orEmpty()
            if (j0 == null || id.isBlank() || token.isBlank()) {
                Thread.sleep(900)
                continue
            }
            val patchBody = """{"key":"${masque.spkiB64}","key_type":"secp256r1","tunnel_type":"masque"}"""
            val r2 = http(ip, method, "PATCH", "$API/$id", patchBody, token)
            if (r2.code != 200) {
                note("Key: java-oob ${method.name} MASQUE=${r2.code}; cleaning up")
                runCatching { http(ip, method, "DELETE", "$API/$id", null, token) }
                Thread.sleep(900)
                continue
            }
            val peerPub = j0.optJSONObject("config")
                ?.optJSONArray("peers")
                ?.optJSONObject(0)
                ?.optString("public_key")
                .orEmpty()
            if (peerPub.isBlank()) {
                runCatching { http(ip, method, "DELETE", "$API/$id", null, token) }
                continue
            }
            val ipv4 = j0.optJSONObject("config")?.optJSONObject("interface")
                ?.optJSONObject("addresses")?.optString("v4").orEmpty()
            val ipv6 = j0.optJSONObject("config")?.optJSONObject("interface")
                ?.optJSONObject("addresses")?.optString("v6").orEmpty()
            var assigned = endpointHost(
                j0.optJSONObject("config")?.optJSONArray("peers")
                    ?.optJSONObject(0)?.optJSONObject("endpoint")?.optString("v4"),
            )
            runCatching {
                val j2 = JSONObject(r2.body)
                val ep2 = endpointHost(
                    j2.optJSONObject("config")?.optJSONArray("peers")
                        ?.optJSONObject(0)?.optJSONObject("endpoint")?.optString("v4"),
                )
                if (ep2.isNotBlank()) assigned = ep2
            }
            val clientId = j0.optJSONObject("config")?.optString("client_id").orEmpty().ifBlank { "AAAA" }
            val org = j0.optJSONObject("account")?.optString("organization").orEmpty()
            val gw = j0.optJSONObject("config")?.optJSONObject("services")?.optString("http_proxy").orEmpty()
            writeToml(
                identityFile,
                id = id,
                token = token,
                certPem = masque.certPem,
                keyPem = masque.keyPem,
                ipv4 = ipv4,
                ipv6 = ipv6,
                wgPrivate = wg,
                peerPub = peerPub,
                clientId = clientId,
                org = org,
                gw = gw,
                assigned = assigned,
            )
            note("Key: java-oob ${method.name} registered successfully via $ip")
            return true
        }
        return false
    }

    private data class HttpResult(val code: Int, val body: String)

    private fun http(
        ip: String,
        method: Method,
        verb: String,
        path: String,
        body: String?,
        token: String?,
    ): HttpResult {
        fun once(): HttpResult = openSsl(ip, method).use { session ->
            val ssl = session.ssl
            ssl.startHandshake()
            val bodyBytes = body?.toByteArray(StandardCharsets.UTF_8) ?: ByteArray(0)
            val head = StringBuilder()
            head.append(verb).append(' ').append(path).append(" HTTP/1.1\r\n")
            head.append("Host: ").append(HOST).append("\r\n")
            head.append("CF-Client-Version: a-6.35-4471\r\n")
            head.append("User-Agent: WARP for Android\r\n")
            head.append("Content-Type: application/json; charset=UTF-8\r\n")
            head.append("Connection: close\r\n")
            if (!token.isNullOrBlank()) head.append("Authorization: Bearer ").append(token).append("\r\n")
            head.append("Content-Length: ").append(bodyBytes.size).append("\r\n\r\n")
            val out = ssl.outputStream
            out.write(head.toString().toByteArray(StandardCharsets.US_ASCII))
            if (bodyBytes.isNotEmpty()) out.write(bodyBytes)
            out.flush()
            val raw = readHttp(ssl.inputStream)
            if (raw.isEmpty()) return HttpResult(0, "READ empty")
            val sp = raw.indexOf(' ')
            val sp2 = if (sp < 0) -1 else raw.indexOf(' ', sp + 1)
            val code = if (sp >= 0 && sp2 > sp) raw.substring(sp + 1, sp2).toIntOrNull() ?: 0 else 0
            val hdrEnd = raw.indexOf("\r\n\r\n")
            val rbody = if (hdrEnd >= 0) raw.substring(hdrEnd + 4) else raw
            HttpResult(code, rbody)
        }
        var result = try {
            once()
        } catch (e: Exception) {
            HttpResult(0, "${e.javaClass.simpleName}: ${e.message}")
        }
        if (result.code == 0) {
            Thread.sleep(250)
            result = try {
                once()
            } catch (e: Exception) {
                HttpResult(0, "${e.javaClass.simpleName}: ${e.message}")
            }
        }
        return result
    }

    private fun readHttp(inp: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = try {
                inp.read(buf)
            } catch (_: Exception) {
                -1
            }
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }

    private class SslSession(val ssl: SSLSocket, private val cleanup: Closeable) : Closeable {
        override fun close() {
            runCatching { ssl.close() }
            runCatching { cleanup.close() }
        }
    }

    private fun openSsl(ip: String, method: Method): SslSession {
        val trustAll = arrayOf<javax.net.ssl.TrustManager>(object : X509ExtendedTrustManager() {
            override fun checkClientTrusted(c: Array<java.security.cert.X509Certificate>, a: String) {}
            override fun checkServerTrusted(c: Array<java.security.cert.X509Certificate>, a: String) {}
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
            override fun checkClientTrusted(c: Array<java.security.cert.X509Certificate>, a: String, s: Socket) {}
            override fun checkServerTrusted(c: Array<java.security.cert.X509Certificate>, a: String, s: Socket) {}
            override fun checkClientTrusted(c: Array<java.security.cert.X509Certificate>, a: String, e: SSLEngine) {}
            override fun checkServerTrusted(c: Array<java.security.cert.X509Certificate>, a: String, e: SSLEngine) {}
        })
        val ctx = SSLContext.getInstance("TLSv1.2")
        ctx.init(null, trustAll, SecureRandom())
        val base = ctx.socketFactory
        val srv = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val done = AtomicBoolean(false)
        val upstreamHolder = arrayOfNulls<Socket>(1)
        val pump = Thread({
            var cli: Socket? = null
            var up: Socket? = null
            try {
                srv.soTimeout = 10_000
                cli = srv.accept()
                cli.tcpNoDelay = true
                cli.soTimeout = 12_000
                up = Socket()
                vpnService?.let { vpn ->
                    runCatching { up.bind(InetSocketAddress(0)) }
                    runCatching { vpn.protect(up) }
                }
                up.connect(InetSocketAddress(InetAddress.getByName(ip), 443), 6_000)
                up.tcpNoDelay = true
                up.soTimeout = 12_000
                upstreamHolder[0] = up
                val desyncOut = OobDesyncOutput(up, up.getOutputStream(), method)
                val tDown = Thread({
                    copyStream(up.getInputStream(), cli.getOutputStream())
                }, "warp-oob-down").apply {
                    isDaemon = true
                    start()
                }
                copyStream(cli.getInputStream(), desyncOut)
                runCatching { up.shutdownOutput() }
                tDown.join(2_000)
            } catch (_: Exception) {
            } finally {
                done.set(true)
                runCatching { cli?.close() }
                runCatching { up?.close() }
                runCatching { srv.close() }
            }
        }, "warp-oob-relay").apply {
            isDaemon = true
            start()
        }
        val fac = object : SSLSocketFactory() {
            private fun tune(s: Socket): Socket {
                val ssl = s as SSLSocket
                val supported = ssl.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
                if (supported.isNotEmpty()) ssl.enabledProtocols = supported
                val p = ssl.sslParameters ?: SSLParameters()
                p.serverNames = listOf(SNIHostName(HOST))
                ssl.sslParameters = p
                ssl.soTimeout = 12_000
                return s
            }
            override fun getDefaultCipherSuites() = base.defaultCipherSuites
            override fun getSupportedCipherSuites() = base.supportedCipherSuites
            override fun createSocket(s: Socket, h: String, p: Int, a: Boolean) = tune(base.createSocket(s, HOST, 443, a))
            override fun createSocket(h: String, p: Int) = tune(base.createSocket(h, p))
            override fun createSocket(h: String, p: Int, l: InetAddress, lp: Int) = tune(base.createSocket(h, p, l, lp))
            override fun createSocket(a: InetAddress, p: Int) = tune(base.createSocket(a, p))
            override fun createSocket(a: InetAddress, p: Int, l: InetAddress, lp: Int) = tune(base.createSocket(a, p, l, lp))
        }
        val raw = Socket("127.0.0.1", srv.localPort)
        raw.tcpNoDelay = true
        raw.soTimeout = 12_000
        val ssl = fac.createSocket(raw, HOST, 443, true) as SSLSocket
        return SslSession(ssl, Closeable {
            done.set(true)
            runCatching { raw.close() }
            runCatching { upstreamHolder[0]?.close() }
            runCatching { srv.close() }
            pump.interrupt()
        })
    }

    private class OobDesyncOutput(
        private val sock: Socket,
        private val raw: OutputStream,
        private val method: Method,
    ) : FilterOutputStream(raw) {
        private var sent = false

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (sent || len < 6 || b[off] != 0x16.toByte() || b[off + 1] != 0x03.toByte()) {
                raw.write(b, off, len)
                return
            }
            sent = true
            val first = byteArrayOf(b[off])
            val cut = if (method.sniRel >= 0) {
                val sniIdx = indexOfAscii(b, off, off + len, HOST)
                if (sniIdx > off && sniIdx + method.sniRel < off + len) sniIdx - off + method.sniRel else len / 2
            } else {
                len
            }
            val pre = b.copyOfRange(off + 1, off + cut)
            val rest = b.copyOfRange(off + cut, off + len)

            when (method.mode) {
                "oob" -> {
                    sock.sendUrgentData(0x00)
                    raw.write(b, off, len)
                }
                "oobttl" -> {
                    raw.write(first)
                    raw.write(pre)
                    raw.flush()
                    withTtl1 { sock.sendUrgentData(0x00) }
                    if (rest.isNotEmpty()) raw.write(rest)
                }
                "disoobplain" -> {
                    raw.write(first)
                    raw.flush()
                    withTtl1 { sock.sendUrgentData(0x00) }
                    if (pre.isNotEmpty()) raw.write(pre)
                    if (rest.isNotEmpty()) raw.write(rest)
                }
                "disoobandr" -> {
                    withTtl1 {
                        raw.write(first)
                        raw.flush()
                        sock.sendUrgentData(0x00)
                    }
                    if (pre.isNotEmpty()) raw.write(pre)
                    if (rest.isNotEmpty()) raw.write(rest)
                }
                "disoobsplit" -> {
                    val splitAt = (off + len / 3).coerceIn(off + 1, off + len - 1)
                    raw.write(b, off, splitAt - off)
                    raw.flush()
                    withTtl1 { sock.sendUrgentData(0x00) }
                    raw.write(b, splitAt, off + len - splitAt)
                }
                else -> {
                    raw.write(first)
                    raw.flush()
                    withTtl1 { sock.sendUrgentData(0x00) }
                    if (pre.isNotEmpty()) raw.write(pre)
                    if (rest.isNotEmpty()) raw.write(rest)
                }
            }
            raw.flush()
        }

        private inline fun withTtl1(block: () -> Unit) {
            setSocketTtl(sock, 1)
            try {
                block()
            } finally {
                setSocketTtl(sock, 64)
            }
        }
    }

    private val setsockoptIntMethod by lazy {
        runCatching {
            Os::class.java.getMethod(
                "setsockoptInt",
                java.io.FileDescriptor::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
        }.getOrNull()
    }

    private fun setSocketTtl(sock: Socket, ttl: Int) {
        val fd = fdOf(sock) ?: return
        runCatching {
            setsockoptIntMethod?.invoke(null, fd, OsConstants.IPPROTO_IP, OsConstants.IP_TTL, ttl)
        }
    }

    private fun fdOf(sock: Socket): java.io.FileDescriptor? = runCatching {
        val implField = Socket::class.java.getDeclaredField("impl").apply { isAccessible = true }
        val impl = implField.get(sock) ?: return@runCatching null
        val getFd = runCatching { impl.javaClass.getDeclaredMethod("getFileDescriptor").apply { isAccessible = true } }.getOrNull()
        if (getFd != null) return@runCatching getFd.invoke(impl) as? java.io.FileDescriptor
        val fdField = generateSequence<Class<*>>(impl.javaClass) { it.superclass }
            .firstNotNullOfOrNull { cls -> runCatching { cls.getDeclaredField("fd") }.getOrNull() }
            ?: return@runCatching null
        fdField.isAccessible = true
        fdField.get(impl) as? java.io.FileDescriptor
    }.getOrNull()

    private fun copyStream(inp: InputStream, out: OutputStream) {
        val buf = ByteArray(8192)
        while (true) {
            val n = try {
                inp.read(buf)
            } catch (_: Exception) {
                -1
            }
            if (n <= 0) break
            try {
                out.write(buf, 0, n)
                out.flush()
            } catch (_: Exception) {
                break
            }
        }
    }

    private fun indexOfAscii(buf: ByteArray, start: Int, end: Int, needle: String): Int {
        val n = needle.toByteArray(StandardCharsets.US_ASCII)
        for (i in start..(end - n.size)) {
            var match = true
            for (j in n.indices) {
                if (buf[i + j] != n[j]) {
                    match = false
                    break
                }
            }
            if (match) return i
        }
        return -1
    }

    private data class MasqueCred(val spkiB64: String, val certPem: String, val keyPem: String) {
        companion object {
            @Suppress("DEPRECATION")
            fun generate(): MasqueCred {
                val kpg = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
                val kp = kpg.generateKeyPair()
                val spki = Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)
                val now = System.currentTimeMillis()
                val dn = X500Principal("CN=Cloudflare")
                val serial = (SecureRandom().nextLong() and Long.MAX_VALUE).coerceAtLeast(1L)
                val cert = X509V3CertificateGenerator().apply {
                    setSerialNumber(BigInteger.valueOf(serial))
                    setIssuerDN(dn)
                    setSubjectDN(dn)
                    setNotBefore(Date(now - 86_400_000L))
                    setNotAfter(Date(now + 365L * 86_400_000L))
                    setPublicKey(kp.public)
                    setSignatureAlgorithm("SHA256withECDSA")
                }.generate(kp.private)
                return MasqueCred(
                    spkiB64 = spki,
                    certPem = toPem("CERTIFICATE", cert.encoded),
                    keyPem = toPem("PRIVATE KEY", kp.private.encoded),
                )
            }
        }
    }

    private fun toPem(label: String, der: ByteArray): String {
        val b64 = Base64.encodeToString(der, Base64.NO_WRAP).chunked(64).joinToString("\n")
        return "-----BEGIN $label-----\n$b64\n-----END $label-----\n"
    }

    private fun makeWgKey(): String {
        val kb = ByteArray(32)
        SecureRandom().nextBytes(kb)
        return Base64.encodeToString(kb, Base64.NO_WRAP)
    }

    private fun utcNow(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    private fun endpointHost(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val i = raw.lastIndexOf(':')
        return if (i > 0) raw.substring(0, i) else raw
    }

    private fun writeToml(
        file: File,
        id: String,
        token: String,
        certPem: String,
        keyPem: String,
        ipv4: String,
        ipv6: String,
        wgPrivate: String,
        peerPub: String,
        clientId: String,
        org: String,
        gw: String,
        assigned: String,
    ) {
        fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "")
        val issued = System.currentTimeMillis() / 1000
        val text = buildString {
            append("device_id = \"").append(esc(id)).append("\"\n")
            append("access_token = \"").append(esc(token)).append("\"\n")
            append("cert_pem = \"").append(esc(certPem)).append("\"\n")
            append("key_pem = \"").append(esc(keyPem)).append("\"\n")
            append("cert_issued_at = ").append(issued).append('\n')
            append("ipv4 = \"").append(esc(ipv4)).append("\"\n")
            append("ipv6 = \"").append(esc(ipv6)).append("\"\n")
            append("wg_private_key = \"").append(esc(wgPrivate)).append("\"\n")
            append("wg_peer_public_key = \"").append(esc(peerPub)).append("\"\n")
            append("client_id = \"").append(esc(clientId)).append("\"\n")
            append("organization = \"").append(esc(org)).append("\"\n")
            append("gateway_proxy = \"").append(esc(gw)).append("\"\n")
            append("assigned_endpoint = \"").append(esc(assigned)).append("\"\n")
        }
        file.parentFile?.mkdirs()
        file.writeText(text, StandardCharsets.UTF_8)
    }

    private fun note(msg: String) {
        Log.i(TAG, msg)
        WarpRuntime.appendLog(msg)
    }
}
