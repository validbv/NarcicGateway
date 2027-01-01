package dev.valid7996.narcicgeteway.core

import android.content.Context
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.mitm.MitmCa
import dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime
import dev.valid7996.narcicgeteway.domain.mitm.MitmSocksServer
import java.io.BufferedInputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory

/**
 * MITM engine controller: local CA + SOCKS front on [LocalPorts.MITM_SOCKS],
 * hard-verified through the SOCKS (real HTTPS data, plus the virtual-DNS
 * fake-IP path the TUN uses) before Connected is reported. When the CA is
 * not installed in the Android user store the engine still connects: apps
 * that do not trust it fall back to the plain tunnel inside the SOCKS.
 */
class MitmController(
    private val context: Context,
    @Suppress("unused") private val profileJson: String,
    private val onEstablished: (Int) -> Unit,
    private val onStopped: (String) -> Unit,
) {
    @Volatile
    private var server: MitmSocksServer? = null

    @Volatile
    private var stopped = false

    val isRunning: Boolean get() = server?.isRunning == true

    fun start(): Boolean {
        val thread = Thread({
            try {
                VpnManager.onStage(ConnectStage.CoreStart)
                val dir = MitmCaInstall.dir(context)
                val ca = MitmCa.loadOrCreate(dir)
                val installed = MitmCaInstall.isInstalled(ca)
                LogBus.append(
                    "I/Mitm CA fingerprint=${ca.fingerprintHex} installed=$installed",
                )
                if (!installed) {
                    LogBus.append(
                        "W/Mitm CA is not installed in the Android user store; " +
                            "apps that do not trust it use the plain tunnel. " +
                            "Install it from the MITM panel.",
                    )
                }
                val socks = MitmSocksServer(LocalPortPicker.pickPair(LocalPorts.MITM_SOCKS), ca) {
                    MitmRuntime.settings.value
                }
                MitmRuntime.resetStats(running = true)
                val port = socks.start()
                server = socks
                VpnManager.onStage(ConnectStage.Listener)
                val httpsOk = verifyThroughSocks(port, ca)
                val dnsOk = verifyVirtualDns(socks, port)
                LogBus.append("I/Mitm verify https=$httpsOk virtual-dns=$dnsOk socks=$port")
                if (!httpsOk) {
                    socks.stop()
                    server = null
                    MitmRuntime.resetStats(running = false)
                    if (!stopped) onStopped("MITM upstream verification failed")
                    return@Thread
                }
                if (!stopped) onEstablished(port)
            } catch (e: Exception) {
                LogBus.append("E/Mitm start failed: ${e.message}")
                MitmRuntime.resetStats(running = false)
                if (!stopped) onStopped(e.message ?: "MITM failed to start")
            }
        }, "mitm-controller")
        thread.isDaemon = true
        thread.start()
        return true
    }

    fun stop() {
        stopped = true
        MitmRuntime.resetStats(running = false)
        runCatching { server?.stop() }
        server = null
    }

    /** Real HTTPS GET through the SOCKS; trusts our CA when terminating.
     *  Hosts are fronted routes (google/cloudflare), never direct: build
     *  #156 verified cp.cloudflare.com as DIRECT with poisoned system DNS,
     *  so verify failed even though it proved nothing about MITM. */
    private fun verifyThroughSocks(port: Int, ca: MitmCa): Boolean {
        for (host in listOf("cp.cloudflare.com", "connectivitycheck.gstatic.com")) {
            val ok = try {
                val socket = socksConnect(port, host, 443)
                if (socket == null) {
                    LogBus.append("W/Mitm verify https://$host/generate_204 socks connect failed")
                    false
                } else {
                    socket.soTimeout = 20_000
                    val tls = tlsOver(socket, host, ca)
                    val out = tls.outputStream
                    out.write(
                        "GET /generate_204 HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII),
                    )
                    out.flush()
                    val head = readHead(tls.inputStream)
                    runCatching { tls.close() }
                    isHttp204(head)
                }
            } catch (e: Exception) {
                LogBus.append(
                    "W/Mitm verify https://$host/generate_204 error: ${e.javaClass.simpleName}: ${e.message}",
                )
                false
            }
            LogBus.append("I/Mitm verify https://$host/generate_204 through socks=$ok")
            if (ok) return true
        }
        return false
    }

    private fun isHttp204(head: String): Boolean =
        head.lineSequence().firstOrNull()?.contains(" 204") == true

    private fun tlsOver(socket: Socket, host: String, ca: MitmCa): SSLSocket {
        val settings = MitmRuntime.settings.value.normalized()
        val context = if (settings.terminateTls) {
            val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
            keyStore.load(null, null)
            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ca.certDer.inputStream()) as X509Certificate
            keyStore.setCertificateEntry("mitm-ca", cert)
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            tmf.init(keyStore)
            SSLContext.getInstance("TLS").apply { init(null, tmf.trustManagers, null) }
        } else {
            SSLContext.getDefault()
        }
        val tls = context.socketFactory.createSocket(socket, host, 443, true) as SSLSocket
        val params = tls.sslParameters
        params.serverNames = listOf(SNIHostName(host))
        params.endpointIdentificationAlgorithm = "HTTPS"
        runCatching { params.applicationProtocols = arrayOf("http/1.1") }
        tls.sslParameters = params
        tls.startHandshake()
        return tls
    }

    /** UDP ASSOCIATE DNS -> fake IP -> CONNECT to the fake IP, as the TUN does. */
    private fun verifyVirtualDns(server: MitmSocksServer, port: Int): Boolean {
        val host = "cp.cloudflare.com"
        return try {
            val loopback = InetAddress.getByName("127.0.0.1")
            val control = Socket(loopback, port)
            control.soTimeout = 15_000
            val input = BufferedInputStream(control.inputStream)
            val output = control.outputStream
            output.write(byteArrayOf(5, 1, 0))
            output.flush()
            val greeting = ByteArray(2)
            if (!readFully(input, greeting) || greeting[1].toInt() != 0) return false
            output.write(byteArrayOf(5, 3, 0, 1, 0, 0, 0, 0, 0, 0))
            output.flush()
            val reply = ByteArray(10)
            if (!readFully(input, reply) || reply[1].toInt() != 0) return false
            val udpPort = ((reply[8].toInt() and 0xFF) shl 8) or (reply[9].toInt() and 0xFF)

            val query = buildDnsQuery(host)
            val packet = byteArrayOf(0, 0, 0, 1, 8, 8, 8, 8, 0, 53) + query
            val udp = DatagramSocket()
            udp.soTimeout = 10_000
            udp.send(
                DatagramPacket(
                    packet, packet.size, loopback, udpPort,
                ),
            )
            val buffer = ByteArray(2048)
            val response = DatagramPacket(buffer, buffer.size)
            udp.receive(response)
            udp.close()
            runCatching { control.close() }

            val fakeIp = parseDnsAnswer(buffer, response.length) ?: return false
            if (!server.virtualDns.isFakeIp(fakeIp)) return false
            if (server.virtualDns.domainFor(fakeIp) != host) return false
            val socket = socksConnect(port, fakeIp, 443) ?: return false
            runCatching { socket.close() }
            true
        } catch (e: Exception) {
            LogBus.append("W/Mitm verify virtual-dns error: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    private fun socksConnect(port: Int, host: String, targetPort: Int): Socket? {
        val socket = Socket(InetAddress.getByName("127.0.0.1"), port)
        socket.soTimeout = 20_000
        val input = BufferedInputStream(socket.inputStream)
        val output = socket.outputStream
        output.write(byteArrayOf(5, 1, 0))
        output.flush()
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
        output.write(request)
        output.flush()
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
        out.write(byteArrayOf(0x4D, 0x54, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0))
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
        pos += 5 // root label + qtype + qclass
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

    companion object {
        fun caDir(context: Context): File = MitmCaInstall.dir(context)
    }
}
