package dev.btcad.dxf

import dev.btcad.geometry.Box
import dev.btcad.geometry.Vec2
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

public data class Layer(
    val name: String,
    /** AutoCAD Color Index 1..255; negative in the file means "layer off" (we store abs and [visible]). */
    val color: Int,
    val linetype: String,
    val visible: Boolean = true,
    val trueColor: Int? = null,
)

public data class Block(val name: String, val base: Vec2, val entities: List<DxfEntity>)

public class DxfDocument(
    public val version: String,
    public val insUnits: Int?,
    public val handseed: String?,
    public val layers: Map<String, Layer>,
    public val blocks: Map<String, Block>,
    public val entities: List<DxfEntity>,
    /** Entity types we skipped, with counts (shown to the user as "not displayed"). */
    public val unsupported: Map<String, Int>,
) {
    /** Drawing units → metres, from \$INSUNITS (1 in, 2 ft, 4 mm, 5 cm, 6 m; unset = metres). */
    public val unitScale: Double
        get() = when (insUnits) { 1 -> 0.0254; 2 -> 0.3048; 4 -> 0.001; 5 -> 0.01; else -> 1.0 }

    /**
     * Model-space entities in world metres, with all INSERTs resolved. Block content on layer "0" and with
     * BYBLOCK colour (0) takes the layer and colour of its INSERT, as in CAD.
     */
    public fun flatten(): List<DxfEntity> {
        val out = ArrayList<DxfEntity>()
        fun emit(list: List<DxfEntity>, t: Transform, depth: Int, parent: Insert?) {
            for (raw in list) {
                val e = if (parent == null) raw else raw.restyled(
                    layer = if (raw.layer == "0") parent.layer else raw.layer,
                    color = if (raw.color == 0) parent.color else raw.color,
                )
                if (e is Insert) {
                    val b = blocks[e.blockName] ?: continue
                    if (depth > 16) continue // cyclic or absurd nesting
                    emit(b.entities, t.then(Transform.forInsert(e, b.base)), depth + 1, e)
                } else {
                    out += if (t.isIdentity) e else e.transformed(t)
                }
            }
        }
        val k = unitScale
        emit(entities, if (k == 1.0) Transform.IDENTITY else Transform(k, 0.0, 0.0, k, 0.0, 0.0), 0, null)
        return out
    }

    public fun extents(): Box? = Box.of(flatten().flatMap { it.keyPoints() })
}

public sealed interface DxfEntity {
    public val handle: String?
    public val layer: String
    /** ACI colour, 256 = BYLAYER, 0 = BYBLOCK. */
    public val color: Int
    public fun transformed(t: Transform): DxfEntity
    public fun keyPoints(): List<Vec2>
    public fun restyled(layer: String, color: Int): DxfEntity
}

public data class Line(
    override val handle: String?, override val layer: String, override val color: Int,
    val a: Vec2, val b: Vec2,
) : DxfEntity {
    override fun transformed(t: Transform): Line = copy(a = t(a), b = t(b))
    override fun restyled(layer: String, color: Int): Line = copy(layer = layer, color = color)
    override fun keyPoints(): List<Vec2> = listOf(a, b)
}

public data class LwPolyline(
    override val handle: String?, override val layer: String, override val color: Int,
    val points: List<Vec2>, val bulges: List<Double>, val closed: Boolean,
) : DxfEntity {
    override fun transformed(t: Transform): LwPolyline =
        copy(points = points.map { t(it) }, bulges = if (t.mirrors) bulges.map { -it } else bulges)
    override fun restyled(layer: String, color: Int): LwPolyline = copy(layer = layer, color = color)

    override fun keyPoints(): List<Vec2> = points

    /** Polyline vertices with bulge arcs replaced by chords no longer than [maxSegmentAngleDeg]. */
    public fun tessellate(maxSegmentAngleDeg: Double = 10.0): List<Vec2> {
        if (bulges.all { it == 0.0 }) return if (closed && points.size > 2) points + points[0] else points
        val out = ArrayList<Vec2>()
        val n = points.size
        val segs = if (closed) n else n - 1
        out += points[0]
        for (i in 0 until segs) {
            val a = points[i]
            val b = points[(i + 1) % n]
            val bulge = bulges.getOrElse(i) { 0.0 }
            if (bulge != 0.0) out += bulgeArc(a, b, bulge, maxSegmentAngleDeg).drop(1) else out += b
        }
        return out
    }

    private fun bulgeArc(a: Vec2, b: Vec2, bulge: Double, maxDeg: Double): List<Vec2> {
        val theta = 4 * atan(bulge) // included angle; positive = counter-clockwise
        val chord = b - a
        val c = chord.length
        val r = c / (2 * sin(abs(theta) / 2))
        // centre lies on the chord's left normal at signed distance c(1-b²)/(4b) from the chord midpoint
        val centre = a + chord * 0.5 + chord.normalized().perpendicular() * (c * (1 - bulge * bulge) / (4 * bulge))
        val start = kotlin.math.atan2(a.y - centre.y, a.x - centre.x)
        val steps = max(1, ceil(Math.toDegrees(abs(theta)) / maxDeg).toInt())
        return (0..steps).map { k ->
            val ang = start + theta * k / steps
            Vec2(centre.x + r * cos(ang), centre.y + r * sin(ang))
        }.let { it.dropLast(1) + b }
    }
}

