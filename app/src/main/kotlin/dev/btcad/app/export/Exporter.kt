package dev.btcad.app.export

import dev.btcad.dxf.DxfPatchWriter
import dev.btcad.geometry.Segment
import dev.btcad.geometry.Vec2
import dev.btcad.measure.Format
import dev.btcad.measure.MeasurementSlot
import dev.btcad.measure.SessionState
import dev.btcad.measure.SlotKind
import dev.btcad.measure.SlotStatus
import dev.btcad.measure.SlotOrigin
import dev.btcad.measure.itemCorners
import dev.btcad.measure.door
import dev.btcad.measure.itemSymbol
import dev.btcad.measure.itemWalls
import dev.btcad.measure.toWorld
import dev.btcad.measure.itemSize
import dev.btcad.measure.postOffsets

/**
 * F-13: a new DXF that keeps every original byte and adds measurement layers, plus a CSV report.
 * Real DIMENSION entities on MESS_ERGEBNIS are a later step (DXF_SPEC §4); for now each measured distance gets a
 * line between its feature points and a text with value, status glyph and Δ.
 */
object Exporter {
    const val LAYER_RESULT = "MESS_ERGEBNIS"
    const val LAYER_DELTA = "MESS_DELTA"
    /** Sketch items and rough lines (F-43/F-44), at their measured size where measured. */
    const val LAYER_SKETCH = "SKIZZE"

    /** [unitScale] = metres per drawing unit (DxfDocument.unitScale): the session is in metres, the file may be in mm. */
    fun dxf(source: ByteArray, st: SessionState, decimalComma: Boolean = true, unitScale: Double = 1.0): ByteArray {
        fun u(p: Vec2) = p * (1 / unitScale)
        val w = DxfPatchWriter(source)
            .addLayer(LAYER_RESULT, color = 3)
            .addLayer(LAYER_DELTA, color = 1)
        if (st.items.isNotEmpty() || st.slots.any { it.origin == SlotOrigin.SKETCH }) w.addLayer(LAYER_SKETCH, color = 8)
        for (item in st.items) {
            val (iw, _) = st.itemSize(item.id) ?: continue
            val posts = item.postOffsets(iw)
            if (posts.isNotEmpty()) {
                // fence: the run as one line, each post as its own square outline, like ZAUN / ZAUN_PFOSTEN in real plans
                val r = Math.toRadians(item.rotationDeg)
                val ux = dev.btcad.geometry.Vec2(kotlin.math.cos(r), kotlin.math.sin(r))
                val start = item.center - ux * (iw / 2)
                w.addLine(LAYER_SKETCH, u(start), u(start + ux * iw))
                val ps = item.postSize ?: 0.08
                for (o in posts) dev.btcad.measure.corners(start + ux * o, ps, ps, item.rotationDeg).let { c ->
                    (c + c.first()).zipWithNext().forEach { (a, b) -> w.addLine(LAYER_SKETCH, u(a), u(b)) }
                }
            } else if (item.round) w.addCircle(LAYER_SKETCH, u(item.center), iw / 2 / unitScale)
            else {
                fun loop(c: List<dev.btcad.geometry.Vec2>) = (c + c.first()).zipWithNext().forEach { (a, b) -> w.addLine(LAYER_SKETCH, u(a), u(b)) }
                // F-57–F-60: wall band as outer + inner outline, doors and furniture as their plan symbol
                val walls = st.itemWalls(item.id)
                if (walls != null) { loop(walls.first); loop(walls.second) } else if (item.door == null) loop(st.itemCorners(item.id)!!)
                for (l in st.itemSymbol(item.id)) {
                    val pts = l.points.map { item.toWorld(it) }.let { if (l.closed) it + it.first() else it }
                    pts.zipWithNext().forEach { (a, b) -> w.addLine(LAYER_SKETCH, u(a), u(b)) }
                }
            }
            w.addText(LAYER_SKETCH, u(item.center), 0.25 / unitScale, item.label, item.rotationDeg.let { if (it > 90 && it <= 270) it - 180 else it })
        }
        // rough lines nobody measured yet still belong to the sketch
        for (s in st.slots) if (s.origin == SlotOrigin.SKETCH && s.effectiveValue == null && s.points.size == 2 && st.items.none { it.widthSlot == s.id || it.depthSlot == s.id }) {
            w.addLine(LAYER_SKETCH, u(s.points[0]), u(s.points[1]))
        }
        for (s in st.slots) {
            val v = s.effectiveValue ?: continue
            if (s.points.size < 2) continue
            val pts = if (s.kind == SlotKind.POLYGON) s.points + s.points.first() else s.points
            val layer = if (s.status == SlotStatus.OK || s.status == SlotStatus.MEASURED) LAYER_RESULT else LAYER_DELTA
            for (i in 0 until pts.size - 1) w.addLine(layer, u(pts[i]), u(pts[i + 1]))
            val a = s.points[0]
            val b = s.points[1]
            val dir = (b - a).normalized()
            val at = Segment(a, b).midpoint + dir.perpendicular() * 0.25
            val rot = Math.toDegrees(kotlin.math.atan2(dir.y, dir.x)).let { if (it > 90 || it <= -90) it + 180 else it }
            w.addText(layer, u(at), 0.18 / unitScale, label(s, v, decimalComma), rot)
        }
        return w.toBytes()
    }

    private fun label(s: MeasurementSlot, v: Double, comma: Boolean): String {
        val glyph = when (s.status) {
            SlotStatus.OK, SlotStatus.MEASURED -> "✓"
            SlotStatus.WARN -> "!"
            SlotStatus.CONFLICT -> "✕"
            SlotStatus.UNMEASURED -> ""
        }
        val delta = s.delta?.let { " Δ" + Format.delta(it, comma) } ?: ""
        return Format.metres(v, comma).removeSuffix(" m") + " $glyph$delta"
    }

    fun csv(st: SessionState, decimalComma: Boolean = true): String {
        val sep = if (decimalComma) ";" else ","
        fun n(d: Double?) = d?.let { "%.4f".format(java.util.Locale.ROOT, it).let { s -> if (decimalComma) s.replace('.', ',') else s } } ?: ""
        val header = listOf("id", "kind", "label", "drawn_m", "annotated_m", "measured_m", "delta_m", "status", "readings", "sources", "note")
        val rows = st.slots.map { s ->
            val rs = st.readingsOf(s.id)
            listOf(
                s.id, s.kind.name, s.label.orEmpty(), n(s.drawnValue.takeUnless { it.isNaN() }), n(s.annotatedValue),
                n(s.effectiveValue), n(s.delta), s.status.name, rs.joinToString(" ") { n(it.value) },
                rs.map { it.source.name }.distinct().joinToString(" "), s.note.orEmpty(),
            ).joinToString(sep) { "\"" + it.replace("\"", "\"\"") + "\"" }
        }
        return (listOf(header.joinToString(sep)) + rows).joinToString("\r\n")
    }
}
