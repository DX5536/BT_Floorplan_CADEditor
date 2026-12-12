package dev.btcad.app.plan

import dev.btcad.dxf.Arc
import dev.btcad.dxf.Circle
import dev.btcad.dxf.Dimension
import dev.btcad.dxf.DxfDocument
import dev.btcad.dxf.DxfEntity
import dev.btcad.dxf.Insert
import dev.btcad.dxf.Line
import dev.btcad.dxf.LwPolyline
import dev.btcad.dxf.Spline
import dev.btcad.dxf.Text
import dev.btcad.geometry.Box
import dev.btcad.geometry.Shape
import dev.btcad.geometry.Vec2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * GPU-friendly copy of the drawing (ARCHITECTURE §4.3): float segment arrays per layer/colour, **relative to
 * [origin]** so UTM magnitudes never reach float32 (N-02). Built once per file on a background thread.
 */
class RenderModel(
    val origin: Vec2,
    val bounds: Box,
    val batches: List<Batch>,
    val texts: List<RenderText>,
    val shapes: List<Shape>,
    val layerNames: List<String>,
) {
    /** [lines] holds x0,y0,x1,y1,… in local metres (y up). */
    class Batch(val layer: String, val aci: Int, val dashed: Boolean, val lines: FloatArray)

    class RenderText(val layer: String, val aci: Int, val x: Float, val y: Float, val height: Float, val rotationDeg: Float, val text: String, val halign: Int)

    fun local(p: Vec2): Pair<Float, Float> = (p.x - origin.x).toFloat() to (p.y - origin.y).toFloat()

    companion object {
        fun build(doc: DxfDocument): RenderModel {
            val flat = doc.flatten().filterNot { it is Insert }
            val bounds = doc.extents() ?: Box(0.0, 0.0, 30.0, 20.0) // an empty plan (a new sketch) opens at garden scale
            val origin = bounds.min
            val segs = LinkedHashMap<Pair<String, Int>, FloatArrayBuilder>()
            val texts = ArrayList<RenderText>()
            val shapes = ArrayList<Shape>()

            fun aciOf(e: DxfEntity): Int = if (e.color in 1..255) e.color else doc.layers[e.layer]?.color ?: 7
            fun out(e: DxfEntity) = segs.getOrPut(e.layer to aciOf(e)) { FloatArrayBuilder() }
            fun addPolyline(e: DxfEntity, pts: List<Vec2>) {
                val b = out(e)
                for (i in 0 until pts.size - 1) {
                    b.add((pts[i].x - origin.x).toFloat(), (pts[i].y - origin.y).toFloat())
                    b.add((pts[i + 1].x - origin.x).toFloat(), (pts[i + 1].y - origin.y).toFloat())
                }
            }
            fun arcPoints(c: Vec2, r: Double, startDeg: Double, endDeg: Double): List<Vec2> {
                var sweep = endDeg - startDeg
                while (sweep <= 0) sweep += 360.0
                val n = max(8, ceil(sweep / 6.0).toInt())
                return (0..n).map { k -> Math.toRadians(startDeg + sweep * k / n).let { Vec2(c.x + r * cos(it), c.y + r * sin(it)) } }
            }

            for ((idx, e) in flat.withIndex()) {
                val sid = e.handle ?: "e$idx"
                if (doc.layers[e.layer]?.visible == false) continue
                when (e) {
                    is Line -> { addPolyline(e, listOf(e.a, e.b)); shapes += Shape(sid, listOf(e.a, e.b), false) }
                    is LwPolyline -> {
                        val pts = e.tessellate()
                        addPolyline(e, pts)
                        // snap to the curve, not the chord. shortcut: arc steps also act as vertices, fine at 6–10° steps
                        shapes += if (e.bulges.all { it == 0.0 }) Shape(sid, e.points, e.closed) else Shape(sid, pts, false)
                    }
                    is Spline -> {
                        addPolyline(e, e.points)
                        // snap to the ends only: spline text outlines would otherwise bury the walls in snap points
                        shapes += Shape(sid, listOf(e.points.first(), e.points.last()), false)
                    }
                    is Circle -> { addPolyline(e, arcPoints(e.center, e.radius, 0.0, 360.0)); shapes += Shape(sid, emptyList(), false, center = e.center) }
                    is Arc -> {
                        val pts = arcPoints(e.center, e.radius, e.startDeg, e.endDeg)
                        addPolyline(e, pts)
                        shapes += Shape(sid, pts, false, center = e.center)
                    }
                    is Text -> if (e.text.isNotBlank()) texts += RenderText(
                        e.layer, aciOf(e), (e.position.x - origin.x).toFloat(), (e.position.y - origin.y).toFloat(),
                        e.height.toFloat(), e.rotationDeg.toFloat(), e.text, e.halign,
                    )
                    is Dimension -> {
                        // the rendered geometry lives in the dimension block; draw it when present
                        val block = e.blockName?.let { doc.blocks[it] }
                        val k = doc.unitScale // dimension blocks are in drawing units, like model space
                        block?.entities?.forEach { be ->
                            when (be) {
                                is Line -> addPolyline(e, listOf(be.a * k, be.b * k))
                                is Text -> texts += RenderText(e.layer, aciOf(e), (be.position.x * k - origin.x).toFloat(), (be.position.y * k - origin.y).toFloat(), (be.height * k).toFloat(), be.rotationDeg.toFloat(), be.text, be.halign)
                                else -> {}
                            }
                        }
                    }
                    is Insert -> {}
                }
            }
            val batches = segs.map { (k, v) ->
                val lt = doc.layers[k.first]?.linetype.orEmpty().uppercase()
                Batch(k.first, k.second, "DASH" in lt || "HIDDEN" in lt, v.toArray())
            }
            return RenderModel(origin, bounds, batches, texts, shapes, doc.layers.keys.toList())
        }
    }
}

private class FloatArrayBuilder {
    private var a = FloatArray(256)
    private var n = 0
    fun add(x: Float, y: Float) {
        if (n + 2 > a.size) a = a.copyOf(a.size * 2)
        a[n++] = x; a[n++] = y
    }
    fun toArray(): FloatArray = a.copyOf(n)
}
