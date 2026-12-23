package dev.btcad.measure

import dev.btcad.geometry.Vec2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** How a door opens; each draws its usual plan symbol (F-58). */
public enum class DoorKind { HINGED, DOUBLE, DOUBLE_ACTING, SLIDING, DOUBLE_SLIDING, POCKET, BIFOLD, REVOLVING, UP_AND_OVER, SECTIONAL, ROLLER, OPENING }

/** One stroke of a plan symbol, in item-local metres (x along the width, y along the depth). */
public data class SymbolLine(val points: List<Vec2>, val dashed: Boolean = false, val closed: Boolean = false)

/** Groups a door may snap onto: their outlines are walls, shapes or fence runs. */
private val hostGroups = setOf(AssetGroup.BUILDING, AssetGroup.SHAPE, AssetGroup.FENCE)

public fun SketchItem.assetOf(): Asset? = OutdoorAssets.byId(asset)
public val SketchItem.door: DoorKind? get() = assetOf()?.door

/** Where a door lands on the nearest wall: centre in the middle of the wall band, turned along it. */
public data class DoorSnap(val center: Vec2, val rotationDeg: Double, val wallThickness: Double)

/**
 * Nearest wall edge to [at] within [radius] (F-59): building and shape outlines, fence and wall runs.
 * Left of a counter-clockwise outline is inside, so a door's default swing (+y) opens into the building.
 */
public fun SessionState.doorSnap(doorId: String, at: Vec2, radius: Double): DoorSnap? {
    val doorWidth = items.firstOrNull { it.id == doorId }?.let { itemSize(it.id)?.first } ?: 0.0
    var best: DoorSnap? = null
    var bestDist = radius
    // ends of drawn lines and area corners: a jamb lands exactly on one (a measured offset from a corner)
    val marks = slots.flatMap { it.points }
    for (host in items) {
        val a = host.assetOf() ?: continue
        if (host.id == doorId || host.round || a.group !in hostGroups || a.door != null) continue
        val (w, d) = itemSize(host.id) ?: continue
        val t = host.wallThickness ?: 0.0
        val edges: List<Pair<Vec2, Vec2>>
        val shift: Double // from the edge to the middle of the wall band, along the left normal
        val band: Double
        if (a.group == AssetGroup.FENCE) {
            val r = Math.toRadians(host.rotationDeg)
            val ux = Vec2(cos(r), sin(r))
            edges = listOf(host.center - ux * (w / 2) to host.center + ux * (w / 2))
            shift = 0.0; band = d
        } else {
            val c = itemCorners(host.id) ?: continue
            edges = c.indices.map { c[it] to c[(it + 1) % c.size] }
            shift = if (a.wallsOutside) -t / 2 else t / 2; band = t
        }
        for ((p, q) in edges) {
            val len = p.distanceTo(q)
            if (len < 1e-6) continue
            val u = (q - p) * (1 / len)
            val half = minOf(doorWidth / 2, len / 2)
            val along = (at - p).dot(u)
            val dist = (p + u * along.coerceIn(0.0, len)).distanceTo(at) // to the wall itself
            var at0 = along
            // nearest mark on this wall that a jamb (centre ± half) is within reach of
            marks.filter { m -> val s = (m - p).dot(u); s in 0.0..len && (p + u * s).distanceTo(m) <= radius }
                .flatMap { m -> val s = (m - p).dot(u); listOf(s + half, s - half) }
                .minByOrNull { abs(it - along) }?.takeIf { abs(it - along) <= radius }?.let { at0 = it }
            val foot = p + u * at0.coerceIn(half, len - half) // the door fully on it
            if (dist <= bestDist) {
                bestDist = dist
                val n = Vec2(-u.y, u.x)
                best = DoorSnap(foot + n * shift, Math.toDegrees(atan2(u.y, u.x)), band)
            }
        }
    }
    return best
}

/** Wall band of a building or room: outer and inner outline, or null when it has no wall thickness. */
public fun SessionState.itemWalls(id: String): Pair<List<Vec2>, List<Vec2>>? {
    val item = items.firstOrNull { it.id == id } ?: return null
    val t = item.wallThickness?.takeIf { it > 1e-4 } ?: return null
    if (item.round) return null
    val c = itemCorners(id) ?: return null
    return if (item.assetOf()?.wallsOutside == true) offsetPolygon(c, -t) to c else c to offsetPolygon(c, t)
}

/**
 * Each edge of a counter-clockwise polygon moved [d] to its left (inwards), corners mitred where the moved
 * edges meet. Negative [d] grows it.
 */
public fun offsetPolygon(pts: List<Vec2>, d: Double): List<Vec2> {
    val n = pts.size
    fun line(i: Int): Pair<Vec2, Vec2> {
        val p = pts[i]; val q = pts[(i + 1) % n]
        val len = p.distanceTo(q).takeIf { it > 1e-9 } ?: 1.0
        val u = (q - p) * (1 / len)
        val off = Vec2(-u.y, u.x) * d
        return (p + off) to u
    }
    return List(n) { i ->
        val (a, ua) = line((i - 1 + n) % n)
        val (b, ub) = line(i)
        val cross = ua.x * ub.y - ua.y * ub.x
        if (abs(cross) < 1e-9) b // straight on: no corner to mitre
        else a + ua * (((b - a).x * ub.y - (b - a).y * ub.x) / cross)
    }
}

