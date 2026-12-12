package dev.btcad.measure

import dev.btcad.geometry.AxisLock
import dev.btcad.geometry.Vec2
import dev.btcad.measure.device.DeviceReading
import dev.btcad.measure.device.DeviceValueKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** F-13: the measurement report, independent of how it is printed. */
class ReportTest {
    private fun session(): MeasurementSession {
        var t = 1_765_540_000_000L // 2025-12-12 11:46:40 UTC
        val s = MeasurementSession(now = { t++ })
        val a = s.addDistance(Vec2(0.0, 0.0), Vec2(10.0, 0.0), AxisLock.FREE)
        s.addDistance(Vec2(0.0, 0.0), Vec2(0.0, 5.0), AxisLock.FREE) // stays unmeasured
        s.select(a.id)
        s.onDeviceReading(DeviceReading(DeviceValueKind.LENGTH, 10.05, ReadingSource.LASER, "")) // 50 mm off: conflict
        s.addManualSlotWithReading(SlotKind.WALL_THICKNESS, "Außenwand", "0,24+0,015", LengthUnit.M)
        s.addPolygon(listOf(Vec2(20.0, 0.0), Vec2(24.0, 0.0), Vec2(24.0, 3.0), Vec2(20.0, 3.0)), withSides = true)
        s.select(null)
        s.onDeviceReading(DeviceReading(DeviceValueKind.LENGTH, 1.5, ReadingSource.TAPE, "")) // inbox
        return s
    }

    private fun report() = Report.build(
        session().state.value, fileName = "Lageplan.dxf", tolerance = Tolerance.custom(0.005), meter = "ZHENBING A-100",
        decimalComma = true, zone = java.time.ZoneOffset.UTC,
    )

    @Test fun `distances are numbered in plan order with drawn, measured, delta and status`() {
        val r = report()
        val first = r.distances.first()
        assertEquals(1, first.no)
        assertEquals("10,000 m", first.drawn)
        assertEquals("10,050 m", first.measured)
        assertEquals("+0,050", first.delta)
        assertEquals(SlotStatus.CONFLICT, first.status)
        assertEquals("laser", first.sources)
        assertEquals("2025-12-12 11:46", first.time)
        val second = r.distances[1]
        assertEquals("", second.measured)
        assertEquals(SlotStatus.UNMEASURED, second.status)
        // numbers are unique and follow the list
        assertEquals(r.distances.indices.map { it + 1 }, r.distances.map { it.no })
    }

    @Test fun `summary counts what needs attention`() {
        val sum = report().summary
        assertEquals(1, sum.conflict)
        assertEquals(0, sum.ok)
        assertEquals(sum.total, sum.ok + sum.warn + sum.conflict + sum.unmeasured + sum.measuredOnly)
        assertEquals(1, sum.inbox)
    }

    @Test fun `manual values, areas and the inbox get their own sections`() {
        val r = report()
        assertEquals(1, r.manual.size)
        assertEquals("Außenwand", r.manual.single().name)
        assertEquals("0,255 m", r.manual.single().measured)
        assertEquals("manual", r.manual.single().sources)
        val area = r.areas.single()
        assertEquals("12,00 m²", area.drawnArea)
        assertEquals("", area.measuredArea)
        assertEquals("0 of 5", area.progress)
        assertEquals(listOf("1,500 m · tape"), r.inbox)
        assertEquals("Lageplan.dxf", r.fileName)
        assertTrue(r.title.startsWith("Measurement report"))
    }

    @Test fun `plan markers carry the same numbers as the table`() {
        val r = report()
        val st = session().state.value
        val firstSlot = st.slots.first()
        assertEquals(1, r.numberOf[firstSlot.id])
    }
}
