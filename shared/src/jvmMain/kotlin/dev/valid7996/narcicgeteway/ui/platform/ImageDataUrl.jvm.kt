package dev.valid7996.narcicgeteway.ui.platform

import java.util.Base64

/** Extracts raw image bytes from a `data:image/...;base64,...` URI. */
fun decodeImageDataUrlBytes(dataUrl: String): ByteArray? = runCatching {
    val trimmed = dataUrl.trim()
    if (!trimmed.startsWith("data:image/", ignoreCase = true)) return null
    val comma = trimmed.indexOf(',')
    if (comma <= 0) return null
    val header = trimmed.substring(0, comma)
    if (!header.contains(";base64", ignoreCase = true)) return null
    val payload = trimmed.substring(comma + 1)
        .filterNot { it.isWhitespace() }
    if (payload.isEmpty()) return null
    Base64.getDecoder().decode(payload)
}.getOrNull()
