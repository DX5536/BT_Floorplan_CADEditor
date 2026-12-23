package dev.btcad.app.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** F-47: a custom colour can be typed as hex or as R, G, B. */
class ColorParseTest {
    @Test fun `hex with or without hash, long or short`() {
        assertEquals(0xFF4CAF50, parseColor("#4CAF50"))
        assertEquals(0xFF4CAF50, parseColor(" 4caf50 "))
        assertEquals(0xFF44CCFF, parseColor("#4CF"))
    }

    @Test fun `rgb with commas or spaces`() {
        assertEquals(0xFF4CAF50, parseColor("76, 175, 80"))
        assertEquals(0xFF4CAF50, parseColor("76 175 80"))
    }

    @Test fun `bad input is rejected`() {
        assertNull(parseColor("256, 0, 0"))
        assertNull(parseColor("#12345"))
        assertNull(parseColor("green"))
        assertNull(parseColor(""))
    }

    @Test fun `hex round trip`() = assertEquals("#4CAF50", hexOf(0xFF4CAF50))
}
