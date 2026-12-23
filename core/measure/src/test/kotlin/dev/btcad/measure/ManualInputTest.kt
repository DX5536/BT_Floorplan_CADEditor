package dev.btcad.measure

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ManualInputTest {
    private fun m(s: String, unit: LengthUnit = LengthUnit.M) = ManualInput.parseMetres(s, unit)

    @Test fun `decimal comma and dot (F-09)`() {
        assertEquals(0.24, m("0,24")!!, 1e-12)
        assertEquals(0.24, m("0.24")!!, 1e-12)
    }

    @Test fun `expressions`() {
        assertEquals(0.255, m("0,24+0,015")!!, 1e-12)
        assertEquals(1.70, m("0,855 + 0,845")!!, 1e-12)
        assertEquals(0.5, m("(0,3+0,2)*2/2")!!, 1e-12)
        assertEquals(1.0, m("2 × 0,5")!!, 1e-12)
        assertEquals(1.0, m("3 − 2")!!, 1e-12)
    }

    @Test fun `units and default unit`() {
        assertEquals(0.065, m("6,5 cm")!!, 1e-12)
        assertEquals(0.24, m("240mm")!!, 1e-12)
        assertEquals(0.24, m("240", LengthUnit.MM)!!, 1e-12)
        assertEquals(0.3048, m("1 ft")!!, 1e-12)
    }

    @Test fun `invalid input`() {
        assertNull(m(""))
        assertNull(m("abc"))
        assertNull(m("1++"))
        assertNull(m("-1"))
    }

    @Test fun `formatting is locale aware`() {
        assertEquals("1,575 m", Format.metres(1.575, decimalComma = true))
        assertEquals("1.575 m", Format.metres(1.575, decimalComma = false))
        assertEquals("+0,012", Format.delta(0.012, decimalComma = true))
        assertEquals("−0,003", Format.delta(-0.003, decimalComma = true))
    }

    @Test fun `a tilted shot gives the horizontal distance and the height (F-62)`() {
        // the meter's own cosine mode: 2,872 m at 65,0° showed 1,214 m across and 2,603 m up
        assertEquals(1.214, ManualInput.tilted(2.872, 65.0, height = false)!!, 0.0005)
        assertEquals(2.603, ManualInput.tilted(2.872, 65.0, height = true)!!, 0.0005)
        assertEquals(1.214, ManualInput.tilted(2.872, -65.0, height = false)!!, 0.0005)
        assertNull(ManualInput.tilted(2.0, 95.0, height = false))
        assertNull(ManualInput.tilted(2.0, 90.0, height = false)) // straight up: nothing across
    }
}