/**
 * A SPLINE, flattened to points when read (we only draw and snap to it, never edit it).
 * Generators like text-to-cad write text as spline outlines, so a plan can hold thousands of them.
 */
public data class Spline(
    override val handle: String?, override val layer: String, override val color: Int,
    val points: List<Vec2>, val closed: Boolean,
) : DxfEntity {
    override fun transformed(t: Transform): Spline = copy(points = points.map { t(it) })
    override fun restyled(layer: String, color: Int): Spline = copy(layer = layer, color = color)
    override fun keyPoints(): List<Vec2> = points

    public companion object {
        /**
         * Points along a NURBS curve: [stepsPerSpan] per non-empty knot span, evaluated with de Boor in homogeneous
         * coordinates so [weights] (rational splines, e.g. exact arcs) are honoured. Without control points the fit
         * points are used as they are; data that doesn't add up (knot count ≠ n + degree + 1) falls back to the
         * control polygon, so a bad entity still shows roughly where it is instead of failing the file.
         */
        public fun flatten(
            degree: Int, knots: List<Double>, control: List<Vec2>, weights: List<Double>, fit: List<Vec2>,
            closed: Boolean, stepsPerSpan: Int = 8,
        ): List<Vec2> {
            val n = control.size
            val p = degree
            val pts = when {
                n == 0 -> fit
                p < 1 || n <= p || knots.size != n + p + 1 -> control
                else -> {
                    val w = if (weights.size == n) weights else List(n) { 1.0 }
                    val spans = (p until n).filter { knots[it] < knots[it + 1] }
                    if (spans.isEmpty()) control
                    else buildList {
                        for (k in spans) for (s in 0 until stepsPerSpan) {
                            add(deBoor(k, knots[k] + (knots[k + 1] - knots[k]) * s / stepsPerSpan, p, knots, control, w))
                        }
                        add(deBoor(spans.last(), knots[spans.last() + 1], p, knots, control, w))
                    }
                }
            }
            return if (closed && pts.size > 2 && pts.first() != pts.last()) pts + pts.first() else pts
        }

        private fun deBoor(k: Int, u: Double, p: Int, t: List<Double>, c: List<Vec2>, w: List<Double>): Vec2 {
            val x = DoubleArray(p + 1) { c[it + k - p].x * w[it + k - p] }
            val y = DoubleArray(p + 1) { c[it + k - p].y * w[it + k - p] }
            val h = DoubleArray(p + 1) { w[it + k - p] }
            for (r in 1..p) for (j in p downTo r) {
                val den = t[j + 1 + k - r] - t[j + k - p]
                val a = if (den == 0.0) 0.0 else (u - t[j + k - p]) / den
                x[j] = (1 - a) * x[j - 1] + a * x[j]
                y[j] = (1 - a) * y[j - 1] + a * y[j]
                h[j] = (1 - a) * h[j - 1] + a * h[j]
            }
            return Vec2(x[p] / h[p], y[p] / h[p])
        }
    }
}

public data class Circle(
    override val handle: String?, override val layer: String, override val color: Int,
    val center: Vec2, val radius: Double,
) : DxfEntity {
    override fun transformed(t: Transform): Circle = copy(center = t(center), radius = radius * t.scale)
    override fun restyled(layer: String, color: Int): Circle = copy(layer = layer, color = color)
    override fun keyPoints(): List<Vec2> = listOf(Vec2(center.x - radius, center.y - radius), Vec2(center.x + radius, center.y + radius))
}

/** Angles in degrees, counter-clockwise from +X, like DXF. */
public data class Arc(
    override val handle: String?, override val layer: String, override val color: Int,
    val center: Vec2, val radius: Double, val startDeg: Double, val endDeg: Double,
) : DxfEntity {
    /** Maps the end points, so mirroring (which reverses the sweep) is handled too. */
    override fun transformed(t: Transform): Arc {
        val c = t(center)
        fun ang(p: Vec2) = Math.toDegrees(kotlin.math.atan2(p.y - c.y, p.x - c.x))
        val s = ang(t(pointAt(startDeg)))
        val e = ang(t(pointAt(endDeg)))
        return copy(center = c, radius = radius * t.scale, startDeg = if (t.mirrors) e else s, endDeg = if (t.mirrors) s else e)
    }
    override fun restyled(layer: String, color: Int): Arc = copy(layer = layer, color = color)

    override fun keyPoints(): List<Vec2> = listOf(pointAt(startDeg), pointAt(endDeg), center)
    public fun pointAt(deg: Double): Vec2 = Math.toRadians(deg).let { Vec2(center.x + radius * cos(it), center.y + radius * sin(it)) }
}

