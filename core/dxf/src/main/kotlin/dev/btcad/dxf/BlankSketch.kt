package dev.btcad.dxf

/**
 * An empty R12 drawing in metres for a new sketch project (F-43). The comment line carries a time stamp,
 * so every sketch has its own bytes and therefore its own saved project, and marks the file as a sketch.
 */
public object BlankSketch {
    private const val MARK = "BT Floorplan sketch"

    public fun dxf(stamp: String): ByteArray = listOf(
        "999", "$MARK $stamp",
        "0", "SECTION", "2", "HEADER", "9", "\$ACADVER", "1", "AC1009", "9", "\$INSUNITS", "70", "6", "0", "ENDSEC",
        "0", "SECTION", "2", "TABLES",
        "0", "TABLE", "2", "LAYER", "70", "1",
        "0", "LAYER", "2", "0", "70", "0", "62", "7", "6", "CONTINUOUS",
        "0", "ENDTAB", "0", "ENDSEC",
        "0", "SECTION", "2", "ENTITIES", "0", "ENDSEC",
        "0", "EOF",
    ).joinToString("\n", postfix = "\n").toByteArray()

    public fun isSketch(bytes: ByteArray): Boolean =
        bytes.size > 30 && String(bytes, 0, minOf(bytes.size, 64), Charsets.US_ASCII).startsWith("999\n$MARK")
}
