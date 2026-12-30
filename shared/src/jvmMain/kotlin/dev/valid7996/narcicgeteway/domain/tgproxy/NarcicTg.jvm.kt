package dev.valid7996.narcicgeteway.domain.tgproxy

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.platform.DohResolve
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocketFactory

/**
 * Narcic TG core (JVM/Android). Kotlin reimplementation of the Mirrly
 * approach (MirrlyDev/Mirrly-TG-Proxy, mirrlyengine, GPL-3.0 — see NOTICE),
 * replacing the earlier Flowseal-style core:
 *
 *  - MTProto gateway 127.0.0.1:1443: FakeTLS (ee secret, TLS ClientHello
 *    with HMAC-SHA256 random, ServerHello + ChangeCipherSpec, then
 *    application-data records) and padded obfuscated (dd secret).
 *  - SOCKS5 gateway 127.0.0.1:10808: RFC 1928/1929 user/pass, CONNECT for
 *    IPv4/IPv6/domain; Telegram DC destinations get DC affinity.
 *  - Uplinks: warm WsPool of pre-handshaked WebSockets to
 *    kws{dc}[-1].web.telegram.org/apiws, optional Cloudflare Worker WSS,
 *    or direct TCP to the DC. MTProto stays end-to-end encrypted; this
 *    only re-wraps the obfuscated transport. Secrets are never logged.
 */
