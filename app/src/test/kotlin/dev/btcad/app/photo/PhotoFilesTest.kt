package dev.btcad.app.photo

import android.graphics.Color
import dev.btcad.app.writeSyntheticPhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.max

/** F-33: photos are stored small and upright; markup lands in a copy, never in the original. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoFilesTest {
    // own temp dir: Gradle may clear build/tmp while tests run
    private val dir = java.nio.file.Files.createTempDirectory("photos").toFile().apply { deleteOnExit() }

    @Test fun `a large photo is scaled down to the stored size`() {
        val src = File(dir, "big.jpg").also { writeSyntheticPhoto(it, 4096, 3072) }
        val out = File(dir, "F1.jpg")
        assertTrue(PhotoFiles.normalize({ src.inputStream() }, out))
        val bmp = PhotoFiles.load(out)!!
        assertEquals(PhotoFiles.MAX_EDGE, max(bmp.width, bmp.height))
        assertEquals(4f / 3f, bmp.width.toFloat() / bmp.height, 0.01f)
    }

    @Test fun `something that is not an image is refused`() {
        val src = File(dir, "x.jpg").apply { writeText("not a picture") }
        assertFalse(PhotoFiles.normalize({ src.inputStream() }, File(dir, "F2.jpg")))
    }

    @Test fun `flatten draws the marks into a copy and leaves the base alone`() {
        val src = File(dir, "s.jpg").also { writeSyntheticPhoto(it, 800, 600) }
        val base = PhotoFiles.load(src)!!
        val before = base.getPixel(100, 500)
        val marked = MarkPainter.flatten(base, listOf(Mark.Pen(listOf(50f to 500f, 150f to 500f))))
        assertEquals(before, base.getPixel(100, 500))
        assertTrue("red stroke expected", Color.red(marked.getPixel(100, 500)) > 180 && Color.green(marked.getPixel(100, 500)) < 120)
    }
}
