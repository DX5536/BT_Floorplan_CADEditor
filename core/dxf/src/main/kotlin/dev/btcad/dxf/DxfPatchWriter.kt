package dev.btcad.dxf

import dev.btcad.geometry.Vec2
import java.nio.charset.Charset

/**
 * Writes an export by *patching* the original file text (DXF_SPEC §4): existing bytes stay as they were,
 * new layers go before the LAYER table's ENDTAB, new entities before the ENTITIES ENDSEC, $HANDSEED is bumped.
 */
public class DxfPatchWriter(source: ByteArray) {
    private val text = DxfText.decode(source)
    private val nl = if ("\r\n" in text) "\r\n" else "\n"
    // the source's own line bytes, endings included: untouched lines are copied back byte for byte (N-07)
    private val lines: List<ByteArray> = splitLines(source)
    private val tags = DxfReader.tokenize(text)
    private val version = headerValue("\$ACADVER") ?: "AC1009"
    private val modern = version > "AC1009"
    // Before AC1021 the file is in its code page; only non-ASCII bytes that are valid UTF-8 prove otherwise.
    private val wasUtf8 = version >= "AC1021" || (source.any { it < 0 } && isStrictUtf8(source))

    private fun isStrictUtf8(b: ByteArray) = runCatching {
        Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(b))
    }.isSuccess

    private fun headerValue(name: String): String? {
        for (i in 0 until tags.size - 1) if (tags[i].code == 9 && tags[i].value == name) return tags[i + 1].value.trim()
        return null
    }

    /** First tag after [from] with [code], within the object that starts there (stops at the next code 0). */
    private fun inObject(from: Int, code: Int): String? {
        var j = from + 1
        while (j < tags.size && tags[j].code != 0) { if (tags[j].code == code) return tags[j].value.trim(); j++ }
        return null
    }

    private val existingLayers: Set<String> = buildSet {
        for (i in tags.indices) if (tags[i].code == 0 && tags[i].value.trim() == "LAYER") inObject(i, 2)?.let(::add)
    }

    // a stale \$HANDSEED (some converters) would hand out handles already in use
    private var nextHandle: Long = maxOf(
        headerValue("\$HANDSEED")?.toLongOrNull(16) ?: 0L,
        (tags.filter { it.code == 5 }.mapNotNull { it.value.trim().toLongOrNull(16) }.maxOrNull() ?: 0L) + 1,
    )

    private val newLayers = ArrayList<List<Pair<Int, String>>>()
    private val newEntities = ArrayList<List<Pair<Int, String>>>()

    private val layerTableHandle: String? = run {
        val i = tags.indexOfFirst { it.code == 2 && it.value.trim() == "LAYER" }
        if (i < 0) null else tags.subList(i, tags.size).firstOrNull { it.code == 5 }?.value?.trim()
    }
    // the *Model_Space block record: the first 330 after ENTITIES can be a paper-space owner or the root dictionary
    private val modelSpaceOwner: String? = tags.indices.firstNotNullOfOrNull { i ->
        if (tags[i].code == 0 && tags[i].value.trim() == "BLOCK_RECORD" && inObject(i, 2).equals("*Model_Space", ignoreCase = true)) inObject(i, 5) else null
    }
    private val plotStyleOfLayer0: String? = run {
        val i = tags.indexOfFirst { it.code == 2 && it.value.trim() == "0" }
        if (i < 0) null else inObject(i, 390)
    }

    private fun handle(): String = (nextHandle++).toString(16).uppercase()

    /** Adds a layer unless the file already has it (re-exporting an exported file). */
    public fun addLayer(name: String, color: Int, linetype: String = "Continuous"): DxfPatchWriter = apply {
        if (name in existingLayers) return@apply
        newLayers.add(buildList<Pair<Int, String>> {
            add(0 to "LAYER")
            if (modern) {
                add(5 to handle()); layerTableHandle?.let { add(330 to it) }
                add(100 to "AcDbSymbolTableRecord"); add(100 to "AcDbLayerTableRecord")
            }
            add(2 to name); add(70 to "0"); add(62 to color.toString()); add(6 to linetype)
            if (modern) { add(370 to "-3"); plotStyleOfLayer0?.let { add(390 to it) } }
        })
    }

    private fun entityHead(type: String, layer: String, subclass: String): List<Pair<Int, String>> = buildList {
        add(0 to type)
        if (modern) {
            add(5 to handle()); modelSpaceOwner?.let { add(330 to it) }; add(100 to "AcDbEntity")
        }
        add(8 to layer)
        if (modern) add(100 to subclass)
    }

    public fun addLine(layer: String, a: Vec2, b: Vec2): DxfPatchWriter = apply {
        newEntities += entityHead("LINE", layer, "AcDbLine") + listOf(
            10 to num(a.x), 20 to num(a.y), 30 to "0.0", 11 to num(b.x), 21 to num(b.y), 31 to "0.0",
        )
    }

    public fun addCircle(layer: String, center: Vec2, radius: Double): DxfPatchWriter = apply {
        newEntities += entityHead("CIRCLE", layer, "AcDbCircle") + listOf(10 to num(center.x), 20 to num(center.y), 30 to "0.0", 40 to num(radius))
    }

    public fun addText(layer: String, at: Vec2, height: Double, text: String, rotationDeg: Double = 0.0): DxfPatchWriter = apply {
        newEntities += entityHead("TEXT", layer, "AcDbText") + listOf(
            10 to num(at.x), 20 to num(at.y), 30 to "0.0", 40 to num(height), 1 to encodeText(text), 50 to num(rotationDeg),
        ) + (if (modern) listOf(100 to "AcDbText") else emptyList())
    }

    // non-UTF-8 files: escape what CP1252 cannot hold
    private fun encodeText(s: String): String = if (wasUtf8) s else buildString {
        val enc = Charset.forName("windows-1252").newEncoder()
        for (c in s) if (enc.canEncode(c)) append(c) else append("\\U+%04X".format(c.code))
    }

    private fun num(d: Double): String = d.toBigDecimal().stripTrailingZeros().toPlainString().let { if ('.' in it) it else "$it.0" }

    private fun render(groups: List<List<Pair<Int, String>>>): List<String> =
        groups.flatten().flatMap { (c, v) -> listOf(c.toString().padStart(3), v) }

    /** 0-based index of the code line of the first tag matching [pred] after tag index [from]. */
    private fun codeLineIndex(from: Int, pred: (Tag) -> Boolean): Int? =
        tags.subList(from, tags.size).firstOrNull(pred)?.let { it.line - 1 }

    public fun toBytes(): ByteArray {
        val out: MutableList<ByteArray> = lines.toMutableList()
        val inserts = ArrayList<Pair<Int, List<String>>>()

        val entitiesStart = tags.indexOfFirst { it.code == 2 && it.value.trim() == "ENTITIES" }
        require(entitiesStart >= 0) { "no ENTITIES section" }
        inserts += (codeLineIndex(entitiesStart) { it.code == 0 && it.value.trim() == "ENDSEC" } ?: error("file is truncated: no ENDSEC after ENTITIES")) to render(newEntities)

        if (newLayers.isNotEmpty()) {
            val layerTable = tags.indexOfFirst { it.code == 2 && it.value.trim() == "LAYER" }
            require(layerTable >= 0) { "no LAYER table" }
            inserts += (codeLineIndex(layerTable) { it.code == 0 && it.value.trim() == "ENDTAB" } ?: error("file is truncated: no ENDTAB after LAYER")) to render(newLayers)
        }
        // bottom-up so earlier indices stay valid
        for ((idx, block) in inserts.sortedByDescending { it.first }) out.addAll(idx, block.map { encode(it + nl) })

        // $HANDSEED value line sits right after its code line; it is above every insertion point
        for (i in 0 until tags.size - 1) if (tags[i].code == 9 && tags[i].value == "\$HANDSEED") {
            val old = out[tags[i + 1].line]
            out[tags[i + 1].line] = encode(nextHandle.toString(16).uppercase()) + old.copyOfRange(contentEnd(old), old.size)
            break
        }
        val total = java.io.ByteArrayOutputStream(out.sumOf { it.size })
        out.forEach(total::write)
        return total.toByteArray()
    }

    private fun encode(s: String): ByteArray = if (wasUtf8) s.toByteArray(Charsets.UTF_8) else s.toByteArray(Charset.forName("windows-1252"))

    private companion object {
        /** Lines split exactly like [DxfReader.tokenize] counts them (\r\n, \n or a lone \r), each keeping its ending. */
        fun splitLines(b: ByteArray): List<ByteArray> {
            val out = ArrayList<ByteArray>()
            var start = 0
            var i = 0
            while (i < b.size) {
                val c = b[i]
                if (c == '\n'.code.toByte() || c == '\r'.code.toByte()) {
                    val end = if (c == '\r'.code.toByte() && i + 1 < b.size && b[i + 1] == '\n'.code.toByte()) i + 2 else i + 1
                    out += b.copyOfRange(start, end); start = end; i = end
                } else i++
            }
            if (start < b.size) out += b.copyOfRange(start, b.size)
            return out
        }

        fun contentEnd(line: ByteArray): Int {
            var e = line.size
            while (e > 0 && (line[e - 1] == '\n'.code.toByte() || line[e - 1] == '\r'.code.toByte())) e--
            return e
        }
    }
}
