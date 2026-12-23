package dev.btcad.measure

import kotlin.math.abs

public enum class LengthUnit(public val metres: Double, public val symbol: String) {
    M(1.0, "m"), CM(0.01, "cm"), MM(0.001, "mm"), FT(0.3048, "ft"), IN(0.0254, "in");

    public companion object {
        public fun of(symbol: String): LengthUnit? = entries.firstOrNull { it.symbol.equals(symbol, ignoreCase = true) }
    }
}

/**
 * Keypad input (F-09): decimal comma or dot, + − × ÷ and parentheses, optional unit suffix.
 * "0,24+0,015" → 0.255 m, "6,5 cm" → 0.065 m. Returns null for anything invalid or ≤ 0.
 */
public object ManualInput {
    /**
     * A tilted laser shot split into its parts (F-62): [slope] at [tiltDeg] from level gives the horizontal
     * distance (× cos) or the height (× sin). The ZB-08 shows the tilt on its screen but never sends it.
     * Null for a tilt outside ±90° or a part shorter than 1 mm.
     */
    public fun tilted(slope: Double, tiltDeg: Double, height: Boolean): Double? {
        if (tiltDeg !in -90.0..90.0) return null
        val r = Math.toRadians(tiltDeg)
        return kotlin.math.abs(if (height) slope * kotlin.math.sin(r) else slope * kotlin.math.cos(r)).takeIf { it >= 0.001 }
    }

    public fun parseMetres(input: String, defaultUnit: LengthUnit = LengthUnit.M): Double? {
        val s = input.trim().replace('×', '*').replace('÷', '/').replace('−', '-').replace(',', '.')
        if (s.isEmpty()) return null
        val unitMatch = Regex("""(mm|cm|m|ft|in)\s*$""", RegexOption.IGNORE_CASE).find(s)
        val unit = unitMatch?.let { LengthUnit.of(it.groupValues[1]) } ?: defaultUnit
        val expr = if (unitMatch != null) s.substring(0, unitMatch.range.first) else s
        val v = runCatching { Expr(expr).parse() }.getOrNull() ?: return null
        return (v * unit.metres).takeIf { it > 0 && it.isFinite() }
    }

    private class Expr(val s: String) {
        var i = 0
        fun parse(): Double {
            val v = sum()
            skip()
            require(i == s.length)
            return v
        }
        fun skip() { while (i < s.length && s[i] == ' ') i++ }
        fun sum(): Double {
            var v = product()
            while (true) {
                skip()
                when (s.getOrNull(i)) {
                    '+' -> { i++; v += product() }
                    '-' -> { i++; v -= product() }
                    else -> return v
                }
            }
        }
        fun product(): Double {
            var v = atom()
            while (true) {
                skip()
                when (s.getOrNull(i)) {
                    '*' -> { i++; v *= atom() }
                    '/' -> { i++; v /= atom() }
                    else -> return v
                }
            }
        }
        fun atom(): Double {
            skip()
            if (s.getOrNull(i) == '(') {
                i++
                val v = sum()
                skip()
                require(s.getOrNull(i) == ')'); i++
                return v
            }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            require(i > start)
            return s.substring(start, i).toDouble()
        }
    }
}

public object Format {
    // + 0.0 turns the -0.0 that rounding a tiny negative gives into 0.0, so it never prints as "-0,000"
    public fun metres(v: Double, decimalComma: Boolean = true, decimals: Int = 3): String =
        "%.${decimals}f".format(java.util.Locale.ROOT, round(v, decimals) + 0.0).sep(decimalComma) + " m"

    /** The sign follows the rounded value: −0.0004 m prints as +0,000, not −0,000. */
    public fun delta(v: Double, decimalComma: Boolean = true): String {
        val mm = round(v, 3)
        return (if (mm < 0) "−" else "+") + "%.3f".format(java.util.Locale.ROOT, abs(mm)).sep(decimalComma)
    }

    private fun round(v: Double, decimals: Int): Double = if (!v.isFinite()) v else java.math.BigDecimal(v).setScale(decimals, java.math.RoundingMode.HALF_UP).toDouble()

    public fun area(v: Double, decimalComma: Boolean = true): String =
        "%.2f".format(java.util.Locale.ROOT, v).sep(decimalComma) + " m²"

    private fun String.sep(comma: Boolean) = if (comma) replace('.', ',') else this
}
