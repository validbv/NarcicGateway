package dev.valid7996.narcicgeteway.ui.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image

actual fun decodeDataUrlImageBitmap(dataUrl: String): ImageBitmap? = runCatching {
    val bytes = decodeImageDataUrlBytes(dataUrl) ?: return null
    Image.makeFromEncoded(bytes).toComposeImageBitmap()
}.getOrNull()
