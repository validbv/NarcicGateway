package dev.valid7996.narcicgeteway.ui.platform

import androidx.compose.ui.graphics.ImageBitmap

/** Decodes raw image bytes into an [ImageBitmap], or null on invalid input. */
expect fun decodeImageBitmap(bytes: ByteArray): ImageBitmap?

/** Decodes an inline `data:image/...;base64,...` URI into an [ImageBitmap], or null when unsupported. */
expect fun decodeDataUrlImageBitmap(dataUrl: String): ImageBitmap?
