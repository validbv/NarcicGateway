package dev.valid7996.narcicgeteway.core.softether.kittoku

import java.nio.ByteBuffer
import kotlin.math.max

internal const val DHCP_HARDWARE_TYPE_ETHERNET: Byte = 1
internal const val DHCP_MAGIC_COOKIE = 0x63825363

internal const val DHCP_OPCODE_BOOT_REQUEST: Byte = 1
internal const val DHCP_OPCODE_BOOT_REPLY: Byte = 2

internal const val DHCP_OPTION_SUBNET_MASK: Byte = 1
internal const val DHCP_OPTION_ROUTER_ADDRESS: Byte = 3
internal const val DHCP_OPTION_DNS_SERVER_ADDRESS: Byte = 6
internal const val DHCP_OPTION_REQUESTED_ADDRESS: Byte = 50
internal const val DHCP_OPTION_LEASE_TIME: Byte = 51
internal const val DHCP_OPTION_MESSAGE_TYPE: Byte = 53
internal const val DHCP_OPTION_DHCP_SERVER_ADDRESS: Byte = 54
internal const val DHCP_OPTION_PARAMETER_LIST: Byte = 55
internal const val DHCP_OPTION_END: Byte = -1

internal val DHCP_BYTE_OPTIONS = arrayOf(DHCP_OPTION_MESSAGE_TYPE)
internal val DHCP_INT_OPTIONS = arrayOf(DHCP_OPTION_LEASE_TIME)
internal val DHCP_ADDRESS_OPTIONS = arrayOf(
    DHCP_OPTION_SUBNET_MASK,
    DHCP_OPTION_REQUESTED_ADDRESS,
    DHCP_OPTION_DHCP_SERVER_ADDRESS,
)
internal val DHCP_VARIABLE_OPTIONS = arrayOf(
    DHCP_OPTION_ROUTER_ADDRESS,
    DHCP_OPTION_DNS_SERVER_ADDRESS,
    DHCP_OPTION_PARAMETER_LIST,
)

internal const val DHCP_MESSAGE_TYPE_DISCOVER: Byte = 1
internal const val DHCP_MESSAGE_TYPE_OFFER: Byte = 2
internal const val DHCP_MESSAGE_TYPE_REQUEST: Byte = 3
internal const val DHCP_MESSAGE_TYPE_ACK: Byte = 5

internal class OptionPack : DataUnit {
    val byteOptions = mutableMapOf<Byte, Byte>()
    val intOptions = mutableMapOf<Byte, Int>()
    val addressOptions = mutableMapOf<Byte, ByteArray>()
    val variableOptions = mutableMapOf<Byte, ByteArray>()
    val unknownOptionTags = mutableListOf<Byte>()

    override val length: Int
        get() {
            var sum = 1
            byteOptions.values.forEach { _ -> sum += 2 + Byte.SIZE_BYTES }
            intOptions.values.forEach { _ -> sum += 2 + Int.SIZE_BYTES }
            addressOptions.values.forEach { _ -> sum += 2 + IPv4_ADDRESS_SIZE }
            variableOptions.values.forEach { sum += 2 + it.size }
            return sum
        }

    override fun write(buffer: ByteBuffer) {
        byteOptions.forEach { (key, value) ->
            assertAlways(key in DHCP_BYTE_OPTIONS)
            buffer.put(key)
            buffer.put(Byte.SIZE_BYTES.toByte())
            buffer.put(value)
        }
        intOptions.forEach { (key, value) ->
            assertAlways(key in DHCP_INT_OPTIONS)
            buffer.put(key)
            buffer.put(Int.SIZE_BYTES.toByte())
            buffer.putInt(value)
        }
        addressOptions.forEach { (key, value) ->
            assertAlways(value.size == IPv4_ADDRESS_SIZE)
            buffer.put(key)
            buffer.put(IPv4_ADDRESS_SIZE.toByte())
            buffer.put(value)
        }
        variableOptions.forEach { (key, value) ->
            buffer.put(key)
            buffer.put(value.size.toByte())
            buffer.put(value)
        }
        buffer.put(DHCP_OPTION_END)
    }

