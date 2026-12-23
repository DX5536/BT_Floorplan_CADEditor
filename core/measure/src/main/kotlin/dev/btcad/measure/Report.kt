package dev.btcad.measure

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** What a surveyor calls a slot; internal ids never reach the user. */
/**
 * Name shown to the user. Area sides and diagonals are labelled "<area id> side 1" (the id links them to the area);
 * shown with the area's name instead: "Lawn side 1", or "Area 2 side 1" when unnamed.
 */
public fun SessionState.nameOf(s: MeasurementSlot): String {
    val lbl = s.label ?: return numbered(s)
    val areas = slots.filter { it.kind == SlotKind.POLYGON }
    val owner = areas.firstOrNull { lbl.startsWith(it.id + " ") } ?: return s.displayName()
    return (owner.label ?: "Area ${areas.indexOf(owner) + 1}") + lbl.removePrefix(owner.id)
}

/** Unnamed lines of one kind are counted ("2-point distance 2"), so the list, Layers and the report say the same. */
private fun SessionState.numbered(s: MeasurementSlot): String {
    val name = s.displayName()
    if (s.kind == SlotKind.POLYGON || s.origin == SlotOrigin.DXF_DIMENSION) return name
    val same = slots.filter { it.label == null && it.kind != SlotKind.POLYGON && it.origin != SlotOrigin.DXF_DIMENSION && it.displayName() == name }
    return "$name ${same.indexOfFirst { it.id == s.id } + 1}"
}

