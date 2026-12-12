package dev.btcad.geometry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** F-42: with the angle locked, the far point only slides along the ray. */
class AngleLockTest {
    @Test fun `cursor is projected onto the locked ray, never behind the origin`() {
        val p = projectOnRay(Vec2(1.0, 1.0), 45.0, Vec2(3.0, 1.0))
        assertEquals(2.0, p.x, 1e-9)
        assertEquals(2.0, p.y, 1e-9)
        assertEquals(Vec2(1.0, 1.0), projectOnRay(Vec2(1.0, 1.0), 45.0, Vec2(-5.0, -5.0)))
    }

    @Test fun `bearing runs counter-clockwise from east`() {
        assertEquals(90.0, bearingDeg(Vec2(0.0, 0.0), Vec2(0.0, 2.0)), 1e-9)
        assertEquals(315.0, bearingDeg(Vec2(0.0, 0.0), Vec2(1.0, -1.0)), 1e-9)
    }

    @Test fun `point in polygon, concave L included (F-47)`() {
        val l = listOf(Vec2(0.0, 0.0), Vec2(4.0, 0.0), Vec2(4.0, 2.0), Vec2(2.0, 2.0), Vec2(2.0, 4.0), Vec2(0.0, 4.0))
        org.junit.jupiter.api.Assertions.assertTrue(Polygon.contains(l, Vec2(1.0, 3.0)))
        org.junit.jupiter.api.Assertions.assertFalse(Polygon.contains(l, Vec2(3.0, 3.0)))
        org.junit.jupiter.api.Assertions.assertFalse(Polygon.contains(l, Vec2(-1.0, 1.0)))
    }
}
