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
    private val lines = text.split(nl).toMutableList()
    private val tags = DxfReader.tokenize(text)
    private val version = tags.zipWithNext().firstOrNull { (a, _) -> a.code == 9 && a.value == "\$ACADVER" }?.second?.value?.trim() ?: "AC1009"
    private val modern = version > "AC1009"
    // Before AC1021 the file is in its code page; only non-ASCII bytes that are valid UTF-8 prove otherwise.
    private val wasUtf8 = version >= "AC1021" || (source.any { it < 0 } && isStrictUtf8(source))

    private fun isStrictUtf8(b: ByteArray) = runCatching {
        Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(b))
    }.isSuccess

    private val existingLayers: Set<String> = tags.zipWithNext()
        .filter { (a, b) -> a.code == 0 && a.value.trim() == "LAYER" && b.code != 0 }
        .mapNotNull { (a, _) -> tags.drop(tags.indexOf(a) + 1).takeWhile { it.code != 0 }.firstOrNull { it.code == 2 }?.value?.trim() }
        .toSet()

    private var nextHandle: Long = tags.zipWithNext()
        .firstOrNull { (a, _) -> a.code == 9 && a.value == "\$HANDSEED" }?.second?.value?.trim()?.toLongOrNull(16)
        ?: (tags.filter { it.code == 5 }.mapNotNull { it.value.trim().toLongOrNull(16) }.maxOrNull() ?: 0L) + 1

    private val newLayers = ArrayList<List<Pair<Int, String>>>()
    private val newEntities = ArrayList<List<Pair<Int, String>>>()

    private val layerTableHandle: String? = run {
        val i = tags.indexOfFirst { it.code == 2 && it.value.trim() == "LAYER" }
        if (i < 0) null else tags.drop(i).firstOrNull { it.code == 5 }?.value?.trim()
    }
    private val modelSpaceOwner: String? = run {
        val s = tags.indexOfFirst { it.code == 2 && it.value.trim() == "ENTITIES" }
        if (s < 0) null else tags.drop(s).firstOrNull { it.code == 330 }?.value?.trim()
    }
    private val plotStyleOfLayer0: String? = run {
        val i = tags.indexOfFirst { it.code == 2 && it.value.trim() == "0" }
        if (i < 0) null else tags.drop(i).takeWhile { it.code != 0 }.firstOrNull { it.code == 390 }?.value?.trim()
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
        tags.drop(from).firstOrNull(pred)?.let { it.line - 1 }

    public fun toBytes(): ByteArray {
        val out = lines.toMutableList()
        val inserts = ArrayList<Pair<Int, List<String>>>()

        val entitiesStart = tags.indexOfFirst { it.code == 2 && it.value.trim() == "ENTITIES" }
        require(entitiesStart >= 0) { "no ENTITIES section" }
        inserts += codeLineIndex(entitiesStart) { it.code == 0 && it.value.trim() == "ENDSEC" }!! to render(newEntities)

        if (newLayers.isNotEmpty()) {
            val layerTable = tags.indexOfFirst { it.code == 2 && it.value.trim() == "LAYER" }
            require(layerTable >= 0) { "no LAYER table" }
            inserts += codeLineIndex(layerTable) { it.code == 0 && it.value.trim() == "ENDTAB" }!! to render(newLayers)
        }
        // bottom-up so earlier indices stay valid
        for ((idx, block) in inserts.sortedByDescending { it.first }) out.addAll(idx, block)

        // $HANDSEED value line sits right after its code line; it is above every insertion point
        tags.zipWithNext().firstOrNull { (a, _) -> a.code == 9 && a.value == "\$HANDSEED" }?.second?.let { seed ->
            out[seed.line] = nextHandle.toString(16).uppercase()
        }
        val joined = out.joinToString(nl)
        return if (wasUtf8) joined.toByteArray(Charsets.UTF_8) else joined.toByteArray(Charset.forName("windows-1252"))
    }
}
