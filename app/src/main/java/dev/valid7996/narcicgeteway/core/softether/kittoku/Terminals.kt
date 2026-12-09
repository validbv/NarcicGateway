package dev.valid7996.narcicgeteway.core.softether.kittoku

import android.os.ParcelFileDescriptor
import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherProbe
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.math.max
import kotlin.math.min

internal const val TCP_SOFTETHER_HEADER_SIZE = 8 + 4
private const val SLIDE_THRESHOLD = 4096
private const val SOCKET_BUFFER_SIZE = 512 * 1024
private const val TCP_CONNECT_TIMEOUT = 10_000
private const val TCP_HANDSHAKE_TIMEOUT = 15_000
private const val TCP_CONTROL_UNIT_WAIT_TIMEOUT = 10
private const val TCP_DATA_UNIT_WAIT_TIMEOUT = 1_000
private const val TCP_KEEP_ALIVE_TIMEOUT = 20_000
internal const val TCP_KEEP_ALIVE_MIN_INTERVAL = TCP_KEEP_ALIVE_TIMEOUT / 5
internal const val TCP_KEEP_ALIVE_INTERVAL_DIFF = TCP_KEEP_ALIVE_TIMEOUT / 2 - TCP_KEEP_ALIVE_MIN_INTERVAL

internal const val UDP_CIPHER_ALGORITHM = "ChaCha20-Poly1305"
internal const val CHACHA20_POLY1305_KEY_SIZE = 32
internal const val CHACHA20_POLY1305_NONCE_SIZE = 12
internal const val CHACHA20_POLY1305_TAG_SIZE = 16
private const val UDP_PACKET_BUFFER_SIZE = 1600
private const val UDP_SOCKET_RECEIVE_BUFFER_SIZE = 2 * 1024 * 1024
internal const val UDP_SOFTETHER_HEADER_SIZE = 23
private const val UDP_MAX_PADDING_SIZE = 32
private const val UDP_KEEP_ALIVE_TIMEOUT = 2_100
internal const val UDP_KEEP_ALIVE_MIN_INTERVAL = 500
internal const val UDP_KEEP_ALIVE_INTERVAL_DIFF = 500
private const val UDP_PACKET_AVAILABLE_TIME = 30_000
internal const val UDP_NATT_PORT = 5004
internal const val UDP_NATT_INTERVAL_INITIAL = 3_000
internal const val UDP_NATT_INTERVAL_MIN = 300_000
internal const val UDP_NATT_INTERVAL_DIFF = 300_000

private const val START_IP_DST = ETHERNET_HEADER_SIZE + 16

internal fun isToMeFrame(buffer: ByteBuffer, myMacAddress: ByteArray): Boolean {
    val arr = buffer.array()
    val pos = buffer.position()
    return arr.match(myMacAddress, pos) || arr.match(ETHERNET_BROADCAST_ADDRESS, pos)
}

internal fun isToMePacket(buffer: ByteBuffer, myIpAddress: ByteArray): Boolean {
    val arr = buffer.array()
    val pos = buffer.position() + START_IP_DST
    return arr.match(myIpAddress, pos) || arr.match(IPv4_BROADCAST_ADDRESS, pos)
}

internal fun isDhcpPacket(buffer: ByteBuffer): Boolean {
    if (buffer.probeByte(ETHERNET_HEADER_SIZE + 9) != IP_PROTOCOL_UDP) return false
    return buffer.probeShort(ETHERNET_HEADER_SIZE + IPv4_HEADER_SIZE + Short.SIZE_BYTES) == UDP_PORT_DHCP_CLIENT
}

internal class TCPTerminal(private val bridge: SoftEtherBridge) {
    private val plainSocket: Socket
    private val socket: SSLSocket
    private val outgoingBuffer = ByteBuffer.allocate(16384)
    private val mutex = Mutex()

