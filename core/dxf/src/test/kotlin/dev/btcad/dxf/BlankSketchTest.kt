package dev.btcad.dxf

import dev.btcad.geometry.Vec2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** F-43: a new sketch starts from an empty metre-based DXF that the export can patch like any plan. */
class BlankSketchTest {
    @Test fun `blank sketch reads as an empty plan in metres and is recognised as a sketch`() {
        val bytes = BlankSketch.dxf("2026-12-12 16:40")
        val doc = DxfReader.read(bytes)
        assertTrue(doc.entities.isEmpty())
        assertEquals(1.0, doc.unitScale)
        assertTrue(BlankSketch.isSketch(bytes))
        assertFalse(BlankSketch.isSketch(fixture("exploded_dims_utm.dxf")))
        // two sketches never share a project
        assertNotEquals(BlankSketch.dxf("a").toList(), BlankSketch.dxf("b").toList())
    }

    @Test fun `export adds layers, lines and circles to a blank sketch`() {
        val out = DxfPatchWriter(BlankSketch.dxf("x"))
            .addLayer("BT_SKIZZE", color = 3)
            .addLine("BT_SKIZZE", Vec2(0.0, 0.0), Vec2(2.0, 0.0))
            .addCircle("BT_SKIZZE", Vec2(5.0, 5.0), 2.5)
            .toBytes()
        val doc = DxfReader.read(out)
        assertTrue("BT_SKIZZE" in doc.layers)
        assertEquals(2.5, doc.entities.filterIsInstance<Circle>().single().radius)
        assertEquals(1, doc.entities.filterIsInstance<Line>().size)
    }
}
