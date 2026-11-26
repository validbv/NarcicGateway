package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.ui.platform.decodeDataUrlImageBitmap
import dev.valid7996.narcicgeteway.ui.platform.decodeImageDataUrlBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NarcissusCaptchaDataUrlTest {
    // Valid 1x1 transparent PNG
    private val samplePngB64 =
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII="

    @Test
    fun `decodes standard png data url including whitespace`() {
        val dataUrl = "data:image/png;base64,\n${samplePngB64.chunked(24).joinToString("\n")}  "
        val bytes = decodeImageDataUrlBytes(dataUrl)
        assertNotNull(bytes)
        assertTrue(bytes!!.isNotEmpty())

        val bitmap = decodeDataUrlImageBitmap(dataUrl)
        assertNotNull(bitmap)
        assertEquals(1, bitmap!!.width)
        assertEquals(1, bitmap.height)
    }

    @Test
    fun `rejects empty non-data-image or broken base64`() {
        assertNull(decodeImageDataUrlBytes(""))
        assertNull(decodeImageDataUrlBytes("https://example.com/captcha.png"))
        assertNull(decodeImageDataUrlBytes("data:text/plain;base64,SGVsbG8="))
        assertNull(decodeImageDataUrlBytes("data:image/png;base64,%%%"))
        assertNull(decodeDataUrlImageBitmap("data:image/png;base64,SGVsbG8="))
    }
}