actual object NarcicTg {
    private const val MTPROTO_PORT = 1443
    // NOT 10808: that is the Xray/sing-box mixed inbound in this app, so
    // binding it failed whenever an engine was up and took the whole
    // gateway down with it. 10818 is free; bindWithFallback still walks
    // upward if anything else holds it, and state/links carry the real port.
    private const val SOCKS_PORT = 10818
    private const val FAKE_TLS_DOMAIN = "www.google.com"
    private const val KEY_SECRET = "narcic_tg_secret"
    private const val KEY_SOCKS_PASS = "narcic_tg_socks_pass"
    private const val KEY_WORKER = "narcic_tg_worker_host"

    private val dcIps = mapOf(
        1 to "149.154.175.50", 2 to "149.154.167.51", 3 to "149.154.175.100",
        4 to "149.154.167.91", 5 to "149.154.171.5", 203 to "91.105.192.100",
    )
    private val ipToDc: Map<String, Int> = dcIps.entries.associate { (dc, ip) -> ip to dc }

    // Real kws endpoint IPs (verified via Cloudflare DoH 2026-12-29).
    // System DNS for kws*.web.telegram.org is poisoned on the owner's
    // network (10.10.34.35), and direct DoH times out there, so WsPool
    // dials these with the real hostname as TLS SNI + Host. They are a
    // fallback only: tunnel route first when set, then system DNS when
    // it answers a public address, then these, then DoH.
    private val kwsIps = mapOf(
        1 to "149.154.174.100", 2 to "149.154.167.99", 3 to "149.154.174.100",
        4 to "149.154.167.99", 5 to "149.154.170.100",
    )

    private fun tunnelPort(): Int? =
        NarcicTgRuntime.tunnelSocksPort?.takeIf { it in 1024..65535 }

    /** Raw SOCKS5 CONNECT (no auth) through the Lantern carrier tunnel. */
    private fun tunnelConnect(host: String, port: Int, timeoutMs: Int = 10000): Socket {
        val tp = tunnelPort() ?: error("no tunnel")
        val sock = Socket()
        sock.connect(InetSocketAddress("127.0.0.1", tp), 5000)
        sock.soTimeout = timeoutMs
        val out = sock.getOutputStream(); val inp = sock.getInputStream()
        out.write(byteArrayOf(0x05, 0x01, 0x00)); out.flush()
        val greet = ByteArray(2); readFullyRaw(inp, greet)
        check(greet[0] == 0x05.toByte() && greet[1] == 0x00.toByte()) { "tunnel socks greeting rejected" }
        val ipBytes = host.split('.').map { it.toIntOrNull() }
            .takeIf { it.size == 4 && it.all { n -> n != null && n in 0..255 } }
            ?.map { it!!.toByte() }?.toByteArray()
        val req = if (ipBytes != null) {
            byteArrayOf(0x05, 0x01, 0x00, 0x01) + ipBytes
        } else {
            val h = host.toByteArray(Charsets.US_ASCII)
            byteArrayOf(0x05, 0x01, 0x00, 0x03, h.size.toByte()) + h
        } + byteArrayOf((port shr 8).toByte(), port.toByte())
        out.write(req); out.flush()
        val head = ByteArray(4); readFullyRaw(inp, head)
        check(head[1] == 0x00.toByte()) { "tunnel socks connect refused code=${head[1].toInt() and 0xff}" }
        val addrLen = when (head[3].toInt()) { 0x01 -> 4; 0x04 -> 16; 0x03 -> inp.read(); else -> error("tunnel socks bad atyp") }
        if (addrLen > 0) readFullyRaw(inp, ByteArray(addrLen))
        readFullyRaw(inp, ByteArray(2))
        sock.soTimeout = 0
        return sock
    }

    private val running = AtomicBoolean(false)
    private val connections = AtomicInteger(0)
    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "narcic-tg").apply { isDaemon = true }
    }
    @Volatile private var mtprotoServer: ServerSocket? = null
    @Volatile private var socksServer: ServerSocket? = null
    @Volatile private var boundMtprotoPort: Int = MTPROTO_PORT
    @Volatile private var boundSocksPort: Int = SOCKS_PORT
    @Volatile private var store: KeyValueStore? = null
    @Volatile private var secret: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }
    @Volatile private var socksUser: String = "narcic"
    @Volatile private var socksPass: String = randomToken()
    @Volatile private var uplink: NarcicTgUplink = NarcicTgUplink.WsPool
    @Volatile private var workerHost: String = ""
    @Volatile private var lastDc: Int? = null
    @Volatile private var lastRoute: String = ""
    @Volatile private var pingMs: Long? = null
    private val logs = ArrayDeque<String>()

    // Warm WsPool: pre-handshaked WebSockets per DC key ("4", "4-media").
    private val wsPool = mutableMapOf<String, ConcurrentLinkedQueue<WsClient>>()

    private fun randomToken(): String =
        ByteArray(9).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }

    private fun log(msg: String) {
        synchronized(logs) { logs.addLast(msg); while (logs.size > 60) logs.removeFirst() }
        LogBus.append("I/NARCIC-TG $msg")
        // LogBus is in-app only; mirror to stdout so Android logcat
        // (WebADB/adb) can see gateway start/stop/route lines.
        println("I/NARCIC-TG $msg")
    }

    actual fun configure(store: KeyValueStore?) {
        if (store == null) return
        this.store = store
        val savedSecret = store.getString(KEY_SECRET)?.takeIf { it.length == 32 }
            ?.let { hex -> runCatching { ByteArray(16) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() } }.getOrNull() }
        if (savedSecret != null) {
            secret = savedSecret
        } else {
            store.putString(KEY_SECRET, secret.joinToString("") { "%02x".format(it) })
        }
        val savedPass = store.getString(KEY_SOCKS_PASS)?.takeIf { it.isNotBlank() }
        if (savedPass != null) socksPass = savedPass else store.putString(KEY_SOCKS_PASS, socksPass)
        store.getString(KEY_WORKER)?.takeIf { it.isNotBlank() }?.let { workerHost = it }
        log("configured (persistent secret/password loaded)")
    }

    actual fun state(): NarcicTgState = NarcicTgState(
        running = running.get(),
        mtprotoPort = boundMtprotoPort,
        socksPort = boundSocksPort,
        secretHex = secret.joinToString("") { "%02x".format(it) },
        fakeTlsDomain = FAKE_TLS_DOMAIN,
        socksUser = socksUser,
        socksPass = socksPass,
        uplink = uplink,
        workerHost = workerHost,
        connections = connections.get(),
        lastDc = lastDc,
        lastRoute = lastRoute,
        pingMs = pingMs,
        poolWarm = synchronized(wsPool) { wsPool.values.sumOf { it.size } },
        log = synchronized(logs) { logs.toList() },
    )

    actual fun setUplink(uplink: NarcicTgUplink): NarcicTgState {
        this.uplink = uplink
        log("uplink=$uplink")
        if (running.get()) warmPool()
        return state()
    }

    actual fun setWorkerHost(host: String): NarcicTgState {
        workerHost = host.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
        store?.putString(KEY_WORKER, workerHost)
        log("worker host set")
        return state()
    }

    /** Uplink attempt order: chosen uplink first, then the rest. */
    private fun uplinkChain(): List<NarcicTgUplink> =
        (listOf(uplink) + NarcicTgUplink.entries).distinct()
            .filter { it != NarcicTgUplink.Worker || workerHost.isNotBlank() }

    actual fun validateUplink(): Long? {
        // Tunnel carrier first when the service set one: it is only set
        // after direct/WsPool already failed on this network.
        tunnelPort()?.let { tp ->
            val t0 = System.currentTimeMillis()
            try {
                tunnelConnect(dcIps[4]!!, 443).use { }
                val ms = System.currentTimeMillis() - t0
                pingMs = ms
                log("uplink validated via Tunnel socks=$tp -> DC4 in ${ms}ms")
                return ms
            } catch (e: Exception) {
                log("uplink validation failed via Tunnel socks=$tp: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        // Device log showed uplink=Direct with no successful handshake:
        // direct DC TCP is filtered on the user's network, so a single
        // chosen uplink must never be a dead end. Try the chain and log
        // every attempt with its real cause.
        for (mode in uplinkChain()) {
            val t0 = System.currentTimeMillis()
            try {
                when (mode) {
                    NarcicTgUplink.Direct ->
                        Socket().use { it.connect(InetSocketAddress(dcIps[4], 443), 6000) }
                    NarcicTgUplink.Worker -> {
                        val ws = workerWs(dcIps[4]!!, 443) ?: error("worker unreachable")
                        ws.close()
                    }
                    NarcicTgUplink.WsPool -> {
                        val ws = WsClient(wsHost(4, false), "/apiws", ::log, kwsIps[4]).also { it.handshake() }
                        val queue = synchronized(wsPool) {
                            wsPool.getOrPut(poolKey(4, false)) { ConcurrentLinkedQueue() }
                        }
                        queue.add(ws)
                    }
                }
                val ms = System.currentTimeMillis() - t0
                pingMs = ms
                log("uplink validated via $mode in ${ms}ms" +
                    if (mode != uplink) " (fallback from $uplink)" else "")
                return ms
            } catch (e: Exception) {
                log("uplink validation failed via $mode: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        log("uplink validation failed on every route ${uplinkChain()}")
        return null
    }

    private fun bindWithFallback(preferred: Int, label: String): ServerSocket? {
        // A just-stopped listener can take a moment to release its port;
        // retry the preferred port briefly before walking upward, so the
        // port (and the tg:// link) stays stable across restarts.
        repeat(10) {
            try {
                return ServerSocket().apply {
                    reuseAddress = true; bind(InetSocketAddress("127.0.0.1", preferred))
                }
            } catch (_: Exception) {
                Thread.sleep(150)
            }
        }
        for (port in preferred + 1..preferred + 20) {
            try {
                val server = ServerSocket().apply {
                    reuseAddress = true; bind(InetSocketAddress("127.0.0.1", port))
                }
                if (port != preferred) log("$label port $preferred taken, using $port")
                return server
            } catch (e: Exception) {
                log("$label bind 127.0.0.1:$port failed: ${e.message}")
            }
        }
        return null
    }

    actual fun start(): NarcicTgState {
        log("start requested uplink=$uplink chain=${uplinkChain()}")
        if (running.get()) {
            log("already running mtproto=$boundMtprotoPort socks=$boundSocksPort")
            return state()
        }
        // Each gateway binds independently: one taken port must never take
        // the other gateway down (that was the ee/dd/SOCKS5 all-dead bug).
        val mt = bindWithFallback(MTPROTO_PORT, "MTProto")
        val sk = bindWithFallback(SOCKS_PORT, "SOCKS5")
        if (mt == null && sk == null) {
            log("start failed: no local port could be bound")
            return state()
        }
        mtprotoServer = mt; socksServer = sk
        boundMtprotoPort = mt?.localPort ?: MTPROTO_PORT
        boundSocksPort = sk?.localPort ?: SOCKS_PORT
        running.set(true)
        if (mt != null) {
            log("MTProto listening 127.0.0.1:$boundMtprotoPort (ee FakeTLS + dd)")
            acceptLoop(mt) { handleMtproto(it) }
        }
        if (sk != null) {
            log("SOCKS5 listening 127.0.0.1:$boundSocksPort")
            acceptLoop(sk) { handleSocks(it) }
        }
        if (uplinkChain().contains(NarcicTgUplink.WsPool)) warmPool()
        pool.execute { pingMs = pingDc() }
        log("gateway up mtproto=$boundMtprotoPort socks=$boundSocksPort uplink=$uplink")
        return state()
    }

    actual fun stop(): NarcicTgState {
        val wasRunning = running.getAndSet(false)
        try { mtprotoServer?.close() } catch (_: Exception) {}
        try { socksServer?.close() } catch (_: Exception) {}
        mtprotoServer = null; socksServer = null
        synchronized(wsPool) {
            wsPool.values.forEach { q -> while (true) (q.poll() ?: break).close() }
            wsPool.clear()
        }
        if (wasRunning) log("stopped")
        return state()
    }

    actual fun pingDc(): Long? {
        val t0 = System.currentTimeMillis()
        return try {
            // Real measured connect, through the tunnel when one is set
            // (direct DC is refused on the owner's network, so a direct
            // ping would always read -1 even with a working gateway).
            if (tunnelPort() != null) tunnelConnect(dcIps[4]!!, 443, 6000).use { }
            else Socket().use { it.connect(InetSocketAddress(dcIps[4], 443), 4000) }
            (System.currentTimeMillis() - t0).also { pingMs = it }
        } catch (e: Exception) { log("ping failed: ${e.message}"); null }
    }

    private fun acceptLoop(server: ServerSocket, handler: (Socket) -> Unit) {
        pool.execute {
            // Exit when THIS socket is closed (stop/restart): checking only
            // `running` spins forever after a restart flips it back to true
            // while the old socket stays closed.
            while (running.get() && !server.isClosed) {
                try {
                    val client = server.accept()
                    pool.execute { handler(client) }
                } catch (e: Exception) {
                    if (running.get() && !server.isClosed) {
                        log("accept failed: ${e.message}")
                        Thread.sleep(200)
                    }
                }
            }
        }
    }

    // --- WsPool -----------------------------------------------------------

    private fun poolKey(dc: Int, media: Boolean) = if (media) "$dc-media" else "$dc"

    private fun warmPool() {
        if (tunnelPort() != null) {
            log("WsPool warm skipped: uplink via Tunnel socks=${tunnelPort()}")
            return
        }
        val remaining = AtomicInteger(10)
        val warmed = AtomicInteger(0)
        for (dc in 1..5) {
            for (media in listOf(false, true)) {
                pool.execute {
                    try {
                        val key = poolKey(dc, media)
                        val queue = synchronized(wsPool) { wsPool.getOrPut(key) { ConcurrentLinkedQueue() } }
                        if (queue.isEmpty()) {
                            queue.add(WsClient(wsHost(dc, media), "/apiws", ::log, kwsIps[dc]).also { it.handshake() })
                            warmed.incrementAndGet()
                            log("WsPool warm ${wsHost(dc, media)} ok")
                        } else {
                            warmed.incrementAndGet()
                        }
                    } catch (e: Exception) {
                        log("WsPool warm ${wsHost(dc, media)} failed: ${e.javaClass.simpleName}: ${e.message}")
                    } finally {
                        if (remaining.decrementAndGet() == 0) {
                            log("WsPool warm summary: ${warmed.get()}/10 endpoints, " +
                                "pool=${synchronized(wsPool) { wsPool.values.sumOf { it.size } }}")
                        }
                    }
                }
            }
        }
    }

    private fun wsHost(dc: Int, media: Boolean) =
        if (media) "kws$dc-1.web.telegram.org" else "kws$dc.web.telegram.org"

    private fun borrowWs(dc: Int, media: Boolean): WsClient? {
        val key = poolKey(dc, media)
        val queue = synchronized(wsPool) { wsPool.getOrPut(key) { ConcurrentLinkedQueue() } }
        val pooled = queue.poll()
        if (pooled != null) {
            // Replenish in the background so the next connection is warm too.
            pool.execute {
                try { queue.add(WsClient(wsHost(dc, media), "/apiws", ::log, kwsIps[dc]).also { it.handshake() }) }
                catch (_: Exception) {}
            }
            return pooled
        }
        return try { WsClient(wsHost(dc, media), "/apiws", ::log, kwsIps[dc]).also { it.handshake() } }
        catch (e: Exception) { log("WS ${wsHost(dc, media)} failed: ${e.javaClass.simpleName}: ${e.message}"); null }
    }

    private fun workerWs(dstHost: String, dstPort: Int): WsClient? {
        if (workerHost.isEmpty()) return null
        val path = "/apiws?dst=$dstHost:$dstPort"
        return try { WsClient(workerHost, path, ::log).also { it.handshake() } }
        catch (e: Exception) { log("Worker WS $workerHost failed: ${e.javaClass.simpleName}: ${e.message}"); null }
    }

    // --- MTProto gateway --------------------------------------------------

    private class AesCtr(key: ByteArray, iv: ByteArray) {
        private val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        }
        fun apply(data: ByteArray): ByteArray = cipher.update(data) ?: ByteArray(0)
        fun skip(n: Int) { apply(ByteArray(n)) }
    }

    private fun sha256(data: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(data)

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
            .doFinal(data)

    /**
     * Client stream abstraction: plain socket (dd) or FakeTLS records (ee).
     * read() returns decrypted-transport bytes; write() frames as needed.
     */
    private class ClientStream(
        private val input: InputStream,
        private val output: OutputStream,
        private val fakeTls: Boolean,
    ) {
        private var pending = ByteArray(0)

        fun read(buf: ByteArray): Int {
            if (!fakeTls) return input.read(buf)
            if (pending.isEmpty()) {
                pending = readRecord() ?: return -1
                if (pending.isEmpty()) return read(buf)
            }
            val n = minOf(buf.size, pending.size)
            System.arraycopy(pending, 0, buf, 0, n)
            pending = pending.copyOfRange(n, pending.size)
            return n
        }

        fun readExactly(n: Int): ByteArray {
            val out = ByteArray(n)
            var off = 0
            while (off < n) {
                val chunk = ByteArray(n - off)
                val read = read(chunk)
                if (read < 0) error("eof after $off/$n bytes")
                System.arraycopy(chunk, 0, out, off, read)
                off += read
            }
            return out
        }

        @Synchronized
        fun write(data: ByteArray) {
            if (!fakeTls) {
                output.write(data); output.flush(); return
            }
            var off = 0
            while (off < data.size) {
                val len = minOf(16384, data.size - off)
                output.write(byteArrayOf(0x17, 0x03, 0x03, (len shr 8).toByte(), len.toByte()))
                output.write(data, off, len)
                off += len
            }
            output.flush()
        }

        private fun readRecord(): ByteArray? {
            val head = ByteArray(5)
            var off = 0
            while (off < 5) {
                val n = input.read(head, off, 5 - off)
                if (n < 0) return null
                off += n
            }
            val len = ((head[3].toInt() and 0xff) shl 8) or (head[4].toInt() and 0xff)
            if (len > 65536) error("tls record too large type=${head[0].toInt() and 0xff} len=$len")
            val payload = ByteArray(len)
            off = 0
            while (off < len) {
                val n = input.read(payload, off, len - off)
                if (n < 0) return null
                off += n
            }
            // Skip ChangeCipherSpec / alerts, surface application data only.
            return if (head[0] == 0x17.toByte()) payload else ByteArray(0)
        }
    }

    private fun handleMtproto(client: Socket) {
        connections.incrementAndGet()
        try {
            client.soTimeout = 15000
            val cin = client.getInputStream(); val cout = client.getOutputStream()
            val first = cin.read()
            if (first < 0) return
            val stream: ClientStream
            val init: ByteArray
            if (first == 0x16) {
                // FakeTLS (ee): TLS ClientHello record.
                val hello = readTlsRecord(cin, first)
                val check = checkClientHello(hello)
                log(
                    "FakeTLS ClientHello ${hello.size}B sni=${check.sni ?: "-"} " +
                        "hmacOk=${check.hmacOk} tsSkewSec=${check.timestampSkewSec}",
                )
                if (!check.hmacOk) {
                    // Wrong/old secret in Telegram: say so plainly instead
                    // of sending a ServerHello the client will reject.
                    log("FakeTLS rejected: ClientHello HMAC mismatch (re-import the ee proxy from Narcic TG)")
                    return
                }
                val welcome = fakeTlsWelcomePacket(hello)
                cout.write(welcome); cout.flush()
                log("FakeTLS welcome sent ${welcome.size}B (ServerHello+CCS+AppData), waiting for init")
                stream = ClientStream(cin, cout, fakeTls = true)
                init = try {
                    stream.readExactly(64)
                } catch (e: Exception) {
                    log("FakeTLS init never arrived after welcome: ${e.javaClass.simpleName}: ${e.message}")
                    throw e
                }
                log("FakeTLS session, init received")
            } else {
                log("MTProto dd connection, reading init")
                stream = ClientStream(cin, cout, fakeTls = false)
                val rest = ByteArray(63)
                var off = 0
                while (off < 63) {
                    val n = cin.read(rest, off, 63 - off)
                    if (n < 0) error("eof")
                    off += n
                }
                init = byteArrayOf(first.toByte()) + rest
            }
            relayMtproto(stream, init)
        } catch (e: Exception) {
            log("MTProto connection failed: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            connections.decrementAndGet()
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun readTlsRecord(input: InputStream, firstByte: Int): ByteArray {
        val head = ByteArray(5)
        head[0] = firstByte.toByte()
        var off = 1
        while (off < 5) {
            val n = input.read(head, off, 5 - off)
            if (n < 0) error("eof in ClientHello header")
            off += n
        }
        val len = ((head[3].toInt() and 0xff) shl 8) or (head[4].toInt() and 0xff)
        if (len > 65536) error("hello too large")
        val payload = ByteArray(len)
        off = 0
        while (off < len) {
            val n = input.read(payload, off, len - off)
            if (n < 0) error("eof in ClientHello body $off/$len")
            off += n
        }
        return head + payload
    }

    private class ClientHelloCheck(
        val hmacOk: Boolean,
        val sni: String?,
        val timestampSkewSec: Long,
        val sessionId: ByteArray,
        val keyShareGroup: Int,
        val keyShareLen: Int,
    )

    /**
     * ClientHello random = HMAC-SHA256(secret, hello with random zeroed)
     * XOR (28 zero bytes + little-endian unix timestamp). Verifying the
     * first 28 bytes and recovering the timestamp matches the reference
     * MTProxy FakeTLS handshake (seriyps/mtproto_proxy mtp_fake_tls).
     */
    private fun checkClientHello(hello: ByteArray): ClientHelloCheck {
        // record(5) + handshake(4) + version(2) => random at offset 11, 32 bytes.
        if (hello.size < 44) {
            return ClientHelloCheck(false, null, 0, ByteArray(0), 0x001d, 32)
        }
        val random = hello.copyOfRange(11, 43)
        val zeroed = hello.copyOf()
        for (i in 11 until 43) zeroed[i] = 0
        val digest = hmacSha256(secret, zeroed)
        val hmacOk = MessageDigest.isEqual(
            random.copyOfRange(0, 28), digest.copyOfRange(0, 28),
        )
        var timestamp = 0L
        for (i in 0 until 4) {
            val b = (random[28 + i].toInt() xor digest[28 + i].toInt()) and 0xff
            timestamp = timestamp or (b.toLong() shl (8 * i))
        }
        val skew = System.currentTimeMillis() / 1000 - timestamp

        // Walk: session id, cipher suites, compression, extensions.
        var pos = 43
        fun u8(): Int = if (pos < hello.size) hello[pos++].toInt() and 0xff else 0
        fun u16(): Int = (u8() shl 8) or u8()
        val sidLen = u8()
        val sid = if (sidLen in 0..32 && pos + sidLen <= hello.size) {
            hello.copyOfRange(pos, pos + sidLen)
        } else {
            ByteArray(0)
        }
        pos += sidLen
        val suitesLen = u16(); pos += suitesLen
        val compLen = u8(); pos += compLen
        val extLen = u16()
        val extEnd = minOf(hello.size, pos + extLen)
        var sni: String? = null
        var ksGroup = 0x001d
        var ksLen = 32
        val supportedGroups = setOf(
            0x0017, 0x0018, 0x0019, 0x001d, 0x001e,
            0x0100, 0x0101, 0x0102, 0x0103, 0x0104,
        )
        while (pos + 4 <= extEnd) {
            val type = u16(); val len = u16()
            val dataStart = pos
            val dataEnd = minOf(extEnd, pos + len)
            when (type) {
                0 -> { // SNI: list len(2), name type(1), name len(2), name
                    var p = dataStart
                    if (p + 5 <= dataEnd) {
                        p += 2
                        val nameType = hello[p++].toInt() and 0xff
                        val nameLen = ((hello[p].toInt() and 0xff) shl 8) or
                            (hello[p + 1].toInt() and 0xff)
                        p += 2
                        if (nameType == 0 && p + nameLen <= dataEnd) {
                            sni = String(hello, p, nameLen, Charsets.US_ASCII)
                        }
                    }
                }
                51 -> { // key_share: client shares len(2), then group/len/key…
                    var p = dataStart
                    if (p + 2 <= dataEnd) {
                        p += 2
                        while (p + 4 <= dataEnd) {
                            val group = ((hello[p].toInt() and 0xff) shl 8) or
                                (hello[p + 1].toInt() and 0xff)
                            val keyLen = ((hello[p + 2].toInt() and 0xff) shl 8) or
                                (hello[p + 3].toInt() and 0xff)
                            p += 4
                            if (group in supportedGroups && keyLen in 1 until 128) {
                                ksGroup = group; ksLen = keyLen
                                break
                            }
                            p += keyLen
                        }
                    }
                }
            }
            pos = dataEnd
        }
        return ClientHelloCheck(hmacOk, sni, skew, sid, ksGroup, ksLen)
    }

    /**
     * FakeTLS welcome packet, exactly as Telegram clients verify it:
     * ServerHello record + ChangeCipherSpec + one ApplicationData record
     * of random bytes (1..256), where the ServerHello random is the full
     * HMAC-SHA256(secret, clientRandom + welcome-with-zero-random).
     * The previous build hashed the whole ClientHello, copied only 28
     * bytes and omitted the AppData record, so Telegram rejected the
     * handshake and FakeTLS (ee) never came up (device, build #78).
     */
    private fun fakeTlsWelcomePacket(clientHello: ByteArray): ByteArray {
        val check = checkClientHello(clientHello)
        val sid = check.sessionId
        val body = ByteArrayOutputStream()
        body.write(byteArrayOf(0x03, 0x03)) // legacy version
        body.write(ByteArray(32)) // random, filled below
        body.write(sid.size); body.write(sid)
        body.write(byteArrayOf(0xc0.toByte(), 0x2f)) // ECDHE-RSA-AES128-GCM-SHA256
        body.write(0x00) // compression
        // Extensions: key_share (echo client's group/length) + supported_versions.
        val ext = ByteArrayOutputStream()
        val keyShare = ByteArray(check.keyShareLen).also { SecureRandom().nextBytes(it) }
        val ksEntity = byteArrayOf(
            (check.keyShareGroup shr 8).toByte(), check.keyShareGroup.toByte(),
            (keyShare.size shr 8).toByte(), keyShare.size.toByte(),
        ) + keyShare
        ext.write(byteArrayOf(0x00, 0x33, (ksEntity.size shr 8).toByte(), ksEntity.size.toByte()))
        ext.write(ksEntity)
        ext.write(byteArrayOf(0x00, 0x2b, 0x00, 0x02, 0x03, 0x04))
        val extBytes = ext.toByteArray()
        body.write(byteArrayOf((extBytes.size shr 8).toByte(), extBytes.size.toByte()))
        body.write(extBytes)
        val bodyBytes = body.toByteArray()
        val handshake = byteArrayOf(
            0x02,
            (bodyBytes.size shr 16).toByte(), (bodyBytes.size shr 8).toByte(), bodyBytes.size.toByte(),
        ) + bodyBytes
        val serverHelloRecord = byteArrayOf(
            0x16, 0x03, 0x03,
            (handshake.size shr 8).toByte(), handshake.size.toByte(),
        ) + handshake
        val changeCipher = byteArrayOf(0x14, 0x03, 0x03, 0x00, 0x01, 0x01)
        val fakeData = ByteArray(1 + SecureRandom().nextInt(256))
            .also { SecureRandom().nextBytes(it) }
        val appData = byteArrayOf(
            0x17, 0x03, 0x03,
            (fakeData.size shr 8).toByte(), fakeData.size.toByte(),
        ) + fakeData
        val welcomeZeroRandom = serverHelloRecord + changeCipher + appData
        val clientRandom = clientHello.copyOfRange(11, 43)
        val digest = hmacSha256(secret, clientRandom + welcomeZeroRandom)
        val welcome = welcomeZeroRandom.copyOf()
        // ServerHello random sits at record(5) + handshake(4) + version(2).
        System.arraycopy(digest, 0, welcome, 11, 32)
        return welcome
    }

    private fun relayMtproto(stream: ClientStream, init: ByteArray) {
        val decKey = sha256(init.copyOfRange(8, 40) + secret)
        val clientDec = AesCtr(decKey, init.copyOfRange(40, 56))
        val plain = clientDec.apply(init)
        val tag = plain.copyOfRange(56, 60)
        val validTag = tag.all { it == 0xef.toByte() } ||
            tag.all { it == 0xee.toByte() } || tag.all { it == 0xdd.toByte() }
        if (!validTag) { log("bad init/tag ${tag.joinToString("") { "%02x".format(it) }}, dropped (wrong secret?)"); return }
        val dcId = ((plain[61].toInt() shl 8) or (plain[60].toInt() and 0xff)).toShort().toInt()
        val dc = kotlin.math.abs(dcId).takeIf { it in dcIps } ?: 4
        val media = dcId < 0
        lastDc = dc

        val rev = init.reversedArray()
        val clientEnc = AesCtr(sha256(rev.copyOfRange(8, 40) + secret), rev.copyOfRange(40, 56))
        clientEnc.skip(64)

        val dcInit = ByteArray(64).also { SecureRandom().nextBytes(it) }
        System.arraycopy(tag, 0, dcInit, 56, 4)
        dcInit[60] = (dcId and 0xff).toByte(); dcInit[61] = (dcId shr 8).toByte()
        val dcEnc = AesCtr(dcInit.copyOfRange(8, 40), dcInit.copyOfRange(40, 56))
        val encInit = dcEnc.apply(dcInit)
        System.arraycopy(dcInit, 0, encInit, 0, 56)
        val dcRev = dcInit.reversedArray()
        val dcDec = AesCtr(dcRev.copyOfRange(8, 40), dcRev.copyOfRange(40, 56))
        dcDec.skip(64)

        log("MTProto init ok tag=${tag.joinToString("") { "%02x".format(it) }} dc=$dc media=$media uplink=$uplink")
        // Tunnel carrier (Lantern) first when set: raw TCP to the DC
        // through its SOCKS, MTProto stream unchanged. Only set after
        // direct/WsPool failed validation on this network.
        if (tunnelPort() != null) {
            try {
                val upstream = tunnelConnect(dcIps[dc] ?: dcIps[4]!!, 443)
                lastRoute = "Tunnel socks=${tunnelPort()} -> DC$dc"
                log("DC$dc${if (media) " media" else ""} via $lastRoute")
                upstream.use {
                    val uin = it.getInputStream(); val uout = it.getOutputStream()
                    uout.write(encInit); uout.flush()
                    val t = Thread {
                        try {
                            val buf = ByteArray(16384)
                            while (true) {
                                val n = uin.read(buf); if (n < 0) break
                                stream.write(clientEnc.apply(dcDec.apply(buf.copyOf(n))))
                            }
                        } catch (_: Exception) {}
                    }.apply { isDaemon = true; start() }
                    try {
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = stream.read(buf); if (n < 0) break
                            uout.write(dcEnc.apply(clientDec.apply(buf.copyOf(n)))); uout.flush()
                        }
                    } catch (_: Exception) {}
                    t.interrupt()
                }
                return
            } catch (e: Exception) {
                log("DC$dc tunnel route failed: ${e.javaClass.simpleName}: ${e.message}; trying chain")
            }
        }
        // Fallback chain: chosen uplink first, then the others. A route
        // only counts as failed before the init is sent, so retrying on
        // the next route never corrupts the MTProto stream.
        for (mode in uplinkChain()) {
            val ws = when (mode) {
                NarcicTgUplink.Worker -> workerWs(dcIps[dc] ?: dcIps[4]!!, 443)
                NarcicTgUplink.WsPool -> borrowWs(dc, media)
                NarcicTgUplink.Direct -> null
            }
            if (ws != null) {
                lastRoute = if (mode == NarcicTgUplink.Worker) "Worker WSS -> DC$dc"
                    else "WsPool ${wsHost(dc, media)}"
                log("DC$dc${if (media) " media" else ""} via $lastRoute")
                ws.sendBinary(encInit)
                bridgeWs(stream, clientDec, clientEnc, ws, dcEnc, dcDec)
                return
            }
            if (mode == NarcicTgUplink.Direct) {
                try {
                    val upstream = Socket()
                    upstream.connect(InetSocketAddress(dcIps[dc], 443), 8000)
                    lastRoute = "direct TCP DC$dc"
                    log("DC$dc via direct TCP ${dcIps[dc]}:443")
                    upstream.use {
                        val uin = it.getInputStream(); val uout = it.getOutputStream()
                        uout.write(encInit); uout.flush()
                        val t = Thread {
                            try {
                                val buf = ByteArray(16384)
                                while (true) {
                                    val n = uin.read(buf); if (n < 0) break
                                    stream.write(clientEnc.apply(dcDec.apply(buf.copyOf(n))))
                                }
                            } catch (_: Exception) {}
                        }.apply { isDaemon = true; start() }
                        try {
                            val buf = ByteArray(16384)
                            while (true) {
                                val n = stream.read(buf); if (n < 0) break
                                uout.write(dcEnc.apply(clientDec.apply(buf.copyOf(n)))); uout.flush()
                            }
                        } catch (_: Exception) {}
                        t.interrupt()
                    }
                    return
                } catch (e: Exception) {
                    log("DC$dc direct TCP failed: ${e.javaClass.simpleName}: ${e.message}")
                }
            } else {
                log("DC$dc route $mode unavailable, trying next")
            }
        }
        log("DC$dc all routes failed ${uplinkChain()}; closing MTProto connection")
    }

    private fun bridgeWs(
        stream: ClientStream,
        clientDec: AesCtr, clientEnc: AesCtr,
        ws: WsClient, dcEnc: AesCtr, dcDec: AesCtr,
    ) {
        val t = Thread {
            try {
                while (true) {
                    val frame = ws.readBinary() ?: break
                    stream.write(clientEnc.apply(dcDec.apply(frame)))
                }
            } catch (_: Exception) {}
        }.apply { isDaemon = true; start() }
        try {
            val buf = ByteArray(16384)
            while (true) {
                val n = stream.read(buf); if (n < 0) break
                ws.sendBinary(dcEnc.apply(clientDec.apply(buf.copyOf(n))))
            }
        } catch (_: Exception) {}
        ws.close(); t.interrupt()
    }

    // --- SOCKS5 gateway ---------------------------------------------------

    private fun handleSocks(client: Socket) {
        connections.incrementAndGet()
        try {
            client.soTimeout = 15000
            val cin = client.getInputStream(); val cout = client.getOutputStream()
            val head = ByteArray(2); readFullyRaw(cin, head)
            if (head[0] != 0x05.toByte()) return
            val methods = ByteArray(head[1].toInt() and 0xff); readFullyRaw(cin, methods)
            if (methods.none { it == 0x02.toByte() }) {
                cout.write(byteArrayOf(0x05, 0xff.toByte())); cout.flush(); return
            }
            cout.write(byteArrayOf(0x05, 0x02)); cout.flush()
            // RFC 1929 user/pass
            val authHead = ByteArray(2); readFullyRaw(cin, authHead)
            val user = ByteArray(authHead[1].toInt() and 0xff); readFullyRaw(cin, user)
            val passLen = cin.read(); if (passLen < 0) return
            val pass = ByteArray(passLen); readFullyRaw(cin, pass)
            val ok = MessageDigest.isEqual(user, socksUser.toByteArray()) &&
                MessageDigest.isEqual(pass, socksPass.toByteArray())
            cout.write(byteArrayOf(0x01, if (ok) 0x00 else 0x01)); cout.flush()
            if (!ok) { log("SOCKS5 auth rejected (stale link/password?)"); return }

            val req = ByteArray(4); readFullyRaw(cin, req)
            if (req[1] != 0x01.toByte()) { // CONNECT only; UDP associate unsupported
                cout.write(socksReply(0x07)); cout.flush()
                log("SOCKS5 command ${req[1]} unsupported")
                return
            }
            val host: String = when (req[3].toInt()) {
                0x01 -> { val b = ByteArray(4); readFullyRaw(cin, b); InetAddress.getByAddress(b).hostAddress }
                0x03 -> {
                    val len = cin.read(); val b = ByteArray(len); readFullyRaw(cin, b)
                    String(b, Charsets.US_ASCII)
                }
                0x04 -> { val b = ByteArray(16); readFullyRaw(cin, b); InetAddress.getByAddress(b).hostAddress }
                else -> { cout.write(socksReply(0x08)); cout.flush(); return }
            }
            log("SOCKS5 CONNECT $host (auth ok)")
            val portBytes = ByteArray(2); readFullyRaw(cin, portBytes)
            val port = ((portBytes[0].toInt() and 0xff) shl 8) or (portBytes[1].toInt() and 0xff)
            client.soTimeout = 0

            // DC affinity + fallback chain: chosen uplink first, then the
            // others; success is only replied after an upstream is really
            // established, so Telegram sees a clean failure, not a hang.
            val dc = ipToDc[host]
            if (tunnelPort() != null) {
                try {
                    val upstream = tunnelConnect(host, port)
                    if (dc != null) lastDc = dc
                    lastRoute = "SOCKS5 Tunnel socks=${tunnelPort()}"
                    log("SOCKS5 $host:$port via $lastRoute")
                    cout.write(socksReply(0x00)); cout.flush()
                    upstream.use {
                        val uin = it.getInputStream(); val uout = it.getOutputStream()
                        val t = Thread {
                            try { pumpRaw(uin, cout) } catch (_: Exception) {}
                            try { client.close() } catch (_: Exception) {}
                        }.apply { isDaemon = true; start() }
                        try { pumpRaw(cin, uout) } catch (_: Exception) {}
                        t.interrupt()
                    }
                    return
                } catch (e: Exception) {
                    log("SOCKS5 $host:$port tunnel route failed: ${e.javaClass.simpleName}: ${e.message}; trying chain")
                }
            }
            val modes = if (dc != null) uplinkChain()
                else uplinkChain().filter { it != NarcicTgUplink.WsPool }
            for (mode in modes) {
                val ws = when (mode) {
                    NarcicTgUplink.Worker -> workerWs(host, port)
                    NarcicTgUplink.WsPool -> if (dc != null) borrowWs(dc, media = false) else null
                    NarcicTgUplink.Direct -> null
                }
                if (ws != null) {
                    if (dc != null) lastDc = dc
                    lastRoute = if (mode == NarcicTgUplink.Worker) "SOCKS5 Worker WSS"
                        else "SOCKS5 WsPool DC$dc"
                    log("SOCKS5 $host:$port via $lastRoute")
                    cout.write(socksReply(0x00)); cout.flush()
                    bridgeRawWs(cin, cout, ws)
                    return
                }
                if (mode == NarcicTgUplink.Direct) {
                    try {
                        val upstream = Socket()
                        upstream.connect(InetSocketAddress(host, port), 8000)
                        lastRoute = "SOCKS5 direct"
                        log("SOCKS5 $host:$port via direct TCP")
                        cout.write(socksReply(0x00)); cout.flush()
                        upstream.use {
                            val uin = it.getInputStream(); val uout = it.getOutputStream()
                            val t = Thread {
                                try { pumpRaw(uin, cout) } catch (_: Exception) {}
                                try { client.close() } catch (_: Exception) {}
                            }.apply { isDaemon = true; start() }
                            try { pumpRaw(cin, uout) } catch (_: Exception) {}
                            t.interrupt()
                        }
                        return
                    } catch (e: Exception) {
                        log("SOCKS5 $host:$port direct failed: ${e.javaClass.simpleName}: ${e.message}")
                    }
                } else {
                    log("SOCKS5 $host:$port route $mode unavailable, trying next")
                }
            }
            log("SOCKS5 $host:$port all routes failed $modes")
            cout.write(socksReply(0x05)); cout.flush()
        } catch (e: Exception) {
            log("SOCKS5 connection failed: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            connections.decrementAndGet()
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun socksReply(code: Int): ByteArray =
        byteArrayOf(0x05, code.toByte(), 0x00, 0x01, 0, 0, 0, 0, 0, 0)

    private fun bridgeRawWs(cin: InputStream, cout: OutputStream, ws: WsClient) {
        val t = Thread {
            try {
                while (true) {
                    val frame = ws.readBinary() ?: break
                    cout.write(frame); cout.flush()
                }
            } catch (_: Exception) {}
        }.apply { isDaemon = true; start() }
        try {
            val buf = ByteArray(16384)
            while (true) {
                val n = cin.read(buf); if (n < 0) break
                ws.sendBinary(buf.copyOf(n))
            }
        } catch (_: Exception) {}
        ws.close(); t.interrupt()
    }

    private fun pumpRaw(input: InputStream, output: OutputStream) {
        val buf = ByteArray(16384)
        while (true) {
            val n = input.read(buf); if (n < 0) break
            output.write(buf, 0, n); output.flush()
        }
    }

    private fun readFullyRaw(input: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) error("eof")
            off += n
        }
    }

    /** Minimal RFC6455 client: TLS, masked binary frames. */
    private class WsClient(
        private val host: String,
        private val path: String,
        private val onLog: (String) -> Unit = {},
        private val fallbackIp: String? = null,
    ) {
        private val socket: SSLSocket = connectTls(host, onLog)
        private fun connectTls(host: String, onLog: (String) -> Unit): SSLSocket {
            var lastError: Exception? = null
            // Tunnel carrier: proxy resolves the hostname, no local DNS.
            tunnelPort()?.let { tp ->
                try {
                    val raw = tunnelConnect(host, 443)
                    val tls = tlsOver(host, raw)
                    onLog("WS TLS $host via tunnel-socks:$tp ok")
                    return tls
                } catch (e: Exception) {
                    lastError = e
                    onLog("WS TLS $host via tunnel-socks:$tp failed: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
            // System DNS only when it answers a public address: on the
            // owner's network kws* is poisoned to 10.10.34.35 and every
            // attempt burned an 8s timeout. Then the verified hardcoded
            // kws IP, then DoH — always SNI + hostname verification.
            val attempts = mutableListOf<Pair<String, InetSocketAddress>>()
            val systemAddr = runCatching { InetAddress.getByName(host) }.getOrNull()
            if (systemAddr != null && !systemAddr.isSiteLocalAddress &&
                !systemAddr.isLoopbackAddress && !systemAddr.isLinkLocalAddress
            ) {
                attempts += "system-dns" to InetSocketAddress(systemAddr, 443)
            } else if (systemAddr != null) {
                onLog("WS TLS $host system-dns poisoned/private ${systemAddr.hostAddress}; skipping")
            }
            fallbackIp?.let { attempts += "hardcoded-ip" to InetSocketAddress(it, 443) }
            for ((route, endpoint) in attempts) {
                try {
                    return tlsSocket(host, endpoint)
                } catch (e: Exception) {
                    lastError = e
                    onLog("WS TLS $host via $route failed: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
            for (addr in DohResolve.resolve(host)) {
                try {
                    val sock = tlsSocket(host, InetSocketAddress(addr, 443))
                    onLog("WS TLS $host via doh:${addr.hostAddress} ok")
                    return sock
                } catch (e: Exception) {
                    lastError = e
                    onLog("WS TLS $host via doh:${addr.hostAddress} failed: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
            throw lastError ?: IllegalStateException("WS connect to $host failed")
        }

        private fun tlsSocket(host: String, endpoint: InetSocketAddress): SSLSocket {
            val raw = Socket()
            raw.connect(endpoint, 6000)
            return tlsOver(host, raw)
        }

        private fun tlsOver(host: String, raw: Socket): SSLSocket {
            // getDefault() is declared to return SocketFactory, which has
            // no createSocket(Socket, String, Int, Boolean) overload —
            // that overload lives on SSLSocketFactory, hence the cast
            // (build #64 compileAndroidMain failure).
            val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(raw, host, 443, true) as SSLSocket
            tls.useClientMode = true
            tls.sslParameters = tls.sslParameters.apply {
                endpointIdentificationAlgorithm = "HTTPS"
                serverNames = listOf(SNIHostName(host))
            }
            tls.soTimeout = 10000
            tls.startHandshake()
            return tls
        }
        private val input = socket.getInputStream()
        private val output = socket.getOutputStream()
        private val random = SecureRandom()

        fun handshake() {
            val key = Base64.getEncoder().encodeToString(ByteArray(16).also { random.nextBytes(it) })
            val req = "GET $path HTTP/1.1\r\nHost: $host\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n" +
                "Sec-WebSocket-Protocol: binary\r\nOrigin: https://web.telegram.org\r\n\r\n"
            output.write(req.toByteArray(Charsets.US_ASCII)); output.flush()
            val head = StringBuilder()
            val buf = ByteArray(1)
            while (!head.endsWith("\r\n\r\n")) {
                val n = input.read(buf); if (n < 0) error("ws eof")
                head.append(buf[0].toInt().toChar())
                if (head.length > 8192) error("ws head too large")
            }
            val statusLine = head.lineSequence().firstOrNull().orEmpty()
            if (!statusLine.contains("101")) error("ws upgrade rejected: $statusLine")
            val accept = head.lineSequence()
                .firstOrNull { it.startsWith("Sec-WebSocket-Accept:", ignoreCase = true) }
                ?.substringAfter(':')?.trim()
            val expected = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1")
                    .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII)),
            )
            if (accept != expected) error("ws accept mismatch (not a real WS endpoint)")
            socket.soTimeout = 0
        }

        @Synchronized
        fun sendBinary(data: ByteArray) {
            val mask = ByteArray(4).also { random.nextBytes(it) }
            val head = ArrayList<Byte>()
            head.add(0x82.toByte())
            when {
                data.size < 126 -> head.add((0x80 or data.size).toByte())
                data.size <= 0xffff -> {
                    head.add((0x80 or 126).toByte())
                    head.add((data.size shr 8).toByte()); head.add(data.size.toByte())
                }
                else -> {
                    head.add((0x80 or 127).toByte())
                    for (i in 7 downTo 0) head.add((data.size.toLong() shr (8 * i)).toByte())
                }
            }
            head.addAll(mask.toList())
            output.write(head.toByteArray())
            output.write(ByteArray(data.size) { i -> (data[i].toInt() xor mask[i % 4].toInt()).toByte() })
            output.flush()
        }

        fun readBinary(): ByteArray? {
            val out = ByteArrayOutputStream()
            while (true) {
                val b0 = input.read(); if (b0 < 0) return null
                val b1 = input.read(); if (b1 < 0) return null
                val fin = b0 and 0x80 != 0
                val opcode = b0 and 0x0f
                var len = (b1 and 0x7f).toLong()
                if (len == 126L) len = ((input.read() shl 8) or input.read()).toLong()
                if (len == 127L) { len = 0; repeat(8) { len = (len shl 8) or input.read().toLong() } }
                val mask = if (b1 and 0x80 != 0) ByteArray(4).also { readFullyWs(it) } else null
                val payload = ByteArray(len.toInt()).also { readFullyWs(it) }
                if (mask != null) for (i in payload.indices) {
                    payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                }
                when (opcode) {
                    8 -> return null
                    9 -> sendPong(payload)
                    0, 1, 2 -> { out.write(payload); if (fin) return out.toByteArray() }
                }
            }
        }

        private fun readFullyWs(buf: ByteArray) {
            var off = 0
            while (off < buf.size) {
                val n = input.read(buf, off, buf.size - off)
                if (n < 0) error("ws eof")
                off += n
            }
        }

        @Synchronized
        private fun sendPong(payload: ByteArray) {
            val mask = ByteArray(4).also { random.nextBytes(it) }
            output.write(
                byteArrayOf(0x8a.toByte(), (0x80 or payload.size).toByte()) + mask +
                    ByteArray(payload.size) { i -> (payload[i].toInt() xor mask[i % 4].toInt()).toByte() },
            )
            output.flush()
        }

        fun close() { try { socket.close() } catch (_: Exception) {} }
    }
}