public data class Text(
    override val handle: String?, override val layer: String, override val color: Int,
    /** The anchor that matters for display: align point for non-default alignment, else insert. */
    val position: Vec2, val height: Double, val rotationDeg: Double, val text: String,
    /** 0 left, 1 centre, 2 right (and 3-5 special) */
    val halign: Int = 0,
    /** 0 baseline, 1 bottom, 2 middle, 3 top */
    val valign: Int = 0,
    val style: String = "Standard",
    val isMText: Boolean = false,
) : DxfEntity {
    override fun transformed(t: Transform): Text =
        copy(position = t(position), height = height * t.scale, rotationDeg = rotationDeg + t.rotationDeg)
    override fun restyled(layer: String, color: Int): Text = copy(layer = layer, color = color)

    override fun keyPoints(): List<Vec2> = listOf(position)
}

public data class Dimension(
    override val handle: String?, override val layer: String, override val color: Int,
    val blockName: String?,
    /** Definition points (group 13/14) for linear/aligned; the measured feature points. */
    val p1: Vec2?, val p2: Vec2?,
    val dimLinePoint: Vec2?, val textMid: Vec2?,
    val measurement: Double?, val textOverride: String?, val dimType: Int,
    /** Rotation of a linear dimension (group 50), degrees. */
    val rotationDeg: Double = 0.0,
) : DxfEntity {
    override fun transformed(t: Transform): Dimension = copy(
        p1 = p1?.let { t(it) }, p2 = p2?.let { t(it) }, dimLinePoint = dimLinePoint?.let { t(it) },
        textMid = textMid?.let { t(it) }, measurement = measurement?.times(t.scale), rotationDeg = rotationDeg + t.rotationDeg,
    )
    override fun restyled(layer: String, color: Int): Dimension = copy(layer = layer, color = color)

    override fun keyPoints(): List<Vec2> = listOfNotNull(p1, p2, dimLinePoint)
}

public data class Insert(
    override val handle: String?, override val layer: String, override val color: Int,
    val blockName: String, val position: Vec2, val sx: Double, val sy: Double, val rotationDeg: Double,
) : DxfEntity {
    override fun transformed(t: Transform): Insert = this // resolved by DxfDocument.flatten
    override fun restyled(layer: String, color: Int): Insert = copy(layer = layer, color = color)
    override fun keyPoints(): List<Vec2> = listOf(position)
}

/** 2D affine transform x' = m00 x + m01 y + tx … */
public data class Transform(
    val m00: Double, val m01: Double, val m10: Double, val m11: Double, val tx: Double, val ty: Double,
) {
    public operator fun invoke(p: Vec2): Vec2 = Vec2(m00 * p.x + m01 * p.y + tx, m10 * p.x + m11 * p.y + ty)

    /** Apply [inner] first, then this. */
    public fun then(inner: Transform): Transform = Transform(
        m00 * inner.m00 + m01 * inner.m10, m00 * inner.m01 + m01 * inner.m11,
        m10 * inner.m00 + m11 * inner.m10, m10 * inner.m01 + m11 * inner.m11,
        m00 * inner.tx + m01 * inner.ty + tx, m10 * inner.tx + m11 * inner.ty + ty,
    )

    val isIdentity: Boolean get() = this == IDENTITY
    val scale: Double get() = kotlin.math.sqrt(abs(m00 * m11 - m01 * m10))
    val rotationDeg: Double get() = Math.toDegrees(kotlin.math.atan2(m10, m00))
    val mirrors: Boolean get() = m00 * m11 - m01 * m10 < 0

    public companion object {
        public val IDENTITY: Transform = Transform(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)

        public fun forInsert(i: Insert, base: Vec2): Transform {
            val r = Math.toRadians(i.rotationDeg)
            val c = cos(r)
            val s = sin(r)
            // translate(-base) → scale → rotate → translate(position)
            val m00 = c * i.sx; val m01 = -s * i.sy
            val m10 = s * i.sx; val m11 = c * i.sy
            return Transform(m00, m01, m10, m11,
                i.position.x - (m00 * base.x + m01 * base.y),
                i.position.y - (m10 * base.x + m11 * base.y))
        }
    }
}
