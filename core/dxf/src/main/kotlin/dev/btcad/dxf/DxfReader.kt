package dev.btcad.dxf

import dev.btcad.geometry.Vec2
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

public class DxfParseException(message: String, public val line: Int) : Exception("$message (line $line)")

/** One group-code / value pair, with the 1-based line number of the code line. */
public data class Tag(val code: Int, val value: String, val line: Int)

public object DxfText {
    private val unicodeEscape = Regex("""\\U\+([0-9A-Fa-f]{4})""")

    /**
     * Decode bytes: strict UTF-8 (R2007+ and ezdxf files); where that fails, per line (DXF_SPEC §1), so one stray
     * Windows-1252 byte does not turn every umlaut of a UTF-8 file into mojibake. A leading BOM is dropped.
     */
    public fun decode(bytes: ByteArray): String = (strictUtf8(bytes) ?: perLine(bytes)).removePrefix("\uFEFF")

    private fun strictUtf8(b: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    private fun perLine(bytes: ByteArray): String {
        val cp1252 = Charset.forName("windows-1252")
        val sb = StringBuilder(bytes.size)
        var start = 0
        while (start <= bytes.size) {
            var end = start
            while (end < bytes.size && bytes[end] != '\n'.code.toByte()) end++
            val line = bytes.copyOfRange(start, end)
            sb.append(strictUtf8(line) ?: String(line, cp1252))
            if (end < bytes.size) sb.append('\n')
            start = end + 1
        }
        return sb.toString()
    }

    public fun unescape(s: String): String =
        if ("\\U+" !in s) s else unicodeEscape.replace(s) { it.groupValues[1].toInt(16).toChar().toString() }

    /** Strip MTEXT inline formatting: \P newline, {\f…;}, \L \l \O \o \K \k, \H…; \C…; \W…; \A…; etc. */
    public fun plainMText(s: String): String {
        var t = unescape(s)
        t = t.replace("\\P", "\n").replace("\\~", " ")
        t = Regex("""\\[fFcCHhTQWAp][^;]*;""").replace(t, "")
        t = Regex("""\\[LlOoKk]""").replace(t, "")
        t = Regex("""\\S([^;]*)\^([^;]*);""").replace(t) { "${it.groupValues[1]}/${it.groupValues[2]}" }
        t = t.replace("{", "").replace("}", "")
        return t.replace("\\\\", "\\")
    }
}

public object DxfReader {
    public fun read(bytes: ByteArray): DxfDocument = read(DxfText.decode(bytes))

    public fun tokenize(text: String): List<Tag> {
        val lines = text.lineSequence().map { it.trimEnd('\r') }.toList()
        val tags = ArrayList<Tag>(lines.size / 2)
        var i = 0
        while (i + 1 < lines.size) {
            val codeLine = lines[i].trim()
            if (codeLine.isEmpty() && i + 1 >= lines.size - 1) break
            val code = codeLine.toIntOrNull() ?: throw DxfParseException("expected group code, got '$codeLine'", i + 1)
            tags += Tag(code, lines[i + 1], i + 1)
            i += 2
        }
        return tags
    }

    public fun read(text: String): DxfDocument {
        val tags = tokenize(text)
        var version = "AC1009"
        var insUnits: Int? = null
        var handseed: String? = null
        val layers = LinkedHashMap<String, Layer>()
        val blocks = LinkedHashMap<String, Block>()
        val entities = ArrayList<DxfEntity>()
        val unsupported = LinkedHashMap<String, Int>()

        var i = 0
        fun sectionEnd(from: Int): Int {
            var j = from
            while (j < tags.size && !(tags[j].code == 0 && tags[j].value == "ENDSEC")) j++
            return j
        }
        while (i < tags.size) {
            val t = tags[i]
            if (t.code == 0 && t.value == "SECTION" && i + 1 < tags.size) {
                val name = tags[i + 1].value
                val end = sectionEnd(i + 2)
                val body = tags.subList(i + 2, end)
                when (name) {
                    "HEADER" -> {
                        var k = 0
                        while (k < body.size) {
                            if (body[k].code == 9 && k + 1 < body.size) {
                                val v = body[k + 1].value.trim()
                                when (body[k].value) {
                                    "\$ACADVER" -> version = v
                                    "\$INSUNITS" -> insUnits = v.toIntOrNull()
                                    "\$HANDSEED" -> handseed = v
                                }
                            }
                            k++
                        }
                    }
                    "TABLES" -> readLayers(body, layers)
                    "BLOCKS" -> readBlocks(body, blocks, unsupported)
                    "ENTITIES" -> entities += readEntities(body, unsupported)
                }
                i = end + 1
            } else if (t.code == 0 && t.value == "EOF") {
                break
            } else {
                i++
            }
        }
        return DxfDocument(version, insUnits, handseed, layers, blocks, entities, unsupported)
    }

