package dev.valid7996.narcicgeteway.core.softether.kittoku

import android.os.Build
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherWire
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.nio.ByteBuffer
import javax.crypto.spec.SecretKeySpec

private const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Windows NT 6.3; WOW64; rv:29.0) Gecko/20100101 Firefox/29.0"
private const val HTTP_KEEP_ALIVE = "timeout=15; max=19"
private const val HTTP_200_HEADER = "HTTP/1.1 200 OK"
private const val UDP_ACCELERATION_V2_KEY_SIZE = 128

internal const val SOFTETHER_NEGOTIATION_TIMEOUT: Long = 30_000
internal const val DHCP_RESEND_MESSAGE_TIMEOUT: Long = 3_000
internal const val DHCP_NEGOTIATION_TIMEOUT: Long = 30_000
internal const val ARP_NEGOTIATION_TIMEOUT: Long = 30_000

internal class SoftEtherClient(private val bridge: SoftEtherBridge) {
    val mailbox = Channel<HttpMessage>(Channel.BUFFERED)
    private var jobNegotiation: Job? = null
    private var receivedPack: SoftEtherWire.PropertyPack? = null

    fun launchJobNegotiation() {
        jobNegotiation = bridge.scope.launch(bridge.handler) {
            uploadWatermark()
            uploadProperties()
            bridge.httpRequestChannel.send(false)
            bridge.controlMailbox.send(ControlMessage(Where.SOFTETHER, ControlResult.PROCEEDED))
        }
    }

    private suspend fun uploadWatermark() {
        val randomSize = bridge.random.nextInt(2000)
        val bodySize = SoftEtherWire.WATERMARK.size + randomSize

        val request = HttpMessage().apply {
            startLine = "POST /vpnsvc/connect.cgi HTTP/1.1"
            fields["Host"] = bridge.serverHost
            fields["Content-Type"] = "image/jpeg"
            fields["Content-Length"] = bodySize.toString()
            fields["Connection"] = "Keep-Alive"
            fields["User-Agent"] = DEFAULT_USER_AGENT
            body = ByteBuffer.allocate(bodySize).also {
                it.put(SoftEtherWire.WATERMARK)
                it.put(bridge.random.nextBytes(randomSize))
            }.array()
        }

        bridge.tcpTerminal!!.sendHttpMessage(request)
        bridge.httpRequestChannel.send(true)
        val response = mailbox.receive()

        val pack = SoftEtherWire.PropertyPack().also { it.read(ByteBuffer.wrap(response.body!!)) }
        receivedPack = pack

        assertAlways(response.startLine.startsWith(HTTP_200_HEADER))
        assertAlways(pack.intProperties[SoftEtherWire.SEP_ERROR] == null)
        assertAlways(pack.bytesProperties[SoftEtherWire.SEP_RANDOM] != null)
    }

    private fun calcSecurePassword(): ByteArray {
        val password = bridge.clientPassword.toByteArray(Charsets.US_ASCII)
        val uppercaseUsername = bridge.clientUsername.uppercase().toByteArray(Charsets.US_ASCII)
        val hashed = hashSha0(password + uppercaseUsername)
        return hashSha0(hashed + receivedPack!!.bytesProperties[SoftEtherWire.SEP_RANDOM]!!)
    }

