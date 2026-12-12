package dev.btcad.measure.device

/**
 * Meters in "keyboard mode" (HID, e.g. Leica X3/X4, some Bosch) type a value and press Enter (F-39).
 * A meter types a whole value in a few tens of milliseconds; a person needs far longer per key. Only a fast burst
 * ending in Enter counts, so a hardware keyboard used by a person is not mistaken for a meter.
 */
public class KeyboardWedge(
    /** Longest gap between two keys of the same value. */
    private val maxGapMillis: Long = 120,
    private val parser: FrameParser = GenericAsciiParser(),
) {
    private val buf = StringBuilder()
    private var lastAt = Long.MIN_VALUE

    public fun onChar(c: Char, nowMillis: Long) {
        if (buf.isNotEmpty() && nowMillis - lastAt > maxGapMillis) {
            // a pause: whatever came before was not one burst. Start a new value with this key.
            buf.clear()
        }
        buf.append(c)
        lastAt = nowMillis
    }

    /** Enter (or Tab) ends a value. Returns the reading, or null if this was not a meter burst. */
    public fun onEnter(nowMillis: Long): DeviceReading? {
        val text = buf.toString()
        val fresh = nowMillis - lastAt <= maxGapMillis
        buf.clear()
        if (text.isBlank() || !fresh) return null
        return parser.parse(text.toByteArray(Charsets.ISO_8859_1))?.takeIf { it.kind == DeviceValueKind.LENGTH }
    }
}
