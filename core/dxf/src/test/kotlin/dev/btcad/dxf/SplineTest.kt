package dev.btcad.dxf

import dev.btcad.geometry.Vec2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.hypot
import kotlin.math.sqrt

/** F-01: SPLINE entities are drawn (text-to-cad writes room names as spline outlines). */
class SplineTest {
    private fun dxf(insUnits: Int? = null, vararg entities: String): ByteArray = buildString {
        append("0\nSECTION\n2\nHEADER\n9\n\$ACADVER\n1\nAC1015\n")
        if (insUnits != null) append("9\n\$INSUNITS\n70\n$insUnits\n")
        append("0\nENDSEC\n0\nSECTION\n2\nENTITIES\n")
        entities.forEach { append(it) }
        append("0\nENDSEC\n0\nEOF\n")
    }.toByteArray()

    private fun spline(
        degree: Int, knots: List<Double>, control: List<Vec2>, weights: List<Double> = emptyList(),
        fit: List<Vec2> = emptyList(), flags: Int = 8,
    ) = buildString {
        append("0\nSPLINE\n5\n2A\n8\nNOTE\n70\n$flags\n71\n$degree\n72\n${knots.size}\n73\n${control.size}\n74\n${fit.size}\n")
        knots.forEach { append("40\n$it\n") }
        weights.forEach { append("41\n$it\n") }
        control.forEach { append("10\n${it.x}\n20\n${it.y}\n30\n0.0\n") }
        fit.forEach { append("11\n${it.x}\n21\n${it.y}\n31\n0.0\n") }
    }

    private fun near(points: List<Vec2>, p: Vec2) = points.minOf { hypot(it.x - p.x, it.y - p.y) }

    @Test fun `cubic spline is flattened along the curve, from first to last control point`() {
        val doc = DxfReader.read(dxf(null, spline(3, listOf(0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 1.0, 1.0),
            listOf(Vec2(0.0, 0.0), Vec2(1.0, 2.0), Vec2(3.0, 2.0), Vec2(4.0, 0.0)))))
        val s = doc.entities.filterIsInstance<Spline>().single()
        assertEquals("2A", s.handle)
        assertEquals("NOTE", s.layer)
        assertEquals(Vec2(0.0, 0.0), s.points.first())
        assertEquals(Vec2(4.0, 0.0), s.points.last())
        // Bézier midpoint: (0 + 3·1 + 3·3 + 4) / 8 = 2, (3·2 + 3·2) / 8 = 1.5
        assertTrue(near(s.points, Vec2(2.0, 1.5)) < 0.01)
        assertTrue(s.points.size >= 8)
        assertTrue(doc.unsupported.isEmpty())
    }

    @Test fun `rational spline honours weights - a quarter circle stays on the circle`() {
        val w = sqrt(2.0) / 2
        val doc = DxfReader.read(dxf(null, spline(2, listOf(0.0, 0.0, 0.0, 1.0, 1.0, 1.0),
            listOf(Vec2(1.0, 0.0), Vec2(1.0, 1.0), Vec2(0.0, 1.0)), weights = listOf(1.0, w, 1.0), flags = 8 or 4)))
        val s = doc.entities.filterIsInstance<Spline>().single()
        s.points.forEach { assertEquals(1.0, hypot(it.x, it.y), 1e-9) }
    }

    @Test fun `a spline with fit points only runs through them`() {
        val fit = listOf(Vec2(0.0, 0.0), Vec2(1.0, 1.0), Vec2(2.0, 0.0))
        val s = DxfReader.read(dxf(null, spline(3, emptyList(), emptyList(), fit = fit))).entities.filterIsInstance<Spline>().single()
        fit.forEach { assertTrue(near(s.points, it) < 1e-9) }
    }

    @Test fun `closed flag is kept and units scale like other entities`() {
        val doc = DxfReader.read(dxf(4, spline(1, listOf(0.0, 0.0, 1.0, 2.0, 3.0, 3.0),
            listOf(Vec2(0.0, 0.0), Vec2(1000.0, 0.0), Vec2(1000.0, 1000.0), Vec2(0.0, 1000.0)), flags = 8 or 1)))
        val s = doc.flatten().filterIsInstance<Spline>().single()
        assertTrue(s.closed)
        assertEquals(1.0, s.keyPoints().maxOf { it.x }, 1e-9) // mm → m
        assertFalse(s.points.isEmpty())
    }

    @Test fun `broken spline data is skipped, not a crash`() {
        val doc = DxfReader.read(dxf(null, spline(3, listOf(0.0, 1.0), listOf(Vec2(0.0, 0.0), Vec2(1.0, 1.0)))))
        val s = doc.entities.filterIsInstance<Spline>().singleOrNull()
        // too few knots for degree 3: fall back to the control polygon rather than throwing
        assertEquals(listOf(Vec2(0.0, 0.0), Vec2(1.0, 1.0)), s?.points)
    }
}
