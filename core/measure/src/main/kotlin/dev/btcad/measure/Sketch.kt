package dev.btcad.measure

import dev.btcad.geometry.Vec2
import kotlin.math.cos
import kotlin.math.sin

public enum class AssetGroup { SHAPE, BUILDING, FENCE, SURFACE, PLANT, WATER, PLAY, OUTDOOR_LIVING }

/** A catalogue entry: name and a typical size in metres (width along x, depth along y before rotation). */
public data class Asset(
    val id: String,
    val name: String,
    val group: AssetGroup,
    val width: Double,
    val depth: Double = width,
    val round: Boolean = false,
    /** Fences: square post size and the usual spacing between post centres, in metres. */
    val postSize: Double? = null,
    val postSpacing: Double? = null,
    /** Outline in item-local units (x across the width, y across the depth, both −0,5..0,5); null = rectangle. */
    val outline: List<Vec2>? = null,
)

/**
 * Outdoor items for rough site sketches (F-44). Sizes are common real-world sizes, so a dropped item already
 * looks right; the user then types or measures the real ones. Planner 5D and Yard Planner scale items in %,
 * which is what users complain about: here every size is in metres.
 */
public object OutdoorAssets {
    public val all: List<Asset> = listOf(
        Asset("rect", "Rectangle", AssetGroup.SHAPE, 2.0),
        Asset("circle", "Circle", AssetGroup.SHAPE, 2.0, round = true),
        Asset("square", "Square", AssetGroup.SHAPE, 2.0, 2.0),
        Asset("parallelogram", "Parallelogram", AssetGroup.SHAPE, 3.0, 2.0, outline = shape(-0.5 to -0.5, 0.3 to -0.5, 0.5 to 0.5, -0.3 to 0.5)),
        Asset("trapezoid", "Trapezoid", AssetGroup.SHAPE, 3.0, 2.0, outline = shape(-0.5 to -0.5, 0.5 to -0.5, 0.3 to 0.5, -0.3 to 0.5)),
        Asset("triangle", "Triangle", AssetGroup.SHAPE, 3.0, 2.0, outline = shape(-0.5 to -0.5, 0.5 to -0.5, 0.0 to 0.5)),
        Asset("right_triangle", "Right triangle", AssetGroup.SHAPE, 3.0, 2.0, outline = shape(-0.5 to -0.5, 0.5 to -0.5, -0.5 to 0.5)),
        Asset("l_shape", "L-shape", AssetGroup.SHAPE, 3.0, 3.0, outline = shape(-0.5 to -0.5, 0.5 to -0.5, 0.5 to 0.0, 0.0 to 0.0, 0.0 to 0.5, -0.5 to 0.5)),

        Asset("house", "House", AssetGroup.BUILDING, 10.0, 8.0),
        Asset("garage", "Garage", AssetGroup.BUILDING, 3.0, 6.0),
        Asset("double_garage", "Double garage", AssetGroup.BUILDING, 6.0, 6.0),
        Asset("carport", "Carport", AssetGroup.BUILDING, 3.0, 5.0),
        Asset("shed", "Shed", AssetGroup.BUILDING, 2.5, 2.0),
        Asset("pavilion", "Pavilion", AssetGroup.BUILDING, 3.0, 3.0),
        Asset("pergola", "Pergola", AssetGroup.BUILDING, 4.0, 3.0),
        Asset("greenhouse", "Greenhouse", AssetGroup.BUILDING, 3.0, 2.0),

        Asset("terrace", "Terrace", AssetGroup.SURFACE, 5.0, 3.0),
        Asset("driveway", "Driveway", AssetGroup.SURFACE, 3.0, 8.0),
        Asset("parking", "Parking space", AssetGroup.SURFACE, 2.5, 5.0),
        Asset("path", "Path", AssetGroup.SURFACE, 1.2, 6.0),
        Asset("lawn", "Lawn", AssetGroup.SURFACE, 8.0, 6.0),
        Asset("gravel", "Gravel area", AssetGroup.SURFACE, 3.0, 3.0),

        Asset("tree", "Tree", AssetGroup.PLANT, 5.0, round = true),
        Asset("small_tree", "Small tree", AssetGroup.PLANT, 2.5, round = true),
        Asset("shrub", "Shrub", AssetGroup.PLANT, 1.5, round = true),
        Asset("hedge", "Hedge", AssetGroup.PLANT, 5.0, 0.8),
        // posts 6–8 cm, mostly 2,5 m apart (seen in a real Lageplan: ZAUN_PFOSTEN); width = run length, depth = fence thickness
        Asset("fence_wood", "Wooden fence", AssetGroup.FENCE, 10.0, 0.08, postSize = 0.08, postSpacing = 2.5),
        Asset("fence_metal", "Metal fence", AssetGroup.FENCE, 10.0, 0.06, postSize = 0.06, postSpacing = 2.5),
        Asset("fence_mesh", "Wire mesh fence", AssetGroup.FENCE, 10.0, 0.05, postSize = 0.05, postSpacing = 2.5),
        Asset("gate", "Gate", AssetGroup.FENCE, 1.2, 0.08, postSize = 0.1, postSpacing = 1.2),
        Asset("wall", "Wall", AssetGroup.FENCE, 4.0, 0.24),
        Asset("garden_wall", "Garden wall", AssetGroup.FENCE, 5.0, 0.3),
        Asset("flower_bed", "Flower bed", AssetGroup.PLANT, 3.0, 1.0),
        Asset("vegetable_patch", "Vegetable patch", AssetGroup.PLANT, 3.0, 2.0),
        Asset("raised_bed", "Raised bed", AssetGroup.PLANT, 2.0, 1.0),

        Asset("pool", "Pool", AssetGroup.WATER, 8.0, 4.0),
        Asset("pond", "Pond", AssetGroup.WATER, 3.0, round = true),
        Asset("hot_tub", "Hot tub", AssetGroup.WATER, 2.2, 2.2),
        Asset("rain_tank", "Rain tank", AssetGroup.WATER, 1.0, round = true),

        // play equipment: the frame, not the safety area around it (EN 1176 asks for more room)
        Asset("swing", "Swing", AssetGroup.PLAY, 3.5, 2.0),
        Asset("trampoline", "Trampoline", AssetGroup.PLAY, 3.66, round = true),
        Asset("sandbox", "Sandbox", AssetGroup.PLAY, 2.0, 2.0),
        Asset("playhouse", "Playhouse", AssetGroup.PLAY, 1.5, 1.5),
        Asset("slide", "Slide", AssetGroup.PLAY, 4.0, 1.0),

        Asset("table", "Table and chairs", AssetGroup.OUTDOOR_LIVING, 2.5, 2.0),
        Asset("bench", "Bench", AssetGroup.OUTDOOR_LIVING, 1.8, 0.6),
        Asset("bbq", "Barbecue", AssetGroup.OUTDOOR_LIVING, 1.2, 0.6),
        Asset("fire_pit", "Fire pit", AssetGroup.OUTDOOR_LIVING, 1.2, round = true),
        Asset("clothes_dryer", "Rotary dryer", AssetGroup.OUTDOOR_LIVING, 3.0, round = true),
        Asset("compost", "Compost", AssetGroup.OUTDOOR_LIVING, 1.0, 1.0),
        Asset("bins", "Bin store", AssetGroup.OUTDOOR_LIVING, 2.0, 1.0),
    )