    private fun preparePropertyPack(): ByteArray {
        val pack = SoftEtherWire.PropertyPack()
        val appName = "Narcic Getway"

        pack.intProperties[SoftEtherWire.SEP_BUILD] = SoftEtherWire.COMPATIBLE_BUILD
        pack.intProperties[SoftEtherWire.SEP_VERSION] = SoftEtherWire.COMPATIBLE_VERSION
        pack.bytesProperties[SoftEtherWire.SEP_UNIQUE_ID_CAMEL] = bridge.random.nextBytes(16)
        pack.bytesProperties[SoftEtherWire.SEP_UNIQUE_ID_SNAKE] = bridge.random.nextBytes(20)
        pack.intProperties[SoftEtherWire.SEP_CLIENT_BUILD] = SoftEtherWire.COMPATIBLE_BUILD
        pack.intProperties[SoftEtherWire.SEP_CLIENT_ID] = 0
        pack.asciiProperties[SoftEtherWire.SEP_CLIENT_STR] = appName
        pack.intProperties[SoftEtherWire.SEP_CLIENT_VER] = SoftEtherWire.COMPATIBLE_VERSION
        pack.asciiProperties[SoftEtherWire.SEP_CLIENT_HOSTNAME] = bridge.socket.localAddress.hostAddress ?: "localhost"
        pack.addressProperties[SoftEtherWire.SEP_CLIENT_IP_ADDRESS] = ipv4BytesOf(bridge.socket.localAddress)
        pack.asciiProperties[SoftEtherWire.SEP_CLIENT_OS_NAME] = "Android"
        pack.asciiProperties[SoftEtherWire.SEP_CLIENT_OS_VER] = Build.VERSION.RELEASE ?: "14"
        pack.intProperties[SoftEtherWire.SEP_CLIENT_PORT] = bridge.socket.localPort
        pack.intProperties[SoftEtherWire.SEP_CLIENT_PRODUCT_BUILD] = SoftEtherWire.COMPATIBLE_BUILD
        pack.asciiProperties[SoftEtherWire.SEP_CLIENT_PRODUCT_NAME] = appName
        pack.intProperties[SoftEtherWire.SEP_CLIENT_PRODUCT_VER] = SoftEtherWire.COMPATIBLE_VERSION
        pack.asciiProperties[SoftEtherWire.SEP_HELLO] = appName

        pack.intProperties[SoftEtherWire.SEP_PROXY_PORT] = 0
        pack.addressProperties[SoftEtherWire.SEP_PROXY_IP_ADDRESS] = ByteArray(IPv4_ADDRESS_SIZE)

        pack.asciiProperties[SoftEtherWire.SEP_SERVER_HOSTNAME] = bridge.serverHost
        pack.addressProperties[SoftEtherWire.SEP_SERVER_IP_ADDRESS] = ipv4BytesOf(bridge.socket.inetAddress)
        pack.intProperties[SoftEtherWire.SEP_SERVER_PORT2] = bridge.socket.port
        pack.intProperties[SoftEtherWire.SEP_SERVER_PRODUCT_BUILD] =
            receivedPack!!.intProperties[SoftEtherWire.SEP_BUILD] ?: 0
        pack.asciiProperties[SoftEtherWire.SEP_SERVER_PRODUCT_NAME] =
            receivedPack!!.asciiProperties[SoftEtherWire.SEP_HELLO] ?: ""
        pack.intProperties[SoftEtherWire.SEP_SERVER_PRODUCT_VER] =
            receivedPack!!.intProperties[SoftEtherWire.SEP_VERSION] ?: 0

        pack.asciiProperties[SoftEtherWire.SEP_METHOD] = "login"
        pack.intProperties[SoftEtherWire.SEP_AUTH_TYPE] = 1
        pack.asciiProperties[SoftEtherWire.SEP_USERNAME] = bridge.clientUsername
        pack.intProperties[SoftEtherWire.SEP_PROTOCOL] = 0
        pack.asciiProperties[SoftEtherWire.SEP_HUB_NAME] = bridge.serverHubName
        pack.booleanProperties[SoftEtherWire.SEP_USE_ENCRYPT] = true
        pack.booleanProperties[SoftEtherWire.SEP_USE_COMPRESS] = false
        pack.intProperties[SoftEtherWire.SEP_MAX_CONNECTION] = 1
        pack.intProperties[SoftEtherWire.SEP_HALF_CONNECTION] = 0
        pack.bytesProperties[SoftEtherWire.SEP_SECURE_PASSWORD] = calcSecurePassword()
        pack.bytesProperties[SoftEtherWire.SEP_PEN_CORE] = bridge.random.nextBytes(bridge.random.nextInt(1000))

        bridge.udpAccelerationConfig?.also { cfg ->
            pack.booleanProperties[SoftEtherWire.SEP_USE_UDP_ACCELERATION] = true
            pack.intProperties[SoftEtherWire.SEP_UDP_VERSION] = 2
            pack.intProperties[SoftEtherWire.SEP_UDP_MAX_VERSION] = 2
            pack.addressProperties[SoftEtherWire.SEP_UDP_CLIENT_IP] = cfg.clientReportedAddress.address.copyOf()
            pack.intProperties[SoftEtherWire.SEP_UDP_CLIENT_PORT] = cfg.clientReportedPort
            pack.booleanProperties[SoftEtherWire.SEP_UDP_SUPPORT_FAST_DISCONNECT_DETECT] = true
            pack.bytesProperties[SoftEtherWire.SEP_UDP_CLIENT_KEY_V2] =
                bridge.random.nextBytes(UDP_ACCELERATION_V2_KEY_SIZE).also { rawKey ->
                    cfg.clientKey = SecretKeySpec(rawKey.copyOf(CHACHA20_POLY1305_KEY_SIZE), UDP_CIPHER_ALGORITHM)
                }
        }

        val buffer = ByteBuffer.allocate(pack.length)
        pack.write(buffer)
        return buffer.array()
    }