    private fun objects(tags: List<Tag>): List<List<Tag>> {
        val out = ArrayList<List<Tag>>()
        var start = -1
        for ((idx, t) in tags.withIndex()) {
            if (t.code == 0) {
                if (start >= 0) out += tags.subList(start, idx)
                start = idx
            }
        }
        if (start >= 0) out += tags.subList(start, tags.size)
        return out
    }

    private fun readLayers(tags: List<Tag>, into: MutableMap<String, Layer>) {
        for (o in objects(tags)) {
            if (o[0].value != "LAYER") continue
            val name = o.str(2) ?: continue
            val color = o.int(62) ?: 7
            val frozen = ((o.int(70) ?: 0) and 1) != 0
            into[name] = Layer(name, kotlin.math.abs(color).coerceAtLeast(1), o.str(6) ?: "Continuous", color >= 0 && !frozen, o.int(420))
        }
    }

    private fun readBlocks(tags: List<Tag>, into: MutableMap<String, Block>, unsupported: MutableMap<String, Int>) {
        val objs = objects(tags)
        var k = 0
        while (k < objs.size) {
            val o = objs[k]
            if (o[0].value == "BLOCK") {
                val name = o.str(2) ?: ""
                val base = Vec2(o.dbl(10) ?: 0.0, o.dbl(20) ?: 0.0)
                val bodyTags = ArrayList<Tag>()
                k++
                while (k < objs.size && objs[k][0].value != "ENDBLK") bodyTags += objs[k++]
                into[name] = Block(name, base, readEntities(bodyTags, unsupported, countUnsupported = false))
            }
            k++
        }
    }

