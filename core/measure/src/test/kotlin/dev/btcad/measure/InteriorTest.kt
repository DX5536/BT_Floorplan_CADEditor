package dev.btcad.measure

import dev.btcad.geometry.Vec2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** F-57 wall thickness, F-58 door symbols, F-59 door snapping, F-60 furniture. */
class InteriorTest {
    private val s = MeasurementSession(now = { 1L })
    private fun asset(id: String) = OutdoorAssets.byId(id)!!

    @Test fun `offsetting a counter-clockwise rectangle moves every side inwards`() {
        val inner = offsetPolygon(corners(Vec2(0.0, 0.0), 4.0, 2.0, 0.0), 0.1)
        assertEquals(Vec2(-1.9, -0.9).x, inner[0].x, 1e-9)
        assertEquals(-0.9, inner[0].y, 1e-9)
        assertEquals(1.9, inner[2].x, 1e-9)
        assertEquals(0.9, inner[2].y, 1e-9)
    }

    @Test fun `a house keeps its outer size, a room its inner size`() {
        val house = s.addItem(asset("house"), Vec2(0.0, 0.0))
        val (hOut, hIn) = s.state.value.itemWalls(house.id)!!
        assertEquals(5.0, hOut[2].x, 1e-9)
        assertEquals(5.0 - 0.365, hIn[2].x, 1e-9)
        val room = s.addItem(asset("room"), Vec2(20.0, 0.0))
        val (rOut, rIn) = s.state.value.itemWalls(room.id)!!
        assertEquals(22.0, rIn[2].x, 1e-9)
        assertEquals(22.0 + 0.115, rOut[2].x, 1e-9)
    }

    @Test fun `a door snaps into the middle of the nearest wall and takes its thickness`() {
        s.addItem(asset("house"), Vec2(0.0, 0.0))
        val door = s.addItem(asset("door"), Vec2(1.0, -4.3), snapRadius = 1.0)
        assertEquals(1.0, door.center.x, 1e-9)
        assertEquals(-4.0 + 0.365 / 2, door.center.y, 1e-9) // bottom wall, inside the outline
        assertEquals(0.0, door.rotationDeg, 1e-9)
        assertEquals(0.365, door.wallThickness!!, 1e-9)
        assertNull(door.depthSlot)
        assertEquals(0.0, door.depth) // a line, until the user gives the leaf a thickness
    }

    @Test fun `a door never hangs over a wall end`() {
        s.addItem(asset("garage"), Vec2(0.0, 0.0)) // 3 × 6, bottom wall from x −1,5 to 1,5
        val door = s.addItem(asset("garage_sectional"), Vec2(1.4, -3.1), snapRadius = 1.0) // 2,5 m wide
        assertEquals(1.5 - 1.25, door.center.x, 1e-9)
    }

    @Test fun `a door jamb snaps onto the end of a line drawn along the wall (F-59)`() {
        s.addItem(asset("house"), Vec2(0.0, 0.0)) // bottom wall y −4, from x −5
        s.addDistance(Vec2(-5.0, -4.0), Vec2(-4.82, -4.0), dev.btcad.geometry.AxisLock.FREE) // 18 cm from the corner
        val door = s.addItem(asset("door"), Vec2(-4.3, -4.2), snapRadius = 0.3)
        val half = s.state.value.itemSize(door.id)!!.first / 2
        assertEquals(-4.82 + half, door.center.x, 1e-9) // left jamb exactly on the line's end
        // dropped further along the wall, it is left where it was put
        s.moveItem(door.id, Vec2(-2.0, -4.2), newUndoStep = true, snapRadius = 0.3)
        assertEquals(-2.0, s.state.value.items.first { it.id == door.id }.center.x, 1e-9)
    }

    @Test fun `furniture dragged near a room corner sits exactly in it`() {
        s.addItem(asset("room"), Vec2(0.0, 0.0)) // 4 × 3,5: bottom-left corner at (−2, −1,75)
        val w = s.addItem(asset("wardrobe"), Vec2(5.0, 5.0)) // 1,5 × 0,6
        s.moveItem(w.id, Vec2(-1.2, -1.41), newUndoStep = true, snapRadius = 0.3)
        assertEquals(Vec2(-1.25, -1.45).x, s.state.value.items.first { it.id == w.id }.center.x, 1e-9)
        assertEquals(-1.45, s.state.value.items.first { it.id == w.id }.center.y, 1e-9)
        s.moveItem(w.id, Vec2(0.0, 0.0), newUndoStep = true, snapRadius = 0.3) // nothing within reach: stays
        assertEquals(Vec2(0.0, 0.0), s.state.value.items.first { it.id == w.id }.center)
    }

    @Test fun `far from walls, or with snapping off, a door stays where it was put`() {
        s.addItem(asset("house"), Vec2(0.0, 0.0))
        val door = s.addItem(asset("door"), Vec2(0.0, -10.0), snapRadius = 1.0)
        assertEquals(Vec2(0.0, -10.0), door.center)
        assertEquals(0.0, door.wallThickness)
        s.buildItem(door.id, 0.0, 2.01, flipHinge = false, flipSwing = false, snap = false)
        s.moveItem(door.id, Vec2(0.5, -4.1), newUndoStep = true, snapRadius = 1.0)
        assertEquals(Vec2(0.5, -4.1), s.state.value.items.first { it.id == door.id }.center)
    }

    @Test fun `a hinged door draws its leaf and a quarter arc back to the far jamb`() {
        val sym = doorSymbol(DoorKind.HINGED, 0.9, 0.24, 0.0, flipHinge = false, flipSwing = false)
        val arc = sym.last().points
        assertEquals(-0.45, arc.first().x, 1e-9) // starts at the open leaf's tip
        assertEquals(0.12 + 0.9, arc.first().y, 1e-9)
        assertEquals(0.45, arc.last().x, 1e-9) // ends at the closed position
        assertEquals(0.12, arc.last().y, 1e-9)
        // flipped swing opens to the other side of the wall
        val flipped = doorSymbol(DoorKind.HINGED, 0.9, 0.24, 0.0, flipHinge = true, flipSwing = true).last().points
        assertTrue(flipped.all { it.y <= -0.12 + 1e-9 })
        assertEquals(-0.45, flipped.last().x, 1e-9)
    }

    @Test fun `every door and piece of furniture has a size and a height`() {
        val inside = OutdoorAssets.all.filter { it.group == AssetGroup.DOOR || it.group == AssetGroup.INTERIOR }
        assertTrue(inside.size >= 30)
        inside.forEach { assertTrue(it.width > 0 && it.height != null, it.id) }
        OutdoorAssets.all.filter { it.group == AssetGroup.DOOR }.forEach { assertTrue(it.door != null, it.id) }
    }

    @Test fun `walls, height and door options survive save and load`() {
        s.addItem(asset("house"), Vec2(0.0, 0.0))
        val door = s.addItem(asset("sliding_door"), Vec2(0.0, -4.2), snapRadius = 1.0)
        s.buildItem(door.id, door.wallThickness, 2.1, flipHinge = true, flipSwing = true, snap = false)
        val back = ProjectCodec.decode(ProjectCodec.encode(Project("p.dxf", "h", Tolerance.EXTERIOR, s.state.value)))!!
        assertEquals(s.state.value.items, back.state.items)
    }
}