    private suspend fun uploadProperties() {
        val packBytes = preparePropertyPack()
        val request = HttpMessage().apply {
            startLine = "POST /vpnsvc/vpn.cgi HTTP/1.1"
            body = packBytes
            fields["Host"] = bridge.serverHost
            fields["Content-Type"] = "application/octet-stream"
            fields["Content-Length"] = packBytes.size.toString()
            fields["Connection"] = "Keep-Alive"
            fields["Keep-Alive"] = HTTP_KEEP_ALIVE
            fields["User-Agent"] = DEFAULT_USER_AGENT
        }

        bridge.tcpTerminal!!.sendHttpMessage(request)
        bridge.httpRequestChannel.send(true)
        val response = mailbox.receive()

        val pack = SoftEtherWire.PropertyPack().also { it.read(ByteBuffer.wrap(response.body!!)) }
        assertAlways(response.startLine.startsWith(HTTP_200_HEADER))
        assertAlways(pack.intProperties[SoftEtherWire.SEP_ERROR] == null)

        bridge.udpAccelerationConfig?.also { cfg ->
            val udpVersion = pack.intProperties[SoftEtherWire.SEP_UDP_VERSION]
            val udpEnc = pack.booleanProperties[SoftEtherWire.SEP_UDP_USE_ENCRYPTION] == true
            val fastDetect = pack.booleanProperties[SoftEtherWire.SEP_UDP_ENABLE_FAST_DISCONNECT_DETECT] == true
            val cCookie = pack.intProperties[SoftEtherWire.SEP_UDP_CLIENT_COOKIE]
            val sAddrBytes = pack.addressProperties[SoftEtherWire.SEP_UDP_SERVER_IP]
            val sPort = pack.intProperties[SoftEtherWire.SEP_UDP_SERVER_PORT]
            val sCookie = pack.intProperties[SoftEtherWire.SEP_UDP_SERVER_COOKIE]
            val sKeyBytes = pack.bytesProperties[SoftEtherWire.SEP_UDP_SERVER_KEY_V2]

            if (udpVersion == 2 && udpEnc && fastDetect &&
                cCookie != null && sAddrBytes != null && sPort != null && sCookie != null &&
                sKeyBytes != null && sKeyBytes.size >= CHACHA20_POLY1305_KEY_SIZE
            ) {
                cfg.clientCookie = cCookie
                cfg.serverReportedAddress = Inet4Address.getByAddress(sAddrBytes) as Inet4Address
                cfg.serverReportedPort = sPort
                cfg.serverCookie = sCookie
                cfg.serverKey = SecretKeySpec(sKeyBytes.copyOf(CHACHA20_POLY1305_KEY_SIZE), UDP_CIPHER_ALGORITHM)
            } else {
                dev.valid7996.narcicgeteway.core.LogBus.append(
                    "I/SoftEther server declined UDP acceleration v2 (ver=$udpVersion, enc=$udpEnc); using TCP",
                )
                bridge.reportUdpStatus(UDPStatus.CLOSED)
                bridge.udpAccelerationConfig = null
                runCatching { bridge.udpTerminal?.close() }
                bridge.udpTerminal = null
            }
        }
    }

