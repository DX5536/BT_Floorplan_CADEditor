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

public class Model3d(public val origin: Vec2, public val bounds: Box, public val solids: List<Solid>)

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
public fun SessionState.model3d(): Model3d? {
    val shown = items.filter { it.door == null }
    val all = shown.flatMap { itemCorners(it.id).orEmpty() }
    val bounds = Box.of(all) ?: return null
    val origin = bounds.center // rule 5: never hand world-sized coordinates to the GPU
    val doors = items.filter { it.door != null }
    val solids = shown.mapNotNull { item ->
        val mesh = Mesh(origin)
        val h = item.height3d()
        val walls = itemWalls(item.id)
        if (walls != null) wallSolids(mesh, walls.first, walls.second, h, doors)
        else if (item.round) mesh.prism(circle(item.center, itemSize(item.id)!!.first / 2), 0.0, h)
        else itemCorners(item.id)?.let { mesh.prism(it, 0.0, h) }
        mesh.solid(item)
    }
    return Model3d(origin, bounds, solids)
}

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

    fun solid(item: SketchItem) =
        Solid(item.id, item.assetOf()?.group, item.color, pos.toDoubleArray(), nor.toDoubleArray(), idx.toIntArray())
}