    init {
        val trustAll = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
                override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
            },
        )
        val socketFactory = SSLContext.getInstance("TLS")
            .apply { init(null, trustAll, SecureRandom()) }
            .socketFactory

        LogBus.append("D/SoftEther TLS connect ${bridge.serverHost}:${bridge.serverPort}")
        var raw = Socket()
        val preProtected = runCatching {
            raw.bind(null)
            if (bridge.service.protect(raw)) {
                true
            } else {
                runCatching { raw.close() }
                raw = Socket()
                false
            }
        }.getOrElse {
            runCatching { raw.close() }
            raw = Socket()
            false
        }
        plainSocket = raw
        runCatching {
            raw.receiveBufferSize = SOCKET_BUFFER_SIZE
            raw.sendBufferSize = SOCKET_BUFFER_SIZE
            raw.tcpNoDelay = true
        }
        raw.connect(InetSocketAddress(bridge.serverHost, bridge.serverPort), TCP_CONNECT_TIMEOUT)
        raw.soTimeout = TCP_HANDSHAKE_TIMEOUT
        if (!preProtected) {
            check(bridge.service.protect(raw)) { "Failed to protect SoftEther TCP socket" }
        } else {
            runCatching { bridge.service.protect(raw) }
        }

        val sni = SoftEtherProbe.sniFor(bridge.serverHost)
        socket = (socketFactory.createSocket(raw, sni, bridge.serverPort, true) as SSLSocket).apply {
            soTimeout = TCP_HANDSHAKE_TIMEOUT
            runCatching {
                val params = sslParameters
                params.serverNames = listOf(SNIHostName(sni))
                sslParameters = params
            }
        }
        socket.startHandshake()
        LogBus.append("D/SoftEther TLS up: ${socket.session.protocol} / ${socket.session.cipherSuite}")
        socket.soTimeout = TCP_CONTROL_UNIT_WAIT_TIMEOUT
        bridge.socket = socket
    }

    fun setTimeoutForData() {
        socket.soTimeout = TCP_DATA_UNIT_WAIT_TIMEOUT
    }

    suspend fun sendStream(buffer: ByteBuffer) {
        mutex.withLock {
            socket.outputStream.write(buffer.array(), buffer.position(), buffer.remaining())
            socket.outputStream.flush()
            buffer.position(buffer.limit())
        }
    }

    private fun receiveStream(buffer: ByteBuffer) {
        try {
            val capacity = buffer.capacity() - buffer.limit()
            val readLength = socket.inputStream.read(buffer.array(), buffer.limit(), capacity)
            assertAlways(readLength >= 0)
            buffer.limit(buffer.limit() + readLength)
        } catch (_: SocketTimeoutException) {
        }
    }

    private fun extendStream(buffer: ByteBuffer) {
        val remaining = buffer.remaining()
        if (buffer.capacityAfterPayload() < SLIDE_THRESHOLD) {
            buffer.get(buffer.array(), 0, remaining)
            buffer.position(0)
            buffer.limit(remaining)
        }
        receiveStream(buffer)
    }

    suspend fun ensureBytes(minBytes: Int, buffer: ByteBuffer) {
        while (true) {
            yield()
            if (buffer.remaining() >= minBytes) return
            extendStream(buffer)
        }
    }

    suspend fun sendFrame(frame: EthernetFrame) {
        val buffer = ByteBuffer.allocate(2 * Int.SIZE_BYTES + frame.length)
        buffer.putInt(1)
        buffer.putInt(frame.length)
        frame.write(buffer)
        buffer.flip()
        sendStream(buffer)
    }

    suspend fun sendHttpMessage(message: HttpMessage) {
        outgoingBuffer.clear()
        message.write(outgoingBuffer)
        outgoingBuffer.flip()
        sendStream(outgoingBuffer)
    }

    fun close() {
        runCatching { socket.close() }
        runCatching { plainSocket.close() }
    }
}

internal class UDPTerminal(private val bridge: SoftEtherBridge) {
    private val socket: DatagramSocket
    private val config = bridge.udpAccelerationConfig!!

    private val clientCipher = Cipher.getInstance(UDP_CIPHER_ALGORITHM)
    private val serverCipher = Cipher.getInstance(UDP_CIPHER_ALGORITHM)

    private var lastReceivedTick: Long = 0
    private var lastReceivedClientTick: Long = 0
    private var lastReceivedServerTick: Long = 0

    private val socketMutex = Mutex()
    private val packetMutex = Mutex()

    private val incomingPacket = DatagramPacket(ByteArray(UDP_PACKET_BUFFER_SIZE), UDP_PACKET_BUFFER_SIZE)
    private val outgoingPacket = DatagramPacket(ByteArray(UDP_PACKET_BUFFER_SIZE), UDP_PACKET_BUFFER_SIZE)
    private val nonceHolder = ByteArray(CHACHA20_POLY1305_NONCE_SIZE)
    private val encryptBuffer = ByteBuffer.allocate(UDP_PACKET_BUFFER_SIZE)
    private val decryptBuffer = ByteBuffer.allocate(UDP_PACKET_BUFFER_SIZE)

    private val regexIP = Regex("""^IP=[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+""")
    private val regexPort = Regex("""PORT=[0-9]+$""")

