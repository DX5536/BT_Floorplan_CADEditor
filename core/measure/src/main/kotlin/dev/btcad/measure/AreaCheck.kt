package dev.btcad.measure

import dev.btcad.geometry.Polygon
import dev.btcad.geometry.Vec2
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * What the readings say about an area (F-10, F-22). Lengths come from whichever distance slot covers a side or a
 * fan diagonal (a DXF dimension, or one made with the area), matched by end points.
 */
public data class AreaCheck(
    /** Sides plus fan diagonals from the first corner that still have no reading. */
    val missing: Int,
    /** Area from the measured lengths, once all are there and they fit together. */
    val measuredArea: Double?,
    /** 4 corners only: measured diagonal 1–3 minus the diagonal the measured sides would give at the drawn corner angle. */
    val outOfSquare: Double?,
    /** 4 corners only: measured minus drawn angle at corner 2, in degrees. */
    val cornerAngleDelta: Double?,
    /** Some triangle cannot be built from the readings (e.g. a side longer than the other two together). */
    val doesNotFit: Boolean,
    /** Existing unmeasured slots for the missing lengths, in walking order: feed them to the guided queue. */
    val toMeasure: List<String> = emptyList(),
) {
    public companion object {
        private const val MATCH = 0.01

        public fun of(area: MeasurementSlot, st: SessionState): AreaCheck {
            val p = area.points
            val n = p.size
            fun covering(a: Vec2, b: Vec2) = st.slots.filter { s ->
                s.kind == SlotKind.DISTANCE && s.points.size == 2 &&
                    ((s.points[0].distanceTo(a) < MATCH && s.points[1].distanceTo(b) < MATCH) ||
                        (s.points[0].distanceTo(b) < MATCH && s.points[1].distanceTo(a) < MATCH))
            }
            fun measured(a: Vec2, b: Vec2): Double? = covering(a, b).firstNotNullOfOrNull { it.effectiveValue }
            if (n < 3) return AreaCheck(0, null, null, null, false)
            val pairs = (0 until n).map { i -> p[i] to p[(i + 1) % n] } + (2 until n - 1).map { k -> p[0] to p[k] }
            val toMeasure = pairs.filter { (a, b) -> measured(a, b) == null }.mapNotNull { (a, b) -> covering(a, b).firstOrNull()?.id }
            val sides = (0 until n).map { i -> measured(p[i], p[(i + 1) % n]) }
            val diagonals = (2 until n - 1).map { k -> measured(p[0], p[k]) }
            val missing = (sides + diagonals).count { it == null }

            // fan triangles (0, k, k+1): spokes are side 0, the diagonals, then the last side
            val spokes = listOf(sides[0]) + diagonals + listOf(sides[n - 1])
            val doesNotFit = (1 until n - 1).any { k ->
                val a = spokes[k - 1]; val b = sides[k]; val c = spokes[k]
                a != null && b != null && c != null && (a + b < c || a + c < b || b + c < a)
            }
            // fan triangle (0, k, k+1) signs from the drawn shape, so L-shapes subtract the outside triangle
            val turns = (1 until n - 1).map { k -> if ((p[k] - p[0]).cross(p[k + 1] - p[0]) >= 0) 1 else -1 }
            val area = if (missing == 0 && !doesNotFit) Polygon.areaFromFan(sides.map { it!! }, diagonals.map { it!! }, turns) else null

            var outOfSquare: Double? = null
            var angleDelta: Double? = null
            val s1 = sides[0]; val s2 = sides[1]; val d = diagonals.firstOrNull()
            if (n == 4 && s1 != null && s2 != null && d != null && !doesNotFit) {
                val drawn = angle(p[0].distanceTo(p[1]), p[1].distanceTo(p[2]), p[0].distanceTo(p[2]))
                val expected = sqrt(s1 * s1 + s2 * s2 - 2 * s1 * s2 * kotlin.math.cos(drawn))
                outOfSquare = d - expected
                angleDelta = Math.toDegrees(angle(s1, s2, d) - drawn)
            }
            return AreaCheck(missing, area, outOfSquare, angleDelta, doesNotFit, toMeasure)
        }

        /** Angle opposite [c] in a triangle with sides [a], [b], [c] (law of cosines). */
        private fun angle(a: Double, b: Double, c: Double): Double =
            acos(((a * a + b * b - c * c) / (2 * a * b)).coerceIn(-1.0, 1.0))
    }
}
