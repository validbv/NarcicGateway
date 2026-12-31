package dev.valid7996.narcicgeteway.domain.mitm

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.domain.net.SocksUdpDnsRelay
import dev.valid7996.narcicgeteway.domain.net.VirtualDns
import dev.valid7996.narcicgeteway.domain.veepn.VeepnClient
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

enum class MitmAction { BLOCK, DIRECT, REPACK }

data class MitmRoute(
    val id: String,
    val action: MitmAction,
    val sni: String = "",
    val dns: String = "doh",
    val shape: String = "race",
    val redirectIps: List<String> = emptyList(),
    val certNames: List<String> = emptyList(),
)

/**
 * Ordered per-host routing, same shape as the reference profile: block and
 * direct lists first, then the fronted services, then a catch-all fronted
 * default. Suffixes below are this app's own curated service lists.
 */
object MitmRoutes {
    private val directSuffixes = listOf(
        "ir", "local", "lan", "home", "localhost",
        "speedtest.net", "fast.com",
    )
    private val googleSuffixes = listOf(
        "google.com", "googleapis.com", "gstatic.com", "youtube.com",
        "ytimg.com", "ggpht.com", "gvt1.com", "gvt2.com", "googlevideo.com",
        "googletagmanager.com", "doubleclick.net", "blogger.com",
        "gmail.com", "googleusercontent.com", "withgoogle.com",
    )
    private val fastlySuffixes = listOf(
        "fastly.net", "fastly.com", "github.com", "githubusercontent.com",
        "github.io", "reddit.com", "redd.it", "python.org", "pypi.org",
        "cnn.com", "buzzfeed.com",
    )
    private val metaSuffixes = listOf(
        "facebook.com", "fbcdn.net", "instagram.com", "cdninstagram.com",
        "whatsapp.com", "whatsapp.net", "meta.com", "messenger.com",
        "threads.net",
    )
    private val xSuffixes = listOf("x.com", "twitter.com", "t.co", "twimg.com")
    private val cloudflareSuffixes = listOf(
        "cloudflare.com", "cloudflare-ech.com", "cloudflareinsights.com",
        "cloudflarestream.com",
    )

    private fun matches(host: String, suffixes: List<String>): Boolean {
        val clean = host.lowercase().trimEnd('.')
        return suffixes.any { clean == it || clean.endsWith(".$it") }
    }

    private fun customList(raw: String): List<String> =
        raw.split(',', '\n', ';', ' ')
            .map { it.trim().lowercase().trimStart('*').trimStart('.') }
            .filter { it.isNotEmpty() }

    fun route(host: String, settings: MitmSettings): MitmRoute {
        val clean = host.lowercase().trimEnd('.')
        if (matches(clean, customList(settings.customBlock))) {
            return MitmRoute("custom-block", MitmAction.BLOCK)
        }
        if (matches(clean, customList(settings.customDirect))) {
            return MitmRoute("custom-direct", MitmAction.DIRECT, dns = "system")
        }
        if (settings.bypassIr && matches(clean, directSuffixes)) {
            return MitmRoute("direct", MitmAction.DIRECT, dns = "system")
        }
        if (matches(clean, customList(settings.customFront))) {
            return MitmRoute(
                "custom-front", MitmAction.REPACK,
                sni = settings.customFrontSni.ifBlank { settings.defaultSni },
                dns = settings.dnsMode, shape = settings.shape,
            )
        }
        return when {
            matches(clean, googleSuffixes) -> MitmRoute(
                "google", MitmAction.REPACK, sni = "www.google.com",
                dns = "doh", shape = "fragA",
                certNames = listOf("www.google.com", "dns.google", "www.youtube.com"),
            )
            matches(clean, fastlySuffixes) -> MitmRoute(
                "fastly", MitmAction.REPACK, sni = "www.python.org",
                dns = "redirect", shape = "oob",
                redirectIps = listOf(
                    "151.101.64.223", "151.101.0.223",
                    "151.101.128.223", "151.101.192.223",
                ),
                certNames = listOf("www.python.org", "pypi.org", "fastly.com", "github.com"),
            )
            matches(clean, metaSuffixes) -> MitmRoute(
                "meta", MitmAction.REPACK, sni = "www.microsoft.com",
                dns = "doh", shape = "fragB",
                certNames = listOf("www.microsoft.com", "www.facebook.com", "www.instagram.com"),
            )
            matches(clean, xSuffixes) -> MitmRoute(
                "x", MitmAction.REPACK, sni = "fromMitM",
                dns = "redirect", shape = "oob",
                redirectIps = listOf("188.114.99.0"),
                certNames = listOf("x.com", "twitter.com", "twimg.com"),
            )
            matches(clean, cloudflareSuffixes) -> MitmRoute(
                "cloudflare", MitmAction.REPACK, sni = "fromMitM",
                dns = "redirect", shape = "fragB",
                redirectIps = listOf("188.114.99.0"),
                certNames = listOf("cloudflare-ech.com", "twimg.com"),
            )
            else -> MitmRoute(
                "fronted-default", MitmAction.REPACK,
                sni = settings.defaultSni, dns = settings.dnsMode,
                shape = if (settings.shape == "race") "fragA" else settings.shape,
            )
        }
    }