    init {
        val address = run {
            val candidates = mutableListOf<Pair<String, Inet4Address>>()
            NetworkInterface.getNetworkInterfaces()?.iterator()?.forEach { nic ->
                nic.inetAddresses.iterator().forEach { addr ->
                    if (addr is Inet4Address && !addr.isAnyLocalAddress && !addr.isLinkLocalAddress && !addr.isLoopbackAddress) {
                        candidates.add(nic.name to addr)
                    }
                }
            }
            val physical = candidates.firstOrNull { (name, _) ->
                !name.startsWith("tun") && !name.startsWith("ppp") && !name.startsWith("dummy")
            }
            (physical ?: candidates.firstOrNull())?.second ?: throw IllegalStateException("No local IPv4 address for SoftEther UDP")
        }

        socket = DatagramSocket(0, address).apply {
            receiveBufferSize = UDP_SOCKET_RECEIVE_BUFFER_SIZE
            soTimeout = UDP_KEEP_ALIVE_MIN_INTERVAL
        }
        config.clientReportedAddress = address
        config.clientReportedPort = socket.localPort
        if (!bridge.service.protect(socket)) {
            runCatching { socket.close() }
            throw IllegalStateException("Failed to protect SoftEther UDP socket")
        }
    }

    private fun expectPacket(): Boolean = try {
        socket.receive(incomingPacket)
        true
    } catch (_: SocketTimeoutException) {
        false
    }

    suspend fun sendPacket(packet: DatagramPacket) {
        socketMutex.withLock { socket.send(packet) }
    }

    suspend fun sendData(buffer: ByteBuffer) {
        packetMutex.withLock {
            val dataSize = buffer.remaining()
            encryptBuffer.clear()
            encryptBuffer.putInt(config.serverCookie)
            encryptBuffer.putLong(System.currentTimeMillis())
            encryptBuffer.putLong(lastReceivedServerTick)
            encryptBuffer.putShort(dataSize.toShort())
            encryptBuffer.padZeroByte(1)
            encryptBuffer.put(buffer)

            val diff = bridge.maxInternalFrameSize - dataSize
            if (diff >= 0) {
                val randomSize = bridge.random.nextInt(min(diff, UDP_MAX_PADDING_SIZE) + 1)
                encryptBuffer.padZeroByte(randomSize)
            }

            bridge.random.nextBytes(nonceHolder)
            clientCipher.init(Cipher.ENCRYPT_MODE, config.clientKey, IvParameterSpec(nonceHolder))

            val packetBuffer = ByteBuffer.wrap(outgoingPacket.data)
            packetBuffer.put(nonceHolder)
            val encryptedLen = clientCipher.doFinal(
                encryptBuffer.array(),
                0,
                encryptBuffer.position(),
                packetBuffer.array(),
                CHACHA20_POLY1305_NONCE_SIZE,
            )
            outgoingPacket.length = CHACHA20_POLY1305_NONCE_SIZE + encryptedLen

            if (config.status == UDPStatus.OPEN) {
                outgoingPacket.address = config.serverCurrentAddress!!
                outgoingPacket.port = config.serverCurrentPort
                sendPacket(outgoingPacket)
            } else {
                for (addr in config.validServerAddresses) {
                    outgoingPacket.address = addr
                    for (p in config.validServerPorts) {
                        outgoingPacket.port = p
                        sendPacket(outgoingPacket)
                    }
                }
            }
        }
    }

    private fun processNATTInformation() {
        val text = incomingPacket.data.sliceArray(0 until incomingPacket.length).toStringOrNull(Charsets.US_ASCII) ?: return
        val ipStr = regexIP.find(text)?.value ?: return
        val portStr = regexPort.find(text)?.value ?: return
        config.clientNATTAddress = Inet4Address.getByName(ipStr.substring(3)) as Inet4Address
        config.clientNATTPort = portStr.substring(5).toInt()
    }

