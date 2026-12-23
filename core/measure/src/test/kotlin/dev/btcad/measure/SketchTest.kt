package dev.btcad.measure

import dev.btcad.geometry.AxisLock
import dev.btcad.geometry.Vec2
import dev.btcad.measure.device.DeviceReading
import dev.btcad.measure.device.DeviceValueKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** F-42 angle lock, F-43 sketch projects, F-44 outdoor items: rough geometry that the laser refines. */
class SketchTest {
    private val s = MeasurementSession(now = { 1L })
    private fun laser(v: Double) = s.onDeviceReading(DeviceReading(DeviceValueKind.LENGTH, v, ReadingSource.LASER, ""))

    @Test fun `a sketch line keeps its direction and its far end moves to the measured length`() {
        val d = s.addDistance(Vec2(0.0, 0.0), Vec2(3.0, 4.0), AxisLock.FREE, origin = SlotOrigin.SKETCH)
        laser(10.0)
        val after = s.state.value.slot(d.id)!!
        assertEquals(Vec2(0.0, 0.0), after.points[0])
        assertEquals(6.0, after.points[1].x, 1e-9)
        assertEquals(8.0, after.points[1].y, 1e-9)
        // a rough sketch is not a reference: measured, never a conflict, no Δ
        assertEquals(SlotStatus.MEASURED, after.status)
        assertNull(after.delta)
    }

    @Test fun `a plan line does not move when measured`() {
        val d = s.addDistance(Vec2(0.0, 0.0), Vec2(3.0, 4.0), AxisLock.FREE)
        laser(10.0)
        assertEquals(Vec2(3.0, 4.0), s.state.value.slot(d.id)!!.points[1])
    }

    @Test fun `an item gets measurable width and depth, and the laser resizes it`() {
        val shed = OutdoorAssets.byId("shed")!!
        val item = s.addItem(shed, Vec2(10.0, 10.0))
        val st = s.state.value
        assertEquals(shed.width, item.width)
        val w = st.slot(item.widthSlot)!!
        val d = st.slot(item.depthSlot!!)!!
        assertEquals("Shed · width", w.label)
        assertEquals(shed.width, w.drawnValue, 1e-9)
        assertEquals(shed.width, w.points[0].distanceTo(w.points[1]), 1e-9)
        assertEquals(st.slot(item.widthSlot)!!.id, st.activeSlotId)

        laser(3.1) // width; the queue then moves on to the depth
        assertEquals(item.depthSlot, s.state.value.activeSlotId)
        laser(2.2)
        val size = s.state.value.itemSize(item.id)!!
        assertEquals(3.1, size.first, 1e-9)
        assertEquals(2.2, size.second, 1e-9)
        val dNow = s.state.value.slot(item.depthSlot)!!
        assertEquals(2.2, dNow.points[0].distanceTo(dNow.points[1]), 1e-9)
        // centre stays put while the item grows
        assertEquals(10.0, s.state.value.itemCorners(item.id)!!.map { it.x }.average(), 1e-9)
    }

    @Test fun `measuring a line off the queue returns to the next unmeasured item size (F-30, F-44)`() {
        val item = s.addItem(OutdoorAssets.byId("garage")!!, Vec2(0.0, 0.0))
        laser(3.4) // width; depth is next
        val line = s.addDistance(Vec2(-5.0, 0.0), Vec2(5.0, 5.0), AxisLock.FREE, origin = SlotOrigin.SKETCH)
        s.select(line.id)
        laser(8.0)
        assertEquals(item.depthSlot, s.state.value.activeSlotId)
    }

    @Test fun `fence posts follow custom gaps, then the spacing, with a post at both ends (F-46)`() {
        val f = s.addItem(OutdoorAssets.byId("fence_wood")!!, Vec2(0.0, 0.0))
        assertEquals(listOf(0.0, 2.5, 5.0, 7.5, 10.0), f.postOffsets(10.0))
        val custom = f.copy(gaps = listOf(1.63, 1.888))
        val p = custom.postOffsets(7.0)
        assertEquals(listOf(0.0, 1.63, 3.518, 6.018, 7.0), p.map { Math.round(it * 1000) / 1000.0 })
        assertEquals(listOf(0.0, 10.03), f.postOffsets(10.03).let { listOf(it.first(), it.last()) })
        assertEquals(5, f.postOffsets(10.03).size) // a 3 cm stub merges into the end post
        assertTrue(s.addItem(OutdoorAssets.byId("shed")!!, Vec2(0.0, 0.0)).postOffsets(3.0).isEmpty())
    }

