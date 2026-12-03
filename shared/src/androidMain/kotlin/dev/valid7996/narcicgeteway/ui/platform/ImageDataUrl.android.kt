package dev.valid7996.narcicgeteway.ui.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

actual fun decodeImageBitmap(bytes: ByteArray, maxWidthPx: Int, maxHeightPx: Int): ImageBitmap? = runCatching {
    if (maxWidthPx <= 0 && maxHeightPx <= 0) {
        return@runCatching BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val srcW = bounds.outWidth
    val srcH = bounds.outHeight
    if (srcW <= 0 || srcH <= 0) return@runCatching null

    val reqW = if (maxWidthPx > 0) maxWidthPx else srcW
    val reqH = if (maxHeightPx > 0) maxHeightPx else srcH

    var sample = 1
    while ((srcW / (sample * 2)) >= reqW && (srcH / (sample * 2)) >= reqH) {
        sample *= 2
    }
    val decoded = BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample },
    ) ?: return@runCatching null

    if (decoded.width <= reqW && decoded.height <= reqH) {
        return@runCatching decoded.asImageBitmap()
    }
    val scale = maxOf(
        reqW.toFloat() / decoded.width.toFloat(),
        reqH.toFloat() / decoded.height.toFloat(),
    ).coerceAtMost(1f)
    val dstW = (decoded.width * scale).toInt().coerceAtLeast(1)
    val dstH = (decoded.height * scale).toInt().coerceAtLeast(1)
    if (dstW >= decoded.width && dstH >= decoded.height) {
        return@runCatching decoded.asImageBitmap()
    }
    val scaled = Bitmap.createScaledBitmap(decoded, dstW, dstH, true)
    if (scaled !== decoded) decoded.recycle()
    scaled.asImageBitmap()
}.getOrNull()

actual fun decodeDataUrlImageBitmap(dataUrl: String): ImageBitmap? = runCatching {
    val bytes = decodeImageDataUrlBytes(dataUrl) ?: return null
    decodeImageBitmap(bytes)
}.getOrNull()