    fun sniFor(host: String, route: MitmRoute, settings: MitmSettings): String = when {
        route.sni.isBlank() || route.sni == "fromMitM" -> host
        else -> route.sni
    }.ifBlank { settings.defaultSni }
}

/** ClientHello fragmentation shapes, same split plans as the reference. */
data class MitmShape(
    val id: String,
    val oob: Boolean,
    val helloLengths: List<Int>,
    val helloDelaysMs: List<Long>,
    val restLengths: List<Int>,
    val restDelaysMs: List<Long>,
    val restMaxSplit: Int,
)

object MitmShapes {
    val all: List<MitmShape> = listOf(
        MitmShape("oob", true, listOf(43), listOf(30), listOf(43), listOf(30), 2),
        MitmShape("fragA", false, listOf(6, 32, 1), listOf(0, 0, 0), listOf(48, 1), listOf(1, 1), 11),
        MitmShape("fragB", false, listOf(0, 38, 1), listOf(0, 0, 0), listOf(48, 1), listOf(1, 1), 11),
    )

    fun byId(id: String): MitmShape? = all.firstOrNull { it.id == id }
}

/**
 * Output stream that splits the first TLS record writes into the shape's
 * pieces with delays, so the ClientHello crosses the filter fragmented
 * while the byte stream itself is unchanged.
 */
class FragmentingOutputStream(
    out: OutputStream,
    private val shape: MitmShape,
    private val urgent: (Int) -> Unit = {},
) : FilterOutputStream(out) {
    private var helloDone = false
    private var restSplits = 0

    @Synchronized
    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len <= 0) return
        if (!helloDone) {
            helloDone = true
            writeSplit(b, off, len, shape.helloLengths, shape.helloDelaysMs, first = true)
            return
        }
        if (restSplits < shape.restMaxSplit && len > 1) {
            restSplits++
            writeSplit(b, off, len, shape.restLengths, shape.restDelaysMs, first = false)
            return
        }
        out.write(b, off, len)
    }

    override fun write(b: Int) {
        write(byteArrayOf(b.toByte()), 0, 1)
    }

    private fun writeSplit(
        b: ByteArray,
        off: Int,
        len: Int,
        lengths: List<Int>,
        delaysMs: List<Long>,
        first: Boolean,
    ) {
        var pos = off
        var remaining = len
        var index = 0
        while (remaining > 0 && index < lengths.size) {
            val take = minOf(lengths[index], remaining)
            if (take > 0) {
                out.write(b, pos, take)
                out.flush()
                if (first && shape.oob && index == 0) {
                    runCatching { urgent(b[pos].toInt() and 0xFF) }
                }
                pos += take
                remaining -= take
            }
            val delay = delaysMs.getOrElse(index) { 0L }
            if (delay > 0 && remaining > 0) {
                runCatching { Thread.sleep(delay) }
            }
            index++
        }
        if (remaining > 0) {
            out.write(b, pos, remaining)
            out.flush()
        }
    }
}

/** Socket wrapper whose output fragments; used under the upstream SSLSocket. */
class FragmentingSocket(
    private val delegate: Socket,
    shape: MitmShape,
) : Socket() {
    private val fragmenting = FragmentingOutputStream(delegate.outputStream, shape) { byte ->
        runCatching { delegate.sendUrgentData(byte) }
    }

    override fun getInputStream(): InputStream = delegate.inputStream
    override fun getOutputStream(): OutputStream = fragmenting
    override fun close() = delegate.close()
    override fun isClosed(): Boolean = delegate.isClosed
    override fun isConnected(): Boolean = delegate.isConnected
    override fun getInetAddress(): InetAddress? = delegate.inetAddress
    override fun getPort(): Int = delegate.port
    override fun getLocalAddress(): InetAddress? = delegate.localAddress
    override fun getLocalPort(): Int = delegate.localPort
    override fun setSoTimeout(timeout: Int) {
        delegate.soTimeout = timeout
    }

    override fun getSoTimeout(): Int = delegate.soTimeout
    override fun setTcpNoDelay(on: Boolean) {
        delegate.tcpNoDelay = on
    }

    override fun shutdownInput() = delegate.shutdownInput()
    override fun shutdownOutput() = delegate.shutdownOutput()
}

