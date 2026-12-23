package dev.btcad.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** F-44: catalogue icons keep 3:1 on their tile (WCAG 1.4.11) in Night and the light themes. */
class ReadableTest {
    private fun contrast(a: Color, b: Color) =
        (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)

    @Test fun failingGroupColoursReachThreeToOne() {
        val fence = Color(0xFF6D5A4A)
        val play = Color(0xFFE07B1F)
        val night = fence.copy(alpha = 0.10f).compositeOver(Color(0xFF181A1E))
        val light = play.copy(alpha = 0.10f).compositeOver(Color(0xFFF5F6F4))
        assertTrue(contrast(readable(fence, night), night) >= 3f)
        assertTrue(contrast(readable(play, light), light) >= 3f)
    }

    @Test fun colourThatAlreadyPassesIsKept() {
        assertEquals(Color.Black, readable(Color.Black, Color.White))
    }
}