    private fun ipv4BytesOf(addr: java.net.InetAddress?): ByteArray {
        val raw = addr?.address ?: return ByteArray(IPv4_ADDRESS_SIZE)
        if (raw.size == IPv4_ADDRESS_SIZE) return raw.copyOf()
        // IPv4-mapped IPv6 address (::ffff:a.b.c.d)
        if (raw.size == 16 && (0..9).all { raw[it] == 0.toByte() } && raw[10] == 0xFF.toByte() && raw[11] == 0xFF.toByte()) {
            return raw.copyOfRange(12, 16)
        }
        return ByteArray(IPv4_ADDRESS_SIZE)
    }

    fun cancel() {
        jobNegotiation?.cancel()
        mailbox.close()
    }
}

internal class DhcpClient(private val bridge: SoftEtherBridge) {
    val mailbox = Channel<EthernetFrame>(Channel.BUFFERED)
    private var jobNegotiation: Job? = null

    fun launchJobNegotiation() {
        jobNegotiation = bridge.scope.launch(bridge.handler) {
            while (isActive) {
                val offer = startDiscoverOfferSequence(DHCP_RESEND_MESSAGE_TIMEOUT) ?: continue
                val ack = startRequestAckSequence(offer, DHCP_RESEND_MESSAGE_TIMEOUT) ?: continue
                if (!registerDhcpInformation(ack)) {
                    bridge.controlMailbox.send(ControlMessage(Where.DHCP, ControlResult.INVALID_CONFIGURATION))
                    return@launch
                }
                break
            }
            bridge.controlMailbox.send(ControlMessage(Where.DHCP, ControlResult.PROCEEDED))
        }
    }

    private fun basicParameterList(): ByteArray = byteArrayOf(
        DHCP_OPTION_SUBNET_MASK,
        DHCP_OPTION_ROUTER_ADDRESS,
        DHCP_OPTION_DNS_SERVER_ADDRESS,
    )

    private fun extractMessageToMe(frame: EthernetFrame): DhcpMessage? {
        if (!(frame.dstMac.isSame(ETHERNET_BROADCAST_ADDRESS) || frame.dstMac.isSame(bridge.clientMacAddress))) {
            return null
        }
        val datagram = frame.payloadIPv4Packet?.payloadUDPDatagram ?: return null
        if (datagram.dstPort != UDP_PORT_DHCP_CLIENT || datagram.srcPort != UDP_PORT_DHCP_SERVER) return null
        val msg = datagram.payloadDhcpMessage ?: return null
        if (!msg.clientMacAddress.isSame(bridge.clientMacAddress)) return null
        return msg
    }

    private suspend fun sendAsBroadcast(message: DhcpMessage) {
        val datagram = UDPDatagram().apply {
            dstPort = UDP_PORT_DHCP_SERVER
            srcPort = UDP_PORT_DHCP_CLIENT
            payloadDhcpMessage = message
        }
        val packet = IPv4Packet().apply {
            protocol = IP_PROTOCOL_UDP
            identification = bridge.random.nextInt().toShort()
            dstAddress.read(IPv4_BROADCAST_ADDRESS)
            srcAddress.read(IPv4_UNKNOWN_ADDRESS)
            payloadUDPDatagram = datagram
        }
        val frame = EthernetFrame().apply {
            etherType = ETHER_TYPE_IPv4
            dstMac.read(ETHERNET_BROADCAST_ADDRESS)
            srcMac.read(bridge.clientMacAddress)
            payloadIPv4Packet = packet
        }
        bridge.tcpTerminal!!.sendFrame(frame)
    }

    private suspend fun expectOfferMessage(transactionId: Int): DhcpMessage? {
        while (true) {
            val reply = extractMessageToMe(mailbox.receive()) ?: continue
            if (reply.transactionId != transactionId) continue
            return if (reply.options.byteOptions[DHCP_OPTION_MESSAGE_TYPE] == DHCP_MESSAGE_TYPE_OFFER) reply else null
        }
    }