public fun MeasurementSlot.displayName(): String = when {
    origin == SlotOrigin.DXF_DIMENSION -> "Dimension" + (note?.let { " · $it" } ?: "")
    label != null -> label.replaceFirstChar { it.uppercase() }
    kind == SlotKind.POLYGON -> "Area"
    origin == SlotOrigin.AUTO_CONNECT -> "Computed distance"
    kind == SlotKind.DISTANCE -> "2-point distance"
    else -> kind.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/** Numbers of the measurements drawn on the plan (distances, then areas), as the report prints them. */
public fun SessionState.slotNumbers(): Map<String, Int> {
    val numbered = slots.filter { it.kind != SlotKind.POLYGON && it.points.size == 2 } + slots.filter { it.kind == SlotKind.POLYGON }
    return numbered.mapIndexed { i, s -> s.id to i + 1 }.toMap()
}

/**
 * The measurement report (F-13) as plain, formatted text, so printing it (PDF, later HTML) is layout only.
 * Distances are numbered in plan order; the same numbers mark them on the plan picture.
 */
public data class Report(
    val title: String,
    val fileName: String,
    val createdAt: String,
    val tolerance: String,
    val meter: String?,
    val summary: Summary,
    val distances: List<Row>,
    val areas: List<AreaRow>,
    val manual: List<Row>,
    /** Readings not assigned to any slot, e.g. "1,500 m · tape". */
    val inbox: List<String>,
    /** Slot id → number on the plan and in the table. */
    val numberOf: Map<String, Int>,
    val photos: List<PhotoRow> = emptyList(),
    /** A ready-to-copy brief for another AI assistant that turns this report into a refined DXF. */
    val aiPrompt: String = "",
) {
    public data class PhotoRow(
        val no: Int, val id: String, val note: String, val time: String,
        /** Number of the linked measurement in the tables, if any. */
        val slotNo: Int?,
        /** The image to print: the marked-up copy when there is one. */
        val file: String,
    )

    public data class Summary(
        val total: Int, val ok: Int, val warn: Int, val conflict: Int, val unmeasured: Int,
        /** Measured, nothing drawn to compare with. */
        val measuredOnly: Int,
        val inbox: Int,
    )

    public data class Row(
        val no: Int, val name: String, val drawn: String, val written: String, val measured: String, val delta: String,
        val status: SlotStatus, val sources: String, val readings: Int, val time: String, val note: String,
    )

    public data class AreaRow(
        val no: Int, val name: String, val drawnArea: String, val measuredArea: String, val progress: String,
        /** e.g. "+7 mm on the diagonal · corner 2 +0,17°"; empty until the diagonal and two sides are measured. */
        val squareness: String,
        val fits: Boolean,
    )

    public companion object {
        public fun build(
            st: SessionState,
            fileName: String,
            tolerance: Tolerance,
            meter: String?,
            decimalComma: Boolean,
            createdAt: Long = System.currentTimeMillis(),
            zone: ZoneId = ZoneId.systemDefault(),
        ): Report {
            val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone)
            fun m(v: Double?) = v?.let { Format.metres(it, decimalComma) } ?: ""
            fun row(no: Int, s: MeasurementSlot): Row {
                val rs = st.readingsOf(s.id)
                return Row(
                    no = no, name = st.nameOf(s),
                    drawn = if (s.drawnValue.isNaN()) "" else m(s.drawnValue),
                    written = m(s.annotatedValue), measured = m(s.effectiveValue),
                    delta = s.delta?.let { Format.delta(it, decimalComma) } ?: "",
                    status = s.status,
                    sources = rs.map { it.source.name.lowercase() }.distinct().joinToString(", "),
                    readings = rs.size,
                    time = rs.lastOrNull()?.let { time.format(Instant.ofEpochMilli(it.takenAt)) } ?: "",
                    note = s.note.orEmpty(),
                )
            }

            val distanceSlots = st.slots.filter { it.kind != SlotKind.POLYGON && it.points.size == 2 }
            val areaSlots = st.slots.filter { it.kind == SlotKind.POLYGON }
            val manualSlots = st.slots.filter { it.points.isEmpty() }
            val numberOf = st.slotNumbers()

            val areas = areaSlots.map { a ->
                val c = AreaCheck.of(a, st)
                val total = a.points.size + a.diagonalsNeeded
                val square = c.outOfSquare?.let { d ->
                    val mm = Math.round(d * 1000)
                    val deg = String.format(if (decimalComma) java.util.Locale.GERMANY else java.util.Locale.US, "%+.2f°", c.cornerAngleDelta ?: 0.0)
                    "${if (mm > 0) "+" else if (mm < 0) "−" else ""}${abs(mm)} mm on the diagonal · corner 2 ${deg.replace('-', '−')}"
                } ?: ""
                AreaRow(
                    no = numberOf.getValue(a.id), name = st.nameOf(a),
                    drawnArea = Format.area(a.drawnArea ?: 0.0, decimalComma),
                    measuredArea = c.measuredArea?.let { Format.area(it, decimalComma) } ?: "",
                    progress = "${total - c.missing} of $total", squareness = square, fits = !c.doesNotFit,
                )
            }
            val counted = distanceSlots + manualSlots
            val summary = Summary(
                total = counted.size,
                ok = counted.count { it.status == SlotStatus.OK },
                warn = counted.count { it.status == SlotStatus.WARN },
                conflict = counted.count { it.status == SlotStatus.CONFLICT },
                unmeasured = counted.count { it.status == SlotStatus.UNMEASURED },
                measuredOnly = counted.count { it.status == SlotStatus.MEASURED },
                inbox = st.inbox.size,
            )
            val photos = st.photos.mapIndexed { i, p ->
                PhotoRow(
                    no = i + 1, id = p.id, note = p.note.orEmpty(), time = time.format(Instant.ofEpochMilli(p.takenAt)),
                    slotNo = p.slotId?.let(numberOf::get), file = p.shownFile,
                )
            }
            val distanceRows = distanceSlots.map { row(numberOf.getValue(it.id), it) }
            val manualRows = manualSlots.mapIndexed { i, s -> row(i + 1, s) }
            return Report(
                title = "Measurement report · ${fileName.substringBeforeLast('.')}",
                fileName = fileName,
                createdAt = time.format(Instant.ofEpochMilli(createdAt)),
                tolerance = "${tolerance.name.lowercase().replaceFirstChar { it.uppercase() }} ±${java.math.BigDecimal(tolerance.metres * 1000).setScale(1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()} mm",
                meter = meter,
                summary = summary,
                distances = distanceRows,
                areas = areas,
                manual = manualRows,
                inbox = st.inbox.map { "${Format.metres(it.value, decimalComma)} · ${it.source.name.lowercase()}" },
                numberOf = numberOf,
                photos = photos,
                aiPrompt = aiPrompt(fileName, tolerance, decimalComma, distanceRows, areas, manualRows, photos, itemLines(st, decimalComma), st.site, st.northDeg),
            )
        }

        /** A user-typed name or note in a ;-separated prompt row: a ';' or newline in it would shift every later column. */
        private fun field(s: String): String = s.replace(';', ',').replace('\n', ' ')

        /** One prompt line per sketch item (F-44); width = diameter for round items. */
        private fun itemLines(st: SessionState, comma: Boolean): List<String> = st.items.map { i ->
            val (w, d) = st.itemSize(i.id)!!
            fun n(v: Double) = Format.metres(v, comma).removeSuffix(" m")
            val measured = st.slot(i.widthSlot)?.effectiveValue != null || i.depthSlot?.let { st.slot(it)?.effectiveValue } != null
            listOf(field(i.label), OutdoorAssets.byId(i.asset)?.name ?: i.asset, n(i.center.x), n(i.center.y), n(w), n(d), n(i.rotationDeg).removeSuffix(",000").removeSuffix(".000"), if (measured) "measured" else "sketched")
                .joinToString(";")
        }

        private fun aiPrompt(
            fileName: String, tolerance: Tolerance, decimalComma: Boolean,
            distances: List<Row>, areas: List<AreaRow>, manual: List<Row>, photos: List<PhotoRow>, items: List<String> = emptyList(),
            site: GeoPoint? = null, northDeg: Double? = null,
        ): String = buildString {
            fun n(s: String) = s.removeSuffix(" m").removeSuffix(" m²")
            val sep = if (decimalComma) "decimal comma (4,012 = four point zero one two)" else "decimal point"
            appendLine("You are helping me refine a CAD floor plan or site plan. Attached: this measurement report and the original drawing $fileName.")
            // F-52 / F-50: lets the agent look the place up and compare with maps or cadastre data
            site?.let { appendLine("Site location (phone GPS, WGS84): ${it.text}" + (it.accuracyM?.let { a -> ", accuracy about ±${Math.round(a)} m" } ?: "") + ". Use it to look the place up on a map or in cadastre data and compare.") }
            northDeg?.let { appendLine("North on the plan points %.1f° counter-clockwise from the plan's +x axis (magnetic compass, no declination).".format(java.util.Locale.ROOT, it)) }
            appendLine()
            appendLine("What to do:")
            appendLine("1. Make a NEW DXF. Treat $fileName as read-only: never change or overwrite it.")
            appendLine("2. Where a length was measured, use the measured value instead of the drawn one. Keep the angles and topology of the drawing unless the measurements cannot fit otherwise.")
            appendLine("3. Put every change on new layers (for example MESS_KORREKTUR for moved geometry and MESS_NOTIZ for notes), so the original layers stay comparable.")
            appendLine("4. Rows marked CONFLICT differ by more than the tolerance (${tolerance.name.lowercase()}, ±${java.math.BigDecimal(tolerance.metres * 1000).setScale(1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()} mm): list them and ask me before guessing. Rows marked WARN are close; adjust them but say so.")
            appendLine("5. Unmeasured rows keep their drawn value.")
            appendLine("6. Photos show spots that were hard to describe in numbers. Red lines, arrows and text on them are my markup. Use the note and the linked row number to place each one on the plan, and describe what you changed because of it.")
            if (items.isNotEmpty()) appendLine("6b. Items are my rough site sketch (trees, sheds, beds …). Draw each as an outline on layer SKIZZE at its centre, size and rotation. A measured size is exact; a sketched size is my estimate on site.")
            appendLine("7. When you finish, list every change: row number, old value, new value.")
            appendLine()
            appendLine("Units: metres, $sep. Fields below are separated by semicolons.")
            appendLine()
            appendLine("Distances (no;name;drawn;measured;delta;status;source):")
            for (d in distances) appendLine(listOf(d.no, field(d.name), n(d.drawn), n(d.measured), d.delta, d.status.name, d.sources).joinToString(";"))
            if (areas.isNotEmpty()) {
                appendLine()
                appendLine("Areas (no;name;drawn m²;measured m²;lengths measured;squareness):")
                for (a in areas) appendLine(listOf(a.no, field(a.name), n(a.drawnArea), n(a.measuredArea), a.progress, if (a.fits) a.squareness else "sides do not fit").joinToString(";"))
            }
            if (manual.isNotEmpty()) {
                appendLine()
                appendLine("Other measured values, not on the plan (no;name;measured;source;note):")
                for (m in manual) appendLine(listOf("M${m.no}", field(m.name), n(m.measured), m.sources, field(m.note)).joinToString(";"))
            }
            if (items.isNotEmpty()) {
                appendLine()
                appendLine("Items (name;kind;centre x;centre y;width;depth;rotation °;size):")
                items.forEach(::appendLine)
            }
            if (photos.isNotEmpty()) {
                appendLine()
                appendLine("Photos, printed in this PDF under the same numbers (no;linked row;note):")
                for (p in photos) appendLine(listOf("P${p.no}", p.slotNo?.toString().orEmpty(), field(p.note)).joinToString(";"))
            }
        }.trimEnd()

    }
}
