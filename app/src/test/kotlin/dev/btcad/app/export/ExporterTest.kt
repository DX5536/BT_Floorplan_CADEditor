package dev.btcad.app.export

import dev.btcad.dxf.DimensionDetector
import dev.btcad.dxf.DxfReader
import dev.btcad.dxf.Line
import dev.btcad.dxf.Text
import dev.btcad.measure.LengthUnit
import dev.btcad.measure.MeasurementSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** F-13 / N-07: the export keeps the original, adds one result per measured slot, and survives re-export. */
class ExporterTest {
    private val source = javaClass.getResourceAsStream("/exploded_dims_utm.dxf")!!.readBytes()

    private fun measuredSession(): MeasurementSession {
        val s = MeasurementSession()
        s.importDimensions(DimensionDetector.detect(DxfReader.read(source)))
        val first = s.state.value.slots.first()
        s.addManualReading(first.id, "10,590", LengthUnit.M)
        return s
    }

    @Test fun `export adds a line and a label per measured slot and keeps every original entity`() {
        val st = measuredSession().state.value
        val before = DxfReader.read(source)
        val after = DxfReader.read(Exporter.dxf(source, st))
        assertEquals(before.entities, after.entities.take(before.entities.size))
        val added = after.entities.drop(before.entities.size)
        assertEquals(1, added.count { it is Line && it.layer == Exporter.LAYER_DELTA || it is Line && it.layer == Exporter.LAYER_RESULT })
        val label = added.filterIsInstance<Text>().single().text
        assertTrue(label, label.startsWith("10,590"))
    }

    @Test fun `exporting an exported file keeps one copy of each result layer`() {
        val st = measuredSession().state.value
        val twice = Exporter.dxf(Exporter.dxf(source, st), st)
        val text = String(twice, Charsets.UTF_8)
        assertEquals(1, Regex("""\n\s*2\r?\n${Exporter.LAYER_RESULT}\r?\n""").findAll(text).count())
        assertTrue(Exporter.LAYER_RESULT in DxfReader.read(twice).layers)
    }

    @Test fun `results go back into drawing units for millimetre files`() {
        val st = measuredSession().state.value
        val slot = st.slots.first()
        val out = DxfReader.read(Exporter.dxf(source, st, unitScale = 0.001))
        val line = out.entities.filterIsInstance<Line>().last()
        assertEquals(slot.points[0].x * 1000, line.a.x, 1e-6)
    }
}
