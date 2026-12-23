package dev.btcad.geometry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SnapEngineTest {
    private val o = Vec2(547900.0, 5809800.0)
    private fun p(x: Double, y: Double) = o + Vec2(x, y)

    // Rectangle "house" 10 x 8 and a fence line crossing at y = 4
    private val engine = SnapEngine(
        listOf(
            Shape(id = "house", points = listOf(p(0.0, 0.0), p(10.0, 0.0), p(10.0, 8.0), p(0.0, 8.0)), closed = true),
            Shape(id = "fence", points = listOf(p(-5.0, 4.0), p(15.0, 4.0)), closed = false),
            Shape(id = "tree", points = emptyList(), closed = false, center = p(20.0, 20.0)),
        ),
    )

    @Test fun `snaps to vertex before midpoint`() {
        val s = engine.snap(p(10.05, 0.04), radius = 0.2)
        assertNotNull(s); s!!
        assertEquals(SnapKind.ENDPOINT, s.kind)
        assertEquals(p(10.0, 0.0), s.point)
        assertEquals("house", s.shapeId)
        assertEquals(1, s.vertexIndex)
    }

    @Test fun `snaps to midpoint`() {
        val s = engine.snap(p(5.05, 0.05), radius = 0.2)!!
        assertEquals(SnapKind.MIDPOINT, s.kind)
        assertEquals(p(5.0, 0.0), s.point)
    }

    @Test fun `snaps to intersection of fence and house wall`() {
        val s = engine.snap(p(10.1, 4.1), radius = 0.3)!!
        assertEquals(SnapKind.INTERSECTION, s.kind)
        assertEquals(10.0, (s.point - o).x, 1e-9)
        assertEquals(4.0, (s.point - o).y, 1e-9)
    }

    @Test fun `snaps to circle centre`() {
        val s = engine.snap(p(20.1, 19.9), radius = 0.3)!!
        assertEquals(SnapKind.CENTER, s.kind)
    }

    @Test fun `falls back to nearest on line`() {
        val s = engine.snap(p(2.7, 8.1), radius = 0.2)!!
        assertEquals(SnapKind.NEAREST, s.kind)
        assertEquals(8.0, (s.point - o).y, 1e-9)
    }

    @Test fun `nothing within radius`() {
        assertNull(engine.snap(p(5.0, 6.0), radius = 0.2))
    }

    @Test fun `preview prefers snap point, else axis lock (F-06)`() {
        val first = p(0.0, 0.0)
        // near the far corner: snaps to it
        val a = engine.preview(first, p(10.1, 8.05), radius = 0.3, axisTolDeg = 4.0)
        assertEquals(SnapKind.ENDPOINT, a.snap?.kind)
        // free area, almost horizontal: axis lock horizontal
        val b = engine.preview(first, p(30.0, 1.0), radius = 0.3, axisTolDeg = 4.0)
        assertNull(b.snap)
        assertEquals(AxisLock.HORIZONTAL, b.lock)
        assertEquals(0.0, (b.end - o).y, 1e-9)
        // free area, diagonal: free
        val c = engine.preview(first, p(30.0, 25.0), radius = 0.3, axisTolDeg = 4.0)
        assertEquals(AxisLock.FREE, c.lock)
    }

    @Test fun `own lines on top of the drawing index snap to where they cross it`() {
        val drawing = SnapEngine(listOf(Shape("wall", listOf(Vec2(0.0, 0.0), Vec2(10.0, 0.0)), false)))
        val own = SnapEngine(listOf(Shape("slot:S1", listOf(Vec2(5.0, -5.0), Vec2(5.0, 5.0)), false)), base = drawing)
        val s = own.snap(Vec2(5.1, 0.1), radius = 0.5)!!
        assertEquals(SnapKind.INTERSECTION, s.kind)
        assertEquals(Vec2(5.0, 0.0), s.point)
        assertEquals(2, own.edgeDirectionsNear(Vec2(5.0, 0.0), 0.5).size)
    }
}
