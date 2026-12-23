package dev.btcad.app.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import dev.btcad.app.plan.RenderModel
import androidx.compose.ui.graphics.toArgb
import dev.btcad.measure.itemCorners
import dev.btcad.measure.door
import dev.btcad.measure.itemSymbol
import dev.btcad.measure.itemWalls
import dev.btcad.measure.toWorld
import dev.btcad.measure.itemSize
import dev.btcad.measure.Report
import dev.btcad.measure.SessionState
import dev.btcad.measure.SlotKind
import dev.btcad.measure.SlotStatus
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Prints a [Report] as an A4 PDF (F-13): header and summary, the plan with numbered measurements, then one table
 * per section. Layout only; every number is already formatted by [Report].
 */
object ReportPdf {
    private const val W = 595f // = PAGE_WIDTH
    private const val H = 842f // = PAGE_HEIGHT
    private const val M = 40f
    private const val ROW = 15f

    const val PAGE_WIDTH = 595 // A4 in PostScript points
    const val PAGE_HEIGHT = 842

    /** Where pages are drawn: PDF pages on the device, bitmaps in tests (Robolectric has no native PDF writer). */
    interface Pages {
        fun start(number: Int): Canvas
        fun end()
    }

    fun render(report: Report, st: SessionState, plan: RenderModel?, photo: (String) -> Bitmap? = { null }): ByteArray {
        val doc = PdfDocument()
        try {
            var page: PdfDocument.Page? = null
            layout(report, st, plan, photo, object : Pages {
                override fun start(number: Int): Canvas =
                    doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, number).create()).also { page = it }.canvas
                override fun end() { doc.finishPage(page) }
            })
            return ByteArrayOutputStream().also { doc.writeTo(it) }.toByteArray()
        } finally {
            doc.close()
        }
    }

    /** [photo] loads a photo file by name; the report lists them and prints the ones it can load. */
    fun layout(report: Report, st: SessionState, plan: RenderModel?, photo: (String) -> Bitmap?, pages: Pages) {
        val w = Writer(pages, report)
        w.header()
        if (plan != null && report.numberOf.isNotEmpty()) w.plan(plan, st)
        w.distances()
        w.areas()
        w.manual()
        w.inbox()
        w.photos(photo)
        w.aiPage()
        w.finish()
    }

    private fun statusColor(s: SlotStatus) = when (s) {
        SlotStatus.OK, SlotStatus.MEASURED -> 0xFF1B7F3B.toInt()
        SlotStatus.WARN -> 0xFFB26A00.toInt()
        SlotStatus.CONFLICT -> 0xFFC62828.toInt()
        SlotStatus.UNMEASURED -> 0xFF757575.toInt()
    }

    private fun statusText(s: SlotStatus) = when (s) {
        SlotStatus.OK -> "OK"
        SlotStatus.WARN -> "Check"
        SlotStatus.CONFLICT -> "Conflict"
        SlotStatus.UNMEASURED -> "Not measured"
        SlotStatus.MEASURED -> "Measured"
    }

    private class Col(val title: String, val width: Float, val right: Boolean = false)

    private class Writer(val pages: Pages, val r: Report) {
        private var pageNo = 0
        private var open = false
        private lateinit var c: Canvas
        private var y = 0f

        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f; color = Color.BLACK }
        private val bold = Paint(text).apply { typeface = Typeface.DEFAULT_BOLD }
        private val grey = Paint(text).apply { color = 0xFF616161.toInt() }
        private val rule = Paint().apply { color = 0xFFBDBDBD.toInt(); strokeWidth = 0.5f }

        init { newPage() }

        private fun newPage() {
            finish()
            pageNo++
            c = pages.start(pageNo)
            open = true
            y = M
        }

        private fun footer() {
            c.drawText("${r.fileName} · source DXF unchanged", M, H - 20f, grey)
            val p = "Page $pageNo"
            c.drawText(p, W - M - grey.measureText(p), H - 20f, grey)
        }

        fun finish() { if (open) { footer(); pages.end(); open = false } }

        private fun need(h: Float) { if (y + h > H - 40f) newPage() }

        fun header() {
            val title = Paint(bold).apply { textSize = 16f }
            c.drawText(r.title, M, y + 14f, title)
            y += 30f
            val meta = listOfNotNull("Created ${r.createdAt}", "Tolerance ${r.tolerance}", r.meter?.let { "Meter $it" })
            c.drawText(meta.joinToString("   ·   "), M, y, grey)
            y += 18f
            val s = r.summary
            val parts = listOf(
                "${s.ok + s.measuredOnly} OK" to SlotStatus.OK,
                "${s.warn} to check" to SlotStatus.WARN,
                "${s.conflict} conflict${if (s.conflict == 1) "" else "s"}" to SlotStatus.CONFLICT,
                "${s.unmeasured} not measured" to SlotStatus.UNMEASURED,
            )
            var x = M
            for ((label, st) in parts) {
                val p = Paint(bold).apply { textSize = 10f; color = statusColor(st) }
                c.drawText(label, x, y, p)
                x += p.measureText(label) + 18f
            }
            if (s.inbox > 0) c.drawText("${s.inbox} unassigned in the inbox", x, y, Paint(bold).apply { textSize = 10f })
            y += 16f
        }

        /** The plan zoomed to what was measured, with the report's numbers on it. */
        fun plan(plan: RenderModel, st: SessionState) {
            val boxH = 330f
            need(boxH + 10f)
            val left = M
            val top = y
            val boxW = W - 2 * M
            val slots = st.slots.filter { it.id in r.numberOf }
            val pts = (slots.flatMap { it.points } + st.items.flatMap { st.itemCorners(it.id).orEmpty() }).map { plan.local(it) }
            var minX = pts.minOf { it.first }; var maxX = pts.maxOf { it.first }
            var minY = pts.minOf { it.second }; var maxY = pts.maxOf { it.second }
            val pad = max(maxX - minX, maxY - minY) * 0.12f + 0.5f
            minX -= pad; maxX += pad; minY -= pad; maxY += pad
            val scale = min(boxW / (maxX - minX), boxH / (maxY - minY))
            val ox = left + (boxW - (maxX - minX) * scale) / 2
            val oy = top + (boxH - (maxY - minY) * scale) / 2
            fun px(x: Float) = ox + (x - minX) * scale
            fun py(yy: Float) = oy + (maxY - yy) * scale // y up in the drawing, down on paper

            c.save()
            c.clipRect(left, top, left + boxW, top + boxH)
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB0B0B0.toInt(); strokeWidth = 0.35f }
            for (b in plan.batches) {
                val a = b.lines
                var i = 0
                while (i + 3 < a.size) { c.drawLine(px(a[i]), py(a[i + 1]), px(a[i + 2]), py(a[i + 3]), line); i += 4 }
            }
            // sketch items (F-44): tinted footprint and name, under the numbered measurements
            val itemText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 6.5f; textAlign = Paint.Align.CENTER }
            for (item in st.items) {
                val colour = item.color?.toInt() ?: dev.btcad.app.plan.itemColor(dev.btcad.measure.OutdoorAssets.byId(item.asset)?.group).toArgb()
                val (iw, _) = st.itemSize(item.id) ?: continue
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour; alpha = 36 }
                val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour; style = Paint.Style.STROKE; strokeWidth = 0.8f }
                val (cx, cy) = plan.local(item.center).let { px(it.first) to py(it.second) }
                if (item.round) {
                    c.drawCircle(cx, cy, (iw / 2 * scale).toFloat(), fill); c.drawCircle(cx, cy, (iw / 2 * scale).toFloat(), edge)
                } else {
                    fun path(pts: List<dev.btcad.geometry.Vec2>, close: Boolean = true): Path {
                        val q = pts.map { plan.local(it) }.map { px(it.first) to py(it.second) }
                        return Path().apply { moveTo(q[0].first, q[0].second); q.drop(1).forEach { lineTo(it.first, it.second) }; if (close) close() }
                    }
                    // F-57–F-60: walls as a solid band, doors and furniture as their plan symbol
                    val walls = st.itemWalls(item.id)
                    if (walls != null) {
                        val band = path(walls.first).apply { addPath(path(walls.second)); fillType = Path.FillType.EVEN_ODD }
                        c.drawPath(band, Paint(fill).apply { alpha = 150 }); c.drawPath(path(walls.first), edge); c.drawPath(path(walls.second), edge)
                    } else if (item.door == null) path(st.itemCorners(item.id)!!).let { c.drawPath(it, fill); c.drawPath(it, edge) }
                    for (l in st.itemSymbol(item.id)) c.drawPath(path(l.points.map { item.toWorld(it) }, l.closed), edge)
                }
                itemText.color = colour
                c.drawText(item.label, cx, cy - 9f, itemText)
            }
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.4f; style = Paint.Style.STROKE }
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            val num = Paint(bold).apply { textSize = 7f; textAlign = Paint.Align.CENTER }
            val placed = ArrayList<Pair<Float, Float>>()
            fun marker(x0: Float, y0: Float, n: Int, colour: Int) {
                // markers 14 pt across: nudge a new one off any it would cover (short dimensions sit close together)
                val (x, yy) = listOf(0f to 0f, 0f to -15f, 0f to 15f, 15f to 0f, -15f to 0f, 15f to -15f, -15f to 15f)
                    .map { (dx, dy) -> x0 + dx to y0 + dy }
                    .firstOrNull { (cx, cy) -> placed.none { (px, py) -> (px - cx) * (px - cx) + (py - cy) * (py - cy) < 14f * 14f } } ?: (x0 to y0)
                placed += x to yy
                stroke.color = colour
                c.drawCircle(x, yy, 6.5f, dot)
                c.drawCircle(x, yy, 6.5f, stroke.apply { strokeWidth = 1f })
                num.color = colour
                c.drawText(n.toString(), x, yy + 2.5f, num)
            }
            for (s in slots) {
                val colour = statusColor(s.status)
                val p = s.points.map { plan.local(it) }.map { px(it.first) to py(it.second) }
                stroke.color = colour; stroke.strokeWidth = 1.4f
                if (s.kind == SlotKind.POLYGON) {
                    val path = Path().apply { moveTo(p[0].first, p[0].second); p.drop(1).forEach { lineTo(it.first, it.second) }; close() }
                    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour; alpha = 28 })
                    c.drawPath(path, stroke)
                    // off the centroid, where diagonals cross and put their own numbers
                    marker(p.map { it.first }.average().toFloat(), p.map { it.second }.average().toFloat() - 16f, r.numberOf.getValue(s.id), colour)
                } else {
                    c.drawLine(p[0].first, p[0].second, p[1].first, p[1].second, stroke)
                    marker((p[0].first + p[1].first) / 2, (p[0].second + p[1].second) / 2, r.numberOf.getValue(s.id), colour)
                }
            }
            c.restore()
            c.drawRect(left, top, left + boxW, top + boxH, Paint().apply { style = Paint.Style.STROKE; color = 0xFFBDBDBD.toInt(); strokeWidth = 0.5f })
            y = top + boxH + 14f
        }

        private fun section(title: String) {
            need(60f)
            y += 22f
            c.drawText(title, M, y, Paint(bold).apply { textSize = 11f })
            y += 6f
        }

        private fun fit(s: String, width: Float, p: Paint): String {
            if (p.measureText(s) <= width - 4f) return s
            var t = s
            while (t.isNotEmpty() && p.measureText("$t…") > width - 4f) t = t.dropLast(1)
            return "$t…"
        }

        private fun table(cols: List<Col>, rows: List<List<String>>, colourOf: (Int) -> Int? = { null }) {
            fun head() {
                var x = M
                y += ROW - 4f
                for (col in cols) {
                    val tx = if (col.right) x + col.width - 4f - grey.measureText(col.title) else x
                    c.drawText(col.title, tx, y, grey); x += col.width
                }
                y += 4f
                c.drawLine(M, y, W - M, y, rule)
            }
            head()
            rows.forEachIndexed { i, row ->
                if (y + ROW > H - 40f) { newPage(); head() }
                y += ROW - 4f
                var x = M
                row.forEachIndexed { j, cell ->
                    val col = cols[j]
                    val p = colourOf(j * 10_000 + i)?.let { Paint(bold).apply { color = it } } ?: text
                    val s = fit(cell, col.width, p)
                    val tx = if (col.right) x + col.width - 4f - p.measureText(s) else x
                    c.drawText(s, tx, y, p); x += col.width
                }
                y += 4f
                c.drawLine(M, y, W - M, y, rule)
            }
        }

        fun distances() {
            if (r.distances.isEmpty()) return
            section("Distances")
            val cols = listOf(
                Col("No", 22f), Col("Name", 112f), Col("Drawn", 58f, true), Col("Measured", 60f, true), Col("Δ", 46f, true),
                Col("", 8f), Col("Status", 74f), Col("Source", 56f), Col("Time", 79f),
            )
            table(cols, r.distances.map { d ->
                listOf(d.no.toString(), d.name + (d.note.takeIf { it.isNotEmpty() && !d.name.contains(it) }?.let { " · $it" } ?: ""), d.drawn, d.measured, d.delta, "", statusText(d.status), d.sources, d.time)
            }) { key -> if (key / 10_000 == 6) statusColor(r.distances[key % 10_000].status) else null }
        }

        fun areas() {
            if (r.areas.isEmpty()) return
            section("Areas")
            val cols = listOf(Col("No", 22f), Col("Name", 110f), Col("Drawn", 62f, true), Col("Measured", 62f, true), Col("Lengths", 52f, true), Col("", 8f), Col("Squareness", 199f))
            table(cols, r.areas.map { a ->
                listOf(a.no.toString(), a.name, a.drawnArea, a.measuredArea, a.progress, "", if (!a.fits) "Sides do not fit together" else a.squareness)
            }) { key -> if (key / 10_000 == 6 && !r.areas[key % 10_000].fits) statusColor(SlotStatus.CONFLICT) else null }
        }

        fun manual() {
            if (r.manual.isEmpty()) return
            section("Other measured values")
            val cols = listOf(Col("No", 22f), Col("Name", 165f), Col("Measured", 70f, true), Col("", 8f), Col("Source", 60f), Col("Time", 70f), Col("Note", 120f))
            table(cols, r.manual.map { m -> listOf(m.no.toString(), m.name, m.measured, "", m.sources, m.time, m.note) })
        }

        /** Long text, wrapped to the page width; continues on a new page when full. */
        private fun paragraph(t: String, p: Paint, lineH: Float, width: Float = W - 2 * M) {
            for (raw in t.split('\n')) {
                if (raw.isEmpty()) { y += lineH / 2; continue }
                var line = ""
                for (word in raw.split(' ')) {
                    val next = if (line.isEmpty()) word else "$line $word"
                    if (p.measureText(next) > width && line.isNotEmpty()) {
                        need(lineH); c.drawText(line, M, y + lineH, p); y += lineH; line = word
                    } else line = next
                }
                need(lineH); c.drawText(line, M, y + lineH, p); y += lineH
            }
        }

        /** Two photos per page, each with its number, linked measurement and note (F-33). */
        fun photos(load: (String) -> Bitmap?) {
            if (r.photos.isEmpty()) return
            newPage()
            c.drawText("Photos", M, y + 11f, Paint(bold).apply { textSize = 11f })
            y += 20f
            val slotH = (H - 40f - y) / 2 - 6f
            r.photos.forEachIndexed { i, p ->
                if (i > 0 && i % 2 == 0) { newPage(); y += 4f }
                val top = y
                val caption = listOfNotNull("P${p.no}", p.slotNo?.let { "measurement $it" }, p.time).joinToString("  ·  ")
                c.drawText(caption, M, top + 10f, bold)
                var textY = top + 14f
                if (p.note.isNotEmpty()) { y = textY; paragraph(p.note, text, 11f); textY = y }
                val box = RectF(M, textY + 4f, W - M, top + slotH)
                val bmp = load(p.file)
                if (bmp == null) {
                    c.drawText("Image missing: ${p.file}", M, box.top + 12f, grey)
                } else {
                    val s = minOf(box.width() / bmp.width, box.height() / bmp.height)
                    val w = bmp.width * s
                    val h = bmp.height * s
                    val dst = RectF(box.left, box.top, box.left + w, box.top + h)
                    c.drawBitmap(bmp, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
                }
                y = top + slotH + 12f
            }
        }

        /** The brief for another AI assistant, with the data in plain rows it can parse. */
        fun aiPage() {
            if (r.aiPrompt.isEmpty()) return
            newPage()
            c.drawText("For an AI assistant", M, y + 14f, Paint(bold).apply { textSize = 14f })
            y += 22f
            paragraph(
                "Give this PDF and the original DXF to an AI assistant such as Claude, and paste the text below. It explains how to turn these measurements and photos into a new, corrected DXF.",
                grey, 11f,
            )
            y += 6f
            c.drawLine(M, y, W - M, y, rule)
            y += 4f
            paragraph(r.aiPrompt, Paint(text).apply { textSize = 7.5f; typeface = Typeface.MONOSPACE }, 9.5f)
        }

        fun inbox() {
            if (r.inbox.isEmpty()) return
            section("Inbox · readings not assigned to anything")
            table(listOf(Col("", 22f), Col("Reading", 493f)), r.inbox.mapIndexed { i, s -> listOf("${i + 1}", s) })
        }
    }

}
