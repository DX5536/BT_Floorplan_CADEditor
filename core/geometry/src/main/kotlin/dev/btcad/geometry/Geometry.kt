package dev.btcad.geometry

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/** World-space point in metres. Always Double: site plans use UTM coordinates (N-02). */
public data class Vec2(val x: Double, val y: Double) {
    public operator fun plus(o: Vec2): Vec2 = Vec2(x + o.x, y + o.y)
    public operator fun minus(o: Vec2): Vec2 = Vec2(x - o.x, y - o.y)
    public operator fun times(s: Double): Vec2 = Vec2(x * s, y * s)
    public infix fun dot(o: Vec2): Double = x * o.x + y * o.y
    public infix fun cross(o: Vec2): Double = x * o.y - y * o.x
    public val length: Double get() = hypot(x, y)
    public fun distanceTo(o: Vec2): Double = hypot(x - o.x, y - o.y)
    public fun normalized(): Vec2 = length.let { if (it == 0.0) this else Vec2(x / it, y / it) }
    public fun perpendicular(): Vec2 = Vec2(-y, x)

    public companion object {
        public val ZERO: Vec2 = Vec2(0.0, 0.0)
    }
}

public data class Segment(val a: Vec2, val b: Vec2) {
    public val length: Double get() = a.distanceTo(b)
    public val midpoint: Vec2 get() = Vec2((a.x + b.x) / 2, (a.y + b.y) / 2)
    public val direction: Vec2 get() = b - a

    public fun nearestPoint(p: Vec2): Vec2 {
        val d = direction
        val len2 = d dot d
        if (len2 == 0.0) return a
        val t = (((p - a) dot d) / len2).coerceIn(0.0, 1.0)
        return a + d * t
    }

    /** Proper or touching intersection of two segments, or null. Computed relative to [a] to keep precision. */
    public fun intersect(o: Segment): Vec2? {
        val r = direction
        val s = o.direction
        val denom = r cross s
        if (abs(denom) < 1e-12) return null
        val qp = o.a - a
        val t = (qp cross s) / denom
        val u = (qp cross r) / denom
        val tol = 1e-9
        if (t < -tol || t > 1 + tol || u < -tol || u > 1 + tol) return null
        return a + r * t
    }
}

/** Bounding box in world space. */
public data class Box(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double) {
    public val width: Double get() = maxX - minX
    public val height: Double get() = maxY - minY
    public val min: Vec2 get() = Vec2(minX, minY)
    public val center: Vec2 get() = Vec2((minX + maxX) / 2, (minY + maxY) / 2)

    public fun union(o: Box): Box = Box(minOf(minX, o.minX), minOf(minY, o.minY), max(maxX, o.maxX), max(maxY, o.maxY))

    public companion object {
        public fun of(points: Iterable<Vec2>): Box? {
            var b: Box? = null
            for (p in points) b = b?.union(Box(p.x, p.y, p.x, p.y)) ?: Box(p.x, p.y, p.x, p.y)
            return b
        }
    }
}

public object Polygon {
    /** Shoelace area, computed relative to the first vertex so UTM offsets don't cost precision. */
    /** Even-odd test: true when [p] lies inside the closed [poly]. */
    public fun contains(poly: List<Vec2>, p: Vec2): Boolean {
        var hit = false
        for (i in poly.indices) {
            val a = poly[i]; val b = poly[(i + 1) % poly.size]
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) hit = !hit
        }
        return hit
    }

    public fun area(points: List<Vec2>): Double {
        if (points.size < 3) return 0.0
        val o = points[0]
        var sum = 0.0
        for (i in points.indices) {
            val p = points[i] - o
            val q = points[(i + 1) % points.size] - o
            sum += p cross q
        }
        return abs(sum) / 2
    }

    public fun perimeter(points: List<Vec2>): Double =
        points.indices.sumOf { points[it].distanceTo(points[(it + 1) % points.size]) }

    /** Diagonals needed to fix the shape of an n-gon from its side lengths (F-10). */
    public fun diagonalsNeeded(n: Int): Int = max(0, n - 3)

    public fun heron(a: Double, b: Double, c: Double): Double {
        val s = (a + b + c) / 2
        return sqrt(max(0.0, s * (s - a) * (s - b) * (s - c)))
    }

    /**
     * Area of a convex-ish polygon from measured lengths: [sides] s0..s(n-1) where s_i joins vertex i to i+1,
     * and [diagonalsFromFirst] d_2..d_(n-2) from vertex 0 to vertex k. Fan triangulation from vertex 0.
     */
    public fun areaFromFan(sides: List<Double>, diagonalsFromFirst: List<Double>, turns: List<Int>? = null): Double {
        val n = sides.size
        require(n >= 3) { "need at least 3 sides" }
        require(diagonalsFromFirst.size == diagonalsNeeded(n)) { "need ${diagonalsNeeded(n)} diagonals" }
        // spokes[k] = length from vertex 0 to vertex k, k = 1..n-1
        val spokes = listOf(sides[0]) + diagonalsFromFirst + listOf(sides[n - 1])
        var area = 0.0
        // [turns]: sign of each fan triangle in the drawn shape; a concave corner's triangle lies outside and subtracts
        for (k in 1 until n - 1) area += (turns?.get(k - 1) ?: 1) * heron(spokes[k - 1], sides[k], spokes[k])
        return kotlin.math.abs(area)
    }
}

public enum class AxisLock {
    FREE, HORIZONTAL, VERTICAL, PARALLEL, PERPENDICULAR;

    /** Project [cursor] onto the locked axis through [from]. [ref] is the reference direction for PARALLEL / PERPENDICULAR. */
    public fun project(from: Vec2, cursor: Vec2, ref: Vec2?): Vec2 {
        val dir = when (this) {
            FREE -> return cursor
            HORIZONTAL -> Vec2(1.0, 0.0)
            VERTICAL -> Vec2(0.0, 1.0)
            PARALLEL -> (ref ?: return cursor).normalized()
            PERPENDICULAR -> (ref ?: return cursor).normalized().perpendicular()
        }
        val t = (cursor - from) dot dir
        return from + dir * t
    }
}

/** Angle lock (F-42): [cursor] projected onto the ray from [start] at [angleDeg] (counter-clockwise from +x). */
public fun projectOnRay(start: Vec2, angleDeg: Double, cursor: Vec2): Vec2 {
    val dir = Vec2(kotlin.math.cos(Math.toRadians(angleDeg)), kotlin.math.sin(Math.toRadians(angleDeg)))
    return start + dir * maxOf(0.0, (cursor - start) dot dir)
}

/** Direction of [a]→[b] in degrees, 0..360 counter-clockwise from +x. */
public fun bearingDeg(a: Vec2, b: Vec2): Double = (Math.toDegrees(kotlin.math.atan2(b.y - a.y, b.x - a.x)) + 360.0) % 360.0
