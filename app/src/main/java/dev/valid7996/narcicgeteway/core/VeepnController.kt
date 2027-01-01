package dev.valid7996.narcicgeteway.core

import android.content.Context
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.veepn.VeepnClient
import dev.valid7996.narcicgeteway.domain.veepn.VeepnProfile
import dev.valid7996.narcicgeteway.domain.veepn.VeepnSocksServer
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.Volatile

/**
 * VeePN guest controller: loads the region's free HTTPS proxy servers
 * (encrypted cache first, direct API refresh when stale), verifies a real
 * CONNECT through one of them, then exposes the local SOCKS5 front that
 * the TUN bridges directly to. No account, no native core.
 */
class VeepnController(
    @Suppress("UNUSED_PARAMETER") context: Context,
    private val profileJson: String,
    private val onEstablished: (socksPort: Int) -> Unit,
    private val onStopped: (String?) -> Unit,
) {
    private val stopped = AtomicBoolean(false)

    @Volatile
    private var socksServer: VeepnSocksServer? = null

    @Volatile
    private var worker: Thread? = null

    val isRunning: Boolean
        get() = !stopped.get() && socksServer?.isRunning == true

    fun start(): Boolean {
        val profile = runCatching {
            Json { ignoreUnknownKeys = true }
                .decodeFromString(VeepnProfile.serializer(), profileJson)
        }.getOrElse {
            onStopped("Invalid VeePN profile")
            return false
        }
        stopped.set(false)
        val thread = Thread({ runSession(profile) }, "veepn-worker").apply { isDaemon = true }
        worker = thread
        thread.start()
        return true
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        socksServer?.stop()
        socksServer = null
        runCatching { worker?.interrupt() }
        worker = null
    }

    private fun runSession(profile: VeepnProfile) {
        try {
            VpnManager.onStage(dev.valid7996.narcicgeteway.core.ConnectStage.ConfigFetch)
            val servers = VeepnClient.ensureServers(profile.region, socksPort = null)
            if (stopped.get()) return
            VpnManager.onStage(dev.valid7996.narcicgeteway.core.ConnectStage.Dial)
            val ranked = VeepnClient.rankRegionServers(profile.region)
            val best = ranked.firstOrNull()
            val ping = best?.second ?: -1L
            if (ping <= 0) {
                fail(
                    trRuntime(
                        en = "VeePN free servers for ${profile.locationName} did not answer. Sync as guest and try another country.",
                        fa = "سرورهای رایگان VeePN برای ${profile.locationName} جواب ندادند. به‌عنوان مهمان همگام کنید و کشور دیگری را امتحان کنید.",
                        ar = "لم تستجب خوادم VeePN المجانية لـ ${profile.locationName}. زامن كضيف وجرّب دولة أخرى.",
                        es = "Los servidores gratis de VeePN para ${profile.locationName} no respondieron. Sincroniza como invitado y prueba otro país.",
                        ru = "Бесплатные серверы VeePN для ${profile.locationName} не ответили. Синхронизируйтесь как гость и попробуйте другую страну.",
                        zh = "${profile.locationName} 的 VeePN 免费服务器无响应。以访客同步后换一个国家试试。",
                    ),
                )
                return
            }
            if (stopped.get()) return
            val provenServers = ranked.map { it.first }
            val provenSet = provenServers.toSet()
            val ordered = provenServers + servers.filter { it !in provenSet }
            LogBus.append(
                "I/Veepn region=${profile.region} servers=${servers.size} proven=${provenServers.size} " +
                    "bestHttps=${best?.third == true} ping=${ping}ms",
            )
            val server = VeepnSocksServer(
                region = profile.region,
                requestedPort = LocalPortPicker.pickPair(LocalPorts.VEEPN_SOCKS),
                initialServers = ordered,
            )
            val port = server.start()
            socksServer = server
            // Hard verify through the local SOCKS front itself (domain
            // CONNECT to 443, like real traffic) before declaring the
            // tunnel connected: ping alone once showed Connected with
            // zero bytes and no exit address.
            VpnManager.onStage(dev.valid7996.narcicgeteway.core.ConnectStage.Verify)
            val httpsOk = verifyThroughSocks(port)
            val dnsOk = verifyVirtualDns(server, port)
            LogBus.append("I/Veepn verify https=$httpsOk virtual-dns=$dnsOk socks=$port")
            if (!httpsOk || !dnsOk) {
                fail(
                    trRuntime(
                        en = "VeePN connected but carried no traffic. Try another country.",
                        fa = "VeePN وصل شد ولی ترافیک رد نکرد. کشور دیگری را امتحان کنید.",
                        ar = "اتصل VeePN لكنه لم يمرر حركة. جرّب دولة أخرى.",
                        es = "VeePN conectó pero no pasó tráfico. Prueba otro país.",
                        ru = "VeePN подключился, но трафик не пошёл. Попробуйте другую страну.",
                        zh = "VeePN 已连接但没有流量。换一个国家试试。",
                    ),
                )
                return
            }
            VpnManager.onStage(dev.valid7996.narcicgeteway.core.ConnectStage.Listener)
            onEstablished(port)
        } catch (e: Exception) {
            if (!stopped.get()) {
                LogBus.append("E/Veepn start failed: ${e.javaClass.simpleName}: ${e.message}")
                fail(
                    trRuntime(
                        en = "VeePN guest could not load free servers. Open the VeePN panel and continue as guest first.",
                        fa = "مهمان VeePN نتوانست سرورهای رایگان را بگیرد. اول از پنل VeePN به‌عنوان مهمان ادامه دهید.",
                        ar = "تعذر على ضيف VeePN تحميل الخوادم المجانية. افتح لوحة VeePN وتابع كضيف أولاً.",
                        es = "El invitado de VeePN no pudo cargar servidores gratis. Abre el panel de VeePN y continúa como invitado primero.",
                        ru = "Гость VeePN не смог загрузить бесплатные серверы. Сначала откройте панель VeePN и продолжите как гость.",
                        zh = "VeePN 访客无法加载免费服务器。先打开 VeePN 面板以访客继续。",
                    ),
                )
            }
        }
    }

    /**
     * Hard verify: real HTTPS data through the SOCKS front (domain
     * CONNECT 443, TLS with endpoint identification, GET generate_204
     * must answer 204) — SOCKS success alone once showed Connected
     * with zero traffic.
     */
    private fun verifyThroughSocks(port: Int): Boolean {
        // Plain HTTP first (reference verify): proves SOCKS + proxy CONNECT.
        val httpOk = try {
            val socket = socksConnect(port, "cp.cloudflare.com", 80)
            if (socket == null) {
                LogBus.append("W/Veepn verify http://cp.cloudflare.com/generate_204 socks connect failed")
                false
            } else {
                socket.soTimeout = 15_000
                socket.outputStream.write(
                    "GET /generate_204 HTTP/1.1\r\nHost: cp.cloudflare.com\r\nConnection: close\r\n\r\n"
                        .toByteArray(Charsets.US_ASCII),
                )
                socket.outputStream.flush()
                val head = readHead(socket.inputStream)
                runCatching { socket.close() }
                isHttp204(head)
            }
        } catch (e: Exception) {
            LogBus.append(
                "W/Veepn verify http://cp.cloudflare.com/generate_204 error: ${e.javaClass.simpleName}: ${e.message}",
            )
            false
        }
        LogBus.append("I/Veepn verify http://cp.cloudflare.com/generate_204 through socks=$httpOk")
        for (host in listOf(
            "cp.cloudflare.com", "connectivitycheck.gstatic.com", "www.google.com",
        )) {
            val ok = try {
                val socket = socksConnect(port, host, 443)
                if (socket == null) {
                    LogBus.append("W/Veepn verify https://$host/generate_204 socks connect failed")
                    false
                } else {
                    socket.soTimeout = 20_000
                    val context = javax.net.ssl.SSLContext.getDefault()
                    val tls = context.socketFactory
                        .createSocket(socket, host, 443, true) as javax.net.ssl.SSLSocket
                    val params = tls.sslParameters
                    params.serverNames = listOf(javax.net.ssl.SNIHostName(host))
                    params.endpointIdentificationAlgorithm = "HTTPS"
                    runCatching { params.applicationProtocols = arrayOf("http/1.1") }
                    tls.sslParameters = params
                    tls.startHandshake()
                    tls.outputStream.write(
                        "GET /generate_204 HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII),
                    )
                    tls.outputStream.flush()
                    val head = readHead(tls.inputStream)
                    runCatching { tls.close() }
                    isHttp204(head)
                }
            } catch (e: Exception) {
                LogBus.append(
                    "W/Veepn verify https://$host/generate_204 error: ${e.javaClass.simpleName}: ${e.message}",
                )
                false
            }
            LogBus.append("I/Veepn verify https://$host/generate_204 through socks=$ok")
            if (ok) return true
        }
        return false
    }

    private fun isHttp204(head: String): Boolean =
        head.lineSequence().firstOrNull()?.contains(" 204") == true

    /** UDP ASSOCIATE DNS -> fake IP -> CONNECT to fake IP, as the TUN does. */
    private fun verifyVirtualDns(server: VeepnSocksServer, port: Int): Boolean {
        val host = "cp.cloudflare.com"
        val loopback = java.net.InetAddress.getByName("127.0.0.1")
        val ok = try {
            val control = Socket()
            control.connect(InetSocketAddress(loopback, port), 5_000)
            control.soTimeout = 15_000
            val input = BufferedInputStream(control.inputStream)
            val output = control.outputStream
            output.write(byteArrayOf(5, 1, 0)); output.flush()
            val greeting = ByteArray(2)
            if (!readFully(input, greeting) || greeting[1].toInt() != 0) {
                LogBus.append("W/Veepn verify virtual-dns greeting failed")
                return false
            }
            output.write(byteArrayOf(5, 3, 0, 1, 0, 0, 0, 0, 0, 0)); output.flush()
            val reply = ByteArray(10)
            if (!readFully(input, reply) || reply[1].toInt() != 0) {
                LogBus.append("W/Veepn verify virtual-dns udp-associate failed")
                return false
            }
            val udpPort = ((reply[8].toInt() and 0xFF) shl 8) or (reply[9].toInt() and 0xFF)

            val query = buildDnsQuery(host)
            val packet = byteArrayOf(0, 0, 0, 1, 8, 8, 8, 8, 0, 53) + query
            val udp = java.net.DatagramSocket()
            udp.soTimeout = 10_000
            udp.send(
                java.net.DatagramPacket(
                    packet, packet.size, loopback, udpPort,
                ),
            )
            val buffer = ByteArray(2048)
            val response = java.net.DatagramPacket(buffer, buffer.size)
            udp.receive(response)
            udp.close()
            runCatching { control.close() }

            val fakeIp = parseDnsAnswer(buffer, response.length)
            if (fakeIp == null || !server.virtualDns.isFakeIp(fakeIp) || server.virtualDns.domainFor(fakeIp) != host) {
                LogBus.append("W/Veepn verify virtual-dns bad answer fakeIp=$fakeIp")
                return false
            }
            val socket = socksConnect(port, fakeIp, 443)
            if (socket == null) {
                LogBus.append("W/Veepn verify virtual-dns fake-ip connect failed")
                return false
            }
            runCatching { socket.close() }
            true
        } catch (e: Exception) {
            LogBus.append("W/Veepn verify virtual-dns error: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
        LogBus.append("I/Veepn verify virtual-dns $host fake-ip connect=$ok")
        return ok
    }

    private fun socksConnect(port: Int, host: String, targetPort: Int): Socket? {
        val socket = Socket()
        socket.connect(InetSocketAddress("127.0.0.1", port), 5_000)
        socket.soTimeout = 20_000
        val input = BufferedInputStream(socket.inputStream)
        val output = socket.outputStream
        output.write(byteArrayOf(5, 1, 0)); output.flush()
        val greeting = ByteArray(2)
        if (!readFully(input, greeting) || greeting[1].toInt() != 0) {
            runCatching { socket.close() }
            return null
        }
        val isIp = host.matches(Regex("[0-9.]+"))
        val request = if (isIp) {
            val parts = host.split('.').map { it.toInt().toByte() }
            byteArrayOf(5, 1, 0, 1) + parts.toByteArray() +
                byteArrayOf((targetPort shr 8).toByte(), targetPort.toByte())
        } else {
            val name = host.toByteArray(Charsets.US_ASCII)
            byteArrayOf(5, 1, 0, 3, name.size.toByte()) + name +
                byteArrayOf((targetPort shr 8).toByte(), targetPort.toByte())
        }
        output.write(request); output.flush()
        val reply = ByteArray(10)
        if (!readFully(input, reply) || reply[1].toInt() != 0) {
            runCatching { socket.close() }
            return null
        }
        socket.soTimeout = 0
        return socket
    }

    private fun buildDnsQuery(host: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(0x56, 0x50, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0))
        host.split('.').forEach { label ->
            out.write(label.length)
            out.write(label.toByteArray(Charsets.US_ASCII))
        }
        out.write(0)
        out.write(byteArrayOf(0, 1, 0, 1))
        return out.toByteArray()
    }

    private fun parseDnsAnswer(packet: ByteArray, length: Int): String? {
        var pos = 10 // SOCKS UDP header
        if (length < pos + 12) return null
        val answers = ((packet[pos + 6].toInt() and 0xFF) shl 8) or
            (packet[pos + 7].toInt() and 0xFF)
        if (answers <= 0) return null
        pos += 12
        while (pos < length && packet[pos].toInt() != 0) {
            pos += (packet[pos].toInt() and 0xFF) + 1
        }
        pos += 5
        repeat(answers) {
            if (pos + 12 > length) return null
            val type = ((packet[pos + 2].toInt() and 0xFF) shl 8) or
                (packet[pos + 3].toInt() and 0xFF)
            val rdLength = ((packet[pos + 10].toInt() and 0xFF) shl 8) or
                (packet[pos + 11].toInt() and 0xFF)
            val rdata = pos + 12
            if (type == 1 && rdLength == 4 && rdata + 4 <= length) {
                return (0 until 4).joinToString(".") {
                    (packet[rdata + it].toInt() and 0xFF).toString()
                }
            }
            pos = rdata + rdLength
        }
        return null
    }

    private fun readHead(input: java.io.InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (out.size() < 16_384) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            val text = out.toString(Charsets.ISO_8859_1.name())
            if (text.contains("\r\n\r\n")) return text
        }
        return out.toString(Charsets.ISO_8859_1.name())
    }

    private fun readFully(input: java.io.InputStream, buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }

    private fun fail(message: String) {
        socksServer?.stop()
        socksServer = null
        onStopped(message)
    }
}
