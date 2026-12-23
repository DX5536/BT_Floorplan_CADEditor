package dev.btcad.measure

import dev.btcad.dxf.DetectedDimension
import dev.btcad.geometry.AxisLock
import dev.btcad.geometry.Polygon
import dev.btcad.geometry.Vec2
import dev.btcad.measure.device.DeviceReading
import dev.btcad.measure.device.DeviceValueKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * In-memory measuring session: slots, readings, the active slot, inbox and guided queue.
 * Every mutation produces a new immutable [SessionState]; undo restores the previous one.
 * Persistence (N-06) subscribes to [state] / is called by the app before UI work.
 */
public class MeasurementSession(
    tolerance: Tolerance = Tolerance.INTERIOR,
    private val now: () -> Long = System::currentTimeMillis,
    initial: SessionState = SessionState(),
) {
    private val _state = MutableStateFlow(initial)
    public val state: StateFlow<SessionState> = _state.asStateFlow()
    private val history = ArrayDeque<SessionState>()
    public var tolerance: Tolerance = tolerance
        private set
    private var seq = (initial.slots.size + initial.readings.size).toLong()

    private fun nextId(prefix: String) = "$prefix${++seq}"

    /** [record] = false folds the change into the last undo step (one drag = one step). */
    private fun update(record: Boolean = true, f: (SessionState) -> SessionState) {
        val old = _state.value
        val new = f(old)
        if (new == old) return // a no-op edit (sheet closed unchanged) must not cost an undo step
        if (record) {
            history.addLast(old)
            if (history.size > 200) history.removeFirst()
        }
        _state.value = recompute(new)
    }

    public fun undo() {
        history.removeLastOrNull()?.let { _state.value = recompute(it) } // statuses follow today's tolerance, not the snapshot's
    }

    /** Drops everything, including undo history: used when another plan is opened. */
    public fun reset() {
        history.clear()
        _state.value = SessionState()
    }

    /** Loads a saved project (F-14). Not an undo step: undo starts fresh from here. Ids continue after the highest saved one. */
    public fun restore(saved: SessionState, t: Tolerance) {
        history.clear()
        tolerance = t
        seq = (saved.slots.map { it.id } + saved.readings.map { it.id } + saved.photos.map { it.id } + saved.items.map { it.id })
            .maxOfOrNull { id -> id.drop(1).toLongOrNull() ?: 0L } ?: 0L
        _state.value = recompute(saved)
    }

    /** Re-derives statuses with [t]. Not an undo step: tolerance is a setting, not an edit (F-37). */
    public fun setTolerance(t: Tolerance) {
        tolerance = t
        _state.value = recompute(_state.value)
    }

    // ---- slots -------------------------------------------------------------------------------------------------

    public fun importDimensions(dims: List<DetectedDimension>): Unit = update { st -> st.copy(slots = st.slots + dimensionSlots(dims)) }

    private fun dimensionSlots(dims: List<DetectedDimension>): List<MeasurementSlot> = dims.map { d ->
        MeasurementSlot(
            id = nextId("S"), kind = SlotKind.DISTANCE, origin = SlotOrigin.DXF_DIMENSION,
            points = listOf(d.featureA, d.featureB),
            axisLock = if (d.direction == null) AxisLock.FREE else AxisLock.PARALLEL,
            drawnValue = d.drawnLength, annotatedValue = d.annotatedValue,
            label = d.rawText, note = d.note, sourceHandles = d.sourceHandles,
        )
    }

    /** Back to the plan's detected dimensions, no readings (F-14 "start over"). One undo step. */
    public fun startOver(dims: List<DetectedDimension>): Unit = update { SessionState(slots = dimensionSlots(dims)) }

    /** Two-point distance (F-05). Axis-locked slots measure the projection on that axis. */
    public fun addDistance(a: Vec2, b: Vec2, lock: AxisLock, label: String? = null, origin: SlotOrigin = SlotOrigin.USER, activate: Boolean = true): MeasurementSlot {
        val drawn = when (lock) {
            AxisLock.HORIZONTAL -> abs(b.x - a.x)
            AxisLock.VERTICAL -> abs(b.y - a.y)
            else -> a.distanceTo(b)
        }
        val slot = MeasurementSlot(nextId("S"), SlotKind.DISTANCE, origin, listOf(a, b), if (origin == SlotOrigin.SKETCH) AxisLock.FREE else lock, drawn, label = label)
        update { st -> st.copy(slots = st.slots + slot, activeSlotId = if (activate) slot.id else st.activeSlotId) }
        return state.value.slot(slot.id)!!
    }

    /**
     * Closed polygon (F-10): perimeter as drawn value, shoelace area. With [withSides], its sides and the
     * diagonals that fix the shape become measurable distance slots too, all in one undo step.
     */
    public fun addPolygon(points: List<Vec2>, label: String? = null, withSides: Boolean = false): MeasurementSlot {
        require(points.size >= 3)
        val slot = MeasurementSlot(
            nextId("S"), SlotKind.POLYGON, SlotOrigin.USER, points,
            drawnValue = Polygon.perimeter(points), drawnArea = Polygon.area(points), label = label,
        )
        fun dist(a: Vec2, b: Vec2, name: String) =
            MeasurementSlot(nextId("S"), SlotKind.DISTANCE, SlotOrigin.USER, listOf(a, b), AxisLock.FREE, a.distanceTo(b), label = "${slot.id} $name")
        // a side that already is a slot (usually a DXF dimension) is measured once, not twice
        fun exists(a: Vec2, b: Vec2) = _state.value.slots.any { s ->
            s.kind == SlotKind.DISTANCE && s.points.size == 2 &&
                ((s.points[0].distanceTo(a) < 0.01 && s.points[1].distanceTo(b) < 0.01) || (s.points[0].distanceTo(b) < 0.01 && s.points[1].distanceTo(a) < 0.01))
        }
        val extra = if (!withSides) emptyList() else
            (points.indices.map { i -> Triple(points[i], points[(i + 1) % points.size], "side ${i + 1}") } +
                (2 until points.size - 1).map { k -> Triple(points[0], points[k], "diagonal 1–${k + 1}") })
                .filterNot { (a, b, _) -> exists(a, b) }
                .map { (a, b, name) -> dist(a, b, name) }
        update { st -> st.copy(slots = st.slots + slot + extra) }
        return state.value.slot(slot.id)!!
    }

    /** A value with no drawing geometry, e.g. wall thickness (F-09). */
    /** Keypad entry for a new geometry-less slot: nothing is created unless [input] parses (F-09). */
    public fun addManualSlotWithReading(kind: SlotKind, label: String?, input: String, unit: LengthUnit, source: ReadingSource = ReadingSource.MANUAL): MeasurementSlot? {
        val v = ManualInput.parseMetres(input, unit) ?: return null
        val slot = MeasurementSlot(nextId("S"), kind, SlotOrigin.MANUAL, emptyList(), drawnValue = Double.NaN, label = label)
        val r = Reading(nextId("R"), slot.id, v, source, sigmaFor(source, v), now(), note = input)
        update { st -> st.copy(slots = st.slots + slot, readings = st.readings + r) } // one undo step
        return state.value.slot(slot.id)
    }

    public fun addManualSlot(kind: SlotKind, label: String?): MeasurementSlot {
        val slot = MeasurementSlot(nextId("S"), kind, SlotOrigin.MANUAL, emptyList(), drawnValue = Double.NaN, label = label)
        update { st -> st.copy(slots = st.slots + slot, activeSlotId = slot.id) }
        return state.value.slot(slot.id)!!
    }

    public fun removeSlot(id: String): Unit = update { st ->
        st.copy(
            slots = st.slots.filterNot { it.id == id },
            readings = st.readings.map { if (it.slotId == id) it.copy(slotId = null) else it }, // readings go back to the inbox, never lost
            activeSlotId = st.activeSlotId.takeUnless { it == id },
            queue = st.queue - id,
            photos = st.photos.map { if (it.slotId == id) it.copy(slotId = null) else it },
        )
    }

    /**
     * Moves every editable point at [from] to [to] and updates the drawn lengths and areas (F-54). Shared corners move
     * together (an area and its side lines). DXF dimensions and item size lines are left alone: the drawing is read-only.
     * Returns how many slots changed.
     */
    public fun movePoint(from: Vec2, to: Vec2, newUndoStep: Boolean = true): Int = movePoints(listOf(from to to), newUndoStep)

    /** [movePoint] for several points at once (one undo step); each point moves by the first pair whose start it sits on. */
    private fun movePoints(moves: List<Pair<Vec2, Vec2>>, newUndoStep: Boolean = true): Int {
        val st0 = _state.value
        val itemSlots = st0.items.flatMap { listOfNotNull(it.widthSlot, it.depthSlot) }.toSet()
        fun target(p: Vec2) = moves.firstOrNull { it.first.distanceTo(p) < 1e-6 }?.second
        fun editable(s: MeasurementSlot) = s.origin != SlotOrigin.DXF_DIMENSION && s.id !in itemSlots && s.points.any { target(it) != null }
        val n = st0.slots.count(::editable)
        if (n == 0) return 0
        update(record = newUndoStep) { st ->
            st.copy(slots = st.slots.map { s ->
                if (!editable(s)) return@map s
                val pts = s.points.map { target(it) ?: it }
                if (s.kind == SlotKind.POLYGON) s.copy(points = pts, drawnValue = Polygon.perimeter(pts), drawnArea = Polygon.area(pts))
                else s.copy(points = pts, drawnValue = pts[0].distanceTo(pts[1]))
            })
        }
        return n
    }

    /**
     * "Use the measurement" on a line that disagrees with the drawing (F-55): the drawing is changed to fit the
     * measured length. A side or diagonal of an area redraws the whole area from all its lengths ([redrawArea]);
     * a lone line keeps its start and direction and its end moves. Lines attached to moved points move with them.
     * DXF dimensions are read-only. Returns false when nothing could be redrawn (no reading, DXF, lengths don't fit).
     */
    public fun applyMeasurement(slotId: String): Boolean {
        val st = _state.value
        val s = st.slot(slotId) ?: return false
        val v = s.effectiveValue ?: return false
        if (s.origin == SlotOrigin.DXF_DIMENSION || s.kind != SlotKind.DISTANCE || s.points.size != 2) return false
        val (a, b) = s.points
        fun on(p: Vec2, q: Vec2) = (a.distanceTo(p) < 0.01 && b.distanceTo(q) < 0.01) || (a.distanceTo(q) < 0.01 && b.distanceTo(p) < 0.01)
        val area = st.slots.firstOrNull { ar ->
            ar.kind == SlotKind.POLYGON && ar.points.size >= 3 && ar.points.let { p ->
                p.indices.any { i -> on(p[i], p[(i + 1) % p.size]) } || (2 until p.size - 1).any { k -> on(p[0], p[k]) }
            }
        }
        if (area != null) {
            val moved = redrawArea(area, st) ?: return false
            // the walk may not reach this length (a closing side with no diagonal): say so instead of a no-op "redrawn"
            val ia = area.points.indexOfFirst { it.distanceTo(a) < 0.01 }
            val ib = area.points.indexOfFirst { it.distanceTo(b) < 0.01 }
            if (kotlin.math.abs(moved[ia].distanceTo(moved[ib]) - v) > 0.001) return false
            return movePoints(area.points.zip(moved)) > 0
        }
        if (a.distanceTo(b) == 0.0) return false
        return movePoint(b, a + (b - a).normalized() * v) > 0
    }

    /**
     * New corners for [area] from its lengths: measured where there is a reading, drawn otherwise. Corner 1 stays,
     * side 1 keeps its direction; each next corner uses the measured fan diagonal from corner 1 when there is one
     * (the last corner uses the measured closing side the same way), else keeps the drawn turn angle.
     * Null when a triangle can't be built from the lengths.
     * shortcut: corners are walked in order, not solved together, so with several conflicting lengths the result
     * depends on which one is used first; a least-squares fit would not, add one if that confuses users.
     */
    private fun redrawArea(area: MeasurementSlot, st: SessionState): List<Vec2>? {
        val p = area.points
        val n = p.size
        fun len(i: Int, j: Int): Double? = st.slots.firstOrNull { s ->
            s.kind == SlotKind.DISTANCE && s.points.size == 2 && s.effectiveValue != null &&
                ((s.points[0].distanceTo(p[i]) < 0.01 && s.points[1].distanceTo(p[j]) < 0.01) || (s.points[0].distanceTo(p[j]) < 0.01 && s.points[1].distanceTo(p[i]) < 0.01))
        }?.effectiveValue
        fun side(i: Int) = len(i, (i + 1) % n) ?: p[i].distanceTo(p[(i + 1) % n])
        val q = MutableList(n) { p[it] }
        q[1] = p[0] + (p[1] - p[0]).normalized() * side(0)
        for (k in 2 until n) {
            val b = side(k - 1) // corner k-1 → k
            val spoke = if (k == n - 1) len(k, 0) else len(0, k)
            q[k] = if (spoke != null) {
                // triangle corner0, corner k-1, corner k from three lengths, on the side it was drawn
                val a = q[k - 1].distanceTo(q[0])
                val cosA = (a * a + spoke * spoke - b * b) / (2 * a * spoke)
                if (cosA !in -1.0..1.0) return null
                val drawnSide = kotlin.math.sign((p[k - 1] - p[0]) cross (p[k] - p[0])).let { if (it == 0.0) 1.0 else it }
                q[0] + rot((q[k - 1] - q[0]).normalized(), kotlin.math.acos(cosA) * drawnSide) * spoke
            } else {
                // keep the drawn turn at corner k-1
                val prev = p[k - 1] - p[k - 2]; val next = p[k] - p[k - 1]
                val turn = kotlin.math.atan2(prev cross next, prev dot next)
                q[k - 1] + rot((q[k - 1] - q[k - 2]).normalized(), turn) * b
            }
        }
        return q
    }

    private fun rot(v: Vec2, ang: Double) = Vec2(v.x * kotlin.math.cos(ang) - v.y * kotlin.math.sin(ang), v.x * kotlin.math.sin(ang) + v.y * kotlin.math.cos(ang))

    /** Deletes an area together with the side and diagonal lines made for it ("<id> side 1"), as one undo step. */
    public fun removeArea(id: String): Unit = update { st ->
        val gone = st.slots.filter { it.id == id || it.label?.startsWith("$id ") == true }.map { it.id }.toSet()
        st.copy(
            slots = st.slots.filterNot { it.id in gone },
            readings = st.readings.map { if (it.slotId in gone) it.copy(slotId = null) else it }, // back to the inbox, never lost
            activeSlotId = st.activeSlotId.takeUnless { it in gone },
            queue = st.queue - gone,
            photos = st.photos.map { if (it.slotId in gone) it.copy(slotId = null) else it },
        )
    }

    /** Auto-connect (F-11): computed distances between selected points. */
    public fun autoConnect(points: List<Vec2>, mode: AutoConnectMode): List<MeasurementSlot> {
        val pairs: List<Pair<Int, Int>> = when (mode) {
            AutoConnectMode.CHAIN -> (0 until points.size - 1).map { it to it + 1 }
            AutoConnectMode.LOOP -> if (points.size < 3) (0 until points.size - 1).map { it to it + 1 } else points.indices.map { it to (it + 1) % points.size }
            AutoConnectMode.ALL_PAIRS -> points.indices.flatMap { i -> (i + 1 until points.size).map { i to it } }
            AutoConnectMode.SPANNING_TREE -> spanningTree(points)
        }
        val created = pairs.map { (i, j) ->
            MeasurementSlot(nextId("S"), SlotKind.DISTANCE, SlotOrigin.AUTO_CONNECT, listOf(points[i], points[j]), drawnValue = points[i].distanceTo(points[j]))
        }
        update { st -> st.copy(slots = st.slots + created) }
        return created.map { state.value.slot(it.id)!! }
    }

    private fun spanningTree(points: List<Vec2>): List<Pair<Int, Int>> { // Prim, O(n²) — n is a handful of taps
        if (points.size < 2) return emptyList()
        val inTree = BooleanArray(points.size).also { it[0] = true }
        val edges = ArrayList<Pair<Int, Int>>()
        repeat(points.size - 1) {
            var best: Pair<Int, Int>? = null
            var bestD = Double.MAX_VALUE
            for (i in points.indices) if (inTree[i]) for (j in points.indices) if (!inTree[j]) {
                val d = points[i].distanceTo(points[j])
                if (d < bestD) { bestD = d; best = i to j }
            }
            edges += best!!
            inTree[best.second] = true
        }
        return edges
    }

    // ---- sketch items (F-44) -----------------------------------------------------------------------------------

    /** Drops [asset] at [center] at its typical size; its width (and depth) become slots, queued to be measured next. */
    public fun addItem(asset: Asset, center: Vec2, snapRadius: Double = 0.0): SketchItem {
        val w = MeasurementSlot(nextId("S"), SlotKind.DISTANCE, SlotOrigin.SKETCH, emptyList(), drawnValue = asset.width)
        // doors: only the opening width is measured; the leaf thickness is typed (0 = drawn as a line)
        val d = if (asset.round || asset.door != null) null else MeasurementSlot(nextId("S"), SlotKind.DISTANCE, SlotOrigin.SKETCH, emptyList(), drawnValue = asset.depth)
        val item = SketchItem(
            nextId("I"), asset.id, asset.name, center, asset.width, asset.depth, 0.0, asset.round, w.id, d?.id,
            postSize = asset.postSize, postSpacing = asset.postSpacing, wallThickness = asset.wallThickness, height = asset.height,
        )
        val ids = listOfNotNull(w.id, d?.id)
        update { st -> st.copy(slots = st.slots + listOfNotNull(w, d), items = st.items + item, queue = ids + (st.queue - ids.toSet()), activeSlotId = w.id).snapped(item.id, center, snapRadius) }
        return state.value.items.first { it.id == item.id }
    }

    /** Walls, height and door options (F-57–F-59); no effect on measurements. */
    public fun buildItem(id: String, wallThickness: Double?, height: Double?, flipHinge: Boolean, flipSwing: Boolean, snap: Boolean): Unit = update { st ->
        st.copy(items = st.items.map { if (it.id == id) it.copy(wallThickness = wallThickness, height = height, flipHinge = flipHinge, flipSwing = flipSwing, snap = snap) else it })
    }

    /** A door that snaps lands on the nearest wall within [radius] (F-59); anything else just moves to [at]. */
    private fun SessionState.snapped(id: String, at: Vec2, radius: Double): SessionState {
        val item = items.firstOrNull { it.id == id } ?: return this
        val hit = if (item.door != null && item.snap && radius > 0) doorSnap(id, at, radius) else null
        return copy(items = items.map {
            if (it.id != id) it
            else if (hit != null) it.copy(center = hit.center, rotationDeg = hit.rotationDeg, wallThickness = hit.wallThickness)
            // a door pulled off its wall stands alone: no wall band to cut
            else if (it.door != null && radius > 0) it.copy(center = at, wallThickness = 0.0)
            else it.copy(center = at + furnitureSnap(it, at, radius))
        })
    }

    /** Furniture: the nearest corner within [radius] of a line end or another item's corner lands exactly on it. */
    private fun SessionState.furnitureSnap(item: SketchItem, at: Vec2, radius: Double): Vec2 {
        if (radius <= 0 || !item.snap || item.round || item.assetOf()?.group != AssetGroup.INTERIOR) return Vec2(0.0, 0.0)
        val mine = copy(items = items.map { if (it.id == item.id) it.copy(center = at) else it }).itemCorners(item.id) ?: return Vec2(0.0, 0.0)
        val marks = slots.flatMap { it.points } + items.filter { it.id != item.id && !it.round }.flatMap { itemCorners(it.id).orEmpty() }
        return mine.flatMap { c -> marks.map { m -> m - c } }.filter { it.length <= radius }.minByOrNull { it.length } ?: Vec2(0.0, 0.0)
    }

    /** Typed size, name or rotation. A typed size replaces that side's measurement: the user said so. */
    public fun updateItem(id: String, label: String, width: Double, depth: Double, rotationDeg: Double): Unit = update { st ->
        val old = st.items.firstOrNull { it.id == id } ?: return@update st
        val (w0, d0) = st.itemSize(id)!!
        val retyped = buildSet {
            if (abs(width - w0) > RETYPED) add(old.widthSlot)
            if (!old.round && abs(depth - d0) > RETYPED) old.depthSlot?.let(::add)
        }
        st.copy(
            items = st.items.map { if (it.id == id) it.copy(label = label.ifBlank { old.label }, width = width, depth = if (old.round) width else depth, rotationDeg = rotationDeg) else it },
            readings = st.readings.filterNot { it.slotId in retyped },
        )
    }

    /** Colour (null = by kind) and fence posts; no effect on measurements. */
    public fun styleItem(id: String, color: Long?, postSize: Double?, postSpacing: Double?, gaps: List<Double>): Unit = update { st ->
        st.copy(items = st.items.map { if (it.id == id) it.copy(color = color, postSize = postSize, postSpacing = postSpacing, gaps = gaps) else it })
    }

    /** Renames a slot (areas especially) and sets its fill colour; null colour = automatic. */
    /** Sets or clears the plan's north (F-50). */
    public fun setNorth(deg: Double?): Unit = update { it.copy(northDeg = deg) }

    /** Sets or clears the site's GPS position (F-52). */
    public fun setSite(p: GeoPoint?): Unit = update { it.copy(site = p) }

    public fun styleSlot(id: String, label: String?, color: Long?): Unit = update { st ->
        st.copy(slots = st.slots.map { if (it.id == id) it.copy(label = label?.ifBlank { null }, color = color) else it })
    }

    /**
     * Drawing order (F-48): [up] = drawn later, so on top. Items only swap with items and areas
     * with areas, since the list order is the draw order within each group.
     * [newUndoStep] = false folds this swap into the last step (one drag = one undo).
     */
    public fun restack(id: String, up: Boolean, newUndoStep: Boolean = true): Unit = update(record = newUndoStep) { st ->
        fun <T> List<T>.swap(i: Int): List<T> {
            val j = if (up) i + 1 else i - 1
            return if (i < 0 || j !in indices) this else toMutableList().also { l -> val t = l[i]; l[i] = l[j]; l[j] = t }
        }
        val ii = st.items.indexOfFirst { it.id == id }
        if (ii >= 0) return@update st.copy(items = st.items.swap(ii))
        // areas swap only with other areas, skipping the line slots between them
        val areas = st.slots.withIndex().filter { it.value.kind == SlotKind.POLYGON }
        val k = areas.indexOfFirst { it.value.id == id }
        val other = areas.getOrNull(if (up) k + 1 else k - 1)
        if (k < 0 || other == null) return@update st
        val a = areas[k].index; val b = other.index
        st.copy(slots = st.slots.toMutableList().also { l -> val t = l[a]; l[a] = l[b]; l[b] = t })
    }

    public fun moveItem(id: String, center: Vec2, newUndoStep: Boolean, snapRadius: Double = 0.0): Unit = update(record = newUndoStep) { st ->
        st.snapped(id, center, snapRadius)
    }

    /** The item and its size slots; their readings go to the inbox like any removed slot's. */
    public fun removeItem(id: String): Unit = update { st ->
        val item = st.items.firstOrNull { it.id == id } ?: return@update st
        val gone = listOfNotNull(item.widthSlot, item.depthSlot).toSet()
        st.copy(
            items = st.items - item,
            slots = st.slots.filterNot { it.id in gone },
            readings = st.readings.map { if (it.slotId in gone) it.copy(slotId = null) else it },
            activeSlotId = st.activeSlotId.takeUnless { it in gone },
            queue = st.queue - gone,
            photos = st.photos.map { if (it.slotId in gone) it.copy(slotId = null) else it },
        )
    }

    // ---- selection & queue -------------------------------------------------------------------------------------

    /** A new photo record (F-33); the caller writes the image to [Photo.file]. */
    public fun addPhoto(slotId: String? = null, note: String? = null): Photo {
        val p = Photo(nextId("F"), slotId, note, now())
        update { it.copy(photos = it.photos + p) }
        return p
    }

    public fun updatePhoto(id: String, note: String?, slotId: String?, marked: Boolean): Unit = update { st ->
        st.copy(photos = st.photos.map { if (it.id == id) it.copy(note = note?.takeIf(String::isNotBlank), slotId = slotId, marked = marked) else it })
    }

    /** Only the record: the files stay until the project is cleaned up, so undo can bring the photo back. */
    public fun removePhoto(id: String): Unit = update { st -> st.copy(photos = st.photos.filterNot { it.id == id }) }

    // looking at a slot is not an edit: no undo step, or Undo after a delete only walks back taps
    public fun select(slotId: String?): Unit = update(record = false) { it.copy(activeSlotId = slotId) }

    /** Guided measuring queue (F-30). */
    public fun startQueue(slotIds: List<String>): Unit = update { it.copy(queue = slotIds, activeSlotId = slotIds.firstOrNull()) }

    public fun skip(): Unit = update { advance(it) }

    private fun advance(st: SessionState): SessionState {
        if (st.queue.isEmpty()) return st.copy(activeSlotId = null)
        val idx = st.queue.indexOf(st.activeSlotId)
        // a slot measured out of turn (or the active one was off the queue) is not asked for again
        val next = st.queue.drop(idx + 1).firstOrNull { id -> st.slot(id)?.effectiveValue == null }
        return st.copy(activeSlotId = next, queue = if (next == null) emptyList() else st.queue)
    }

    // ---- readings ----------------------------------------------------------------------------------------------

    /**
     * A device value arrives (F-07/F-08). Lengths go to the active slot or the inbox; nothing is dropped.
     * Returns the stored reading (its slotId is null for the inbox), or null for kinds not stored here.
     */
    public fun onDeviceReading(r: DeviceReading): Reading? {
        if (r.kind != DeviceValueKind.LENGTH) return null // angles are handled by the angle tool (F-32)
        // an area has no single length: a reading while one is selected waits in the inbox
        val target = _state.value.activeSlot?.takeIf { it.kind != SlotKind.POLYGON }?.id
        val reading = Reading(nextId("R"), target, r.value, r.source, sigmaFor(r.source, r.value), now(), r.rawHex)
        update { st ->
            val withReading = st.copy(readings = st.readings + reading)
            if (reading.slotId == null) withReading else advance(withReading)
        }
        return reading
    }

    public fun addManualReading(slotId: String, input: String, unit: LengthUnit, source: ReadingSource = ReadingSource.MANUAL): Boolean {
        val v = ManualInput.parseMetres(input, unit) ?: return false
        update { st ->
            val r = Reading(nextId("R"), slotId, v, source, sigmaFor(source, v), now(), note = input)
            val s2 = st.copy(readings = st.readings + r)
            if (st.activeSlotId == slotId) advance(s2) else s2
        }
        return true
    }

    public fun assignInbox(readingId: String, slotId: String): Unit = update { st ->
        st.copy(readings = st.readings.map { if (it.id == readingId) it.copy(slotId = slotId) else it })
    }

    /** Removes readings from the session in one undo step (F-12). The raw device log keeps the frames (N-06). */
    public fun deleteReadings(ids: Collection<String>): Unit = update { st -> st.copy(readings = st.readings.filterNot { it.id in ids }) }

    public fun resolveConflict(slotId: String, choice: ConflictChoice): Unit = update { st ->
        st.copy(slots = st.slots.map { if (it.id == slotId) it.copy(conflictChoice = choice) else it })
    }

    // ---- derived values ----------------------------------------------------------------------------------------

    private fun recompute(st: SessionState): SessionState {
        val bySlot = st.readings.groupBy { it.slotId }
        val derived = st.copy(slots = st.slots.map { s -> derive(s, bySlot[s.id].orEmpty()) })
        return followMeasurements(derived)
    }

    /**
     * Sketch geometry follows the tape (F-42/F-44): an item's size slots sit on its edges at its current size,
     * and a measured sketch line keeps its start and direction while its end moves to the measured length.
     * shortcut: a line that was snapped to another sketch line's end does not move with it; a constraint
     * graph would, add one if users chain many sketch lines.
     */
    private fun followMeasurements(st: SessionState): SessionState {
        val owned = HashMap<String, Pair<List<Vec2>, Double>>()
        for (item in st.items) {
            val (w, d) = st.itemSize(item.id)!!
            val c = corners(item.center, w, d, item.rotationDeg)
            if (item.round) {
                owned[item.widthSlot] = listOf((c[0] + c[3]) * 0.5, (c[1] + c[2]) * 0.5) to item.width
            } else {
                owned[item.widthSlot] = listOf(c[0], c[1]) to item.width
                item.depthSlot?.let { owned[it] = listOf(c[1], c[2]) to item.depth }
            }
        }
        if (owned.isEmpty() && st.slots.none { it.origin == SlotOrigin.SKETCH }) return st
        val itemLabel = st.items.flatMap { i -> listOfNotNull(i.widthSlot to "${i.label} · ${if (i.round) "diameter" else "width"}", i.depthSlot?.let { it to "${i.label} · depth" }) }.toMap()
        return st.copy(slots = st.slots.map { s ->
            val own = owned[s.id]
            when {
                own != null -> s.copy(points = own.first, drawnValue = own.second, label = itemLabel[s.id])
                s.origin == SlotOrigin.SKETCH && s.kind == SlotKind.DISTANCE && s.points.size == 2 && s.effectiveValue != null -> {
                    val (a, b) = s.points
                    if (a.distanceTo(b) == 0.0) s else s.copy(points = listOf(a, a + (b - a).normalized() * s.effectiveValue))
                }
                else -> s
            }
        })
    }

    private fun derive(s: MeasurementSlot, rs: List<Reading>): MeasurementSlot {
        if (rs.isEmpty()) return s.copy(status = SlotStatus.UNMEASURED, effectiveValue = null)
        val tol = tolerance.metres
        val spread = rs.maxOf { it.value } - rs.minOf { it.value }
        val disagreeing = rs.size > 1 && spread > tol + EPS
        val value = when {
            !disagreeing -> rs.map { it.value }.average()
            s.conflictChoice == ConflictChoice.FIRST -> rs.first().value
            s.conflictChoice == ConflictChoice.AVERAGE -> rs.map { it.value }.average()
            else -> rs.last().value
        }
        // a rough sketch is no reference to check against
        val reference = if (s.kind == SlotKind.POLYGON || s.origin == SlotOrigin.SKETCH) Double.NaN else s.drawnValue
        val status = when {
            disagreeing && s.conflictChoice == null -> SlotStatus.CONFLICT
            reference.isNaN() -> SlotStatus.MEASURED
            abs(value - reference) <= tol + EPS -> SlotStatus.OK
            abs(value - reference) <= 3 * tol + EPS -> SlotStatus.WARN
            else -> SlotStatus.CONFLICT
        }
        return s.copy(status = status, effectiveValue = value)
    }

    private companion object {
        /** Float noise: 1.010 − 1.000 is 0.010000000000000009, which must still be inside a 10 mm tolerance. */
        const val EPS = 1e-9
        /** The item sheet shows sizes to the mm: a size within half a mm of the current one was not retyped. */
        const val RETYPED = 5e-4
    }
}
