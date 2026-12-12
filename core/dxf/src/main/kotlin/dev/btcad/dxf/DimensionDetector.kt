package dev.btcad.dxf

import dev.btcad.geometry.Segment
import dev.btcad.geometry.Vec2
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max

public enum class DimensionOrigin { NATIVE, EXPLODED }

/** A dimension found in the drawing: becomes a measurement slot (F-03). */
public data class DetectedDimension(
    /** Measured feature points (house corner, fence post…), not the offset dimension line. */
    val featureA: Vec2,
    val featureB: Vec2,
    val annotatedValue: Double?,
    val note: String?,
    val rawText: String?,
    val origin: DimensionOrigin,
    val sourceHandles: List<String>,
    val layer: String,
    /**
     * Measuring direction of the dimension line. A linear (horizontal/vertical/rotated) dimension measures the
     * projection of A→B onto it, not the straight distance between the feature points. Null = aligned (straight).
     */
    val direction: Vec2? = null,
) {
    val drawnLength: Double
        get() = direction?.let { abs((featureB - featureA) dot it.normalized()) } ?: featureA.distanceTo(featureB)
    /** The written value disagrees with the drawn geometry by more than 2 mm. */
    val annotationDiffers: Boolean get() = annotatedValue != null && abs(annotatedValue - drawnLength) > 0.002
}

public data class DimensionText(val value: Double, val note: String?) {
    public companion object {
        private val pattern = Regex("""^\s*(\d+(?:[.,]\d+)?)\s*(?:\((.*)\))?\s*$""")

        /**
         * "3,245 (Plan 3,210)" → 3.245 + note, in drawing units. Metre drawings need a decimal separator, so a
         * year like "2026" is not a dimension; mm/cm drawings ([integersAllowed]) write whole numbers ("3245").
         */
        public fun parse(s: String, integersAllowed: Boolean = false): DimensionText? {
            val m = pattern.matchEntire(s) ?: return null
            val num = m.groupValues[1]
            if (!integersAllowed && num.none { it == '.' || it == ',' }) return null
            return DimensionText(num.replace(',', '.').toDouble(), m.groupValues[2].trim().ifEmpty { null })
        }
    }
}

public object DimensionDetector {
    private val dimLayerHints = listOf("BEMASS", "DIM", "MASS", "COTE", "COTA", "COTAS")

    public fun isDimensionLayer(name: String): Boolean = name.uppercase().let { n -> dimLayerHints.any { it in n } }

    public fun detect(doc: DxfDocument, isDimLayer: (String) -> Boolean = ::isDimensionLayer): List<DetectedDimension> {
        val flat = doc.flatten()
        val k = doc.unitScale
        return native(flat, k) + exploded(flat, isDimLayer, k)
    }

    private fun DimensionText.inMetres(k: Double) = if (k == 1.0) this else copy(value = value * k)

    private fun native(flat: List<DxfEntity>, k: Double): List<DetectedDimension> = flat.filterIsInstance<Dimension>()
        .filter { it.p1 != null && it.p2 != null && it.dimType in setOf(0, 1) } // linear, aligned
        .map { d ->
            val parsed = d.textOverride?.let { DimensionText.parse(it, integersAllowed = k < 1.0)?.inMetres(k) }
            val dir = if (d.dimType == 0) Math.toRadians(d.rotationDeg).let { Vec2(kotlin.math.cos(it), kotlin.math.sin(it)) } else null
            DetectedDimension(d.p1!!, d.p2!!, parsed?.value, parsed?.note, d.textOverride, DimensionOrigin.NATIVE, listOfNotNull(d.handle), d.layer, dir)
        }

    private class Cand(val seg: Segment, val handle: String?, val layer: String)

    private fun exploded(flat: List<DxfEntity>, isDimLayer: (String) -> Boolean, k: Double): List<DetectedDimension> {
        val segs = flat.mapNotNull { e ->
            when {
                !isDimLayer(e.layer) -> null
                e is Line -> Cand(Segment(e.a, e.b), e.handle, e.layer)
                e is LwPolyline && e.points.size == 2 && e.bulges.all { it == 0.0 } -> Cand(Segment(e.points[0], e.points[1]), e.handle, e.layer)
                else -> null
            }
        }.filter { it.seg.length > 1e-6 }
        val texts = flat.filterIsInstance<Text>().filter { isDimLayer(it.layer) }
            .mapNotNull { t -> DimensionText.parse(t.text, integersAllowed = k < 1.0)?.let { t to it.inMetres(k) } }

        // score every plausible (text, segment) pair, then assign greedily, best first, each used once
        data class Pair3(val ti: Int, val si: Int, val score: Double)
        val pairs = ArrayList<Pair3>()
        texts.forEachIndexed { ti, (t, parsed) ->
            val maxDist = max(3 * t.height, 0.15)
            segs.forEachIndexed { si, c ->
                val dist = c.seg.midpoint.distanceTo(t.position)
                if (dist <= maxDist && lineAngleDiff(c.seg.direction, t.rotationDeg) <= 5.0) {
                    pairs += Pair3(ti, si, dist + 0.1 * abs(parsed.value - c.seg.length))
                }
            }
        }
        pairs.sortBy { it.score }
        val usedT = HashSet<Int>()
        val usedS = HashSet<Int>()
        val result = ArrayList<DetectedDimension>()
        // pass 1: pair every text with its dimension line, so no dimension line can later pose as an extension line
        val matched = ArrayList<Pair3>()
        for (p in pairs) {
            if (p.ti in usedT || p.si in usedS) continue
            usedT += p.ti; usedS += p.si
            matched += p
        }
        // pass 2: resolve feature points through the remaining (extension) segments
        matched.sortBy { it.ti } // drawing order of the texts
        for (p in matched) {
            val (t, parsed) = texts[p.ti]
            val c = segs[p.si]
            val handles = mutableListOf<String?>(c.handle, t.handle)
            // extension lines: other dimension-layer segments through a dimension-line endpoint, roughly perpendicular.
            // They may start there (ezdxf) or run past it (AutoCAD DIMEXE); the feature is their far end.
            fun feature(end: Vec2): Vec2 {
                val ext = segs.withIndex().firstOrNull { (i, e) ->
                    i !in usedS && e.seg.nearestPoint(end).distanceTo(end) < 1e-3 &&
                        lineAngleDiff(e.seg.direction, angleDeg(c.seg.direction) + 90) <= 5.0
                } ?: return end
                usedS += ext.index
                handles += ext.value.handle
                val s = ext.value.seg
                return if (s.a.distanceTo(end) > s.b.distanceTo(end)) s.a else s.b
            }
            val fa = feature(c.seg.a)
            val fb = feature(c.seg.b)
            result += DetectedDimension(fa, fb, parsed.value, parsed.note, t.text, DimensionOrigin.EXPLODED, handles.filterNotNull(), c.layer, c.seg.direction)
        }
        return result
    }

    private fun angleDeg(v: Vec2) = Math.toDegrees(atan2(v.y, v.x))

    /** Difference between two undirected line angles, 0..90°. */
    private fun lineAngleDiff(v: Vec2, deg: Double): Double {
        var d = abs(angleDeg(v) - deg) % 180.0
        if (d > 90) d = 180 - d
        return d
    }
}