    private suspend fun expectAckMessage(transactionId: Int): DhcpMessage? {
        while (true) {
            val reply = extractMessageToMe(mailbox.receive()) ?: continue
            if (reply.transactionId != transactionId) continue
            return if (reply.options.byteOptions[DHCP_OPTION_MESSAGE_TYPE] == DHCP_MESSAGE_TYPE_ACK) reply else null
        }
    }

    private suspend fun startDiscoverOfferSequence(timeout: Long): DhcpMessage? = withTimeoutOrNull(timeout) {
        val txId = bridge.random.nextInt()
        val msg = DhcpMessage().apply {
            opcode = DHCP_OPCODE_BOOT_REQUEST
            transactionId = txId
            clientMacAddress.read(bridge.clientMacAddress)
            options = OptionPack().apply {
                byteOptions[DHCP_OPTION_MESSAGE_TYPE] = DHCP_MESSAGE_TYPE_DISCOVER
                variableOptions[DHCP_OPTION_PARAMETER_LIST] = basicParameterList()
            }
        }
        sendAsBroadcast(msg)
        expectOfferMessage(txId)
    }

    private suspend fun startRequestAckSequence(offer: DhcpMessage, timeout: Long): DhcpMessage? = withTimeoutOrNull(timeout) {
        val msg = DhcpMessage().apply {
            opcode = DHCP_OPCODE_BOOT_REQUEST
            transactionId = offer.transactionId
            clientMacAddress.read(bridge.clientMacAddress)
            options = OptionPack().apply {
                byteOptions[DHCP_OPTION_MESSAGE_TYPE] = DHCP_MESSAGE_TYPE_REQUEST
                addressOptions[DHCP_OPTION_REQUESTED_ADDRESS] = offer.yourIpAddress.copyOf()
                addressOptions[DHCP_OPTION_DHCP_SERVER_ADDRESS] =
                    offer.options.addressOptions[DHCP_OPTION_DHCP_SERVER_ADDRESS]!!.copyOf()
                variableOptions[DHCP_OPTION_PARAMETER_LIST] = basicParameterList()
            }
        }
        sendAsBroadcast(msg)
        expectAckMessage(offer.transactionId)
    }

    private fun registerDhcpInformation(ack: DhcpMessage): Boolean {
        if (ack.yourIpAddress.isSame(IPv4_UNKNOWN_ADDRESS)) return false
        bridge.assignedIpAddress.read(ack.yourIpAddress)

        val mask = ack.options.addressOptions[DHCP_OPTION_SUBNET_MASK] ?: return false
        if (mask.isSame(IPv4_UNKNOWN_ADDRESS)) return false
        bridge.subnetMask.read(mask)

        val routers = ack.options.variableOptions[DHCP_OPTION_ROUTER_ADDRESS] ?: return false
        val gw = routers.sliceArray(0 until IPv4_ADDRESS_SIZE)
        if (gw.isSame(IPv4_UNKNOWN_ADDRESS)) return false
        bridge.defaultGatewayIpAddress.read(gw)

        val dhcpServer = ack.options.addressOptions[DHCP_OPTION_DHCP_SERVER_ADDRESS] ?: return false
        if (dhcpServer.isSame(IPv4_UNKNOWN_ADDRESS)) return false
        bridge.dhcpServerIpAddress.read(dhcpServer)

        ack.options.variableOptions[DHCP_OPTION_DNS_SERVER_ADDRESS]?.also { dns ->
            if (dns.size >= IPv4_ADDRESS_SIZE) {
                val first = dns.sliceArray(0 until IPv4_ADDRESS_SIZE)
                if (!first.isSame(IPv4_UNKNOWN_ADDRESS)) bridge.dnsServerIpAddress = first
            }
        }
        ack.options.intOptions[DHCP_OPTION_LEASE_TIME]?.also { lease ->
            if (lease > 0) bridge.leaseTime = lease.toLong() * 1_000L
        }
        return true
    }

