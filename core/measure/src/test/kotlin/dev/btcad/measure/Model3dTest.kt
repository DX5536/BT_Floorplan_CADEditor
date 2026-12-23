package dev.btcad.measure

import dev.btcad.geometry.Vec2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** F-63 3D view: walls extruded with door openings, items at their height, coordinates around a local origin. */
class Model3dTest {
    private val s = MeasurementSession(now = { 1L })
    private fun asset(id: String) = OutdoorAssets.byId(id)!!
    private fun Solid.zs() = positions.indices.filter { it % 3 == 2 }.map { positions[it] }
    private fun Solid.volume(): Double { // divergence theorem: only right if every face winds outwards
        var v = 0.0
        for (t in 0 until triangleCount) {
            val (a, b, c) = (0..2).map { k -> indices[t * 3 + k] * 3 }
            v += positions[a] * (positions[b + 1] * positions[c + 2] - positions[b + 2] * positions[c + 1]) -
                positions[a + 1] * (positions[b] * positions[c + 2] - positions[b + 2] * positions[c]) +
                positions[a + 2] * (positions[b] * positions[c + 1] - positions[b + 1] * positions[c])
        }
        return v / 6
    }

    @Test fun `an empty sketch has no model`() = assertNull(s.state.value.model3d())

    @Test fun `a bed is a closed box at its height, centred on the local origin`() {
        s.addItem(asset("bed_double"), Vec2(500_000.0, 5_000_000.0)) // UTM-sized world coordinates
        val m = s.state.value.model3d()!!
        val bed = m.solids.single()
        val h = asset("bed_double").height ?: s.state.value.items.single().height3d()
        assertEquals(h, bed.zs().max(), 1e-9)
        assertTrue(bed.positions.all { kotlin.math.abs(it) < 10 })
        val item = s.state.value.items.single()
        assertEquals(item.width * item.depth * h, bed.volume(), 1e-6)
    }

    @Test fun `a room's walls stand to its height around the inside size`() {
        s.addItem(asset("room"), Vec2(0.0, 0.0)) // 4 × 3,5 inside, 0,115 walls outside, 2,5 high
        val wall = s.state.value.model3d()!!.solids.single()
        assertEquals(2.5, wall.zs().max(), 1e-9)
        val t = 0.115
        assertEquals(((4 + 2 * t) * (3.5 + 2 * t) - 4 * 3.5) * 2.5, wall.volume(), 1e-6)
    }

    @Test fun `a door cuts its opening and leaves a lintel above it`() {
        s.addItem(asset("room"), Vec2(0.0, 0.0))
        val before = s.state.value.model3d()!!.solids.single().volume()
        val door = s.addItem(asset("door"), Vec2(0.5, -1.9), snapRadius = 1.0)
        val m = s.state.value.model3d()!!
        val h = door.height3d()
        val wall = m.solids.first { it.itemId != door.id }
        assertEquals(before - door.width * 0.115 * h, wall.volume(), 1e-6)
        val leaf = m.solids.single { it.itemId == door.id } // a closed leaf, 4 cm while the door is a line
        assertEquals(door.width * 0.04 * h, leaf.volume(), 1e-6)
    }

    @Test fun `a flat shape is a thin plate`() {
        s.addItem(asset("rect"), Vec2(0.0, 0.0))
        assertEquals(0.02, s.state.value.model3d()!!.solids.single().zs().max(), 1e-9)
    }
}
