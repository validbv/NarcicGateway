package dev.valid7996.narcicgeteway.ui.platform

import androidx.compose.ui.graphics.ImageBitmap

/** Decodes raw image bytes into an [ImageBitmap], optionally downsampling to cover [maxWidthPx] x [maxHeightPx]. */
expect fun decodeImageBitmap(bytes: ByteArray, maxWidthPx: Int = 0, maxHeightPx: Int = 0): ImageBitmap?

/** Decodes an inline `data:image/...;base64,...` URI into an [ImageBitmap], or null when unsupported. */
expect fun decodeDataUrlImageBitmap(dataUrl: String): ImageBitmap?
