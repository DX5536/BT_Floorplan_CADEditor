package dev.btcad.measure

import dev.btcad.geometry.Vec2
import kotlin.math.atan2

/**
 * North from a compass held along a wall (F-50).
 * [bearingDeg] is what the compass reads for the direction [a] → [b] (clockwise from north, 0–360).
 * Returns where north points on the plan, counter-clockwise from +x, in [0, 360).
 */
public fun northFromBearing(a: Vec2, b: Vec2, bearingDeg: Double): Double =
    norm360(Math.toDegrees(atan2(b.y - a.y, b.x - a.x)) + bearingDeg)

/** Compass bearing of the direction [a] → [b] on a plan whose north is [northDeg]. */
public fun bearingOf(northDeg: Double, a: Vec2, b: Vec2): Double =
    norm360(northDeg - Math.toDegrees(atan2(b.y - a.y, b.x - a.x)))

private fun norm360(d: Double): Double = ((d % 360.0) + 360.0) % 360.0