private fun arc(c: Vec2, r: Double, from: Double, to: Double, steps: Int = 16): List<Vec2> =
    (0..steps).map { val a = from + (to - from) * it / steps; Vec2(c.x + r * cos(a), c.y + r * sin(a)) }

private fun rect(x0: Double, y0: Double, x1: Double, y1: Double, dashed: Boolean = false) =
    SymbolLine(listOf(Vec2(x0, y0), Vec2(x1, y0), Vec2(x1, y1), Vec2(x0, y1)), dashed, closed = true)

private fun seg(x0: Double, y0: Double, x1: Double, y1: Double, dashed: Boolean = false) = SymbolLine(listOf(Vec2(x0, y0), Vec2(x1, y1)), dashed)

private fun ellipse(cx: Double, cy: Double, rx: Double, ry: Double) =
    SymbolLine((0 until 24).map { val a = 2 * PI * it / 24; Vec2(cx + rx * cos(a), cy + ry * sin(a)) }, closed = true)

/**
 * The plan symbol of a door (F-58), in local metres. The wall band is y ∈ ±[wall]/2; the door opens to +y
 * unless [flipSwing], hinged at −x unless [flipHinge]. [leaf] = 0 draws the leaf as a line, as CAD plans do.
 */
public fun doorSymbol(kind: DoorKind, w: Double, wall: Double, leaf: Double, flipHinge: Boolean, flipSwing: Boolean, height: Double = 2.0): List<SymbolLine> {
    val s = if (flipSwing) -1.0 else 1.0
    val y0 = s * wall / 2
    val h = if (flipHinge) w / 2 else -w / 2
    val out = mutableListOf<SymbolLine>()
    // jambs across the wall; a short tick on a plain line
    val jamb = if (wall > 1e-4) wall / 2 else 0.06
    out += seg(-w / 2, -jamb, -w / 2, jamb); out += seg(w / 2, -jamb, w / 2, jamb)
    fun leafAt(hx: Double, toX: Double, len: Double, side: Double = s, base: Double = y0) {
        val yb = base
        if (leaf > 1e-4) {
            val lx = if (toX > hx) leaf else -leaf
            out += rect(hx, yb, hx + lx, yb + side * len)
        } else out += seg(hx, yb, hx, yb + side * len)
        val start = if (side > 0) PI / 2 else -PI / 2
        val end = if (toX > hx) 0.0 else if (side > 0) PI else -PI
        out += SymbolLine(arc(Vec2(hx, yb), len, start, end))
    }
    when (kind) {
        DoorKind.HINGED -> leafAt(h, -h, w)
        DoorKind.DOUBLE -> { leafAt(-w / 2, 0.0, w / 2); leafAt(w / 2, 0.0, w / 2) }
        DoorKind.DOUBLE_ACTING -> { leafAt(h, -h, w, s, wall / 2 * s); leafAt(h, -h, w, -s, -wall / 2 * s) }
        DoorKind.SLIDING -> {
            val y = y0 + s * (leaf.coerceAtLeast(0.02) + 0.01)
            out += if (leaf > 1e-4) rect(-w / 2 - 0.05, y, w / 2 + 0.05, y + s * leaf) else seg(-w / 2 - 0.05, y, w / 2 + 0.05, y)
            val dir = if (flipHinge) 1.0 else -1.0 // slides open towards the hinge side
            out += SymbolLine(listOf(Vec2(-dir * w * 0.25, y + s * 0.12), Vec2(dir * w * 0.25, y + s * 0.12)))
            out += SymbolLine(listOf(Vec2(dir * w * 0.25 - dir * 0.08, y + s * 0.18), Vec2(dir * w * 0.25, y + s * 0.12), Vec2(dir * w * 0.25 - dir * 0.08, y + s * 0.06)))
        }
        DoorKind.DOUBLE_SLIDING -> {
            val y1 = y0 + s * 0.02; val y2 = y0 + s * 0.06
            out += seg(-w / 2 - 0.05, y1, 0.05, y1); out += seg(-0.05, y2, w / 2 + 0.05, y2)
        }
        DoorKind.POCKET -> {
            val px = if (flipHinge) 1.0 else -1.0
            out += seg(px * w / 2, 0.0, px * (w / 2 + w), 0.0, dashed = true) // the pocket in the wall
            out += seg(px * w / 2, 0.0, px * (w / 2 - w * 0.25), 0.0) // the leaf, a quarter pulled out
        }
        DoorKind.BIFOLD -> {
            val dy = s * w * 0.3
            out += SymbolLine(listOf(Vec2(-w / 2, y0), Vec2(-w / 4, y0 + dy), Vec2(0.0, y0)))
            out += SymbolLine(listOf(Vec2(0.0, y0), Vec2(w / 4, y0 + dy), Vec2(w / 2, y0)))
        }
        DoorKind.REVOLVING -> {
            out += SymbolLine(arc(Vec2(0.0, 0.0), w / 2, 0.0, 2 * PI, 32), closed = true)
            val r = w / 2 * 0.95
            for (k in 0 until 4) { val a = PI / 4 + k * PI / 2; out += seg(0.0, 0.0, r * cos(a), r * sin(a)) }
        }
        DoorKind.UP_AND_OVER -> out += rect(-w / 2, y0, w / 2, y0 + s * height, dashed = true)
        DoorKind.SECTIONAL -> {
            out += rect(-w / 2, y0, w / 2, y0 + s * height, dashed = true)
            var y = 0.5
            while (y < height - 0.1) { out += seg(-w / 2, y0 + s * y, w / 2, y0 + s * y, dashed = true); y += 0.5 }
        }
        DoorKind.ROLLER -> {
            out += seg(-w / 2, y0 + s * 0.04, w / 2, y0 + s * 0.04, dashed = true)
            out += rect(-w / 2, y0 + s * 0.06, w / 2, y0 + s * 0.3, dashed = true) // the drum box
        }
        DoorKind.OPENING -> Unit
    }
    return out
}