    @Test fun `colours, fence posts and area names survive save and restore (F-46, F-47)`() {
        val f = s.addItem(OutdoorAssets.byId("fence_metal")!!, Vec2(1.0, 2.0))
        s.styleItem(f.id, 0xFF336699, 0.07, 2.4, listOf(1.5, 2.0))
        val area = s.addPolygon(listOf(Vec2(0.0, 0.0), Vec2(4.0, 0.0), Vec2(4.0, 3.0)))
        s.styleSlot(area.id, "Lawn north", 0xFF00AA00)
        val back = ProjectCodec.decode(ProjectCodec.encode(Project("a.dxf", "h", Tolerance.INTERIOR, s.state.value)))!!.state
        val i = back.items.single { it.id == f.id }
        assertEquals(0xFF336699, i.color); assertEquals(0.07, i.postSize); assertEquals(2.4, i.postSpacing); assertEquals(listOf(1.5, 2.0), i.gaps)
        assertEquals("Lawn north", back.slot(area.id)!!.label); assertEquals(0xFF00AA00, back.slot(area.id)!!.color)
    }

    @Test fun `shapes follow their outline at the item's size (F-44)`() {
        val t = s.addItem(OutdoorAssets.byId("trapezoid")!!, Vec2(10.0, 0.0))
        s.updateItem(t.id, "Bed", 4.0, 2.0, 0.0)
        val c = s.state.value.itemCorners(t.id)!!
        assertEquals(listOf(Vec2(8.0, -1.0), Vec2(12.0, -1.0), Vec2(11.2, 1.0), Vec2(8.8, 1.0)), c.map { Vec2(Math.round(it.x * 1e6) / 1e6, Math.round(it.y * 1e6) / 1e6) })
        val l = s.addItem(OutdoorAssets.byId("l_shape")!!, Vec2(0.0, 0.0))
        assertEquals(6, s.state.value.itemCorners(l.id)!!.size)
    }

    @Test fun `round items have one diameter slot`() {
        val tree = s.addItem(OutdoorAssets.byId("tree")!!, Vec2(0.0, 0.0))
        assertNull(tree.depthSlot)
        assertTrue(s.state.value.slot(tree.widthSlot)!!.label!!.endsWith("diameter"))
    }

    @Test fun `typing a size replaces the measurement, move and rotate keep the size, remove takes the slots along`() {
        val item = s.addItem(OutdoorAssets.byId("garage")!!, Vec2(0.0, 0.0))
        laser(3.2)
        s.updateItem(item.id, label = "Garage left", width = 3.5, depth = item.depth, rotationDeg = 90.0)
        val st = s.state.value
        assertTrue(st.readingsOf(item.widthSlot).isEmpty())
        assertEquals(3.5, st.itemSize(item.id)!!.first, 1e-9)
        assertEquals("Garage left · width", st.slot(item.widthSlot)!!.label)
        // rotated 90°: the width edge now runs along y
        val w = st.slot(item.widthSlot)!!
        assertEquals(0.0, w.points[1].x - w.points[0].x, 1e-9)

        s.moveItem(item.id, Vec2(5.0, 5.0), newUndoStep = true)
        s.moveItem(item.id, Vec2(6.0, 5.0), newUndoStep = false) // one drag = one undo step
        assertEquals(6.0, s.state.value.items.single().center.x, 1e-9)
        s.undo()
        assertEquals(0.0, s.state.value.items.single().center.x, 1e-9)

        s.removeItem(item.id)
        assertTrue(s.state.value.items.isEmpty())
        assertNull(s.state.value.slot(item.widthSlot))
    }

    @Test fun `items survive save and load`() {
        val item = s.addItem(OutdoorAssets.byId("trampoline")!!, Vec2(1.5, -2.0))
        s.updateItem(item.id, "Kids' trampoline", 3.66, 3.66, 12.5)
        laser(3.7)
        val p = Project("Sketch.dxf", "h", Tolerance.EXTERIOR, s.state.value)
        val back = ProjectCodec.decode(ProjectCodec.encode(p))!!
        assertEquals(p.state.items, back.state.items)
        val restored = MeasurementSession()
        restored.restore(back.state, back.tolerance)
        assertEquals(3.7, restored.state.value.itemSize(item.id)!!.first, 1e-9)
        // new ids continue after the saved item ids
        assertTrue(restored.addItem(OutdoorAssets.byId("tree")!!, Vec2(0.0, 0.0)).id != item.id)
    }

    @Test fun `catalogue has sensible outdoor sizes`() {
        assertTrue(OutdoorAssets.all.size >= 30)
        assertEquals(OutdoorAssets.all.size, OutdoorAssets.all.map { it.id }.toSet().size)
        // fences, walls and radiators are thin; a door's depth is its leaf, a line (0) until the user sets one
        OutdoorAssets.all.forEach {
            val minDepth = when (it.group) { AssetGroup.DOOR -> 0.0; AssetGroup.FENCE, AssetGroup.INTERIOR -> 0.03; else -> 0.3 }
            assertTrue(it.width in 0.3..30.0 && it.depth in minDepth..30.0, it.id)
        }
        assertNotNull(OutdoorAssets.byId("swing"))
    }

