package dev.valid7996.narcicgeteway.ui.platform

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

actual fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? = runCatching {
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}.getOrNull()

actual fun decodeDataUrlImageBitmap(dataUrl: String): ImageBitmap? = runCatching {
    val bytes = decodeImageDataUrlBytes(dataUrl) ?: return null
    decodeImageBitmap(bytes)
}.getOrNull()
