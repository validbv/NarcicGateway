package dev.valid7996.narcicgeteway.core.softether.kittoku

import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.security.SecureRandom
import java.util.Locale

internal fun assertAlways(value: Boolean) {
    if (!value) throw AssertionError("SoftEther protocol assertion failed")
}

internal fun Byte.toIntAsUByte(): Int = this.toInt() and 0x000000FF

internal fun Short.toIntAsUShort(): Int = this.toInt() and 0x0000FFFF

internal fun Int.addOnesComplement(addend: Int): Int {
    var sum = this + addend
    if (sum and 0x00010000 != 0) sum += 1
    return sum and 0x0000FFFF
}

internal fun Int.reversedBytes(): Int = Integer.reverseBytes(this)

internal fun SecureRandom.nextBytes(size: Int): ByteArray = ByteArray(size).also { nextBytes(it) }

internal fun ByteArray.isSame(other: ByteArray): Boolean = this.contentEquals(other)

internal fun ByteArray.match(pattern: ByteArray, offset: Int = 0): Boolean {
    if (offset < 0 || pattern.size > this.size - offset) return false
    for (i in pattern.indices) {
        if (this[i + offset] != pattern[i]) return false
    }
    return true
}

internal fun ByteArray.search(pattern: ByteArray): Int {
    val diff = this.size - pattern.size
    if (diff < 0) return -1
    outer@ for (i in 0..diff) {
        for (j in pattern.indices) {
            if (this[i + j] != pattern[j]) continue@outer
        }
        return i
    }
    return -1
}

internal fun ByteArray.read(other: ByteArray) {
    val wrapped = ByteBuffer.wrap(other)
    wrapped.get(this)
}

internal fun ByteArray.toInetAddress(): InetAddress = InetAddress.getByAddress(this)

internal fun ByteArray.toStringOrNull(charset: Charset): String? =
    try {
        toString(charset)
    } catch (_: Exception) {
        null
    }

internal fun ByteArray.toHexString(): String = buildString(size * 2) {
    for (b in this@toHexString) {
        append(String.format(Locale.ROOT, "%02X", b.toInt() and 0xFF))
    }
}

internal fun ByteBuffer.move(diff: Int) {
    position(position() + diff)
}

internal fun ByteBuffer.padZeroByte(size: Int) {
    repeat(size) { put(0) }
}

internal fun ByteBuffer.probeByte(diff: Int): Byte = get(position() + diff)

internal fun ByteBuffer.probeInt(diff: Int): Int = getInt(position() + diff)

internal fun ByteBuffer.probeShort(diff: Int): Short = getShort(position() + diff)

internal fun ByteBuffer.indexOf(target: ByteArray): Int? {
    if (target.size > remaining()) return null
    val end = limit() - target.size
    outer@ for (start in position()..end) {
        for (i in target.indices) {
            if (get(start + i) != target[i]) continue@outer
        }
        return start
    }
    return null
}

internal fun ByteBuffer.capacityAfterPayload(): Int = capacity() - limit()