    public fun byId(id: String): Asset? = all.firstOrNull { it.id == id }
}

/**
 * A rough item on the plan (F-44). [width] and [depth] are what the user sketched or typed; the measured size
 * lives in the readings of [widthSlot] / [depthSlot] and wins once there is one (see [SessionState.itemSize]).
 */
public data class SketchItem(
    val id: String,
    val asset: String,
    val label: String,
    val center: Vec2,
    val width: Double,
    val depth: Double,
    val rotationDeg: Double,
    val round: Boolean,
    val widthSlot: String,
    /** Null for round items: one diameter. */
    val depthSlot: String?,
    /** ARGB colour the user picked; null = the colour of its kind. */
    val color: Long? = null,
    val postSize: Double? = null,
    val postSpacing: Double? = null,
    /** Fence gaps the user set from the start, post centre to post centre; the rest follow [postSpacing]. */
    val gaps: List<Double> = emptyList(),
)

/**
 * Post centres along a fence of [length], from its start: the custom [SketchItem.gaps] first, then every
 * [SketchItem.postSpacing], always a post at both ends. Empty for items without posts.
 */
public fun SketchItem.postOffsets(length: Double): List<Double> {
    val spacing = postSpacing?.takeIf { it > 0.05 } ?: return emptyList()
    val out = mutableListOf(0.0)
    var at = 0.0
    for (g in gaps) { if (g <= 0 || at + g >= length - 1e-6) break; at += g; out += at }
    while (at + spacing < length - 0.05) { at += spacing; out += at } // a stub under 5 cm merges into the end post
    out += length
    return out
}

/** Current size of an item: measured where measured, else as sketched. */
public fun SessionState.itemSize(id: String): Pair<Double, Double>? {
    val item = items.firstOrNull { it.id == id } ?: return null
    val w = slot(item.widthSlot)?.effectiveValue ?: item.width
    val d = if (item.round) w else item.depthSlot?.let { slot(it)?.effectiveValue } ?: item.depth
    return w to d
}

/** Corners of an item's footprint (its bounding box for round items), counter-clockwise from bottom-left. */
public fun SessionState.itemCorners(id: String): List<Vec2>? {
    val item = items.firstOrNull { it.id == id } ?: return null
    val (w, d) = itemSize(id)!!
    // shortcut: width/depth slots stay on the bounding rectangle for slanted shapes; add per-edge slots if users measure those edges
    val local = OutdoorAssets.byId(item.asset)?.outline ?: return corners(item.center, w, d, item.rotationDeg)
    val r = Math.toRadians(item.rotationDeg)
    val ux = Vec2(kotlin.math.cos(r), kotlin.math.sin(r))
    val uy = Vec2(-kotlin.math.sin(r), kotlin.math.cos(r))
    return local.map { item.center + ux * (it.x * w) + uy * (it.y * d) }
}

private fun shape(vararg p: Pair<Double, Double>): List<Vec2> = p.map { Vec2(it.first, it.second) }

/** Corners of a w × d rectangle around [c] rotated by [deg], counter-clockwise from bottom-left. */
public fun corners(c: Vec2, w: Double, d: Double, deg: Double): List<Vec2> {
    val r = Math.toRadians(deg)
    val ux = Vec2(cos(r), sin(r))
    val uy = Vec2(-sin(r), cos(r))
    return listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).map { (sx, sy) -> c + ux * (sx * w / 2) + uy * (sy * d / 2) }
}
