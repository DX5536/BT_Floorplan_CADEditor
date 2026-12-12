package dev.btcad.dxf

import dev.btcad.geometry.Vec2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

internal fun fixture(name: String): ByteArray =
    requireNotNull(DxfReaderTest::class.java.getResourceAsStream("/$name")) { "missing fixture $name" }.readBytes()

class DxfReaderTest {
    private val ox = 547900.0
    private val oy = 5809800.0

    @Test fun `reads header, layers and entities at UTM coordinates (F-01)`() {
        val doc = DxfReader.read(fixture("exploded_dims_utm.dxf"))
        assertEquals("AC1024", doc.version)
        assertEquals(6, doc.insUnits)
        assertTrue("GEBAEUDE" in doc.layers)
        assertEquals(1, doc.layers.getValue("GRENZE").color)
        val house = doc.entities.filterIsInstance<LwPolyline>().single { it.layer == "GEBAEUDE" }
        assertTrue(house.closed)
        assertEquals(Vec2(ox + 15.584, oy + 10.0).x, house.points[1].x, 1e-9)
        assertTrue(doc.entities.any { it is Circle && it.layer == "BAEUME" && it.radius == 1.5 })
        assertTrue(doc.entities.all { it.handle != null })
    }

    @Test fun `decodes UTF-8 for R2007+`() {
        val t = DxfReader.read(fixture("umlauts_utf8.dxf")).entities.filterIsInstance<Text>().single()
        assertEquals("Tür Mülltonnetor Gebäude 6,5 × 6,5 cm", t.text)
    }

    @Test fun `decodes CP1252 for older files`() {
        val t = DxfReader.read(fixture("umlauts_cp1252.dxf")).entities.filterIsInstance<Text>().single()
        assertEquals("Tür Mülltonnetor Gebäude 6,5 × 6,5 cm", t.text)
    }

    @Test fun `unicode escapes are decoded`() {
        assertEquals("Tür", DxfText.unescape("T\\U+00FCr"))
        assertEquals("1,5 m", DxfText.unescape("1,5 m"))
    }

    @Test fun `MText formatting codes are stripped`() {
        assertEquals("Line 1\nLine 2 bold", DxfText.plainMText("{\\fArial|b1;Line 1}\\PLine 2 \\Lbold\\l"))
    }

    @Test fun `bulge polylines keep bulge and tessellate to an arc`() {
        val pl = DxfReader.read(fixture("bulge_polyline.dxf")).entities.filterIsInstance<LwPolyline>().single()
        assertEquals(1.0, pl.bulges[0], 1e-12)
        val pts = pl.tessellate(maxSegmentAngleDeg = 10.0)
        // half circle radius 1 centred at (1,0): every arc point is 1 from the centre
        val arcPts = pts.filter { it.y < -1e-9 || it.y > 1e-9 }
        assertTrue(arcPts.size >= 15)
        arcPts.forEach { assertEquals(1.0, it.distanceTo(Vec2(1.0, 0.0)), 1e-9) }
    }

    @Test fun `nested blocks are flattened with transforms`() {
        val doc = DxfReader.read(fixture("blocks_nested.dxf"))
        val flat = doc.flatten()
        // FENCE at (10,5), rot 90, scale 2: its line (0,0)-(2,0) becomes (10,5)-(10,9)
        val line = flat.filterIsInstance<Line>().single()
        assertEquals(10.0, line.b.x, 1e-9)
        assertEquals(9.0, line.b.y, 1e-9)
        // POST square sits at the end of the fence, size 0.065 * 2
        val post = flat.filterIsInstance<LwPolyline>().single()
        assertEquals(10.0, post.points[0].x, 1e-9)
        assertEquals(9.0, post.points[0].y, 1e-9)
        assertEquals(0.13, post.points[0].distanceTo(post.points[1]), 1e-9)
    }

    @Test fun `native dimensions expose definition points`() {
        val dims = DxfReader.read(fixture("native_dims.dxf")).entities.filterIsInstance<Dimension>()
        assertEquals(2, dims.size)
        val lin = dims.first()
        assertEquals(Vec2(0.0, 0.0), lin.p1)
        assertEquals(Vec2(4.25, 0.0), lin.p2)
    }

    @Test fun `garbage reports the line number`() {
        val e = assertThrows<DxfParseException> { DxfReader.read("  0\nSECTION\nnot-a-code\nX\n".toByteArray()) }
        assertEquals(3, e.line)
    }
}
