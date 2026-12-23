package dev.btcad.geometry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.math.sqrt

class GeometryTest {
    private val eps = 1e-9

    // UTM-sized coordinates like the sample Lageplan (N-02): precision must survive.
    private val base = Vec2(547903.04, 5809853.904)

    @Test fun `distance keeps millimetre precision at UTM magnitudes`() {
        val b = base + Vec2(1.575, 0.0)
        assertEquals(1.575, base.distanceTo(b), 1e-9)
    }

    @Test fun `nearest point on segment clamps to ends`() {
        val s = Segment(Vec2(0.0, 0.0), Vec2(10.0, 0.0))
        assertEquals(Vec2(3.0, 0.0), s.nearestPoint(Vec2(3.0, 5.0)))
        assertEquals(Vec2(10.0, 0.0), s.nearestPoint(Vec2(15.0, 2.0)))
    }

    @Test fun `segment intersection`() {
        val a = Segment(Vec2(0.0, 0.0), Vec2(10.0, 10.0))
        val b = Segment(Vec2(0.0, 10.0), Vec2(10.0, 0.0))
        assertEquals(Vec2(5.0, 5.0), a.intersect(b))
        assertNull(a.intersect(Segment(Vec2(20.0, 0.0), Vec2(30.0, 0.0))))
    }

    @Test fun `polygon area and perimeter (F-10)`() {
        val square = listOf(Vec2(0.0, 0.0), Vec2(4.0, 0.0), Vec2(4.0, 3.0), Vec2(0.0, 3.0))
        assertEquals(12.0, Polygon.area(square), eps)
        assertEquals(14.0, Polygon.perimeter(square), eps)
        // orientation independent
        assertEquals(12.0, Polygon.area(square.reversed()), eps)
        // same square shifted to UTM
        assertEquals(12.0, Polygon.area(square.map { it + base }), 1e-6)
    }

    @Test fun `diagonals needed to fix an n-gon`() {
        assertEquals(0, Polygon.diagonalsNeeded(3))
        assertEquals(1, Polygon.diagonalsNeeded(4))
        assertEquals(3, Polygon.diagonalsNeeded(6))
    }

    @Test fun `area from measured sides and diagonals (fan triangulation)`() {
        // 3x4 rectangle: sides 3,4,3,4 diagonal 5 from vertex 0 to 2
        val area = Polygon.areaFromFan(sides = listOf(4.0, 3.0, 4.0, 3.0), diagonalsFromFirst = listOf(5.0))
        assertEquals(12.0, area, 1e-9)
    }

    @Test fun `heron`() {
        assertEquals(6.0, Polygon.heron(3.0, 4.0, 5.0), eps)
    }

    @Test fun `axis lock projections (F-06)`() {
        val from = Vec2(0.0, 0.0)
        assertEquals(Vec2(5.0, 0.0), AxisLock.HORIZONTAL.project(from, Vec2(5.0, 0.3), ref = null))
        assertEquals(Vec2(0.0, 5.0), AxisLock.VERTICAL.project(from, Vec2(0.2, 5.0), ref = null))
        val ref = Vec2(1.0, 1.0) // 45°
        val p = AxisLock.PARALLEL.project(from, Vec2(3.0, 2.8), ref)
        assertEquals(p.x, p.y, 1e-9)
        val q = AxisLock.PERPENDICULAR.project(from, Vec2(3.0, -2.8), ref)
        assertEquals(q.x, -q.y, 1e-9)
    }

    @Test fun `heron with sqrt`() {
        assertEquals(sqrt(3.0) / 4, Polygon.heron(1.0, 1.0, 1.0), eps)
    }

    @Test fun `area of an L-shape subtracts the fan triangle outside the shape`() {
        // 2x2 minus 1x1 = 3, corners (2,0),(2,1),(1,1),(1,2),(0,2),(0,0); triangle (2,0),(1,1),(1,2) is concave
        val p = listOf(Vec2(2.0, 0.0), Vec2(2.0, 1.0), Vec2(1.0, 1.0), Vec2(1.0, 2.0), Vec2(0.0, 2.0), Vec2(0.0, 0.0))
        val sides = p.indices.map { p[it].distanceTo(p[(it + 1) % p.size]) }
        val diags = (2 until p.size - 1).map { p[0].distanceTo(p[it]) }
        val turns = (1 until p.size - 1).map { k -> if ((p[k] - p[0]).cross(p[k + 1] - p[0]) >= 0) 1 else -1 }
        assertEquals(3.0, Polygon.areaFromFan(sides, diags, turns), 1e-9)
    }
}