    private fun readEntities(tags: List<Tag>, unsupported: MutableMap<String, Int>, countUnsupported: Boolean = true): List<DxfEntity> {
        val out = ArrayList<DxfEntity>()
        val objs = objects(tags)
        var k = 0
        while (k < objs.size) {
            val o = objs[k]
            val type = o[0].value
            // paper space (title block, frame): sits near 0,0 and would wreck a UTM plan's local origin (rule 5)
            if (o.int(67) == 1) { if (countUnsupported) unsupported.merge("paper space", 1, Int::plus); k++; continue }
            val handle = o.str(5)
            val layer = o.str(8) ?: "0"
            val color = o.int(62) ?: 256
            // Object coordinate system: extrusion (0,0,-1) is how CAD stores mirrored 2D entities. It means x is flipped.
            val flip = (o.dbl(230) ?: 1.0) < 0
            fun Vec2.ocs() = if (flip) Vec2(-x, y) else this
            val e: DxfEntity? = when (type) {
                "LINE" -> Line(handle, layer, color, o.vec(10), o.vec(11))
                "LWPOLYLINE" -> {
                    val pts = ArrayList<Vec2>()
                    val bulges = ArrayList<Double>()
                    for (t in o) when (t.code) {
                        10 -> { pts += Vec2(t.value.trim().toDouble(), 0.0); bulges += 0.0 }
                        20 -> pts[pts.lastIndex] = pts.last().copy(y = t.value.trim().toDouble())
                        42 -> bulges[bulges.lastIndex] = t.value.trim().toDouble()
                    }
                    LwPolyline(handle, layer, color, pts.map { it.ocs() }, if (flip) bulges.map { -it } else bulges, ((o.int(70) ?: 0) and 1) == 1)
                }
                "POLYLINE" -> {
                    // legacy 2D polyline: VERTEX objects follow until SEQEND
                    val pts = ArrayList<Vec2>()
                    val bulges = ArrayList<Double>()
                    val flags = o.int(70) ?: 0
                    while (k + 1 < objs.size && objs[k + 1][0].value == "VERTEX") {
                        val v = objs[++k]
                        // polyface face records (flag 128) are indices at (0,0,0), not points
                        if (((v.int(70) ?: 0) and 128) != 0 && ((v.int(70) ?: 0) and 64) == 0) continue
                        pts += v.vec(10).ocs(); bulges += (v.dbl(42) ?: 0.0).let { if (flip) -it else it }
                    }
                    if (k + 1 < objs.size && objs[k + 1][0].value == "SEQEND") k++
                    // 3D meshes (16) and polyface meshes (64): terrain surfaces, not plan lines
                    if ((flags and (16 or 64)) != 0) { if (countUnsupported) unsupported.merge("POLYLINE mesh", 1, Int::plus); null } else LwPolyline(handle, layer, color, pts, bulges, (flags and 1) == 1)
                }
                "SPLINE" -> {
                    // WCS coordinates (no OCS); codes repeat: 40 knots, 41 weights, 10/20 control, 11/21 fit points
                    val knots = ArrayList<Double>()
                    val weights = ArrayList<Double>()
                    val control = ArrayList<Vec2>()
                    val fit = ArrayList<Vec2>()
                    for (t in o) {
                        val v = t.value.trim().toDoubleOrNull() ?: continue
                        when (t.code) {
                            40 -> knots += v
                            41 -> weights += v
                            10 -> control += Vec2(v, 0.0)
                            20 -> if (control.isNotEmpty()) control[control.lastIndex] = control.last().copy(y = v)
                            11 -> fit += Vec2(v, 0.0)
                            21 -> if (fit.isNotEmpty()) fit[fit.lastIndex] = fit.last().copy(y = v)
                        }
                    }
                    val closed = ((o.int(70) ?: 0) and 1) == 1
                    Spline(handle, layer, color, Spline.flatten(o.int(71) ?: 3, knots, control, weights, fit, closed), closed)
                        .takeIf { it.points.size >= 2 }
                }
                "CIRCLE" -> Circle(handle, layer, color, o.vec(10).ocs(), o.dbl(40) ?: 0.0)
                "ARC" -> {
                    val s = o.dbl(50) ?: 0.0
                    val e = o.dbl(51) ?: 360.0
                    // mirrored: angle a becomes 180 - a, and the counter-clockwise sweep reverses
                    if (flip) Arc(handle, layer, color, o.vec(10).ocs(), o.dbl(40) ?: 0.0, 180 - e, 180 - s)
                    else Arc(handle, layer, color, o.vec(10), o.dbl(40) ?: 0.0, s, e)
                }
                "TEXT" -> {
                    val h = o.int(72) ?: 0
                    val v = o.int(73) ?: 0
                    val pos = if ((h != 0 || v != 0) && o.has(11)) o.vec(11) else o.vec(10)
                    Text(handle, layer, color, pos.ocs(), o.dbl(40) ?: 1.0, o.dbl(50) ?: 0.0,
                        DxfText.unescape(o.str(1) ?: ""), h, v, o.str(7) ?: "Standard")
                }
                "MTEXT" -> {
                    val raw = o.filter { it.code == 3 }.joinToString("") { it.value } + (o.str(1) ?: "")
                    val rot = o.dbl(50) ?: o.dbl(11)?.let { x -> Math.toDegrees(kotlin.math.atan2(o.dbl(21) ?: 0.0, x)) } ?: 0.0
                    Text(handle, layer, color, o.vec(10), o.dbl(40) ?: 1.0, rot, DxfText.plainMText(raw), style = o.str(7) ?: "Standard", isMText = true)
                }
                "DIMENSION" -> Dimension(
                    handle, layer, color, o.str(2),
                    o.vecOrNull(13), o.vecOrNull(14), o.vecOrNull(10), o.vecOrNull(11),
                    o.dbl(42), o.str(1)?.takeIf { it.isNotBlank() && it != "<>" }?.let(DxfText::unescape),
                    (o.int(70) ?: 0) and 0x0F,
                    o.dbl(50) ?: 0.0,
                )
                "INSERT" -> {
                    val sx = o.dbl(41) ?: 1.0
                    val rot = o.dbl(50) ?: 0.0
                    // mirror(x) · rotate(r) · scale(sx, sy) == rotate(-r) · scale(-sx, sy)
                    Insert(handle, layer, color, o.str(2) ?: "", o.vec(10).ocs(), if (flip) -sx else sx, o.dbl(42) ?: 1.0, if (flip) -rot else rot)
                }
                "SEQEND", "VERTEX" -> null
                else -> { if (countUnsupported) unsupported.merge(type, 1, Int::plus); null }
            }
            if (e != null) out += e
            k++
        }
        return out
    }

    // --- tag helpers (first occurrence of a code within one object, skipping the 0 tag) ---
    private fun List<Tag>.first(code: Int): Tag? { for (i in 1 until size) if (this[i].code == code) return this[i]; return null }
    private fun List<Tag>.has(code: Int) = first(code) != null
    private fun List<Tag>.str(code: Int): String? = first(code)?.value?.trim()
    private fun List<Tag>.int(code: Int): Int? = str(code)?.toIntOrNull()
    private fun List<Tag>.dbl(code: Int): Double? = str(code)?.toDoubleOrNull()
    private fun List<Tag>.vec(code: Int): Vec2 = Vec2(dbl(code) ?: 0.0, dbl(code + 10) ?: 0.0)
    private fun List<Tag>.vecOrNull(code: Int): Vec2? = if (has(code)) vec(code) else null
}