    fun cancel() {
        jobNegotiation?.cancel()
        mailbox.close()
    }
}

internal class ARPClient(private val bridge: SoftEtherBridge) {
    val mailbox = Channel<EthernetFrame>(Channel.BUFFERED)
    private var jobNegotiation: Job? = null
    private var jobControl: Job? = null

    fun launchJobNegotiation() {
        jobNegotiation = bridge.scope.launch(bridge.handler) {
            while (isActive) {
                val reply = startResolveDefaultGatewaySequence(DHCP_RESEND_MESSAGE_TIMEOUT) ?: continue
                if (!registerArpInformation(reply)) {
                    bridge.controlMailbox.send(ControlMessage(Where.ARP, ControlResult.INVALID_CONFIGURATION))
                    return@launch
                }
                break
            }
            bridge.controlMailbox.send(ControlMessage(Where.ARP, ControlResult.PROCEEDED))
        }
    }

    fun launchJobControl() {
        jobControl = bridge.scope.launch(bridge.handler) {
            while (isActive) {
                val frame = mailbox.receive()
                val arp = frame.payloadARPPacket
                if (arp != null && arp.targetIp.isSame(bridge.assignedIpAddress) && arp.opcode == ARP_OPCODE_REQUEST) {
                    val replyPacket = ARPPacket().apply {
                        opcode = ARP_OPCODE_REPLY
                        senderIp.read(bridge.assignedIpAddress)
                        senderMac.read(bridge.clientMacAddress)
                        targetIp.read(arp.senderIp)
                        targetMac.read(arp.senderMac)
                    }
                    val replyFrame = EthernetFrame().apply {
                        etherType = ETHER_TYPE_ARP
                        dstMac.read(frame.srcMac)
                        srcMac.read(bridge.clientMacAddress)
                        payloadARPPacket = replyPacket
                    }
                    bridge.tcpTerminal!!.sendFrame(replyFrame)
                }
            }
        }
    }

    private suspend fun sendAsBroadcast(packet: ARPPacket) {
        val frame = EthernetFrame().apply {
            etherType = ETHER_TYPE_ARP
            dstMac.read(ETHERNET_BROADCAST_ADDRESS)
            srcMac.read(bridge.clientMacAddress)
            payloadARPPacket = packet
        }
        bridge.tcpTerminal!!.sendFrame(frame)
    }

    private suspend fun expectReplyPacket(): ARPPacket? {
        while (true) {
            val frame = mailbox.receive()
            if (!(frame.dstMac.isSame(ETHERNET_BROADCAST_ADDRESS) || frame.dstMac.isSame(bridge.clientMacAddress))) continue
            val arp = frame.payloadARPPacket ?: continue
            return if (arp.opcode == ARP_OPCODE_REPLY) arp else null
        }
    }

    private suspend fun startResolveDefaultGatewaySequence(timeout: Long): ARPPacket? = withTimeoutOrNull(timeout) {
        val packet = ARPPacket().apply {
            opcode = ARP_OPCODE_REQUEST
            senderIp.read(bridge.assignedIpAddress)
            senderMac.read(bridge.clientMacAddress)
            targetIp.read(bridge.defaultGatewayIpAddress)
        }
        sendAsBroadcast(packet)
        expectReplyPacket()
    }

    private fun registerArpInformation(reply: ARPPacket): Boolean {
        if (!reply.targetIp.isSame(bridge.assignedIpAddress)) return false
        if (!reply.targetMac.isSame(bridge.clientMacAddress)) return false
        if (!reply.senderIp.isSame(bridge.defaultGatewayIpAddress)) return false
        if (reply.senderMac.isSame(ETHERNET_UNKNOWN_ADDRESS)) return false
        if (reply.senderMac.isSame(ETHERNET_BROADCAST_ADDRESS)) return false
        bridge.defaultGatewayMacAddress.read(reply.senderMac)
        return true
    }

    fun cancel() {
        jobNegotiation?.cancel()
        jobControl?.cancel()
        mailbox.close()
    }
}
