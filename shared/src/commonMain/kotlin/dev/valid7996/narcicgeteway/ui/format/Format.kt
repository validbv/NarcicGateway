package dev.valid7996.narcicgeteway.ui.format


/** ASCII digits always, any language: manual decimal formatting, no locale. */
private fun asciiDecimal(value: Double, decimals: Int): String {
    val factor = when (decimals) { 1 -> 10.0; 2 -> 100.0; else -> 1.0 }
    val rounded = kotlin.math.round(value * factor).toLong()
    val whole = rounded / factor.toLong()
    val frac = (rounded % factor.toLong()).toString().padStart(decimals, '0')
    return "$whole.$frac"
}
private fun asciiPad(value: Int, width: Int): String = value.toString().padStart(width, '0')

fun formatRate(bytesPerSecond: Long): Pair<String, String> = when {
    bytesPerSecond <= 0 -> "0" to "B/s"
    bytesPerSecond < 1_024 -> bytesPerSecond.toString() to "B/s"
    bytesPerSecond < 1_048_576 -> {
        val kb = bytesPerSecond / 1024.0
        (if (kb < 10) asciiDecimal(kb, 1) else kb.toInt().toString()) to "KB/s"
    }
    bytesPerSecond < 1_073_741_824 -> asciiDecimal(bytesPerSecond / 1_048_576.0, 1) to "MB/s"
    else -> asciiDecimal(bytesPerSecond / 1_073_741_824.0, 2) to "GB/s"
}

fun formatBytes(bytes: Long): String = when {
    bytes <= 0 -> "0 B"
    bytes < 1_024 -> "$bytes B"
    bytes < 1_048_576 -> "${asciiDecimal(bytes / 1024.0, 1)} KB"
    bytes < 1_073_741_824 -> "${asciiDecimal(bytes / 1_048_576.0, 1)} MB"
    else -> "${asciiDecimal(bytes / 1_073_741_824.0, 2)} GB"
}

fun formatElapsed(totalSeconds: Int): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "$h:${asciiPad(m,2)}:${asciiPad(s,2)}" else "${asciiPad(m,2)}:${asciiPad(s,2)}"
}

fun formatSessionHms(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val h = safe / 3600
    val m = (safe % 3600) / 60
    val s = safe % 60
    return "${asciiPad(h,2)}:${asciiPad(m,2)}:${asciiPad(s,2)}"
}

private const val LRI = '⁦'
private const val PDI = '⁩'

fun ltrIsolate(text: String): String = if (text.isEmpty()) text else "$LRI$text$PDI"
