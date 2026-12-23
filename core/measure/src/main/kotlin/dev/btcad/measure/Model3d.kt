package dev.btcad.measure

import dev.btcad.geometry.Box
import dev.btcad.geometry.Vec2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * One coloured solid of the 3D view (F-63), flat-shaded triangles in metres around [Model3d.origin]:
 * x east, y north, z up. Each face has its own vertices, so [normals] are per face.
 */
public class Solid(
    public val itemId: String,
    public val group: AssetGroup?,
    public val color: Long?,
    public val positions: DoubleArray,
    public val normals: DoubleArray,
    public val indices: IntArray,
) {
    public val triangleCount: Int get() = indices.size / 3
}

/**
 * [solids] are items (their id), [lines] the plan's lines as flat ribbons (their slot id). Item sizes show as a
 * ribbon only while selected, along the item's top.
 */
public class Model3d(
    public val origin: Vec2, public val bounds: Box, public val solids: List<Solid>,
    public val lines: List<Solid> = emptyList(), public val lineHalfWidth: Double = 0.02,
) {
    /**
     * F-64: what a tap's ray hits first, [from] and [dir] in model coordinates (x east, y north, z up, around [origin]).
     * Item solids first, else the ground (z = 0); null when the ray goes up into the sky.
     */
    public fun pick(from: DoubleArray, dir: DoubleArray): Hit? {
        var best = Double.MAX_VALUE
        var id: String? = null
        for (s in solids) for (t in 0 until s.triangleCount) {
            val d = rayTriangle(from, dir, s.positions, s.indices[t * 3] * 3, s.indices[t * 3 + 1] * 3, s.indices[t * 3 + 2] * 3)
            if (d != null && d < best) { best = d; id = s.itemId }
        }
        if (id == null) {
            if (dir[2] >= -1e-9) return null
            best = -from[2] / dir[2]
        }
        val z = from[2] + dir[2] * best
        return Hit(id, Vec2(origin.x + from[0] + dir[0] * best, origin.y + from[1] + dir[1] * best), if (id == null) 0.0 else z)
    }
}

/** A picked spot: the item hit (null = the ground), where it is on the plan (world), and how high. */
public data class Hit(val itemId: String?, val at: Vec2, val z: Double)

/** Lines lie this high: above the 2 cm slabs (lawns, paths) so they stay visible. */
public const val LINE_Z: Double = 0.03

/** Möller–Trumbore: distance along the ray to the triangle at offsets [a], [b], [c] of [p], or null. */
private fun rayTriangle(o: DoubleArray, d: DoubleArray, p: DoubleArray, a: Int, b: Int, c: Int): Double? {
    val e1x = p[b] - p[a]; val e1y = p[b + 1] - p[a + 1]; val e1z = p[b + 2] - p[a + 2]
    val e2x = p[c] - p[a]; val e2y = p[c + 1] - p[a + 1]; val e2z = p[c + 2] - p[a + 2]
    val hx = d[1] * e2z - d[2] * e2y; val hy = d[2] * e2x - d[0] * e2z; val hz = d[0] * e2y - d[1] * e2x
    val det = e1x * hx + e1y * hy + e1z * hz
    if (abs(det) < 1e-12) return null
    val f = 1 / det
    val sx = o[0] - p[a]; val sy = o[1] - p[a + 1]; val sz = o[2] - p[a + 2]
    val u = f * (sx * hx + sy * hy + sz * hz)
    if (u < -1e-9 || u > 1 + 1e-9) return null
    val qx = sy * e1z - sz * e1y; val qy = sz * e1x - sx * e1z; val qz = sx * e1y - sy * e1x
    val v = f * (d[0] * qx + d[1] * qy + d[2] * qz)
    if (v < -1e-9 || u + v > 1 + 1e-9) return null
    return (f * (e2x * qx + e2y * qy + e2z * qz)).takeIf { it > 1e-9 }
}

private const val SLAB = 0.02 // paths, lawns, plain shapes: a thin plate, so they show without hiding the floor

