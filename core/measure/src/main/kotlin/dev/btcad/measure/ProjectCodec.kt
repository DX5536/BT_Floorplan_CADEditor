package dev.btcad.measure

import dev.btcad.geometry.AxisLock
import dev.btcad.geometry.Vec2

/** What is saved for one plan (F-14): the session plus enough to find the plan again. */
public data class Project(
    val fileName: String,
    /** Hash of the source DXF bytes: a project belongs to exactly one version of a plan. */
    val sourceHash: String,
    val tolerance: Tolerance,
    val state: SessionState,
)

/**
 * Plain-text project format, one record per line, tab-separated, so it diffs well and needs no library:
 *
 * ```
 * BTCAD-PROJECT  1
 * P  fileName  sourceHash  tolerance
 * S  id kind origin axisLock drawnValue drawnArea annotatedValue label note handles conflictChoice points [color]
 * R  id slotId value source sigma takenAt rawHex note
 * A  activeSlotId
 * Q  queue ids
 * F  id slotId note takenAt marked          (photos, F-33; files without F lines load with no photos)
 * I  id asset label cx cy width depth rotationDeg round widthSlot depthSlot [color postSize postSpacing gaps]   (F-44, F-46)
 * END
 * ```
 * Strings escape `\`, tab and newline; null is an empty field marked `\0`; doubles use Kotlin's exact round-trip
 * `toString`. Derived slot fields (status, effectiveValue) are not stored: the session recomputes them.
 * A file without `END` (cut short by a crash or a full disk) is rejected as a whole.
 */
public object ProjectCodec {
    private const val MAGIC = "BTCAD-PROJECT"
    private const val VERSION = "1"
    private const val BS = '\\'

    /** Marks null; cannot clash with an escaped string, where a backslash is always followed by \, t, n or r. */
    private const val NULL = "\\0"

    public fun encode(p: Project): String = buildString {
        fun line(vararg f: String) { append(f.joinToString("\t")); append('\n') }
        line(MAGIC, VERSION)
        line("P", esc(p.fileName), esc(p.sourceHash), p.tolerance.name, num(p.tolerance.metres))
        for (s in p.state.slots) line(
            "S", esc(s.id), s.kind.name, s.origin.name, s.axisLock.name, num(s.drawnValue), num(s.drawnArea), num(s.annotatedValue),
            esc(s.label), esc(s.note), esc(s.sourceHandles.joinToString(",")), s.conflictChoice?.name ?: NULL,
            s.points.joinToString(";") { "${num(it.x)},${num(it.y)}" }, s.color?.toString() ?: NULL,
        )
        for (r in p.state.readings) line(
            "R", esc(r.id), esc(r.slotId), num(r.value), r.source.name, num(r.sigma), r.takenAt.toString(), esc(r.rawHex), esc(r.note),
        )
        for (f in p.state.photos) line("F", esc(f.id), esc(f.slotId), esc(f.note), f.takenAt.toString(), f.marked.toString())
        for (i in p.state.items) line(
            "I", esc(i.id), esc(i.asset), esc(i.label), num(i.center.x), num(i.center.y), num(i.width), num(i.depth),
            num(i.rotationDeg), i.round.toString(), esc(i.widthSlot), esc(i.depthSlot),
            i.color?.toString() ?: NULL, num(i.postSize), num(i.postSpacing), i.gaps.joinToString(",") { num(it) },
            num(i.wallThickness), num(i.height), i.flipHinge.toString(), i.flipSwing.toString(), i.snap.toString(),
        )
        p.state.northDeg?.let { line("N", num(it)) }
        p.state.site?.let { line("G", num(it.lat), num(it.lon), num(it.accuracyM)) }
        line("A", esc(p.state.activeSlotId))
        line("Q", esc(p.state.queue.joinToString(",")))
        line("END")
    }

    /** Null for anything that is not a complete version-1 project. */
    public fun decode(text: String): Project? = try {
        decodeOrThrow(text)
    } catch (e: IllegalArgumentException) { // includes NumberFormatException and bad enum names
        null
    } catch (e: IndexOutOfBoundsException) {
        null
    } catch (e: NullPointerException) { // a required field written as \0 (null)
        null
    }