/** Plan detail inside a piece of furniture's footprint (F-60); back at +y. Empty for plain boxes. */
public fun furnitureSymbol(id: String, w: Double, d: Double): List<SymbolLine> {
    val x0 = -w / 2; val x1 = w / 2; val y0 = -d / 2; val y1 = d / 2
    return when (id) {
        "bed_double", "bed_single" -> {
            val n = if (id == "bed_double") 2 else 1
            val pw = (w - 0.1 * (n + 1)) / n
            List(n) { i -> val px = x0 + 0.1 + i * (pw + 0.1); rect(px, y1 - 0.08, px + pw, y1 - 0.38) } + seg(x0, y1 - 0.55, x1, y1 - 0.55)
        }
        "sofa", "armchair" -> listOf(rect(x0, y1, x1, y1 - 0.2), rect(x0, y1 - 0.2, x0 + 0.15, y0), rect(x1 - 0.15, y1 - 0.2, x1, y0))
        "chair" -> listOf(seg(x0, y1 - 0.06, x1, y1 - 0.06))
        "wardrobe" -> listOf(seg(x0 + 0.05, 0.0, x1 - 0.05, 0.0, dashed = true))
        "cooker" -> listOf(-1, 1).flatMap { sx -> listOf(-1, 1).map { sy -> ellipse(sx * w / 4, sy * d / 4, minOf(w, d) / 6, minOf(w, d) / 6) } }
        "sink_unit" -> listOf(rect(x0 + 0.08, y0 + 0.08, x1 - 0.08, y1 - 0.08), ellipse(0.0, 0.0, 0.03, 0.03))
        "fridge" -> listOf(seg(x0, y0, x1, y1), seg(x0, y1, x1, y0))
        "toilet" -> listOf(rect(x0, y1, x1, y1 - 0.18), ellipse(0.0, (y0 + y1 - 0.18) / 2, w * 0.42, (d - 0.18) * 0.48))
        "washbasin" -> listOf(ellipse(0.0, -0.03, w * 0.38, d * 0.36))
        "bathtub" -> listOf(rect(x0 + 0.06, y0 + 0.06, x1 - 0.06, y1 - 0.06), ellipse(x0 + 0.18, 0.0, 0.03, 0.03))
        "shower" -> listOf(seg(x0, y0, x1, y1), seg(x0, y1, x1, y0), ellipse(0.0, 0.0, 0.04, 0.04))
        "washing_machine", "dishwasher" -> listOf(ellipse(0.0, 0.0, minOf(w, d) * 0.35, minOf(w, d) * 0.35))
        "stairs" -> {
            val steps = maxOf(2, (d / 0.27).toInt())
            List(steps - 1) { i -> val y = y0 + d * (i + 1) / steps; seg(x0, y, x1, y) } +
                SymbolLine(listOf(Vec2(0.0, y0 + 0.1), Vec2(0.0, y1 - 0.15))) +
                SymbolLine(listOf(Vec2(-0.08, y1 - 0.3), Vec2(0.0, y1 - 0.15), Vec2(0.08, y1 - 0.3)))
        }
        else -> emptyList()
    }
}

/** Symbol of any item, door or furniture; empty for the rest. */
public fun SessionState.itemSymbol(id: String): List<SymbolLine> {
    val item = items.firstOrNull { it.id == id } ?: return emptyList()
    val (w, d) = itemSize(id) ?: return emptyList()
    val kind = item.door
    return if (kind != null) doorSymbol(kind, w, item.wallThickness ?: 0.0, d, item.flipHinge, item.flipSwing, item.height ?: 2.0)
    else furnitureSymbol(item.asset, w, d)
}

/** A symbol line in world coordinates. */
public fun SketchItem.toWorld(p: Vec2): Vec2 {
    val r = Math.toRadians(rotationDeg)
    return center + Vec2(cos(r) * p.x - sin(r) * p.y, sin(r) * p.x + cos(r) * p.y)
}
