package dev.valid7996.narcicgeteway.ui.platform

import android.graphics.Bitmap
import dev.valid7996.narcicgeteway.NrgSecureApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NrgSecureApp::class)
class ImageBitmapDownsampleTest {
    private fun encodePng(width: Int, height: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(0xFF1F2A44.toInt())
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            bmp.recycle()
            out.toByteArray()
        }
    }

    @Test
    fun `oversized hero background is downsampled to requested display bounds`() {
        val oversized = encodePng(2400, 1600)

        val heroDecoded = decodeImageBitmap(oversized, maxWidthPx = 400, maxHeightPx = 300)
        assertNotNull(heroDecoded)
        assertTrue(
            "Expected cover-fit downsampled bitmap near 450x300, got ${heroDecoded!!.width}x${heroDecoded.height}",
            heroDecoded.width <= 450 && heroDecoded.height <= 300,
        )
        assertTrue(
            "Expected substantial pixel reduction vs original 2400x1600",
            heroDecoded.width * heroDecoded.height < 2400 * 1600 / 16,
        )

        val thumbDecoded = decodeImageBitmap(oversized, maxWidthPx = 132, maxHeightPx = 132)
        assertNotNull(thumbDecoded)
        assertTrue(
            "Expected thumbnail <= 198x132, got ${thumbDecoded!!.width}x${thumbDecoded.height}",
            thumbDecoded.width <= 200 && thumbDecoded.height <= 132,
        )
    }

    @Test
    fun `small image is preserved without upscaling`() {
        val small = encodePng(120, 80)

        val decoded = decodeImageBitmap(small, maxWidthPx = 800, maxHeightPx = 400)
        assertNotNull(decoded)
        assertEquals(120, decoded!!.width)
        assertEquals(80, decoded.height)
    }
}