    @Test fun `restack moves an item above the next one and stops at the top (F-48)`() {
        val s = MeasurementSession()
        val a = s.addItem(OutdoorAssets.byId("square")!!, Vec2(0.0, 0.0)).id
        val b = s.addItem(OutdoorAssets.byId("square")!!, Vec2(5.0, 0.0)).id
        s.restack(a, up = true)
        assertEquals(listOf(b, a), s.state.value.items.map { it.id })
        s.restack(a, up = true)
        assertEquals(listOf(b, a), s.state.value.items.map { it.id })
    }

    @Test fun `north from a compass bearing along a wall, and back (F-50)`() {
        val o = Vec2(0.0, 0.0)
        // wall along +x reads east (90°): north is plan up
        assertEquals(90.0, northFromBearing(o, Vec2(5.0, 0.0), 90.0), 1e-9)
        // wall along +y reads 0°: north is plan up
        assertEquals(90.0, northFromBearing(o, Vec2(0.0, 3.0), 0.0), 1e-9)
        // wall along +x reads 47°: its bearing comes back as 47°, and the reverse direction as 227°
        val n = northFromBearing(o, Vec2(5.0, 0.0), 47.0)
        assertEquals(47.0, bearingOf(n, o, Vec2(5.0, 0.0)), 1e-9)
        assertEquals(227.0, bearingOf(n, Vec2(5.0, 0.0), o), 1e-9)
        // saved with the project
        val st = SessionState(northDeg = n)
        val back = ProjectCodec.decode(ProjectCodec.encode(Project("a.dxf", "h", Tolerance.custom(0.005), st)))
        assertEquals(n, back!!.state.northDeg!!, 1e-9)
    }

    @Test fun `compass smoothing takes the short way round north (F-51)`() {
        assertEquals(0.0, blendBearing(359.0, 1.0, 0.5), 1e-9)
        assertEquals(355.0, blendBearing(5.0, 345.0, 0.5), 1e-9)
        assertEquals(100.0, blendBearing(90.0, 110.0, 0.5), 1e-9)
    }

    @Test fun `site location is saved and handed to the AI prompt (F-52)`() {
        val s = MeasurementSession()
        s.setSite(GeoPoint(52.5200081, 13.4049539, 4.6))
        val back = ProjectCodec.decode(ProjectCodec.encode(Project("a.dxf", "h", Tolerance.custom(0.005), s.state.value)))!!
        assertEquals(52.5200081, back.state.site!!.lat, 1e-9)
        assertEquals(4.6, back.state.site!!.accuracyM!!, 1e-9)
        val prompt = Report.build(s.state.value, "a.dxf", Tolerance.custom(0.005), null, decimalComma = true, zone = java.time.ZoneOffset.UTC).aiPrompt
        assertTrue("52.520008, 13.404954" in prompt, prompt)
        assertTrue("±5 m" in prompt, prompt)
    }

    @Test fun `tolerance presets, custom value and old projects (F-37)`() {
        assertEquals(0.010, Tolerance.INTERIOR.metres, 1e-12)
        assertEquals(0.050, Tolerance.EXTERIOR.metres, 1e-12)
        val p = Project("a.dxf", "h", Tolerance.custom(0.0075), MeasurementSession().state.value)
        assertEquals(Tolerance.custom(0.0075), ProjectCodec.decode(ProjectCodec.encode(p))!!.tolerance)
        assertEquals(Tolerance.EXTERIOR, Tolerance.decode("exterior", "0.05"))
        // saved before the change: keeps its old 5 mm, now as a custom value
        assertEquals(Tolerance.custom(0.005), Tolerance.decode("BUILDING", null))
    }

    @Test fun `area sides are named after their area, not its id`() {
        val s = MeasurementSession()
        val a = s.addPolygon(listOf(Vec2(0.0, 0.0), Vec2(4.0, 0.0), Vec2(4.0, 3.0), Vec2(0.0, 3.0)), label = "Lawn", withSides = true)
        val side = s.state.value.slots.first { it.label == "${a.id} side 1" }
        assertEquals("Lawn side 1", s.state.value.nameOf(side))
    }

    @Test fun `unnamed lines are numbered, so the list and Layers name them alike (F-12, F-48)`() {
        val s = MeasurementSession()
        val a = s.addDistance(Vec2(0.0, 0.0), Vec2(1.0, 0.0), AxisLock.FREE)
        val b = s.addDistance(Vec2(0.0, 1.0), Vec2(1.0, 1.0), AxisLock.FREE)
        val st = s.state.value
        assertEquals("2-point distance 1", st.nameOf(st.slot(a.id)!!))
        assertEquals("2-point distance 2", st.nameOf(st.slot(b.id)!!))
    }

