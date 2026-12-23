package dev.valid7996.narcicgeteway.ui.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

actual fun decodeImageBitmap(bytes: ByteArray, maxWidthPx: Int, maxHeightPx: Int): ImageBitmap? = runCatching {
    val image = Image.makeFromEncoded(bytes)
    if (maxWidthPx <= 0 && maxHeightPx <= 0) {
        return@runCatching image.toComposeImageBitmap()
    }
    val srcW = image.width
    val srcH = image.height
    if (srcW <= 0 || srcH <= 0) return@runCatching null
    val reqW = if (maxWidthPx > 0) maxWidthPx else srcW
    val reqH = if (maxHeightPx > 0) maxHeightPx else srcH
    if (srcW <= reqW && srcH <= reqH) {
        return@runCatching image.toComposeImageBitmap()
    }
    val scale = maxOf(
        reqW.toFloat() / srcW.toFloat(),
        reqH.toFloat() / srcH.toFloat(),
    ).coerceAtMost(1f)
    val dstW = (srcW * scale).toInt().coerceAtLeast(1)
    val dstH = (srcH * scale).toInt().coerceAtLeast(1)
    if (dstW >= srcW && dstH >= srcH) {
        return@runCatching image.toComposeImageBitmap()
    }
    Surface.makeRasterN32Premul(dstW, dstH).use { surface ->
        surface.canvas.drawImageRect(
            image,
            Rect.makeWH(srcW.toFloat(), srcH.toFloat()),
            Rect.makeWH(dstW.toFloat(), dstH.toFloat()),
        )
        image.close()
        surface.makeImageSnapshot().toComposeImageBitmap()
    }
}.getOrNull()

actual fun decodeDataUrlImageBitmap(dataUrl: String): ImageBitmap? = runCatching {
    val bytes = decodeImageDataUrlBytes(dataUrl) ?: return null
    decodeImageBitmap(bytes)
}.getOrNull()