/** Socket wrapper replaying buffered bytes first (plain-tunnel fallback). */
class PreloadedSocket(
    private val delegate: Socket,
    private val prefix: ByteArray,
    private val source: InputStream = delegate.inputStream,
) : Socket() {
    private val input: InputStream = object : InputStream() {
        private var pos = 0
        override fun read(): Int {
            if (pos < prefix.size) return prefix[pos++].toInt() and 0xFF
            return source.read()
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos < prefix.size) {
                val take = minOf(len, prefix.size - pos)
                System.arraycopy(prefix, pos, b, off, take)
                pos += take
                return take
            }
            return source.read(b, off, len)
        }
    }

    override fun getInputStream(): InputStream = input
    override fun getOutputStream(): OutputStream = delegate.outputStream
    override fun close() = delegate.close()
    override fun isClosed(): Boolean = delegate.isClosed
    override fun isConnected(): Boolean = delegate.isConnected
    override fun getInetAddress(): InetAddress? = delegate.inetAddress
    override fun getPort(): Int = delegate.port
    override fun getLocalAddress(): InetAddress? = delegate.localAddress
    override fun getLocalPort(): Int = delegate.localPort
    override fun setSoTimeout(timeout: Int) {
        delegate.soTimeout = timeout
    }

    override fun getSoTimeout(): Int = delegate.soTimeout
    override fun setTcpNoDelay(on: Boolean) {
        delegate.tcpNoDelay = on
    }

    override fun shutdownInput() = delegate.shutdownInput()
    override fun shutdownOutput() = delegate.shutdownOutput()
}

/**
 * Local SOCKS5 MITM front: virtual DNS for the TUN, TLS termination with
 * the local CA, upstream domain fronting with benign SNI + fragmented
 * ClientHello + real Host, plain-tunnel fallback for apps that do not
 * trust the user CA, direct for .ir/LAN, block list honoured.
 */
