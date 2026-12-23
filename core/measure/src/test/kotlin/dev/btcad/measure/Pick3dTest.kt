package dev.btcad.measure

import dev.btcad.geometry.AxisLock
import dev.btcad.geometry.Vec2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** F-64: lines and points are picked and measured in the 3D view like on the plan. */
class Pick3dTest {
    private val s = MeasurementSession(now = { 1L })
    private val at = Vec2(500_000.0, 5_000_000.0) // UTM-sized: picks come back in world coordinates

    @Test fun `a tap straight down on a bed hits its top, in world coordinates`() {
        val bed = s.addItem(OutdoorAssets.byId("bed_double")!!, at)
        val m = s.state.value.model3d()!!
        val hit = m.pick(doubleArrayOf(0.1, 0.2, 10.0), doubleArrayOf(0.0, 0.0, -1.0))!!
        assertEquals(bed.id, hit.itemId)
        assertEquals(bed.height3d(), hit.z, 1e-9)
        assertEquals(at.x + 0.1, hit.at.x, 1e-9)
        assertEquals(at.y + 0.2, hit.at.y, 1e-9)
    }

    @Test fun `a tap beside every solid lands on the ground`() {
        s.addItem(OutdoorAssets.byId("bed_double")!!, at)
        val hit = s.state.value.model3d()!!.pick(doubleArrayOf(10.0, 0.0, 5.0), doubleArrayOf(0.0, 0.0, -1.0))!!
        assertNull(hit.itemId)
        assertEquals(0.0, hit.z, 1e-9)
        assertEquals(at.x + 10.0, hit.at.x, 1e-9)
    }

    @Test fun `a slanted ray takes the nearest face, and a ray into the sky picks nothing`() {
        val bed = s.addItem(OutdoorAssets.byId("bed_double")!!, at)
        val m = s.state.value.model3d()!!
        val hit = m.pick(doubleArrayOf(-5.0, 0.0, 0.3), doubleArrayOf(1.0, 0.0, 0.0))!! // level, from the west
        assertEquals(bed.id, hit.itemId)
        assertEquals(at.x - bed.width / 2, hit.at.x, 1e-9)
        assertNull(m.pick(doubleArrayOf(0.0, 0.0, 1.0), doubleArrayOf(0.0, 0.3, 1.0)))
    }

    @Test fun `a plan line with no items still makes a model, drawn as a ribbon on the ground`() {
        val line = s.addDistance(at, at + Vec2(3.0, 0.0), AxisLock.FREE)
        val m = s.state.value.model3d()!!
        val r = m.lines.single()
        assertEquals(line.id, r.itemId)
        assertTrue((0 until r.positions.size / 3).all { r.positions[it * 3 + 2] == LINE_Z })
        val xs = (0 until r.positions.size / 3).map { r.positions[it * 3] }
        assertEquals(3.0, xs.max() - xs.min(), 1e-9)
    }

    @Test fun `item sizes are not ribbons until selected, then they run along the item's top`() {
        val bed = s.addItem(OutdoorAssets.byId("bed_double")!!, at)
        s.select(null)
        assertTrue(s.state.value.model3d()!!.lines.isEmpty())
        s.select(bed.widthSlot)
        val r = s.state.value.model3d()!!.lines.single()
        assertEquals(bed.widthSlot, r.itemId)
        assertTrue((0 until r.positions.size / 3).all { r.positions[it * 3 + 2] > bed.height3d() })
    }
}
