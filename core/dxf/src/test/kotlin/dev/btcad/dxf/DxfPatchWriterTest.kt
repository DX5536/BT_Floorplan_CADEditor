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
}
