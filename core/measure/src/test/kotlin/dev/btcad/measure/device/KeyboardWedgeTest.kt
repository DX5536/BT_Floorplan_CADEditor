package dev.btcad.measure.device

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** F-39: meters paired as a Bluetooth keyboard type the value and press Enter. */
class KeyboardWedgeTest {
    private fun KeyboardWedge.type(text: String, start: Long, stepMs: Long = 5): Long {
        var t = start
        for (c in text) { onChar(c, t); t += stepMs }
        return t
    }

    @Test fun `a fast burst of digits plus Enter is a reading`() {
        val w = KeyboardWedge()
        val t = w.type("3.245", 0)
        val r = w.onEnter(t)!!
        assertEquals(3.245, r.value, 1e-12)
        assertEquals(DeviceValueKind.LENGTH, r.kind)
    }

    @Test fun `units typed by the meter are respected`() {
        val w = KeyboardWedge()
        assertEquals(3.245, w.onEnter(w.type("3245 mm", 0))!!.value, 1e-12)
    }

    @Test fun `slow human typing is not taken for a meter`() {
        val w = KeyboardWedge()
        val t = w.type("12", 0, stepMs = 400)
        assertNull(w.onEnter(t))
    }

    @Test fun `a pause starts a new value and Enter alone does nothing`() {
        val w = KeyboardWedge()
        w.type("99", 0)
        val t = w.type("1,5", 5_000)
        assertEquals(1.5, w.onEnter(t)!!.value, 1e-12)
        assertNull(w.onEnter(t + 10))
    }
}
