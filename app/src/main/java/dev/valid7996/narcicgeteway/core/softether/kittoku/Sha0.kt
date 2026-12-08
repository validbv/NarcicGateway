package dev.valid7996.narcicgeteway.core.softether.kittoku

import java.nio.ByteBuffer

/** Pure-Kotlin SHA-0 implementation required by SoftEther password authentication. */
internal fun hashSha0(input: ByteArray): ByteArray {
    val blockSize = (input.size + 9) / 64 + 1
    val padded = ByteBuffer.allocate(blockSize * 64)
    padded.put(input)
    padded.put(0b1000_0000.toByte())
    padded.position(padded.limit() - 8)
    padded.putLong((input.size * Byte.SIZE_BITS).toLong())
    padded.clear()

    val w = IntArray(80)
    var h0 = 0x67452301
    var h1 = 0x10325476.inv()
    var h2 = 0x67452301.inv()
    var h3 = 0x10325476
    var h4 = 0x3C2D1E0F.inv()

    repeat(blockSize) {
        for (i in 0..15) w[i] = padded.int
        for (i in 16..79) w[i] = w[i - 3] xor w[i - 8] xor w[i - 14] xor w[i - 16]

        var a = h0
        var b = h1
        var c = h2
        var d = h3
        var e = h4

        for (t in 0..79) {
            val f = when (t) {
                in 0..19 -> (b and c) or (b.inv() and d)
                in 20..39, in 60..79 -> b xor c xor d
                else -> (b and c) or (b and d) or (c and d)
            }
            val k = when (t) {
                in 0..19 -> 0x5A827999
                in 20..39 -> 0x6ED9EBA1
                in 40..59 -> 0x70E44323.inv()
                else -> 0x359D3E29.inv()
            }
            val temp = Integer.rotateLeft(a, 5) + f + e + w[t] + k
            e = d
            d = c
            c = Integer.rotateLeft(b, 30)
            b = a
            a = temp
        }

        h0 += a
        h1 += b
        h2 += c
        h3 += d
        h4 += e
    }

    padded.clear()
    padded.putInt(h0)
    padded.putInt(h1)
    padded.putInt(h2)
    padded.putInt(h3)
    padded.putInt(h4)
    padded.flip()
    return padded.array().sliceArray(0 until padded.limit())
}