    override fun read(buffer: ByteBuffer) {
        unknownOptionTags.clear()
        while (true) {
            when (val tag = buffer.get()) {
                in DHCP_BYTE_OPTIONS -> {
                    assertAlways(buffer.get().toIntAsUByte() == Byte.SIZE_BYTES)
                    byteOptions[tag] = buffer.get()
                }
                in DHCP_INT_OPTIONS -> {
                    assertAlways(buffer.get().toIntAsUByte() == Int.SIZE_BYTES)
                    intOptions[tag] = buffer.int
                }
                in DHCP_ADDRESS_OPTIONS -> {
                    assertAlways(buffer.get().toIntAsUByte() == IPv4_ADDRESS_SIZE)
                    addressOptions[tag] = ByteArray(IPv4_ADDRESS_SIZE).also { buffer.get(it) }
                }
                in DHCP_VARIABLE_OPTIONS -> {
                    val len = buffer.get().toIntAsUByte()
                    variableOptions[tag] = ByteArray(len).also { buffer.get(it) }
                }
                DHCP_OPTION_END -> break
                else -> {
                    unknownOptionTags.add(tag)
                    buffer.move(buffer.get().toIntAsUByte())
                }
            }
        }
    }
}

internal class DhcpMessage : DataUnit {
    var opcode: Byte = 0
    var transactionId = 0
    val clientIpAddress = ByteArray(4)
    val yourIpAddress = ByteArray(4)
    val serverIpAddress = ByteArray(4)
    val clientMacAddress = ByteArray(6)
    var options = OptionPack()

    private val lengthBeforePadded: Int get() = 240 + options.length
    private val minimumLength = 300

    override val length: Int get() = max(lengthBeforePadded, minimumLength)

    override fun write(buffer: ByteBuffer) {
        buffer.put(opcode)
        buffer.put(DHCP_HARDWARE_TYPE_ETHERNET)
        buffer.put(ARP_MAC_ADDRESS_SIZE)
        buffer.put(0)
        buffer.putInt(transactionId)
        buffer.putShort(0)
        buffer.putShort(0)
        buffer.put(clientIpAddress)
        buffer.put(yourIpAddress)
        buffer.put(serverIpAddress)
        buffer.putInt(0)
        buffer.put(clientMacAddress)
        buffer.padZeroByte(10)
        buffer.padZeroByte(64)
        buffer.padZeroByte(128)
        buffer.putInt(DHCP_MAGIC_COOKIE)
        options.write(buffer)
        if (minimumLength > lengthBeforePadded) {
            buffer.padZeroByte(minimumLength - lengthBeforePadded)
        }
    }

    override fun read(buffer: ByteBuffer) {
        val startDhcp = buffer.position()
        opcode = buffer.get()
        assertAlways(buffer.get() == DHCP_HARDWARE_TYPE_ETHERNET)
        assertAlways(buffer.get() == ARP_MAC_ADDRESS_SIZE)
        buffer.move(Byte.SIZE_BYTES)
        transactionId = buffer.int
        buffer.move(Short.SIZE_BYTES)
        buffer.move(Short.SIZE_BYTES)
        buffer.get(clientIpAddress)
        buffer.get(yourIpAddress)
        buffer.get(serverIpAddress)
        buffer.move(Int.SIZE_BYTES)
        buffer.get(clientMacAddress)
        buffer.move(10)
        buffer.move(64)
        buffer.move(128)
        assertAlways(buffer.int == DHCP_MAGIC_COOKIE)
        options.read(buffer)

        val readLength = buffer.position() - startDhcp
        if (readLength < minimumLength) {
            buffer.move(minOf(minimumLength - readLength, buffer.remaining()))
        }
    }
}
