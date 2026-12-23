package dev.btcad.geometry

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/** Something snappable: a polyline (open/closed) and/or a centre point (circles, arcs). */
public data class Shape(
    val id: String,
    val points: List<Vec2>,
    val closed: Boolean,
    val center: Vec2? = null,
)

/** Lower ordinal = higher priority when several candidates are inside the snap radius. */
public enum class SnapKind { ENDPOINT, INTERSECTION, CENTER, MIDPOINT, NEAREST, FREE }

public data class Snap(
    val point: Vec2,
    val kind: SnapKind,
    val shapeId: String?,
    val vertexIndex: Int? = null,
    val otherShapeId: String? = null,
)

public data class Preview(val start: Vec2, val end: Vec2, val snap: Snap?, val lock: AxisLock) {
    val length: Double get() = start.distanceTo(end)
}

/**
 * Finds snap points near a world position. Segments live in a uniform grid; intersections are computed
 * lazily per query, so building the index is O(n). [base] is a second, long-lived index (the DXF drawing):
 * queries see both, so a small engine over the user's own lines can be rebuilt on every edit cheaply.
 */
public class SnapEngine(shapes: List<Shape>, private val base: SnapEngine? = null) {
    private class Seg(val shapeId: String, val i: Int, val next: Int, val s: Segment)

    private val segs = ArrayList<Seg>()
    private val centers = ArrayList<Pair<String, Vec2>>()
    private val origin: Vec2
    private val cell: Double
    private val grid = HashMap<Long, MutableList<Int>>()

    init {
        for (sh in shapes) {
            val n = sh.points.size
            val count = if (sh.closed && n > 2) n else n - 1
            for (i in 0 until count) segs += Seg(sh.id, i, (i + 1) % n, Segment(sh.points[i], sh.points[(i + 1) % n]))
            if (n == 1) segs += Seg(sh.id, 0, 0, Segment(sh.points[0], sh.points[0]))
            sh.center?.let { centers += sh.id to it }
        }
        val box = Box.of(segs.flatMap { listOf(it.s.a, it.s.b) } + centers.map { it.second }) ?: Box(0.0, 0.0, 1.0, 1.0)
        origin = box.min
        cell = max(max(box.width, box.height) / max(1.0, sqrt(segs.size.toDouble())), 0.5)
        segs.forEachIndexed { idx, sg -> forCells(Box.of(listOf(sg.s.a, sg.s.b))!!) { grid.getOrPut(it) { mutableListOf() } += idx } }
    }

    private inline fun forCells(b: Box, f: (Long) -> Unit) {
        val x0 = floor((b.minX - origin.x) / cell).toLong(); val x1 = floor((b.maxX - origin.x) / cell).toLong()
        val y0 = floor((b.minY - origin.y) / cell).toLong(); val y1 = floor((b.maxY - origin.y) / cell).toLong()
        for (x in x0..x1) for (y in y0..y1) f(x * 1_000_003L + y)
    }

    private fun nearbySegments(p: Vec2, r: Double): List<Seg> {
        val out = LinkedHashSet<Int>()
        if (segs.isNotEmpty()) forCells(Box(p.x - r, p.y - r, p.x + r, p.y + r)) { grid[it]?.let(out::addAll) }
        val own = out.map { segs[it] }
        return base?.let { own + it.nearbySegments(p, r) } ?: own
    }

    private fun allCenters(): List<Pair<String, Vec2>> = base?.let { centers + it.allCenters() } ?: centers

    /** Directions of up to [max] edges within [r] of [p], for parallel/perpendicular locks. */
    public fun edgeDirectionsNear(p: Vec2, r: Double, max: Int = 4): List<Vec2> = nearbySegments(p, r).asSequence()
        .map { it.s }
        .filter { it.length > 0.05 && it.nearestPoint(p).distanceTo(p) <= r }
        .map { it.direction }
        .take(max).toList()

    public fun snap(p: Vec2, radius: Double): Snap? {
        val cands = ArrayList<Snap>()
        // only segments within reach: a huge grid cell (outlier entity) must not make the pair test O(all²)
        val near = nearbySegments(p, radius).filter { it.s.nearestPoint(p).distanceTo(p) <= radius }
        for (sg in near) {
            cands += Snap(sg.s.a, SnapKind.ENDPOINT, sg.shapeId, sg.i)
            cands += Snap(sg.s.b, SnapKind.ENDPOINT, sg.shapeId, sg.next)
            cands += Snap(sg.s.midpoint, SnapKind.MIDPOINT, sg.shapeId)
            cands += Snap(sg.s.nearestPoint(p), SnapKind.NEAREST, sg.shapeId)
        }
        for (i in near.indices) for (j in i + 1 until near.size) {
            val a = near[i]; val b = near[j]
            if (a.shapeId == b.shapeId) continue // adjacent segments meet at vertices already
            a.s.intersect(b.s)?.let { cands += Snap(it, SnapKind.INTERSECTION, a.shapeId, otherShapeId = b.shapeId) }
        }
        for ((id, c) in allCenters()) cands += Snap(c, SnapKind.CENTER, id)
        return cands
            .filter { it.point.distanceTo(p) <= radius }
            .minWithOrNull(compareBy<Snap> { it.kind.ordinal }.thenBy { it.point.distanceTo(p) })
    }


    /**
     * Rubber-band preview from [start] to the finger at [cursor] (F-06): snap points win, then axis locks
     * (world horizontal/vertical, plus parallel/perpendicular to [refDirections]) within [axisTolDeg], else free.
     */
    public fun preview(
        start: Vec2,
        cursor: Vec2,
        radius: Double,
        axisTolDeg: Double = 3.0,
        refDirections: List<Vec2> = emptyList(),
    ): Preview {
        snap(cursor, radius)?.takeIf { it.point != start }?.let { return Preview(start, it.point, it, AxisLock.FREE) }
        val v = cursor - start
        if (v.length == 0.0) return Preview(start, cursor, null, AxisLock.FREE)
        val options = buildList {
            add(Triple(AxisLock.HORIZONTAL, Vec2(1.0, 0.0), null))
            add(Triple(AxisLock.VERTICAL, Vec2(0.0, 1.0), null))
            for (r in refDirections) {
                add(Triple(AxisLock.PARALLEL, r.normalized(), r))
                add(Triple(AxisLock.PERPENDICULAR, r.normalized().perpendicular(), r))
            }
        }
        val best = options.minByOrNull { angleBetweenLines(v, it.second) }!!
        return if (angleBetweenLines(v, best.second) <= axisTolDeg) {
            Preview(start, best.first.project(start, cursor, best.third), null, best.first)
        } else {
            Preview(start, cursor, null, AxisLock.FREE)
        }
    }

    private fun angleBetweenLines(a: Vec2, b: Vec2): Double {
        val c = abs(a.normalized() dot b.normalized()).coerceAtMost(1.0)
        return Math.toDegrees(acos(c))
    }

}
