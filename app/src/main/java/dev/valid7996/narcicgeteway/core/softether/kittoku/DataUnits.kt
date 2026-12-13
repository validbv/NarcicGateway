package dev.valid7996.narcicgeteway.core.softether.kittoku

import java.net.Inet4Address
import java.nio.ByteBuffer
import java.security.SecureRandom
import kotlin.math.max

internal interface DataUnit {
    val length: Int
    fun write(buffer: ByteBuffer)
    fun read(buffer: ByteBuffer)
}

internal const val ETHER_TYPE_IPv4: Short = 0x0800
internal const val ETHER_TYPE_ARP: Short = 0x0806
internal const val ETHERNET_MAC_ADDRESS_SIZE = 6
internal val ETHERNET_UNKNOWN_ADDRESS = ByteArray(ETHERNET_MAC_ADDRESS_SIZE)
internal val ETHERNET_BROADCAST_ADDRESS = ByteArray(ETHERNET_MAC_ADDRESS_SIZE) { -1 }
internal const val ETHERNET_HEADER_SIZE = 2 * ETHERNET_MAC_ADDRESS_SIZE + Short.SIZE_BYTES
internal const val ETHERNET_MAX_MTU = 1500

internal const val ARP_HARDWARE_TYPE_ETHERNET: Short = 1
internal const val ARP_MAC_ADDRESS_SIZE: Byte = 6
internal const val ARP_IP_ADDRESS_SIZE: Byte = 4
internal const val ARP_OPCODE_REQUEST: Short = 1
internal const val ARP_OPCODE_REPLY: Short = 2

internal const val IPv4_HEADER_SIZE = 20
internal const val IPv4_VERSION_AND_HEADER_LENGTH: Byte = 0x45
internal const val IPv4_DEFAULT_TTL: Byte = Byte.MAX_VALUE
internal const val IPv4_CORRECT_CHECKSUM: Short = -1
internal const val IP_PROTOCOL_UDP: Byte = 0x11
internal const val IPv4_ADDRESS_SIZE = 4
internal val IPv4_UNKNOWN_ADDRESS = ByteArray(IPv4_ADDRESS_SIZE)
internal val IPv4_BROADCAST_ADDRESS = ByteArray(IPv4_ADDRESS_SIZE) { -1 }

internal const val UDP_HEADER_SIZE = 8
internal const val UDP_CORRECT_CHECKSUM: Short = -1
internal const val UDP_PORT_DHCP_SERVER: Short = 67
internal const val UDP_PORT_DHCP_CLIENT: Short = 68

internal const val KEEP_ALIVE_MAX_SIZE = 512
internal const val KEEP_ALIVE_FRAME_NUM = -1
internal val KEEP_ALIVE_NATT_PORT_TAG = "NATT_MY_PORT".toByteArray(Charsets.US_ASCII)
internal val KEEP_ALIVE_NATT_IP_TAG = "NATT_MY_IP".toByteArray(Charsets.US_ASCII)
internal val KEEP_ALIVE_NATT_INFO_SIZE =
    KEEP_ALIVE_NATT_PORT_TAG.size + Short.SIZE_BYTES + KEEP_ALIVE_NATT_IP_TAG.size + 16

internal class HttpMessage : DataUnit {
    var startLine = ""
    var fields = hashMapOf<String, String>()
    var body: ByteArray? = null

    override val length: Int
        get() {
            var sum = 2 + startLine.length + 2
            fields.forEach { (k, v) -> sum += k.length + v.length + 4 }
            sum += body?.size ?: 0
            return sum
        }

    override fun write(buffer: ByteBuffer) {
        val header = buildString {
            append(startLine).append("\r\n")
            fields.forEach { (k, v) -> append(k).append(": ").append(v).append("\r\n") }
            append("\r\n")
        }
        buffer.put(header.toByteArray(Charsets.UTF_8))
        body?.also { buffer.put(it) }
    }

    override fun read(buffer: ByteBuffer) {
        throw NotImplementedError("Delegated to IncomingManager")
    }
}

internal class ARPPacket : DataUnit {
    var opcode: Short = 0
    val senderMac = ByteArray(6)
    val senderIp = ByteArray(4)
    val targetMac = ByteArray(6)
    val targetIp = ByteArray(4)
    override val length = 28