    private fun decodeOrThrow(text: String): Project? {
        val lines = text.split('\n').filter { it.isNotEmpty() }
        if (lines.firstOrNull() != "$MAGIC\t$VERSION" || lines.last() != "END") return null
        var header: List<String>? = null
        val slots = ArrayList<MeasurementSlot>()
        val readings = ArrayList<Reading>()
        var active: String? = null
        var queue = emptyList<String>()
        val photos = ArrayList<Photo>()
        val items = ArrayList<SketchItem>()
        var north: Double? = null
        var site: GeoPoint? = null
        for (l in lines.subList(1, lines.size - 1)) {
            val f = l.split('\t')
            when (f[0]) {
                "P" -> header = f
                "N" -> north = f[1].toDouble()
                "G" -> site = GeoPoint(f[1].toDouble(), f[2].toDouble(), f.getOrNull(3)?.takeIf { it != NULL }?.toDouble())
                "S" -> slots += MeasurementSlot(
                    id = unesc(f[1])!!, kind = SlotKind.valueOf(f[2]), origin = SlotOrigin.valueOf(f[3]), axisLock = AxisLock.valueOf(f[4]),
                    drawnValue = f[5].toDouble(), drawnArea = optNum(f[6]), annotatedValue = optNum(f[7]),
                    label = unesc(f[8]), note = unesc(f[9]),
                    sourceHandles = unesc(f[10])!!.split(',').filter { it.isNotEmpty() },
                    conflictChoice = if (f[11] == NULL) null else ConflictChoice.valueOf(f[11]),
                    points = if (f[12].isEmpty()) emptyList() else f[12].split(';').map { xy ->
                        val (x, y) = xy.split(','); Vec2(x.toDouble(), y.toDouble())
                    },
                    // optional trailing fields: older files simply have fewer
                    color = f.getOrNull(13)?.let { if (it == NULL) null else it.toLong() },
                )
                "R" -> readings += Reading(
                    id = unesc(f[1])!!, slotId = unesc(f[2]), value = f[3].toDouble(), source = ReadingSource.valueOf(f[4]),
                    sigma = f[5].toDouble(), takenAt = f[6].toLong(), rawHex = unesc(f[7]), note = unesc(f[8]),
                )
                "A" -> active = unesc(f[1])
                "Q" -> queue = unesc(f[1])!!.split(',').filter { it.isNotEmpty() }
                "F" -> photos += Photo(unesc(f[1])!!, unesc(f[2]), unesc(f[3]), f[4].toLong(), f[5].toBooleanStrict())
                "I" -> items += SketchItem(
                    unesc(f[1])!!, unesc(f[2])!!, unesc(f[3])!!, Vec2(f[4].toDouble(), f[5].toDouble()), f[6].toDouble(), f[7].toDouble(),
                    f[8].toDouble(), f[9].toBooleanStrict(), unesc(f[10])!!, unesc(f[11]),
                    color = f.getOrNull(12)?.let { if (it == NULL) null else it.toLong() },
                    postSize = f.getOrNull(13)?.let(::optNum), postSpacing = f.getOrNull(14)?.let(::optNum),
                    gaps = f.getOrNull(15)?.split(',')?.filter { it.isNotEmpty() }?.map { it.toDouble() }.orEmpty(),
                    // F-57–F-59, older files have none of these
                    wallThickness = f.getOrNull(16)?.let(::optNum), height = f.getOrNull(17)?.let(::optNum),
                    flipHinge = f.getOrNull(18)?.toBooleanStrict() ?: false, flipSwing = f.getOrNull(19)?.toBooleanStrict() ?: false,
                    snap = f.getOrNull(20)?.toBooleanStrict() ?: true,
                )
                else -> return null
            }
        }
        val h = header ?: return null
        return Project(unesc(h[1])!!, unesc(h[2])!!, Tolerance.decode(h[3], h.getOrNull(4)), SessionState(slots, readings, active, queue, photos, items, north, site))
    }

    private fun num(d: Double?): String = d?.toString() ?: NULL
    private fun optNum(s: String): Double? = if (s == NULL) null else s.toDouble()

    private fun esc(s: String?): String = s?.let {
        buildString {
            for (c in it) when (c) {
                BS -> append(BS).append(BS)
                '\t' -> append(BS).append('t')
                '\n' -> append(BS).append('n')
                '\r' -> append(BS).append('r')
                else -> append(c)
            }
        }
    } ?: NULL

    private fun unesc(s: String): String? {
        if (s == NULL) return null
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == BS && i + 1 < s.length) {
                out.append(when (s[i + 1]) { 't' -> '\t'; 'n' -> '\n'; 'r' -> '\r'; else -> s[i + 1] })
                i += 2
            } else { out.append(c); i++ }
        }
        return out.toString()
    }
}
