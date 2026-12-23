package dev.btcad.measure

import app.cash.turbine.test
import dev.btcad.dxf.DimensionDetector
import dev.btcad.dxf.DxfReader
import dev.btcad.geometry.AxisLock
import dev.btcad.geometry.Vec2
import dev.btcad.measure.device.DeviceReading
import dev.btcad.measure.device.DeviceValueKind
import dev.btcad.measure.device.FakeLaserDevice
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MeasurementSessionTest {
    private val o = Vec2(547900.0, 5809800.0)
    private fun p(x: Double, y: Double) = o + Vec2(x, y)
    private var clock = 1_000L
    private fun session() = MeasurementSession(tolerance = Tolerance.custom(0.005), now = { clock++ })

    private fun laser(m: Double) = DeviceReading(DeviceValueKind.LENGTH, m, ReadingSource.LASER, rawHex = "31 2E 30")

    @Test fun `slots from detected DXF dimensions (F-03)`() {
        val bytes = javaClass.getResourceAsStream("/exploded_dims_utm.dxf")!!.readBytes()
        val s = session()
        s.importDimensions(DimensionDetector.detect(DxfReader.read(bytes)))
        assertEquals(10, s.state.value.slots.size)
        assertTrue(s.state.value.slots.all { it.status == SlotStatus.UNMEASURED && it.origin == SlotOrigin.DXF_DIMENSION })
    }

    @Test fun `two-point slot becomes active and receives the next reading (F-04, F-05, F-07)`() {
        val s = session()
        val slot = s.addDistance(p(0.0, 0.0), p(10.0, 0.0), AxisLock.FREE)
        assertEquals(slot.id, s.state.value.activeSlotId)
        s.onDeviceReading(laser(10.004))
        val st = s.state.value
        assertEquals(10.004, st.slot(slot.id)!!.effectiveValue!!, 1e-12)
        assertEquals(SlotStatus.OK, st.slot(slot.id)!!.status) // 4 mm within building tolerance 5 mm
        assertEquals(1, st.readings.size)
        assertEquals("31 2E 30", st.readings[0].rawHex) // raw frame kept (N-06)
    }

    @Test fun `delta beyond tolerance warns, far beyond conflicts`() {
        val s = session()
        val a = s.addDistance(p(0.0, 0.0), p(10.0, 0.0), AxisLock.FREE)
        s.onDeviceReading(laser(10.008))
        assertEquals(SlotStatus.WARN, s.state.value.slot(a.id)!!.status)
        val b = s.addDistance(p(0.0, 0.0), p(0.0, 5.0), AxisLock.FREE)
        s.onDeviceReading(laser(5.1))
        assertEquals(SlotStatus.CONFLICT, s.state.value.slot(b.id)!!.status)
    }

    @Test fun `reading without an active slot lands in the inbox and can be assigned later`() {
        val s = session()
        s.onDeviceReading(laser(3.21))
        assertEquals(1, s.state.value.inbox.size)
        val slot = s.addDistance(p(0.0, 0.0), p(3.2, 0.0), AxisLock.FREE)
        s.assignInbox(s.state.value.inbox.single().id, slot.id)
        assertTrue(s.state.value.inbox.isEmpty())
        assertEquals(3.21, s.state.value.slot(slot.id)!!.effectiveValue!!, 1e-12)
    }

    @Test fun `several inbox readings are deleted in one undo step (F-12)`() {
        val s = session()
        listOf(1.0, 2.0, 3.0).forEach { s.onDeviceReading(laser(it)) }
        val (a, b, c) = s.state.value.inbox.map { it.id }
        s.deleteReadings(setOf(a, c))
        assertEquals(listOf(b), s.state.value.inbox.map { it.id })
        s.undo()
        assertEquals(listOf(a, b, c), s.state.value.inbox.map { it.id })
    }

    @Test fun `second differing reading is a conflict the user resolves (F-23)`() {
        val s = session()
        val slot = s.addDistance(p(0.0, 0.0), p(4.0, 0.0), AxisLock.FREE)
        s.onDeviceReading(laser(4.000))
        s.select(slot.id)
        s.onDeviceReading(laser(4.030))
        assertEquals(SlotStatus.CONFLICT, s.state.value.slot(slot.id)!!.status)
        s.resolveConflict(slot.id, ConflictChoice.AVERAGE)
        assertEquals(4.015, s.state.value.slot(slot.id)!!.effectiveValue!!, 1e-12)
        s.resolveConflict(slot.id, ConflictChoice.LATEST)
        assertEquals(4.030, s.state.value.slot(slot.id)!!.effectiveValue!!, 1e-12)
    }

    @Test fun `manual entry with tag (F-09)`() {
        val s = session()
        val slot = s.addManualSlot(SlotKind.WALL_THICKNESS, label = "Außenwand Nord")
        s.addManualReading(slot.id, "0,24+0,015", LengthUnit.M)
        val sl = s.state.value.slot(slot.id)!!
        assertEquals(0.255, sl.effectiveValue!!, 1e-12)
        assertEquals(ReadingSource.MANUAL, s.state.value.readingsOf(slot.id).single().source)
    }

    @Test fun `guided queue advances after each reading (F-30)`() {
        val s = session()
        val a = s.addDistance(p(0.0, 0.0), p(1.0, 0.0), AxisLock.FREE)
        val b = s.addDistance(p(0.0, 0.0), p(2.0, 0.0), AxisLock.FREE)
        val c = s.addDistance(p(0.0, 0.0), p(3.0, 0.0), AxisLock.FREE)
        s.startQueue(listOf(a.id, b.id, c.id))
        assertEquals(a.id, s.state.value.activeSlotId)
        s.onDeviceReading(laser(1.0))
        assertEquals(b.id, s.state.value.activeSlotId)
        s.skip()
        assertEquals(c.id, s.state.value.activeSlotId)
        s.onDeviceReading(laser(3.0))
        assertNull(s.state.value.activeSlotId)
    }

    @Test fun `polygon slot with area (F-10)`() {
        val s = session()
        val poly = s.addPolygon(listOf(p(0.0, 0.0), p(4.0, 0.0), p(4.0, 3.0), p(0.0, 3.0)))
        assertEquals(12.0, poly.drawnArea!!, 1e-6)
        assertEquals(14.0, poly.drawnValue, 1e-6)
        assertEquals(1, poly.diagonalsNeeded)
    }

    @Test fun `auto-connect generates computed slots (F-11)`() {
        val s = session()
        val pts = listOf(p(0.0, 0.0), p(3.0, 0.0), p(3.0, 4.0))
        assertEquals(2, s.autoConnect(pts, AutoConnectMode.CHAIN).size)
        assertEquals(3, s.autoConnect(pts, AutoConnectMode.LOOP).size)
        val all = s.autoConnect(pts, AutoConnectMode.ALL_PAIRS)
        assertEquals(3, all.size)
        assertTrue(all.any { kotlin.math.abs(it.drawnValue - 5.0) < 1e-9 })
        assertTrue(all.all { it.origin == SlotOrigin.AUTO_CONNECT })
        val mst = s.autoConnect(listOf(p(0.0, 0.0), p(1.0, 0.0), p(10.0, 0.0), p(1.0, 1.0)), AutoConnectMode.SPANNING_TREE)
        assertEquals(3, mst.size)
        assertEquals(1.0 + 1.0 + 9.0, mst.sumOf { it.drawnValue }, 1e-9)
    }

    @Test fun `undo removes the last reading`() {
        val s = session()
        val slot = s.addDistance(p(0.0, 0.0), p(1.0, 0.0), AxisLock.FREE)
        s.onDeviceReading(laser(1.001))
        s.undo()
        assertNull(s.state.value.slot(slot.id)!!.effectiveValue)
        assertEquals(SlotStatus.UNMEASURED, s.state.value.slot(slot.id)!!.status)
    }

    @Test fun `axis-locked slot measures the projection`() {
        val s = session()
        val slot = s.addDistance(p(0.0, 0.0), p(3.0, 0.5), AxisLock.HORIZONTAL)
        assertEquals(3.0, slot.drawnValue, 1e-9)
    }

    @Test fun `fake device emits readings into the session`() = runTest(UnconfinedTestDispatcher()) {
        val device = FakeLaserDevice()
        val s = session()
        val slot = s.addDistance(p(0.0, 0.0), p(2.0, 0.0), AxisLock.FREE)
        val job = launch { device.readings.collect(s::onDeviceReading) }
        device.connect("FAKE")
        device.state.test {
            assertTrue(awaitItem() is dev.btcad.measure.device.ConnectionState.Ready)
            cancelAndIgnoreRemainingEvents()
        }
        device.emitLength(2.001)
        assertEquals(2.001, s.state.value.slot(slot.id)!!.effectiveValue!!, 1e-12)
        job.cancel()
    }

    @Test fun `opening another plan starts a clean session without undo into the old one (F-01)`() {
        val s = session()
        s.addDistance(p(0.0, 0.0), p(1.0, 0.0), AxisLock.FREE)
        s.onDeviceReading(laser(1.0))
        s.reset()
        assertTrue(s.state.value.slots.isEmpty() && s.state.value.readings.isEmpty())
        s.undo()
        assertTrue(s.state.value.slots.isEmpty())
    }

    @Test fun `onDeviceReading returns the stored reading, and null for angles`() {
        val s = session()
        val slot = s.addDistance(p(0.0, 0.0), p(3.0, 0.0), AxisLock.FREE)
        val r = s.onDeviceReading(laser(3.001))!!
        assertEquals(slot.id, r.slotId)
        assertNull(s.onDeviceReading(DeviceReading(DeviceValueKind.ANGLE, 12.0, ReadingSource.LASER, "")))
        assertEquals(1, s.state.value.readings.size)
    }

    @Test fun `changing tolerance re-derives statuses and is not an undo step (F-37)`() {
        val s = session()
        val a = s.addDistance(p(0.0, 0.0), p(10.0, 0.0), AxisLock.FREE)
        s.onDeviceReading(laser(10.008))
        assertEquals(SlotStatus.WARN, s.state.value.slot(a.id)!!.status)
        s.setTolerance(Tolerance.EXTERIOR)
        assertEquals(SlotStatus.OK, s.state.value.slot(a.id)!!.status)
        s.undo() // undoes the reading, not the tolerance change
        assertEquals(SlotStatus.UNMEASURED, s.state.value.slot(a.id)!!.status)
    }

    @Test fun `manual entry into a new slot validates before creating the slot (F-09)`() {
        val s = session()
        assertNull(s.addManualSlotWithReading(SlotKind.WALL_THICKNESS, "Wand", "0,2x", LengthUnit.M))
        assertTrue(s.state.value.slots.isEmpty())
        val slot = s.addManualSlotWithReading(SlotKind.WALL_THICKNESS, "Wand", "24+1,5", LengthUnit.CM)!!
        assertEquals(0.255, s.state.value.slot(slot.id)!!.effectiveValue!!, 1e-9)
        s.undo() // one user action = one undo step: no empty slot left behind
        assertTrue(s.state.value.slots.isEmpty())
    }

    @Test fun `polygon with sides and diagonals is one undo step (F-10)`() {
        val s = session()
        val sq = listOf(p(0.0, 0.0), p(4.0, 0.0), p(4.0, 3.0), p(0.0, 3.0))
        s.addPolygon(sq, withSides = true)
        assertEquals(1 + 4 + 1, s.state.value.slots.size)
        assertEquals(5.0, s.state.value.slots.last().drawnValue, 1e-9) // diagonal 1–3
        s.undo()
        assertTrue(s.state.value.slots.isEmpty())
    }

    @Test fun `polygon sides that already are dimension slots are not duplicated (F-10)`() {
        val s = session()
        s.addDistance(p(4.0, 0.0), p(0.0, 0.0), AxisLock.FREE) // existing, reversed direction
        s.addPolygon(listOf(p(0.0, 0.0), p(4.0, 0.0), p(4.0, 3.0), p(0.0, 3.0)), withSides = true)
        assertEquals(1 + 1 + 3 + 1, s.state.value.slots.size)
    }

    @Test fun `a reading exactly at tolerance is OK, whatever the float noise (F-08)`() {
        val s = MeasurementSession(tolerance = Tolerance.custom(0.010))
        s.addDistance(Vec2(0.0, 0.0), Vec2(1.0, 0.0), AxisLock.FREE)
        s.onDeviceReading(laser(1.010)) // 1.010 - 1.000 = 0.010000000000000009
        assertEquals(SlotStatus.OK, s.state.value.slots.single().status)
    }

    @Test fun `undo shows statuses for the current tolerance (F-37)`() {
        val s = MeasurementSession(tolerance = Tolerance.custom(0.005))
        val slot = s.addDistance(Vec2(0.0, 0.0), Vec2(1.0, 0.0), AxisLock.FREE)
        s.onDeviceReading(laser(1.008))
        s.addDistance(Vec2(0.0, 1.0), Vec2(1.0, 1.0), AxisLock.FREE) // an undo step after the reading
        s.setTolerance(Tolerance.custom(0.050))
        s.undo()
        assertEquals(SlotStatus.OK, s.state.value.slot(slot.id)!!.status)
    }

    @Test fun `tapping slots does not use up undo steps`() {
        val s = session()
        val a = s.addDistance(p(0.0, 0.0), p(1.0, 0.0), AxisLock.FREE)
        val b = s.addDistance(p(0.0, 1.0), p(1.0, 1.0), AxisLock.FREE)
        s.select(a.id); s.select(b.id); s.select(a.id)
        s.undo()
        assertNull(s.state.value.slot(b.id))
    }

    @Test fun `closing the item sheet with the shown size keeps the readings (F-44)`() {
        val s = session()
        val item = s.addItem(OutdoorAssets.byId("shed")!!, p(0.0, 0.0))
        s.onDeviceReading(laser(3.245f.toDouble())) // a float32 meter value: 3.24499988...
        val (w, d) = s.state.value.itemSize(item.id)!!
        s.updateItem(item.id, item.label, 3.245, d, 0.0) // the sheet sends back the size rounded to mm
        assertEquals(1, s.state.value.readings.count { it.slotId == item.widthSlot })
        assertEquals(w, s.state.value.itemSize(item.id)!!.first, 1e-6)
    }

    @Test fun `dropping an item keeps the guided queue going (F-30)`() {
        val s = session()
        val a = s.addDistance(p(0.0, 0.0), p(1.0, 0.0), AxisLock.FREE)
        val b = s.addDistance(p(0.0, 1.0), p(1.0, 1.0), AxisLock.FREE)
        s.startQueue(listOf(a.id, b.id))
        val item = s.addItem(OutdoorAssets.byId("shed")!!, p(5.0, 5.0))
        assertEquals(listOfNotNull(item.widthSlot, item.depthSlot, a.id, b.id), s.state.value.queue)
    }
}