    override fun write(buffer: ByteBuffer) {
        buffer.putShort(ARP_HARDWARE_TYPE_ETHERNET)
        buffer.putShort(ETHER_TYPE_IPv4)
        buffer.put(ARP_MAC_ADDRESS_SIZE)
        buffer.put(ARP_IP_ADDRESS_SIZE)
        buffer.putShort(opcode)
        buffer.put(senderMac)
        buffer.put(senderIp)
        buffer.put(targetMac)
        buffer.put(targetIp)
    }

    override fun read(buffer: ByteBuffer) {
        assertAlways(buffer.short == ARP_HARDWARE_TYPE_ETHERNET)
        assertAlways(buffer.short == ETHER_TYPE_IPv4)
        assertAlways(buffer.get() == ARP_MAC_ADDRESS_SIZE)
        assertAlways(buffer.get() == ARP_IP_ADDRESS_SIZE)
        opcode = buffer.short
        buffer.get(senderMac)
        buffer.get(senderIp)
        buffer.get(targetMac)
        buffer.get(targetIp)
    }
}

internal class UDPDatagram : DataUnit {
    var srcPort: Short = 0
    var dstPort: Short = 0
    var payloadDhcpMessage: DhcpMessage? = null
    var payloadUnknown: ByteArray? = null
    private var pseudoIPHeader: ByteArray? = null

    private val validPayloadLength: Int
        get() = when {
            payloadDhcpMessage != null -> payloadDhcpMessage!!.length
            payloadUnknown != null -> payloadUnknown!!.size
            else -> 0
        }

    override val length: Int get() = UDP_HEADER_SIZE + validPayloadLength

    override fun write(buffer: ByteBuffer) {
        val startUdp = buffer.position()
        buffer.putShort(srcPort)
        buffer.putShort(dstPort)
        buffer.putShort(length.toShort())
        val startChecksum = buffer.position()
        buffer.putShort(0)

        when {
            payloadDhcpMessage != null -> payloadDhcpMessage!!.write(buffer)
            payloadUnknown != null -> buffer.put(payloadUnknown!!)
        }

        val stopUdp = buffer.position()
        val checksum = pseudoIPHeader?.let { calcChecksum(it, startUdp, buffer) } ?: 0
        buffer.position(startChecksum)
        buffer.putShort(checksum)
        buffer.position(stopUdp)
    }

    override fun read(buffer: ByteBuffer) {
        val startUdp = buffer.position()
        srcPort = buffer.short
        dstPort = buffer.short
        val payloadLength = buffer.short - UDP_HEADER_SIZE
        assertAlways(payloadLength >= 0)
        val givenChecksum = buffer.short

        if (payloadLength > 0) {
            val startPayload = buffer.position()
            if (srcPort == UDP_PORT_DHCP_SERVER && dstPort == UDP_PORT_DHCP_CLIENT) {
                payloadDhcpMessage = DhcpMessage().also { it.read(buffer) }
            } else {
                payloadUnknown = ByteArray(payloadLength).also { buffer.get(it) }
            }
            val declaredEnd = startPayload + payloadLength
            if (declaredEnd <= buffer.limit()) buffer.position(declaredEnd)
        }

        pseudoIPHeader?.also {
            if (givenChecksum.toIntAsUShort() != 0) {
                assertAlways(calcChecksum(it, startUdp, buffer) == UDP_CORRECT_CHECKSUM)
            }
        }
    }

    private fun calcChecksum(ipHeader: ByteArray, startUdp: Int, buffer: ByteBuffer): Short {
        val wrapped = ByteBuffer.wrap(ipHeader)
        var sum = 0
        while (wrapped.hasRemaining()) {
            sum = sum.addOnesComplement(wrapped.short.toIntAsUShort())
        }
        val udpLength = length
        if (udpLength % 2 == 0) {
            for (i in startUdp until (startUdp + udpLength) step 2) {
                sum = sum.addOnesComplement(buffer.getShort(i).toIntAsUShort())
            }
        } else {
            val lastByteIndex = startUdp + udpLength - 1
            for (i in startUdp until lastByteIndex step 2) {
                sum = sum.addOnesComplement(buffer.getShort(i).toIntAsUShort())
            }
            sum = sum.addOnesComplement(buffer.get(lastByteIndex).toIntAsUByte().shl(Byte.SIZE_BITS))
        }
        val invSum = sum.inv()
        return if (invSum and 0x0000FFFF == 0) -1 else invSum.toShort()
    }
}