    @Test fun `moving a corner moves the area and its sides and updates the drawn values (F-54)`() {
        val s = MeasurementSession()
        val a = s.addPolygon(listOf(Vec2(0.0, 0.0), Vec2(4.0, 0.0), Vec2(4.0, 3.0), Vec2(0.0, 3.0)), label = "Lawn", withSides = true)
        assertEquals(4, s.movePoint(Vec2(4.0, 3.0), Vec2(4.0, 5.0))) // the area, sides 2 and 3, diagonal 1–3
        val st = s.state.value
        assertEquals(16.0, st.slot(a.id)!!.drawnArea!!, 1e-9) // trapezoid (3 + 5) / 2 × 4
        assertEquals(5.0, st.slots.first { it.label == "${a.id} side 2" }.drawnValue, 1e-9)
        s.undo()
        assertEquals(12.0, s.state.value.slot(a.id)!!.drawnArea!!, 1e-9)
        s.removeArea(a.id)
        assertTrue(s.state.value.slots.isEmpty())
    }

    @Test fun `using a measured side redraws the area to fit it (F-55)`() {
        val s = MeasurementSession()
        val a = s.addPolygon(listOf(Vec2(0.0, 0.0), Vec2(4.0, 0.0), Vec2(4.0, 3.0), Vec2(0.0, 3.0)), label = "Lawn", withSides = true)
        val side2 = s.state.value.slots.first { it.label == "${a.id} side 2" }
        s.addManualReading(side2.id, "5", LengthUnit.M)
        assertEquals(SlotStatus.CONFLICT, s.state.value.slot(side2.id)!!.status)
        assertTrue(s.applyMeasurement(side2.id))
        val st = s.state.value
        assertEquals(20.0, st.slot(a.id)!!.drawnArea!!, 1e-9) // still square corners: 4 × 5
        assertEquals(SlotStatus.OK, st.slot(side2.id)!!.status)
        assertEquals(5.0, st.slots.first { it.label == "${a.id} side 4" }.drawnValue, 1e-9)
        s.undo() // one step back
        assertEquals(12.0, s.state.value.slot(a.id)!!.drawnArea!!, 1e-9)
    }

    @Test fun `a measured diagonal decides the corner (F-55)`() {
        val s = MeasurementSession()
        val a = s.addPolygon(listOf(Vec2(0.0, 0.0), Vec2(4.0, 0.0), Vec2(4.0, 3.0), Vec2(0.0, 3.0)), withSides = true)
        val diag = s.state.value.slots.first { it.label == "${a.id} diagonal 1–3" }
        s.addManualReading(diag.id, "5,5", LengthUnit.M) // sides stay 4 and 3: corner 2 opens past 90°
        assertTrue(s.applyMeasurement(diag.id))
        val p = s.state.value.slot(a.id)!!.points
        assertEquals(5.5, p[0].distanceTo(p[2]), 1e-9)
        assertEquals(3.0, p[1].distanceTo(p[2]), 1e-9)
    }

    @Test fun `a lone line keeps its start and direction (F-55)`() {
        val s = MeasurementSession()
        val l = s.addDistance(Vec2(0.0, 0.0), Vec2(3.0, 4.0), dev.btcad.geometry.AxisLock.FREE)
        s.addManualReading(l.id, "10", LengthUnit.M)
        assertTrue(s.applyMeasurement(l.id))
        assertEquals(Vec2(6.0, 8.0), s.state.value.slot(l.id)!!.points[1])
    }

    @Test fun `the closing side closes the last triangle, impossible lengths change nothing (F-55)`() {
        val s = MeasurementSession()
        val a = s.addPolygon(listOf(Vec2(0.0, 0.0), Vec2(4.0, 0.0), Vec2(4.0, 3.0), Vec2(0.0, 3.0)), withSides = true)
        val last = s.state.value.slots.first { it.label == "${a.id} side 4" }
        s.addManualReading(last.id, "4", LengthUnit.M)
        assertTrue(s.applyMeasurement(last.id))
        val p = s.state.value.slot(a.id)!!.points
        assertEquals(4.0, p[3].distanceTo(p[0]), 1e-9)
        // 30 m between corners 1 and 3 of a 4 × 3 box cannot be built: nothing moves
        val diag = s.state.value.slots.first { it.label == "${a.id} diagonal 1–3" }
        s.addManualReading(diag.id, "30", LengthUnit.M)
        val before = s.state.value.slot(a.id)!!.points
        assertFalse(s.applyMeasurement(diag.id))
        assertEquals(before, s.state.value.slot(a.id)!!.points)
    }
}