/** Height of an item in the 3D view: the one typed, else the catalogue's, else a sensible one per kind. */
public fun SketchItem.height3d(): Double = height?.takeIf { it > 0 } ?: assetOf()?.height ?: when (assetOf()?.group) {
    AssetGroup.BUILDING -> 2.5
    AssetGroup.INTERIOR, AssetGroup.OUTDOOR_LIVING -> 0.75
    AssetGroup.FENCE -> 1.0
    AssetGroup.PLANT -> 1.5
    AssetGroup.PLAY -> 1.5
    AssetGroup.WATER -> 0.05
    else -> SLAB
}

/** The sketch's items as solids: walls with their door openings, everything else extruded to its height. */
/** [fixedOrigin]: keep the origin of an earlier build, so the scene doesn't shift under the camera as lines are added. */
public fun SessionState.model3d(fixedOrigin: Vec2? = null): Model3d? {
    val shown = items.filter { it.door == null }
    val all = shown.flatMap { itemCorners(it.id).orEmpty() } + slots.flatMap { it.points }
    val bounds = Box.of(all) ?: return null
    val origin = fixedOrigin ?: bounds.center // rule 5: never hand world-sized coordinates to the GPU
    val doors = items.filter { it.door != null }
    // every door but a plain opening shows as a closed leaf in its opening
    val leaves = doors.filter { it.door != DoorKind.OPENING }.map { d ->
        val mesh = Mesh(origin)
        val leaf = d.depth.takeIf { it > 1e-3 } ?: 0.04
        mesh.prism(corners(d.center, d.width, leaf, d.rotationDeg), 0.0, d.height3d())
        mesh.solid(d)
    }
    val solids = shown.mapNotNull { item ->
        val mesh = Mesh(origin)
        val h = item.height3d()
        val walls = itemWalls(item.id)
        if (walls != null) wallSolids(mesh, walls.first, walls.second, h, doors)
        else if (item.round) mesh.prism(circle(item.center, itemSize(item.id)!!.first / 2), 0.0, h)
        else itemCorners(item.id)?.let { mesh.prism(it, 0.0, h) }
        mesh.solid(item)
    }
    // shortcut: ribbon width follows the model size, not the zoom; a pixel-true width needs the camera
    val half = (maxOf(bounds.width, bounds.height) * 0.003).coerceIn(0.01, 0.2)
    val owner = items.flatMap { listOfNotNull(it.widthSlot to it, it.depthSlot?.let { d -> d to it }) }.toMap()
    val lines = slots.filter { it.points.size >= 2 && (it.id !in owner || it.id == activeSlotId) }.map { slot ->
        val z = owner[slot.id]?.let { it.height3d() + 0.02 } ?: LINE_Z
        ribbon3d(slot.id, slot.points, slot.kind == SlotKind.POLYGON, origin, half, z)
    }
    return Model3d(origin, bounds, solids + leaves, lines, half)
}

/** A flat strip along [pts] at height [z], [half] wide each side; for lines being drawn and picked points too. */
public fun ribbon3d(id: String, pts: List<Vec2>, closed: Boolean, origin: Vec2, half: Double, z: Double = LINE_Z): Solid =
    Mesh(origin).apply { ribbon(pts, closed, half, z) }.solid(id)

private fun circle(c: Vec2, r: Double, n: Int = 24) = List(n) { i -> val a = 2 * PI * i / n; Vec2(c.x + r * cos(a), c.y + r * sin(a)) }

