package dev.btcad.measure

import dev.btcad.geometry.AxisLock
import dev.btcad.geometry.Polygon
import dev.btcad.geometry.Vec2

public enum class SlotKind { DISTANCE, POLYGON, ANGLE, HEIGHT, WALL_THICKNESS, OPENING, OTHER }
/** SKETCH: rough geometry (sketch projects, angle-locked lines, item sizes); the measurement moves it (F-42/F-44). */
public enum class SlotOrigin { DXF_DIMENSION, USER, AUTO_CONNECT, MANUAL, SKETCH }
public enum class ReadingSource { LASER, TAPE, MANUAL, COMPUTED, INDIRECT }

/** UNMEASURED → (reading) → OK / WARN / CONFLICT; MEASURED when there is no drawn value to compare with. */
public enum class SlotStatus { UNMEASURED, OK, WARN, CONFLICT, MEASURED }

public enum class ConflictChoice { LATEST, FIRST, AVERAGE }
public enum class AutoConnectMode { CHAIN, LOOP, ALL_PAIRS, SPANNING_TREE }

/** Measurement tolerance (F-37): two presets or a value the user types. WARN up to 3× tolerance, CONFLICT beyond. */
public data class Tolerance(val name: String, val metres: Double) {
    public companion object {
        public val INTERIOR: Tolerance = Tolerance("interior", 0.010)
        public val EXTERIOR: Tolerance = Tolerance("exterior", 0.050)
        public val PRESETS: List<Tolerance> = listOf(INTERIOR, EXTERIOR)
        public fun custom(metres: Double): Tolerance = Tolerance("custom", metres)

        // projects saved before the presets changed keep the value they were checked against
        private val legacy = mapOf("INTERIOR" to 0.002, "BUILDING" to 0.005, "GARDEN" to 0.02)

        /** Reads the codec form: name + metres, or an old enum name. */
        public fun decode(name: String, metres: String?): Tolerance =
            metres?.toDoubleOrNull()?.let { m -> PRESETS.firstOrNull { it.name == name && it.metres == m } ?: Tolerance(name, m) }
                ?: legacy[name]?.let(::custom) ?: INTERIOR
    }
}

public data class Reading(
    val id: String,
    val slotId: String?,
    val value: Double,
    val source: ReadingSource,
    /** A-priori standard deviation, used by the adjustment later (F-21). */
    val sigma: Double,
    val takenAt: Long,
    val rawHex: String? = null,
    val note: String? = null,
)

/**
 * A photo of a spot that is hard to describe in numbers (F-33). The image files live next to the project:
 * [file] is the original, kept untouched; markup is drawn into a copy, [shownFile] once [marked].
 */
public data class Photo(
    val id: String,
    val slotId: String? = null,
    val note: String? = null,
    val takenAt: Long,
    val marked: Boolean = false,
) {
    val file: String get() = "$id.jpg"
    val shownFile: String get() = if (marked) "${id}_marked.jpg" else file
}

public data class MeasurementSlot(
    val id: String,
    val kind: SlotKind,
    val origin: SlotOrigin,
    /** World points (UTM, metres). 2 for distances, ≥ 3 for polygons, empty for pure manual values. */
    val points: List<Vec2>,
    val axisLock: AxisLock = AxisLock.FREE,
    /** Value from the drawing geometry; NaN when the slot has no geometry (e.g. wall thickness). */
    val drawnValue: Double,
    val drawnArea: Double? = null,
    val annotatedValue: Double? = null,
    val label: String? = null,
    val note: String? = null,
    val sourceHandles: List<String> = emptyList(),
    val conflictChoice: ConflictChoice? = null,
    /** Area fill the user picked (ARGB); null = automatic. */
    val color: Long? = null,
    // derived by the session
    val status: SlotStatus = SlotStatus.UNMEASURED,
    val effectiveValue: Double? = null,
) {
    val delta: Double? get() = effectiveValue?.let { v -> if (drawnValue.isNaN() || origin == SlotOrigin.SKETCH) null else v - drawnValue }
    val diagonalsNeeded: Int get() = if (kind == SlotKind.POLYGON) Polygon.diagonalsNeeded(points.size) else 0
}

/** WGS84 position from the phone, [accuracyM] = its reported radius (68 %). */
public data class GeoPoint(val lat: Double, val lon: Double, val accuracyM: Double? = null) {
    /** "52.520008, 13.404954": the form map apps and AI agents accept. */
    public val text: String get() = "%.6f, %.6f".format(java.util.Locale.ROOT, lat, lon)
}

public data class SessionState(
    val slots: List<MeasurementSlot> = emptyList(),
    val readings: List<Reading> = emptyList(),
    val activeSlotId: String? = null,
    val queue: List<String> = emptyList(),
    val photos: List<Photo> = emptyList(),
    val items: List<SketchItem> = emptyList(),
    /** Where north points on the plan: degrees counter-clockwise from the plan's +x axis; null = not set (F-50). */
    val northDeg: Double? = null,
    /** Where the site is, from the phone's location; only when the user asked for it (F-52). */
    val site: GeoPoint? = null,
) {
    val inbox: List<Reading> get() = readings.filter { it.slotId == null }
    public fun slot(id: String): MeasurementSlot? = slots.firstOrNull { it.id == id }
    public fun readingsOf(slotId: String): List<Reading> = readings.filter { it.slotId == slotId }
    val activeSlot: MeasurementSlot? get() = activeSlotId?.let(::slot)
}

internal fun sigmaFor(source: ReadingSource, metres: Double): Double = when (source) {
    ReadingSource.LASER -> 0.002 + 50e-6 * metres
    ReadingSource.TAPE -> 0.001
    ReadingSource.MANUAL -> 0.005
    ReadingSource.COMPUTED, ReadingSource.INDIRECT -> 0.01
}
