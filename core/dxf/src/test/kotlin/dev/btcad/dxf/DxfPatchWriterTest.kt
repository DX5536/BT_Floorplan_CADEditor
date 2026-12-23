package dev.btcad.dxf

import dev.btcad.geometry.Vec2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DxfPatchWriterTest {
    private val src = fixture("exploded_dims_utm.dxf")
    private val original = DxfReader.read(src)

    private fun export(): ByteArray = DxfPatchWriter(src)
        .addLayer("MESS_ERGEBNIS", color = 3)
        .addLine("MESS_ERGEBNIS", Vec2(547905.0, 5809810.0), Vec2(547915.584, 5809810.0))
        .addText("MESS_ERGEBNIS", Vec2(547910.0, 5809810.1), height = 0.2, text = "10,596 ✓ Δ+0,012")
        .toBytes()

    @Test fun `original entities survive the round trip untouched (N-07)`() {
        val again = DxfReader.read(export())
        val before = original.entities.associateBy { it.handle }
        for ((h, e) in before) assertEquals(e, again.entities.single { it.handle == h }, "entity $h changed")
    }

    @Test fun `new layer and entities are added with fresh handles`() {
        val again = DxfReader.read(export())
        assertEquals(3, again.layers.getValue("MESS_ERGEBNIS").color)
        val added = again.entities.filter { it.layer == "MESS_ERGEBNIS" }
        assertEquals(2, added.size)
        val existing = original.entities.mapNotNull { it.handle }.toSet()
        assertTrue(added.none { it.handle in existing })
        assertEquals("10,596 ✓ Δ+0,012", (added[1] as Text).text)
        val seed = again.handseed!!.toLong(16)
        assertTrue(added.all { it.handle!!.toLong(16) < seed })
    }

    @Test fun `untouched bytes stay exactly as they were with mixed line endings and a CP1252 layer (N-07)`() {
        val cp = java.nio.charset.Charset.forName("windows-1252")
        // CRLF file with one stray LF and a CP1252 umlaut: no $HANDSEED, so only the insert changes
        val head = "  0\r\nSECTION\r\n  2\r\nENTITIES\r\n  0\r\nLINE\n  8\r\nGEBÄUDE\r\n 10\r\n0.0\r\n 20\r\n0.0\r\n 11\r\n1.0\r\n 21\r\n0.0\r\n"
        val tail = "  0\r\nENDSEC\r\n  0\r\nEOF\r\n"
        val a = head.toByteArray(cp); val b = tail.toByteArray(cp)
        val out = DxfPatchWriter(a + b).addLine("MESS", Vec2(0.0, 0.0), Vec2(2.0, 0.0)).toBytes()
        assertTrue(out.copyOfRange(0, a.size).contentEquals(a), "bytes before the insert changed")
        assertTrue(out.copyOfRange(out.size - b.size, out.size).contentEquals(b), "bytes after the insert changed")
        val again = DxfReader.read(out)
        assertEquals(listOf("GEBÄUDE", "MESS"), again.entities.map { it.layer })
    }

    @Test fun `new entities are owned by the model space block record`() {
        val d = "  0\nSECTION\n  2\nHEADER\n  9\n\$ACADVER\n  1\nAC1015\n  0\nENDSEC\n" +
            "  0\nSECTION\n  2\nTABLES\n  0\nTABLE\n  2\nBLOCK_RECORD\n  0\nBLOCK_RECORD\n  5\n1F\n  2\n*Model_Space\n  0\nENDTAB\n  0\nENDSEC\n" +
            "  0\nSECTION\n  2\nENTITIES\n  0\nENDSEC\n  0\nSECTION\n  2\nOBJECTS\n  0\nDICTIONARY\n  5\nC\n330\n0\n  0\nENDSEC\n  0\nEOF\n"
        val out = String(DxfPatchWriter(d.toByteArray()).addLine("MESS", Vec2(0.0, 0.0), Vec2(1.0, 0.0)).toBytes())
        assertTrue("LINE\n  5\n20\n330\n1F\n" in out, out)
    }
}