/** Each wall edge as straight pieces between its door openings; above each opening a lintel up to the wall top. */
private fun wallSolids(mesh: Mesh, outer: List<Vec2>, inner: List<Vec2>, h: Double, doors: List<SketchItem>) {
    val n = outer.size
    for (i in 0 until n) {
        val oA = outer[i]; val oB = outer[(i + 1) % n]; val iA = inner[i]; val iB = inner[(i + 1) % n]
        val mA = (oA + iA) * 0.5; val mB = (oB + iB) * 0.5
        val len = mA.distanceTo(mB).takeIf { it > 1e-6 } ?: continue
        val u = (mB - mA) * (1 / len)
        val nrm = Vec2(-u.y, u.x)
        val half = abs((oA - mA) dot nrm) + 0.05
        val edgeDeg = Math.toDegrees(atan2(u.y, u.x))
        val openings = doors.mapNotNull { d ->
            val rel = d.center - mA
            val s = rel dot u
            val parallel = ((d.rotationDeg - edgeDeg) % 180 + 360) % 180 // a door is parallel either way round
            if (abs(rel dot nrm) > half || s < 0 || s > len || (parallel > 5 && parallel < 175)) return@mapNotNull null
            val w = d.width / 2
            Triple((s - w).coerceAtLeast(0.0), (s + w).coerceAtMost(len), d.height3d().coerceAtMost(h))
        }.sortedBy { it.first }
        // a cross-section of the band at s: the mitred corner at the ends, square across in between
        fun across(s: Double): Pair<Vec2, Vec2> = when {
            s <= 1e-9 -> oA to iA
            s >= len - 1e-9 -> oB to iB
            else -> (mA + u * s).let { m -> (m + nrm * ((oA - mA) dot nrm)) to (m + nrm * ((iA - mA) dot nrm)) }
        }
        fun piece(s0: Double, s1: Double, z0: Double, z1: Double) {
            if (s1 - s0 < 1e-4 || z1 - z0 < 1e-4) return
            val (o0, i0) = across(s0); val (o1, i1) = across(s1)
            mesh.prism(listOf(o0, o1, i1, i0), z0, z1)
        }
        var at = 0.0
        for ((s0, s1, dh) in openings) {
            piece(at, s0, 0.0, h)
            piece(maxOf(s0, at), s1, dh, h)
            at = maxOf(at, s1)
        }
        piece(at, len, 0.0, h)
    }
}

/** Collects flat-shaded faces; every face gets its own vertices and normal. */
private class Mesh(val origin: Vec2) {
    val pos = ArrayList<Double>(); val nor = ArrayList<Double>(); val idx = ArrayList<Int>()

    fun face(pts: List<DoubleArray>, normal: DoubleArray) {
        // winding counter-clockwise seen from the normal, so back-face culling keeps the outside
        val a = pts[0]; val b = pts[1]; val c = pts[2]
        val cx = (b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1])
        val cy = (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2])
        val cz = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
        val ordered = if (cx * normal[0] + cy * normal[1] + cz * normal[2] < 0) pts.reversed() else pts
        val base = pos.size / 3
        for (p in ordered) { pos += p[0]; pos += p[1]; pos += p[2]; nor += normal[0]; nor += normal[1]; nor += normal[2] }
        for (k in 1 until ordered.size - 1) { idx += base; idx += base + k; idx += base + k + 1 }
    }

    /** A convex footprint (any winding) extruded from [z0] to [z1]. */
    fun prism(footprint: List<Vec2>, z0: Double, z1: Double) {
        val pts = footprint.map { it - origin }
        val area = pts.indices.sumOf { pts[it] cross pts[(it + 1) % pts.size] }
        val ccw = if (area < 0) pts.reversed() else pts
        fun p(v: Vec2, z: Double) = doubleArrayOf(v.x, v.y, z)
        face(ccw.map { p(it, z1) }, doubleArrayOf(0.0, 0.0, 1.0))
        face(ccw.map { p(it, z0) }, doubleArrayOf(0.0, 0.0, -1.0))
        for (k in ccw.indices) {
            val a = ccw[k]; val b = ccw[(k + 1) % ccw.size]
            val e = (b - a).normalized()
            face(listOf(p(a, z0), p(b, z0), p(b, z1), p(a, z1)), doubleArrayOf(e.y, -e.x, 0.0)) // right of a CCW edge = outside
        }
    }

    /** Flat strips along [pts], facing up. */
    fun ribbon(pts: List<Vec2>, closed: Boolean, half: Double, z: Double) {
        val n = if (closed) pts.size else pts.size - 1
        for (k in 0 until n) {
            val a = pts[k] - origin; val b = pts[(k + 1) % pts.size] - origin
            val len = a.distanceTo(b).takeIf { it > 1e-9 } ?: continue
            val side = Vec2(-(b.y - a.y) / len * half, (b.x - a.x) / len * half)
            face(listOf(a + side, a - side, b - side, b + side).map { doubleArrayOf(it.x, it.y, z) }, doubleArrayOf(0.0, 0.0, 1.0))
        }
    }

    fun solid(slotId: String) = Solid(slotId, null, null, pos.toDoubleArray(), nor.toDoubleArray(), idx.toIntArray())

    fun solid(item: SketchItem) =
        Solid(item.id, item.assetOf()?.group, item.color, pos.toDoubleArray(), nor.toDoubleArray(), idx.toIntArray())
}