internal class IPv4Packet : DataUnit {
    var identification: Short = 0
    var protocol: Byte = 0
    val srcAddress = ByteArray(4)
    val dstAddress = ByteArray(4)
    var payloadUDPDatagram: UDPDatagram? = null
    var payloadUnknown: ByteArray? = null

    private val validPayloadLength: Int
        get() = when {
            payloadUDPDatagram != null -> payloadUDPDatagram!!.length
            payloadUnknown != null -> payloadUnknown!!.size
            else -> 0
        }

    override val length: Int get() = IPv4_HEADER_SIZE + validPayloadLength

    override fun write(buffer: ByteBuffer) {
        val startIp = buffer.position()
        buffer.put(IPv4_VERSION_AND_HEADER_LENGTH)
        buffer.put(0)
        buffer.putShort(length.toShort())
        buffer.putShort(identification)
        buffer.putShort(0)
        buffer.put(IPv4_DEFAULT_TTL)
        buffer.put(protocol)
        val startChecksum = buffer.position()
        buffer.putShort(0)
        buffer.put(srcAddress)
        buffer.put(dstAddress)
        val stopIp = buffer.position()

        buffer.position(startChecksum)
        buffer.putShort(calcChecksum(startIp, buffer))
        buffer.position(stopIp)

        when {
            payloadUDPDatagram != null -> payloadUDPDatagram!!.write(buffer)
            payloadUnknown != null -> buffer.put(payloadUnknown!!)
        }
    }

    override fun read(buffer: ByteBuffer) {
        val startIp = buffer.position()
        assertAlways(buffer.get() == IPv4_VERSION_AND_HEADER_LENGTH)
        buffer.move(Byte.SIZE_BYTES)
        val payloadLength = buffer.short - IPv4_HEADER_SIZE
        assertAlways(payloadLength >= 0)
        identification = buffer.short
        assertAlways(buffer.short.toInt() and 0b101_111111111 == 0)
        buffer.move(Byte.SIZE_BYTES)
        protocol = buffer.get()
        buffer.move(Short.SIZE_BYTES)
        buffer.get(srcAddress)
        buffer.get(dstAddress)
        assertAlways(calcChecksum(startIp, buffer) == IPv4_CORRECT_CHECKSUM)

        if (payloadLength > 0) {
            when (protocol) {
                IP_PROTOCOL_UDP -> payloadUDPDatagram = UDPDatagram().also { it.read(buffer) }
                else -> payloadUnknown = ByteArray(payloadLength).also { buffer.get(it) }
            }
        }
    }

    private fun calcChecksum(start: Int, buffer: ByteBuffer): Short {
        var sum = 0
        for (i in start until (start + IPv4_HEADER_SIZE) step 2) {
            sum = sum.addOnesComplement(buffer.getShort(i).toIntAsUShort())
        }
        val invSum = sum.inv()
        return if (invSum and 0x0000FFFF == 0) -1 else invSum.toShort()
    }
}

internal class EthernetFrame : DataUnit {
    val dstMac = ByteArray(ETHERNET_MAC_ADDRESS_SIZE)
    val srcMac = ByteArray(ETHERNET_MAC_ADDRESS_SIZE)
    var etherType: Short = 0
    var payloadARPPacket: ARPPacket? = null
    var payloadIPv4Packet: IPv4Packet? = null
    var payloadUnknown: ByteArray? = null

    private val validPayloadLength: Int
        get() = when {
            payloadARPPacket != null -> payloadARPPacket!!.length
            payloadIPv4Packet != null -> payloadIPv4Packet!!.length
            payloadUnknown != null -> payloadUnknown!!.size
            else -> 0
        }

    override val length: Int get() = ETHERNET_HEADER_SIZE + validPayloadLength