class MitmSocksServer(
    private val requestedPort: Int,
    private val ca: MitmCa,
    private val settingsProvider: () -> MitmSettings,
) {
    val virtualDns = VirtualDns()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    var port: Int = -1
        private set

    val isRunning: Boolean get() = serverSocket?.isClosed == false

    private val pool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "mitm-socks").apply { isDaemon = true }
    }
    private val dialLog = java.util.concurrent.atomic.AtomicInteger(0)

    @Volatile
    private var winnerShape: String? = null

    fun start(): Int {
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), requestedPort))
        serverSocket = socket
        port = socket.localPort
        pool.execute {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                pool.execute { handle(client) }
            }
        }
        return port
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        pool.shutdownNow()
    }

    private fun handle(client: Socket) {
        Thread.interrupted()
        try {
            client.tcpNoDelay = true
            client.soTimeout = 15_000
            val input = BufferedInputStream(client.inputStream)
            val output = client.outputStream
            val greeting = ByteArray(2)
            if (!readFully(input, greeting) || greeting[0].toInt() != 5) return
            val methods = ByteArray(greeting[1].toInt() and 0xFF)
            if (!readFully(input, methods)) return
            output.write(byteArrayOf(5, 0))
            output.flush()

            val head = ByteArray(4)
            if (!readFully(input, head) || head[0].toInt() != 5) return
            val command = head[1].toInt() and 0xFF
            val addressType = head[3].toInt() and 0xFF
            val host: String = when (addressType) {
                1 -> {
                    val bytes = ByteArray(4)
                    if (!readFully(input, bytes)) return
                    bytes.joinToString(".") { (it.toInt() and 0xFF).toString() }
                }
                3 -> {
                    val length = input.read()
                    if (length <= 0) return
                    val bytes = ByteArray(length)
                    if (!readFully(input, bytes)) return
                    String(bytes, Charsets.UTF_8)
                }
                4 -> {
                    val bytes = ByteArray(16)
                    if (!readFully(input, bytes)) return
                    InetAddress.getByAddress(bytes).hostAddress ?: return
                }
                else -> {
                    reply(output, 8)
                    return
                }
            }
            val portBytes = ByteArray(2)
            if (!readFully(input, portBytes)) return
            val targetPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)

            if (command == 3) {
                val relay = SocksUdpDnsRelay(virtualDns) { LogBus.append(it) }
                val udpPort = relay.bind()
                output.write(
                    byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, (udpPort shr 8).toByte(), udpPort.toByte()),
                )
                output.flush()
                Thread({ relay.serve() }, "mitm-udp-dns").apply { isDaemon = true }.start()
                try {
                    val drain = ByteArray(1024)
                    while (input.read(drain) >= 0) Unit
                } catch (_: Exception) {
                } finally {
                    relay.stop()
                }
                return
            }
            if (command != 1) {
                reply(output, 7)
                return
            }

            val dialHost = if (virtualDns.isFakeIp(host)) {
                virtualDns.domainFor(host) ?: run {
                    reply(output, 5)
                    return
                }
            } else {
                host
            }
            val settings = settingsProvider().normalized()
            val route = MitmRoutes.route(dialHost, settings)
            if (dialLog.incrementAndGet() <= 50) {
                LogBus.append("I/Mitm dial $dialHost:$targetPort route=${route.id} action=${route.action}")
            }
            when (route.action) {
                MitmAction.BLOCK -> {
                    reply(output, 2)
                    return
                }
                MitmAction.DIRECT -> {
                    val upstream = connectDirect(dialHost, targetPort, settings)
                    if (upstream == null) {
                        reply(output, 5)
                        return
                    }
                    reply(output, 0)
                    client.soTimeout = 0
                    relay(client, input, output, upstream)
                }
                MitmAction.REPACK -> {
                    if (!settings.terminateTls || targetPort != 443 || isIpLiteral(dialHost)) {
                        val upstream = connectDirect(dialHost, targetPort, settings)
                        if (upstream == null) {
                            reply(output, 5)
                            return
                        }
                        reply(output, 0)
                        client.soTimeout = 0
                        relay(client, input, output, upstream)
                        return
                    }
                    reply(output, 0)
                    client.soTimeout = 0
                    repack(client, input, output, dialHost, route, settings)
                }
            }
        } catch (_: Exception) {
            // Client or upstream went away.
        } finally {
            runCatching { client.close() }
        }
    }

    /**
     * Terminate the client's TLS with the local CA, read the HTTP head,
     * then open the fronted upstream and forward head + body. When the
     * client does not trust the CA the handshake fails on the buffered
     * ClientHello, which is replayed into a plain tunnel instead.
     */
    private fun repack(
        client: Socket,
        clientInput: BufferedInputStream,
        clientOutput: OutputStream,
        host: String,
        route: MitmRoute,
        settings: MitmSettings,
    ) {
        // Peek the first TLS record so a failed termination can fall back.
        val firstRecord = readTlsRecord(clientInput) ?: return
        val preloaded = PreloadedSocket(client, firstRecord, clientInput)
        val terminated: SSLSocket = try {
            ca.terminate(preloaded, host, settings.handshakeTimeoutMs)
        } catch (e: Exception) {
            LogBus.append("W/Mitm terminate $host failed (${e.javaClass.simpleName}); plain tunnel")
            val upstream = connectDirect(host, 443, settings) ?: return
            try {
                upstream.outputStream.write(firstRecord)
                upstream.outputStream.flush()
                relay(client, clientInput, clientOutput, upstream)
            } finally {
                runCatching { upstream.close() }
            }
            return
        }
        try {
            val termInput = BufferedInputStream(terminated.inputStream)
            val termOutput = terminated.outputStream
            val headBytes = readHttpHead(termInput) ?: return
            val upstream = connectUpstream(host, route, settings)
            if (upstream == null) {
                LogBus.append("W/Mitm repack $host upstream failed route=${route.id}")
                runCatching {
                    termOutput.write(
                        "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII),
                    )
                    termOutput.flush()
                }
                return
            }
            try {
                upstream.outputStream.write(headBytes)
                upstream.outputStream.flush()
                relay(terminated, termInput, termOutput, upstream)
            } finally {
                runCatching { upstream.close() }
            }
        } finally {
            runCatching { terminated.close() }
        }
    }

    private fun readTlsRecord(input: InputStream): ByteArray? {
        val head = ByteArray(5)
        if (!readFully(input, head)) return null
        if (head[0].toInt() != 0x16) {
            // Not TLS: hand the bytes back through the plain path caller by
            // treating them as the whole first chunk.
            return head
        }
        val length = ((head[3].toInt() and 0xFF) shl 8) or (head[4].toInt() and 0xFF)
        if (length <= 0 || length > 65_536) return null
        val body = ByteArray(length)
        if (!readFully(input, body)) return null
        return head + body
    }

    private fun readHttpHead(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var matched = 0
        val terminator = "\r\n\r\n"
        while (out.size() < 65_536) {
            val b = input.read()
            if (b < 0) break
            out.write(b)
            matched = if (b.toChar() == terminator[matched]) matched + 1 else 0
            if (matched == terminator.length) return out.toByteArray()
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    private fun resolveIps(host: String, route: MitmRoute, settings: MitmSettings): List<String> {
        if (isIpLiteral(host)) return listOf(host)
        if (route.redirectIps.isNotEmpty()) return route.redirectIps
        val mode = if (route.dns.isNotBlank()) route.dns else settings.dnsMode
        if (mode == "system") {
            val system = runCatching {
                InetAddress.getAllByName(host).mapNotNull { it.hostAddress }
            }.getOrDefault(emptyList())
                .filter { ip ->
                    // Poisoned system answers (private/CGNAT/fake-IP) must
                    // not be dialled for public names; fall back below.
                    val p = ip.split('.').mapNotNull { it.toIntOrNull() }
                    p.size != 4 || (p[0] != 0 && p[0] != 10 && p[0] != 127 &&
                        !(p[0] == 172 && p[1] in 16..31) &&
                        !(p[0] == 192 && p[1] == 168) &&
                        !(p[0] == 100 && p[1] in 64..127) &&
                        !(p[0] == 198 && (p[1] == 18 || p[1] == 19)) && p[0] < 224)
                }
            if (system.isNotEmpty()) return system
        }
        return VeepnClient.resolveHost(host)
    }

    private fun connectDirect(host: String, port: Int, settings: MitmSettings): Socket? {
        val route = MitmRoute("direct", MitmAction.DIRECT, dns = settings.dnsMode)
        val ips = resolveIps(host, route, settings).ifEmpty { listOf(host) }
        for (ip in ips.take(4)) {
            val socket = runCatching {
                Socket().apply {
                    tcpNoDelay = true
                    connect(InetSocketAddress(ip, port), settings.connectTimeoutMs)
                    soTimeout = 0
                }
            }.getOrNull()
            if (socket != null) return socket
        }
        return null
    }

    /**
     * Fronted upstream: TCP to the resolved/redirect IP, TLS with the
     * benign SNI and the shape's fragmented ClientHello. The preferred
     * shape gets a head start, the others race; the winner is remembered.
     */
    private fun connectUpstream(host: String, route: MitmRoute, settings: MitmSettings): SSLSocket? {
        val sni = MitmRoutes.sniFor(host, route, settings)
        val ips = resolveIps(host, route, settings)
        if (ips.isEmpty()) {
            LogBus.append("W/Mitm upstream $host: no address")
            return null
        }
        val preferredId = winnerShape ?: route.shape.takeIf { it != "race" }
            ?: settings.shape.takeIf { it != "race" }
        val shapes = if (settings.shape != "race" && route.shape == "race") {
            listOfNotNull(MitmShapes.byId(settings.shape))
        } else {
            val preferred = preferredId?.let { MitmShapes.byId(it) }
            listOfNotNull(preferred) + MitmShapes.all.filter { it != preferred }
        }
        if (shapes.size == 1) {
            return runCatching { dialUpstream(host, sni, ips, shapes.first(), route, settings) }
                .getOrNull()
        }
        val completion = java.util.concurrent.ExecutorCompletionService<Pair<String, SSLSocket>>(pool)
        val futures = ArrayList<java.util.concurrent.Future<Pair<String, SSLSocket>>>()
        var launched = 0
        fun launchNext() {
            if (launched >= shapes.size) return
            val shape = shapes[launched++]
            futures += completion.submit(Callable {
                shape.id to dialUpstream(host, sni, ips, shape, route, settings)
            })
        }
        launchNext()
        var finished = 0
        val deadline = System.nanoTime() +
            TimeUnit.MILLISECONDS.toNanos(settings.handshakeTimeoutMs.toLong() + 5_000)
        while (finished < shapes.size && System.nanoTime() < deadline) {
            val waitMs = if (launched < shapes.size) 80L else 5_000L
            val done = completion.poll(waitMs, TimeUnit.MILLISECONDS)
            if (done == null) {
                if (launched < shapes.size) launchNext() else break
                continue
            }
            finished++
            val result = runCatching { done.get() }.getOrNull()
            if (result != null) {
                winnerShape = result.first
                futures.forEach { if (it !== done) it.cancel(true) }
                pool.execute {
                    val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                    while (System.nanoTime() < until) {
                        val late = runCatching { completion.poll(500, TimeUnit.MILLISECONDS) }
                            .getOrNull() ?: continue
                        runCatching { late.get().second.close() }
                    }
                }
                return result.second
            }
            if (launched < shapes.size) launchNext()
        }
        futures.forEach { it.cancel(true) }
        LogBus.append("W/Mitm upstream $host via $sni failed all shapes")
        return null
    }

    private fun dialUpstream(
        host: String,
        sni: String,
        ips: List<String>,
        shape: MitmShape,
        route: MitmRoute,
        settings: MitmSettings,
    ): SSLSocket {
        var lastError: Exception? = null
        for (ip in ips.take(4)) {
            try {
                val plain = Socket()
                plain.tcpNoDelay = true
                plain.connect(InetSocketAddress(ip, 443), settings.connectTimeoutMs)
                plain.soTimeout = settings.handshakeTimeoutMs
                val fragmented = FragmentingSocket(plain, shape)
                val context = upstreamContext(host, sni, route)
                val tls = context.socketFactory.createSocket(fragmented, sni, 443, true) as SSLSocket
                tls.soTimeout = settings.handshakeTimeoutMs
                val params = tls.sslParameters
                if (!isIpLiteral(sni)) {
                    params.serverNames = listOf(SNIHostName(sni))
                }
                runCatching { params.applicationProtocols = arrayOf("http/1.1") }
                tls.sslParameters = params
                tls.startHandshake()
                tls.soTimeout = 0
                return tls
            } catch (e: Exception) {
                lastError = e
            }
        }
        LogBus.append(
            "W/Mitm upstream $host via $sni shape=${shape.id} failed " +
                "${lastError?.javaClass?.simpleName}: ${lastError?.message}",
        )
        throw lastError ?: IllegalStateException("MITM upstream unreachable")
    }

    /**
     * System-trust chain validation, plus the certificate must name the
     * real host, the benign SNI, or a route-allowed name. Never no-verify.
     */
    private fun upstreamContext(host: String, sni: String, route: MitmRoute): SSLContext {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as java.security.KeyStore?)
        val default = tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
        val allowed = (listOf(host, sni) + route.certNames).map { it.lowercase() }.toSet()
        val checker = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                default.checkClientTrusted(chain, authType)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                default.checkServerTrusted(chain, authType)
                val leaf = chain?.firstOrNull() ?: throw CertificateException("no certificate")
                val names = ArrayList<String>()
                leaf.subjectAlternativeNames?.forEach { entry ->
                    if (entry.size >= 2 && entry[0] == 2) names += entry[1].toString().lowercase()
                }
                if (names.isEmpty()) {
                    Regex("""CN=([^,]+)""").find(leaf.subjectX500Principal.name)
                        ?.groupValues?.get(1)?.let { names += it.lowercase() }
                }
                val ok = names.any { name ->
                    allowed.any { want ->
                        name == want || (name.startsWith("*.") && want.endsWith(name.substring(1)))
                    }
                }
                if (!ok) {
                    throw CertificateException(
                        "upstream certificate names $names do not cover $host/$sni",
                    )
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = default.acceptedIssuers
        }
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf(checker), null)
        return context
    }

    private fun relay(client: Socket, clientInput: InputStream, clientOutput: OutputStream, upstream: Socket) {
        val upInput = BufferedInputStream(upstream.inputStream)
        val upOutput = upstream.outputStream
        val pump = Thread {
            runCatching {
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = upInput.read(buffer)
                    if (read < 0) break
                    clientOutput.write(buffer, 0, read)
                    clientOutput.flush()
                }
            }
            runCatching { client.shutdownOutput() }
        }
        pump.isDaemon = true
        pump.start()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = clientInput.read(buffer)
            if (read < 0) break
            upOutput.write(buffer, 0, read)
            upOutput.flush()
        }
        runCatching { upstream.shutdownOutput() }
        pump.join(10_000)
    }

    private fun reply(output: OutputStream, code: Int) {
        output.write(byteArrayOf(5, code.toByte(), 0, 1, 127, 0, 0, 1, 0, 0))
        output.flush()
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }

    private fun isIpLiteral(host: String): Boolean =
        host.matches(Regex("[0-9.]+")) || host.contains(':')
}
