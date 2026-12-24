package com.example

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PointF
import com.example.media.ImageFiles
import com.example.media.MarkupStroke
import com.example.media.MarkupTool
import com.example.media.PhotoMarkup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoMarkupTest {
    @get:Rule val folder = TemporaryFolder()

    private fun whitePicture() =
        Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

    @Test
    fun `a redaction covers its area even when something is drawn after it`() {
        val marked = PhotoMarkup.flatten(
            whitePicture(),
            listOf(
                // Dragged from bottom right to top left.
                MarkupStroke(MarkupTool.REDACT, Color.RED, listOf(PointF(0.5f, 0.8f), PointF(0.1f, 0.2f))),
                MarkupStroke(MarkupTool.PEN, Color.RED, listOf(PointF(0f, 0.5f), PointF(1f, 0.5f)))
            )
        )
        for (x in 21 until 99) for (y in 21 until 79) assertEquals(Color.BLACK, marked.getPixel(x, y))
        assertNotEquals(Color.WHITE, marked.getPixel(150, 50))
        assertEquals(Color.WHITE, marked.getPixel(150, 10))
    }

    @Test
    fun `a tap is not a mark`() {
        assertFalse(MarkupStroke(MarkupTool.ARROW, 0, listOf(PointF(0.5f, 0.5f))).isVisible)
        assertFalse(MarkupStroke(MarkupTool.BOX, 0, listOf(PointF(0.5f, 0.5f), PointF(0.505f, 0.5f))).isVisible)
        assertTrue(MarkupStroke(MarkupTool.BOX, 0, listOf(PointF(0.5f, 0.5f), PointF(0.6f, 0.5f))).isVisible)
    }

    @Test
    fun `an imported png becomes a jpeg within the size limit`() {
        val png = folder.newFile("shot.png")
        val source = Bitmap.createBitmap(3000, 1500, Bitmap.Config.ARGB_8888)
        png.outputStream().use { source.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val out = folder.root.resolve("img_01.jpg")
        ImageFiles.importAsJpeg(out) { png.inputStream() }

        val options = BitmapFactory.Options()
        val result = BitmapFactory.decodeFile(out.path, options)
        assertEquals("image/jpeg", options.outMimeType)
        assertEquals(ImageFiles.MAX_EDGE, result.width)
        assertEquals(1280, result.height)
        // Transparent areas turn white instead of black.
        assertTrue(Color.red(result.getPixel(10, 10)) > 250)
    }
}
