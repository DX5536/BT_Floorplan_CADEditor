package dev.btcad.measure

import dev.btcad.geometry.AxisLock
import dev.btcad.geometry.Vec2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** F-14: the session survives the app being killed. */
class ProjectCodecTest {
    private fun sample(): Project {
        val s = MeasurementSession(now = { 1_700_000_000_000 })
        val d = s.addDistance(Vec2(5_800_000.125, 33_400_000.5), Vec2(5_800_010.0, 33_400_000.5), AxisLock.HORIZONTAL, label = "Wand\tNord\nÄußere \\ \\0 ✓")
        s.addPolygon(listOf(Vec2(0.0, 0.0), Vec2(4.0, 0.0), Vec2(4.0, 3.0)), withSides = true)
        s.addManualSlotWithReading(SlotKind.WALL_THICKNESS, null, "0,24+0,015", LengthUnit.M)
        s.select(d.id)
        s.onDeviceReading(dev.btcad.measure.device.DeviceReading(dev.btcad.measure.device.DeviceValueKind.LENGTH, 9.876, ReadingSource.LASER, "C0 55"))
        s.startQueue(listOf(d.id))
        return Project("plan ä.dxf", "abc123", Tolerance.EXTERIOR, s.state.value)
    }

    @Test fun `round trip keeps every slot, reading and selection`() {
        val p = sample()
        val back = ProjectCodec.decode(ProjectCodec.encode(p))!!
        assertEquals(p.fileName, back.fileName)
        assertEquals(p.sourceHash, back.sourceHash)
        assertEquals(p.tolerance, back.tolerance)
        assertEquals(p.state.readings, back.state.readings)
        assertEquals(p.state.activeSlotId, back.state.activeSlotId)
        assertEquals(p.state.queue, back.state.queue)
        // derived fields are recomputed on restore, so compare the stored ones
        fun stored(s: MeasurementSlot) = s.copy(status = SlotStatus.UNMEASURED, effectiveValue = null)
        assertEquals(p.state.slots.map(::stored), back.state.slots.map(::stored))
        assertTrue(back.state.slots.first().drawnValue == 9.875) // exact double
        assertTrue(back.state.slots.last().drawnValue.isNaN())
    }

    @Test fun `garbage and other versions are rejected, not half-loaded`() {
        assertNull(ProjectCodec.decode(""))
        assertNull(ProjectCodec.decode("hello\nworld"))
        assertNull(ProjectCodec.decode("BTCAD-PROJECT\t99\n"))
        val truncated = ProjectCodec.encode(sample()).lines().let { it.take(it.size / 2) }.joinToString("\n")
        assertNull(ProjectCodec.decode(truncated), "a file cut short by a crash has no END line")
    }

    @Test fun `a restored session derives statuses and never reuses ids`() {
        val p = sample()
        val s = MeasurementSession()
        s.restore(ProjectCodec.decode(ProjectCodec.encode(p))!!.state, p.tolerance)
        assertEquals(Tolerance.EXTERIOR, s.tolerance)
        val measured = s.state.value.slots.first()
        assertEquals(SlotStatus.OK, measured.status, "9,876 against 9,875 drawn is within the garden tolerance")
        assertEquals(9.876, measured.effectiveValue!!, 1e-12)
        val old = s.state.value.slots.map { it.id }.toSet() + s.state.value.readings.map { it.id }
        val fresh = s.addDistance(Vec2(0.0, 0.0), Vec2(1.0, 0.0), AxisLock.FREE)
        assertTrue(fresh.id !in old)
        s.undo()
        assertNotEquals(0, s.state.value.slots.size, "undo cannot go back past the restore")
    }

    @Test fun `start over keeps the plan's dimensions, drops readings, and is one undo step`() {
        val s = MeasurementSession()
        val dims = dev.btcad.dxf.DimensionDetector.detect(dev.btcad.dxf.DxfReader.read(javaClass.getResourceAsStream("/exploded_dims_utm.dxf")!!.readBytes()))
        s.importDimensions(dims)
        s.select(s.state.value.slots.first().id)
        s.onDeviceReading(dev.btcad.measure.device.DeviceReading(dev.btcad.measure.device.DeviceValueKind.LENGTH, 5.0, ReadingSource.LASER, ""))
        val before = s.state.value
        s.startOver(dims)
        assertEquals(dims.size, s.state.value.slots.size)
        assertTrue(s.state.value.readings.isEmpty())
        s.undo()
        assertEquals(before, s.state.value)
    }

    @Test fun `tiny deltas never print as minus zero`() {
        assertEquals("+0,000", Format.delta(-0.0004))
        assertEquals("0,000 m", Format.metres(-0.0004))
        assertEquals("−0,001", Format.delta(-0.0006))
    }

    @Test fun `a required field written as null gives null, not a crash`() {
        val text = ProjectCodec.encode(Project("Haus.dxf", "abc", Tolerance.custom(0.005), SessionState()))
        assertNull(ProjectCodec.decode(text.replace("\tabc\t", "\t\\0\t")))
    }
}
