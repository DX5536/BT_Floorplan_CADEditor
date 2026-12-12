package dev.btcad.measure

import dev.btcad.geometry.Vec2
import dev.btcad.measure.device.DeviceReading
import dev.btcad.measure.device.DeviceValueKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** F-10 measured area, F-22 closure / out-of-square check. */
class AreaCheckTest {
    private val room = listOf(Vec2(0.0, 0.0), Vec2(4.0, 0.0), Vec2(4.0, 3.0), Vec2(0.0, 3.0))

    private fun MeasurementSession.measure(a: Vec2, b: Vec2, v: Double) {
        val slot = state.value.slots.first { s ->
            s.kind == SlotKind.DISTANCE && s.points.size == 2 &&
                ((s.points[0] == a && s.points[1] == b) || (s.points[0] == b && s.points[1] == a))
        }
        select(slot.id)
        onDeviceReading(DeviceReading(DeviceValueKind.LENGTH, v, ReadingSource.LASER, ""))
    }

    @Test fun `nothing measured yet says how many distances are missing`() {
        val s = MeasurementSession()
        val poly = s.addPolygon(room, withSides = true)
        val c = AreaCheck.of(poly, s.state.value)
        assertEquals(5, c.missing)
        assertNull(c.measuredArea)
        assertEquals(5, c.toMeasure.size)
        // a reading while the area itself is selected has no length to land on: it goes to the inbox
        s.select(poly.id)
        assertNull(s.onDeviceReading(DeviceReading(DeviceValueKind.LENGTH, 4.0, ReadingSource.LASER, ""))!!.slotId)
    }

    @Test fun `a room whose diagonal is 7 mm long is out of square by 7 mm`() {
        val s = MeasurementSession()
        val poly = s.addPolygon(room, withSides = true)
        s.measure(room[0], room[1], 4.0); s.measure(room[1], room[2], 3.0)
        s.measure(room[2], room[3], 4.0); s.measure(room[3], room[0], 3.0)
        s.measure(room[0], room[2], 5.007)
        val c = AreaCheck.of(s.state.value.slot(poly.id)!!, s.state.value)
        assertEquals(0, c.missing)
        assertEquals(0.007, c.outOfSquare!!, 1e-9)
        // corner at vertex 2 opens up: a longer diagonal means an angle over 90°
        assertEquals(Math.toDegrees(0.007 * 5.0 / (4.0 * 3.0)), c.cornerAngleDelta!!, 1e-3) // Δangle ≈ Δd·d/(a·b)
        assertEquals(12.0, c.measuredArea!!, 0.05)
        assertFalse(c.doesNotFit)
    }

    @Test fun `readings that cannot form the shape are flagged`() {
        val s = MeasurementSession()
        val poly = s.addPolygon(room.take(3), withSides = true)
        s.measure(room[0], room[1], 4.0); s.measure(room[1], room[2], 3.0); s.measure(room[2], room[0], 9.0)
        val c = AreaCheck.of(s.state.value.slot(poly.id)!!, s.state.value)
        assertEquals(true, c.doesNotFit)
        assertNull(c.measuredArea)
    }
}