    override fun write(buffer: ByteBuffer) {
        buffer.put(dstMac)
        buffer.put(srcMac)
        buffer.putShort(etherType)
        when {
            payloadARPPacket != null -> payloadARPPacket!!.write(buffer)
            payloadIPv4Packet != null -> payloadIPv4Packet!!.write(buffer)
            payloadUnknown != null -> buffer.put(payloadUnknown!!)
        }
    }

    override fun read(buffer: ByteBuffer) {
        readWithGivenSize(buffer.int, buffer)
    }

    fun readWithGivenSize(frameSize: Int, buffer: ByteBuffer) {
        val frameStop = buffer.position() + frameSize
        val payloadLength = frameSize - ETHERNET_HEADER_SIZE
        assertAlways(payloadLength > 0)

        buffer.get(dstMac)
        buffer.get(srcMac)
        etherType = buffer.short

        if (payloadLength > 0) {
            when (etherType) {
                ETHER_TYPE_ARP -> {
                    val startArp = buffer.position()
                    val isEthernet = buffer.short == ARP_HARDWARE_TYPE_ETHERNET
                    val isIPv4 = buffer.short == ETHER_TYPE_IPv4
                    if (isEthernet && isIPv4) {
                        buffer.position(startArp)
                        payloadARPPacket = ARPPacket().also { it.read(buffer) }
                    } else {
                        buffer.position(startArp)
                        payloadUnknown = ByteArray(payloadLength).also { buffer.get(it) }
                    }
                }
                ETHER_TYPE_IPv4 -> payloadIPv4Packet = IPv4Packet().also { it.read(buffer) }
                else -> payloadUnknown = ByteArray(payloadLength).also { buffer.get(it) }
            }
        }
        buffer.position(frameStop)
    }
}

internal class KeepAlivePacket : DataUnit {
    var value: ByteArray? = null
    var nattAddress: Inet4Address? = null
    var nattPort = 0

    private val valueLength: Int get() = value?.size ?: 0
    override val length: Int get() = 2 * Int.SIZE_BYTES + valueLength

    fun preparePacket(random: SecureRandom) {
        val minSize = nattAddress?.let { KEEP_ALIVE_NATT_INFO_SIZE } ?: 0
        val randomSize = max(random.nextInt(KEEP_ALIVE_MAX_SIZE + 1), minSize)
        value = random.nextBytes(randomSize).also { array ->
            nattAddress?.also {
                val buffer = ByteBuffer.wrap(array)
                buffer.put(KEEP_ALIVE_NATT_PORT_TAG)
                buffer.putShort(nattPort.toShort())
                buffer.put(KEEP_ALIVE_NATT_IP_TAG)
                buffer.padZeroByte(10)
                buffer.putShort(-1)
                buffer.put(it.address)
            }
        }
    }

    fun extractNATTInfo() {
        nattPort = 0
        nattAddress = null
        value?.also {
            val buffer = ByteBuffer.wrap(it)
            val startPortTag = it.search(KEEP_ALIVE_NATT_PORT_TAG)
            if (startPortTag >= 0) {
                nattPort = buffer.getShort(startPortTag + KEEP_ALIVE_NATT_PORT_TAG.size).toIntAsUShort()
            }
            val startIPTag = it.search(KEEP_ALIVE_NATT_IP_TAG)
            if (startIPTag >= 0) {
                val address = ByteArray(IPv4_ADDRESS_SIZE)
                val startIP = startIPTag + KEEP_ALIVE_NATT_PORT_TAG.size + 12
                if (startIP + IPv4_ADDRESS_SIZE <= it.size) {
                    buffer.position(startIP)
                    buffer.get(address)
                    nattAddress = Inet4Address.getByAddress(address) as Inet4Address
                }
            }
        }
    }

    override fun read(buffer: ByteBuffer) {
        assertAlways(buffer.int == KEEP_ALIVE_FRAME_NUM)
        value = ByteArray(buffer.int).also { buffer.get(it) }
    }

    override fun write(buffer: ByteBuffer) {
        buffer.putInt(KEEP_ALIVE_FRAME_NUM)
        buffer.putInt(valueLength)
        value?.also { buffer.put(it) }
    }
}