    fun tryReceivePacket(): ByteBuffer? {
        val now = System.currentTimeMillis()
        if (now - lastReceivedTick > UDP_KEEP_ALIVE_TIMEOUT && config.status != UDPStatus.CLOSED) {
            config.status = UDPStatus.CLOSED
            bridge.reportUdpStatus(UDPStatus.CLOSED)
        }
        if (!expectPacket()) return null
        if (config.nattAddress != null && incomingPacket.address == config.nattAddress) {
            processNATTInformation()
            return null
        }
        if (incomingPacket.length < UDP_SOFTETHER_HEADER_SIZE) return null

        serverCipher.init(
            Cipher.DECRYPT_MODE,
            config.serverKey,
            IvParameterSpec(incomingPacket.data, 0, CHACHA20_POLY1305_NONCE_SIZE),
        )
        try {
            val len = serverCipher.doFinal(
                incomingPacket.data,
                CHACHA20_POLY1305_NONCE_SIZE,
                incomingPacket.length - CHACHA20_POLY1305_NONCE_SIZE,
                decryptBuffer.array(),
            )
            decryptBuffer.position(0)
            decryptBuffer.limit(len)
        } catch (_: Exception) {
            return null
        }

        if (decryptBuffer.int != config.clientCookie) return null

        val serverTick = decryptBuffer.long
        if (serverTick >= lastReceivedServerTick) {
            lastReceivedServerTick = serverTick
            config.serverCurrentAddress = incomingPacket.address as Inet4Address
            config.serverCurrentPort = incomingPacket.port
        } else if (lastReceivedServerTick - serverTick >= UDP_PACKET_AVAILABLE_TIME) {
            return null
        }

        val clientTick = decryptBuffer.long
        lastReceivedClientTick = max(clientTick, lastReceivedClientTick)
        if (lastReceivedClientTick + UDP_PACKET_AVAILABLE_TIME >= now) {
            lastReceivedTick = now
        }

        val nextStatus = if (now - lastReceivedTick > UDP_KEEP_ALIVE_TIMEOUT) UDPStatus.CLOSED else UDPStatus.OPEN
        if (nextStatus != config.status) {
            config.status = nextStatus
            bridge.reportUdpStatus(nextStatus)
            LogBus.append("I/SoftEther UDP acceleration -> ${nextStatus.name}")
        }

        val realDataSize = decryptBuffer.short.toIntAsUShort()
        decryptBuffer.move(1)
        if (realDataSize <= 0) return null

        decryptBuffer.limit(decryptBuffer.position() + realDataSize)
        return decryptBuffer
    }

    fun close() {
        runCatching { socket.close() }
    }
}

internal class IPTerminal(private val bridge: SoftEtherBridge) {
    private var fd: ParcelFileDescriptor? = null
    private var inputStream: InputStream? = null
    private var outputStream: OutputStream? = null
    private val mutex = Mutex()

    fun initializeBuilder() {
        val builder = bridge.service.Builder()
        val prefixLength = ByteBuffer.wrap(bridge.subnetMask).int.countOneBits()
        builder.addAddress(bridge.assignedIpAddress.toInetAddress(), prefixLength)
        builder.addRoute("0.0.0.0", 0)

        val dhcpDns = bridge.dnsServerIpAddress?.let { runCatching { it.toInetAddress() }.getOrNull() }
        if (dhcpDns != null) {
            builder.addDnsServer(dhcpDns)
        } else {
            val fallbacks = bridge.fallbackDns.ifEmpty { listOf("1.1.1.1", "8.8.8.8") }
            for (dns in fallbacks) {
                runCatching { builder.addDnsServer(InetAddress.getByName(dns)) }
            }
        }

        builder.setBlocking(true)
        builder.setMtu(bridge.internalEthernetMTU)
        builder.setSession("Narcic · SoftEther")
        bridge.configureBuilder(builder)

        val established = builder.establish() ?: throw IllegalStateException("VpnService.Builder.establish() returned null")
        fd = established
        inputStream = FileInputStream(established.fileDescriptor)
        outputStream = FileOutputStream(established.fileDescriptor)
    }

    suspend fun retrievePacket(buffer: ByteBuffer) {
        while (true) {
            yield()
            buffer.clear()
            buffer.put(bridge.defaultGatewayMacAddress)
            buffer.put(bridge.clientMacAddress)
            buffer.putShort(ETHER_TYPE_IPv4)
            val ins = inputStream ?: throw IllegalStateException("TUN closed")
            val readLength = ins.read(buffer.array(), buffer.position(), bridge.internalEthernetMTU)
            if (readLength < 0) throw IllegalStateException("TUN EOF")
            buffer.move(readLength)
            buffer.flip()
            if (buffer.get(ETHERNET_HEADER_SIZE) == IPv4_VERSION_AND_HEADER_LENGTH) break
        }
    }

    suspend fun writePacket(start: Int, size: Int, src: ByteArray) {
        mutex.withLock {
            outputStream?.write(src, start, size)
        }
    }

    fun close() {
        runCatching { fd?.close() }
        fd = null
        inputStream = null
        outputStream = null
    }
}
