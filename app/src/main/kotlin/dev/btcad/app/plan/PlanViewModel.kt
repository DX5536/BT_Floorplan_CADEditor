package dev.btcad.app.plan

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.btcad.app.container
import dev.btcad.app.export.Exporter
import dev.btcad.app.ui.PlanTheme
import dev.btcad.dxf.DimensionDetector
import dev.btcad.dxf.DxfParseException
import dev.btcad.dxf.DxfReader
import dev.btcad.geometry.AxisLock
import dev.btcad.geometry.Preview
import dev.btcad.geometry.Segment
import dev.btcad.geometry.SnapEngine
import dev.btcad.geometry.Vec2
import dev.btcad.measure.AutoConnectMode
import dev.btcad.measure.ConflictChoice
import dev.btcad.measure.Format
import dev.btcad.measure.LengthUnit
import dev.btcad.measure.MeasurementSession
import dev.btcad.measure.ReadingSource
import dev.btcad.measure.SessionState
import dev.btcad.measure.SlotKind
import dev.btcad.measure.SlotOrigin
import dev.btcad.measure.itemCorners
import dev.btcad.measure.nameOf
import dev.btcad.measure.itemSize
import dev.btcad.measure.door
import dev.btcad.measure.SlotStatus
import dev.btcad.measure.Tolerance
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.FlowPreview
import dev.btcad.measure.Project
import kotlinx.coroutines.flow.receiveAsFlow
import dev.btcad.app.export.ReportPdf
import dev.btcad.measure.Report
import dev.btcad.measure.device.ConnectionState
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

enum class Mode { SELECT, TWO_POINT, POLYGON, AUTO_CONNECT }

data class PlanUiState(
    val fileName: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val render: RenderModel? = null,
    val unsupported: Map<String, Int> = emptyMap(),
    val mode: Mode = Mode.SELECT,
    /** Points picked in POLYGON / AUTO_CONNECT / first point of TWO_POINT. */
    val picked: List<Vec2> = emptyList(),
    val preview: Preview? = null,
    val theme: PlanTheme = PlanTheme.PAPER,
    val decimalComma: Boolean = true,
    val tolerance: Tolerance = Tolerance.INTERIOR,
    val keypadForSlot: String? = null,
    /** id of the last reading that landed on a slot: drives the hero animation (DESIGN §8). */
    val landed: Pair<String, String>? = null,
    val landedAt: Long = 0L,
    val hiddenLayers: Set<String> = emptySet(),
    /** Photo open in the markup screen (F-33). */
    val photoOpen: String? = null,
    /** 2-Point direction locked to this bearing, degrees counter-clockwise from +x (F-42). */
    val angleLockDeg: Double? = null,
    /** The open plan is a sketch started in the app (F-43): every drawn line is rough until measured. */
    val sketch: Boolean = false,
    /** null = automatic: dots on sketches, off on DXF plans. */
    val grid: GridStyle? = null,
    val snapToGrid: Boolean = false,
    /** User multipliers for labels and line widths on the plan (view setting, not saved in the project). */
    val textScale: Float = 1f,
    val lineScale: Float = 1f,
    /** How much bigger a line shown from the list is drawn (accessibility setting, 125 % … 300 %). */
    val highlightScale: Float = 1.75f,
    /** Line sent to the plan with a swipe from the list: stays enlarged until the next tap on the plan. */
    val marked: String? = null,
    /** Line that just got a short pop from the list, and when (elapsedRealtime). */
    val flash: Pair<String, Long>? = null,
    /** Turn the view so north points up (F-50); only when the plan has a north. */
    val northUp: Boolean = false,
    /** Item whose editor is open (F-44). */
    val itemOpen: String? = null,
    /** Long-press menu (F-54) and where to show it (screen px). */
    val context: ContextTarget? = null,
    val contextAt: Pair<Float, Float>? = null,
    /** "Move…" picked from the menu: the next tap puts it there. */
    val moving: ContextTarget? = null,
    val showLibrary: Boolean = false,
)

sealed interface PlanEffect {
    /** [undo]: the snackbar offers an Undo button. */
    data class Message(val text: String, val undo: Boolean = false) : PlanEffect
    data object ReadingLanded : PlanEffect
    data object Rejected : PlanEffect
    data class ExportReady(val dxf: ByteArray, val pdf: ByteArray, val csv: String, val baseName: String) : PlanEffect
}

@OptIn(FlowPreview::class)
/** A dragged door snaps to a wall within this many finger radii (F-59). */
private const val DOOR_SNAP = 2.0

class PlanViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.container
    val session = MeasurementSession()
    val sessionState: StateFlow<SessionState> = session.state

    private val _ui = MutableStateFlow(PlanUiState())
    val ui: StateFlow<PlanUiState> = _ui.asStateFlow()
    private val _effects = Channel<PlanEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    val deviceState = container.deviceState
    val demoMode = container.demoMode

    private var warnedNoUnit = false
    /** The drawing's snap index, built once per plan off the main thread; own lines are indexed on top of it. */
    private var baseSnap: SnapEngine? = null
    private var snapFor: Pair<SessionState?, SnapEngine?> = null to null

    /** Snaps to the drawing and to what was sketched or measured on it; rebuilt only when the session changed. */
    private val snap: SnapEngine?
        get() {
            val st = session.state.value
            if (snapFor.first !== st) {
                val own = st.slots.filter { it.points.size >= 2 }.map { dev.btcad.geometry.Shape("slot:${it.id}", it.points, it.kind == SlotKind.POLYGON) } +
                    st.items.mapNotNull { i -> st.itemCorners(i.id)?.let { dev.btcad.geometry.Shape("item:${i.id}", it, true) } }
                snapFor = st to SnapEngine(own, baseSnap)
            }
            return snapFor.second
        }
    /** Kept here, not in the screen: it must survive the system file picker recreating the activity. */
    var pendingExport: PlanEffect.ExportReady? = null
    val viewport = Viewport()
    private var sourceBytes: ByteArray? = null
    private var unitScale = 1.0
    /** Hash of the open plan; null while loading, so a half-loaded session is never saved over a good one. */
    private val projectKey = MutableStateFlow<String?>(null)

    // view settings survive a restart; hidden layers don't (they belong to one drawing)
    private val viewPrefs = app.getSharedPreferences("view", android.content.Context.MODE_PRIVATE)

    private fun saveView() = _ui.value.let { u ->
        viewPrefs.edit().putString("theme", u.theme.name).putString("grid", u.grid?.name).putBoolean("snapToGrid", u.snapToGrid)
            .putBoolean("northUp", u.northUp).putFloat("textScale", u.textScale).putFloat("lineScale", u.lineScale).putFloat("highlightScale", u.highlightScale)
            .putBoolean("decimalComma", u.decimalComma).apply()
    }

    init {
        _ui.update { u ->
            u.copy(
                theme = viewPrefs.getString("theme", null)?.let { n -> PlanTheme.entries.firstOrNull { it.name == n } } ?: u.theme,
                grid = viewPrefs.getString("grid", null)?.let { n -> GridStyle.entries.firstOrNull { it.name == n } },
                snapToGrid = viewPrefs.getBoolean("snapToGrid", false),
                northUp = viewPrefs.getBoolean("northUp", false),
                textScale = viewPrefs.getFloat("textScale", 1f),
                lineScale = viewPrefs.getFloat("lineScale", 1f),
                highlightScale = viewPrefs.getFloat("highlightScale", 1.75f),
                decimalComma = viewPrefs.getBoolean("decimalComma", u.decimalComma),
            )
        }
        viewModelScope.launch {
            // already persisted by the container (N-06); UI effects never suspend this collector
            container.readings.collect { r ->
                val stored = session.onDeviceReading(r) ?: return@collect // angles: not a length slot reading
                val target = stored.slotId
                if (target != null) {
                    _ui.update { it.copy(landed = target to stored.id, landedAt = android.os.SystemClock.elapsedRealtime()) }
                    val status = session.state.value.slot(target)?.status
                    _effects.trySend(if (status == SlotStatus.CONFLICT) PlanEffect.Rejected else PlanEffect.ReadingLanded)
                } else {
                    _effects.trySend(PlanEffect.Message("${Format.metres(r.value, _ui.value.decimalComma)} → inbox (no slot selected)"))
                }
                if (r.needsConfirmation && !warnedNoUnit) {
                    warnedNoUnit = true
                    _effects.trySend(PlanEffect.Message("Meter sends no unit — values are read as metres"))
                }
            }
        }
        // autosave (F-14): every session change, a moment after the last one
        viewModelScope.launch {
            combine(session.state, projectKey, _ui) { st, key, ui -> key?.let { Project(ui.fileName ?: "plan.dxf", it, ui.tolerance, st) } }
                .distinctUntilChanged()
                .debounce(250)
                .collect { p -> if (p != null) withContext(Dispatchers.IO) { container.projects.save(p) } }
        }
        // reopen the last plan, e.g. after Android killed the app in the background
        viewModelScope.launch {
            val last = withContext(Dispatchers.IO) { container.projects.last() } ?: return@launch
            if (_ui.value.render == null && !_ui.value.loading) load(resumed = true) { last }
        }
        // demo meter answers with the active slot's drawn value ± a few mm
        container.demo.nextTriggerValue = {
            val s = session.state.value.activeSlot
            val base = s?.drawnValue?.takeUnless { it.isNaN() } ?: 2.5
            base + Random.nextDouble(-0.006, 0.006)
        }
    }

    // ---- file --------------------------------------------------------------------------------------------------

    fun open(uri: Uri) {
        val cr = getApplication<Application>().contentResolver
        load {
            val n = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment ?: "plan.dxf"
            n to (cr.openInputStream(uri)?.use { it.readBytes() } ?: error("cannot read file"))
        }
    }

    /** First run without a file or meter: a bundled synthetic site plan plus the demo meter (F-38). */
    fun openSample() {
        val assets = getApplication<Application>().assets
        load { "sample_plan.dxf" to assets.open("sample_plan.dxf").use { it.readBytes() } }
        if (container.deviceState.value !is dev.btcad.measure.device.ConnectionState.Ready) container.setDemo(true)
    }

    private fun load(resumed: Boolean = false, read: () -> Pair<String, ByteArray>) {
        val prevKey = projectKey.value // a failed open leaves the old plan on screen: it must keep saving
        projectKey.value = null
        _ui.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val (name, bytes) = withContext(Dispatchers.IO) { read() }
                val key = container.projects.keyOf(bytes)
                val saved = withContext(Dispatchers.IO) { container.projects.load(key) }
                val (render, dims, doc) = withContext(Dispatchers.Default) {
                    val doc = DxfReader.read(bytes)
                    Triple(RenderModel.build(doc), DimensionDetector.detect(doc), doc)
                }
                val base = withContext(Dispatchers.Default) {
                    // dimension lines are annotation, not geometry: do not snap to them
                    val dimHandles = dims.flatMapTo(HashSet()) { it.sourceHandles }
                    SnapEngine(render.shapes.filterNot { it.id in dimHandles })
                }
                sourceBytes = bytes
                unitScale = doc.unitScale
                baseSnap = base
                snapFor = null to null
                session.reset() // a new plan starts a new session; slots of the old plan are in other coordinates
                if (saved != null) session.restore(saved.state, saved.tolerance) else session.importDimensions(dims)
                freshDims = dims
                viewport.fitted = false
                _ui.update {
                    it.copy(
                        loading = false, fileName = name, render = render, unsupported = doc.unsupported, landed = null, picked = emptyList(), preview = null,
                        sketch = dev.btcad.dxf.BlankSketch.isSketch(bytes), itemOpen = null, angleLockDeg = null,
                        tolerance = saved?.tolerance ?: it.tolerance,
                    )
                }
                withContext(Dispatchers.IO) { container.projects.remember(key, name, bytes) }
                projectKey.value = key
                val measured = session.state.value.readings.count { it.slotId != null }
                _effects.trySend(PlanEffect.Message(
                    when {
                        saved != null && resumed -> "Welcome back · $measured reading${if (measured == 1) "" else "s"} restored"
                        saved != null -> "Continuing where you left off · $measured readings"
                        dev.btcad.dxf.BlankSketch.isSketch(bytes) -> "New sketch · add items or draw lines, then measure them"
                        dims.isEmpty() -> "No dimensions found — draw lines in 2-Point mode to measure"
                        else -> "${dims.size} dimensions found · ${dims.count { it.annotationDiffers }} differ from the drawing"
                    },
                ))
            } catch (e: DxfParseException) {
                if (resumed) withContext(Dispatchers.IO) { container.projects.forgetLast() }
                failed(prevKey, "Not a readable DXF: ${e.message}")
            } catch (e: Exception) {
                failed(prevKey, e.message ?: e.toString())
            }
        }
    }

    private fun failed(prevKey: String?, msg: String) {
        projectKey.value = prevKey
        _ui.update { it.copy(loading = false, error = msg) }
        // with a plan still on screen the empty-state error text is hidden
        if (_ui.value.render != null) _effects.trySend(PlanEffect.Message(msg))
    }

    /** F-43: an empty plan in metres to sketch the site on, refined with the meter later. */
    fun newSketch() {
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH.mm", java.util.Locale.ROOT).format(java.util.Date())
        load { "Sketch $stamp.dxf" to dev.btcad.dxf.BlankSketch.dxf(stamp) }
    }

    /** Dimensions detected in the open plan: what "Start over" goes back to. */
    private var freshDims: List<dev.btcad.dxf.DetectedDimension> = emptyList()

    /** Clears this plan's slots and readings (F-14). One undo step, so a mis-tap is not a disaster. */
    fun startOver() {
        session.startOver(freshDims)
        _ui.update { it.copy(landed = null, picked = emptyList(), preview = null) }
        _effects.trySend(PlanEffect.Message("Started over · Undo brings the readings back"))
    }

    // ---- modes & canvas input ----------------------------------------------------------------------------------

    fun setMode(m: Mode) = _ui.update { it.copy(mode = m, picked = emptyList(), preview = null, angleLockDeg = if (m == Mode.TWO_POINT) it.angleLockDeg else null) }

    /** F-42: locks the current rubber-band direction, or unlocks. */
    fun toggleAngleLock() {
        val st = _ui.value
        if (st.angleLockDeg != null) { _ui.update { it.copy(angleLockDeg = null) }; return }
        val pv = st.preview?.takeIf { it.length > 0.01 }
        if (pv == null) {
            _effects.trySend(PlanEffect.Message("Drag toward the target first, then lock the angle"))
            return
        }
        _ui.update { it.copy(angleLockDeg = dev.btcad.geometry.bearingDeg(pv.start, pv.end)) }
    }

    fun setAngleLock(deg: Double) = _ui.update { st ->
        val norm = ((deg % 360.0) + 360.0) % 360.0
        st.copy(angleLockDeg = norm, preview = st.preview?.let { pv -> Preview(pv.start, dev.btcad.geometry.projectOnRay(pv.start, norm, pv.end), null, AxisLock.FREE) })
    }

    // drawing points win over the grid; the grid step is the one on screen at this zoom
    private fun snapped(world: Vec2, radius: Double): Vec2 = snap?.snap(world, radius)?.point ?: onGrid(world, radius)

    private fun onGrid(p: Vec2, radius: Double): Vec2 {
        if (!_ui.value.snapToGrid) return p
        val step = gridMinor(radius * GRID_GAP_DP / SNAP_RADIUS_DP)
        return Vec2(kotlin.math.round(p.x / step) * step, kotlin.math.round(p.y / step) * step)
    }

    /**
     * North from a compass bearing (F-50): along the selected line (first point → second),
     * or, with no line selected, the direction to the top of the plan.
     */
    fun setNorth(bearingDeg: Double, northUp: Boolean) {
        val line = session.state.value.activeSlot?.takeIf { it.kind != SlotKind.POLYGON && it.points.size >= 2 }
        val a = line?.points?.get(0) ?: Vec2(0.0, 0.0)
        val b = line?.points?.get(1) ?: Vec2(0.0, 1.0)
        session.setNorth(dev.btcad.measure.northFromBearing(a, b, bearingDeg))
        setNorthUp(northUp)
    }

    fun setSite(p: dev.btcad.measure.GeoPoint?) = session.setSite(p)

    fun clearNorth() { session.setNorth(null); setNorthUp(false) }

    fun setNorthUp(on: Boolean) { _ui.update { it.copy(northUp = on) }; saveView() }

    fun setGrid(g: GridStyle) { _ui.update { it.copy(grid = g) }; saveView() }
    fun setHighlightScale(v: Float) { _ui.update { it.copy(highlightScale = v) }; saveView() }
    fun setDrawingScale(text: Float, line: Float) { _ui.update { it.copy(textScale = text, lineScale = line) }; saveView() }

    fun toggleSnapToGrid() { _ui.update { it.copy(snapToGrid = !it.snapToGrid) }; saveView() }

    fun onTap(world: Vec2, radius: Double) {
        _ui.update { it.copy(marked = null) } // any tap on the plan ends the list's highlight
        val st = _ui.value
        st.moving?.let { m ->
            when (m) {
                is ContextTarget.Item -> session.moveItem(m.id, onGrid(world, radius), newUndoStep = true, snapRadius = radius * DOOR_SNAP)
                is ContextTarget.Point -> session.movePoint(m.at, onGrid(world, radius))
                else -> Unit
            }
            _ui.update { it.copy(moving = null) }
            return
        }
        when (st.mode) {
            Mode.SELECT -> {
                photoPinNear(world, radius)?.let { openPhoto(it); return }
                // an area's own label (its centre) beats the diagonal that crosses it (F-47)
                val slot = areaLabelAt(world, radius) ?: nearestSlot(world, radius) ?: if (itemAt(world) == null) areaAt(world) else null
                val item = if (slot == null) itemAt(world) else null
                if (item != null) _ui.update { it.copy(itemOpen = item) } else session.select(slot)
            }
            Mode.TWO_POINT -> {
                val first = st.picked.firstOrNull()
                if (first == null) {
                    _ui.update { it.copy(picked = listOf(snapped(world, radius))) }
                } else {
                    val p = preview(first, world, radius)
                    if (p.length > 0.01) createDistance(p)
                }
            }
            Mode.POLYGON -> {
                val p = snapped(world, radius)
                if (st.picked.size >= 3 && p.distanceTo(st.picked.first()) <= radius) closePolygon()
                else _ui.update { it.copy(picked = it.picked + p) }
            }
            Mode.AUTO_CONNECT -> _ui.update { it.copy(picked = it.picked + snapped(world, radius)) }
        }
    }

    /** Item being dragged in SELECT mode, and where the finger grabbed it relative to its centre. */
    private var dragItem: Pair<String, Vec2>? = null
    private var dragMoved = false
    private var dragPoint: Vec2? = null

    /** Nearest end of a line or corner of an area that may be moved (not DXF dimensions or item sizes). */
    private fun pointAt(world: Vec2, radius: Double): Vec2? {
        val st = session.state.value
        val itemSlots = st.items.flatMap { listOfNotNull(it.widthSlot, it.depthSlot) }.toSet()
        return st.slots.asSequence()
            .filter { it.origin != dev.btcad.measure.SlotOrigin.DXF_DIMENSION && it.id !in itemSlots }
            .flatMap { it.points.asSequence() }
            .filter { it.distanceTo(world) <= radius }
            .minByOrNull { it.distanceTo(world) }
    }

    /** Press and hold (F-54): what is under the finger gets a small menu. */
    fun onLongPress(world: Vec2, radius: Double, x: Float, y: Float) {
        if (_ui.value.mode != Mode.SELECT) return
        val st = session.state.value
        val target = pointAt(world, radius)?.let { p ->
            // an area corner belongs to the area (its side lines go with it)
            val touching = st.slots.filter { s -> s.points.any { it.distanceTo(p) < 1e-6 } }
            val owner = touching.firstOrNull { it.kind == SlotKind.POLYGON } ?: touching.first()
            ContextTarget.Point(p, owner.id)
        } ?: itemAt(world)?.let { ContextTarget.Item(it) }
            ?: areaLabelAt(world, radius)?.let { ContextTarget.Area(it) }
            ?: nearestSlot(world, radius)?.let { id -> if (st.slot(id)?.kind == SlotKind.POLYGON) ContextTarget.Area(id) else ContextTarget.Line(id) }
            ?: areaAt(world)?.let { ContextTarget.Area(it) }
            ?: return
        _ui.update { it.copy(context = target, contextAt = x to y) }
    }

    fun closeContext() = _ui.update { it.copy(context = null, contextAt = null) }
    fun startMove(t: ContextTarget) = _ui.update { it.copy(moving = t, context = null, contextAt = null) }
    fun cancelMove() = _ui.update { it.copy(moving = null) }

    /** Deletes what the menu was opened on; Undo brings it back. */
    fun deleteTarget(t: ContextTarget) {
        when (t) {
            is ContextTarget.Item -> session.removeItem(t.id)
            is ContextTarget.Area -> session.removeArea(t.id)
            is ContextTarget.Line -> session.removeSlot(t.id)
            is ContextTarget.Point ->
                if (session.state.value.slot(t.slotId)?.kind == SlotKind.POLYGON) session.removeArea(t.slotId) else session.removeSlot(t.slotId)
        }
        closeContext()
    }

    /**
     * One-finger drag. TWO_POINT: rubber band with snapping and axis locks (F-06). SELECT on an item: moves it.
     * Returns false when the canvas should pan instead.
     */
    fun onDragStart(world: Vec2, radius: Double): Boolean {
        _ui.update { it.copy(context = null, contextAt = null) }
        if (_ui.value.mode == Mode.SELECT) {
            // a line end or area corner moves the point (F-54); it wins over an item underneath
            pointAt(world, radius)?.let { p -> dragPoint = p; dragMoved = false; return true }
            val id = itemAt(world) ?: return false
            val c = session.state.value.items.first { it.id == id }.center
            dragItem = id to (c - world)
            dragMoved = false
            return true
        }
        if (_ui.value.mode != Mode.TWO_POINT) return false
        // tap-tap flow: a drag after the first tap continues from that point
        val start = _ui.value.picked.firstOrNull() ?: snapped(world, radius)
        _ui.update { it.copy(picked = listOf(start), preview = Preview(start, start, null, AxisLock.FREE)) }
        return true
    }

    fun onDragMove(world: Vec2, radius: Double) {
        dragPoint?.let { from ->
            val to = onGrid(world, radius)
            session.movePoint(from, to, newUndoStep = !dragMoved)
            dragPoint = to
            dragMoved = true
            return
        }
        dragItem?.let { (id, grab) ->
            session.moveItem(id, onGrid(world + grab, radius), newUndoStep = !dragMoved, snapRadius = radius * DOOR_SNAP)
            dragMoved = true
            return
        }
        val first = _ui.value.picked.firstOrNull() ?: return
        if (_ui.value.mode != Mode.TWO_POINT) return
        _ui.update { it.copy(preview = preview(first, world, radius)) }
    }

    /** Second finger landed or the gesture was cancelled: drop the half-drawn line. */
    fun onDragCancel() {
        dragItem = null
        dragPoint = null
        _ui.update { it.copy(picked = if (it.mode == Mode.TWO_POINT) emptyList() else it.picked, preview = null) }
    }

    fun onDragEnd() {
        if (dragItem != null) { dragItem = null; return }
        if (dragPoint != null) { dragPoint = null; return }
        val p = _ui.value.preview ?: return
        if (p.length > 0.01) createDistance(p) else _ui.update { it.copy(preview = null) }
    }

    /** Hover-preview after the first tap (tap-tap flow). */
    fun onHover(world: Vec2, radius: Double) = onDragMove(world, radius)

    private fun preview(first: Vec2, cursor: Vec2, radius: Double): Preview {
        _ui.value.angleLockDeg?.let { return Preview(first, dev.btcad.geometry.projectOnRay(first, it, cursor), null, AxisLock.FREE) }
        val pv = snap?.preview(first, cursor, radius, axisTolDeg = 3.0, refDirections = snap?.edgeDirectionsNear(first, radius * 4).orEmpty())
            ?: Preview(first, cursor, null, AxisLock.FREE)
        return if (pv.snap == null && pv.lock == AxisLock.FREE) pv.copy(end = onGrid(pv.end, radius)) else pv
    }

    private fun createDistance(p: Preview) {
        // sketch plans and angle-locked lines: the far end is placed by the measurement (F-42/F-43)
        val rough = _ui.value.sketch || _ui.value.angleLockDeg != null
        session.addDistance(p.start, p.end, p.lock, origin = if (rough) SlotOrigin.SKETCH else SlotOrigin.USER)
        _ui.update { it.copy(picked = emptyList(), preview = null) }
    }

    fun closePolygon() {
        val pts = _ui.value.picked
        if (pts.size < 3) return
        val before = session.state.value.slots.size
        val slot = session.addPolygon(pts, withSides = true)
        val added = session.state.value.slots.size - before - 1
        _ui.update { it.copy(picked = emptyList()) }
        _effects.trySend(PlanEffect.Message(
            "Area ${Format.area(slot.drawnArea ?: 0.0, _ui.value.decimalComma)} · " +
                if (added > 0) "$added new distance(s) to measure" else "all sides are already dimensions",
        ))
    }

    fun autoConnect(mode: AutoConnectMode) {
        val pts = _ui.value.picked
        if (pts.size < 2) return
        // new links go straight into the guided queue, like an area's sides, so Shoot fills them (F-30)
        session.startQueue(session.autoConnect(pts, mode).map { it.id })
        _ui.update { it.copy(picked = emptyList()) }
    }

    fun clearPicked() = _ui.update { it.copy(picked = emptyList(), preview = null) }

    private fun nearestSlot(world: Vec2, radius: Double): String? = session.state.value.slots
        .filter { it.points.size >= 2 }
        .map { s ->
            val pts = if (s.kind == SlotKind.POLYGON) s.points + s.points.first() else s.points
            // an area's side lines lie exactly on its outline: the line must win, or outer sides can't be picked
            val penalty = if (s.kind == SlotKind.POLYGON) radius * 0.1 else 0.0
            s.id to pts.zipWithNext().minOf { (a, b) -> Segment(a, b).nearestPoint(world).distanceTo(world) } + penalty
        }
        .filter { it.second <= radius }
        .minByOrNull { it.second }?.first

    private fun areaLabelAt(world: Vec2, radius: Double): String? = session.state.value.slots
        .filter { it.kind == SlotKind.POLYGON && it.points.size >= 3 }
        .map { it.id to Vec2(it.points.map { p -> p.x }.average(), it.points.map { p -> p.y }.average()).distanceTo(world) }
        .filter { it.second <= radius * 2 }
        .minByOrNull { it.second }?.first

    /** Smallest area under the finger, so a bed inside a lawn wins. */
    private fun areaAt(world: Vec2): String? = session.state.value.slots
        .filter { it.kind == SlotKind.POLYGON && it.points.size >= 3 && dev.btcad.geometry.Polygon.contains(it.points, world) }
        .minByOrNull { kotlin.math.abs(dev.btcad.geometry.Polygon.area(it.points)) }?.id

    // ---- sketch items (F-44) ----

    private fun itemAt(world: Vec2): String? {
        val st = session.state.value
        // topmost (last added) first; round items hit inside the circle
        return st.items.lastOrNull { i ->
            val (w, d) = st.itemSize(i.id) ?: return@lastOrNull false
            val r = Math.toRadians(-i.rotationDeg)
            val v = world - i.center
            val lx = v.x * kotlin.math.cos(r) - v.y * kotlin.math.sin(r)
            val ly = v.x * kotlin.math.sin(r) + v.y * kotlin.math.cos(r)
            // a door is a line: grab it on the wall or anywhere in its swing
            if (i.door != null) kotlin.math.abs(lx) <= w / 2 && (if (i.flipSwing) -ly else ly) in -0.3..(w + 0.05)
            else if (i.round) lx * lx + ly * ly <= (w / 2) * (w / 2) else kotlin.math.abs(lx) <= w / 2 && kotlin.math.abs(ly) <= d / 2
        }?.id
    }

    fun showLibrary(show: Boolean) = _ui.update { it.copy(showLibrary = show) }

    /** Drops [asset] in the middle of the visible plan and opens its editor. */
    fun addItem(asset: dev.btcad.measure.Asset) {
        val render = _ui.value.render ?: return
        val size = viewport.size
        val center = if (size.width > 0) viewport.toWorld(render, androidx.compose.ui.geometry.Offset(size.width / 2f, size.height * 0.4f)) else render.bounds.center
        // step off items already dropped here, so new ones don't pile up on one spot
        var c = center
        while (session.state.value.items.any { it.center.distanceTo(c) < 0.5 }) c += Vec2(1.5, -1.5)
        // a new door lands on the nearest wall in view (F-59); 3 m covers a dropped door's usual distance
        val item = session.addItem(asset, c, snapRadius = if (asset.door != null) 3.0 else 0.0)
        _ui.update { it.copy(showLibrary = false, itemOpen = item.id, mode = Mode.SELECT, picked = emptyList(), preview = null) }
    }

    fun openItem(id: String?) = _ui.update { it.copy(itemOpen = id) }

    fun updateItem(id: String, label: String, width: Double, depth: Double, rotationDeg: Double) =
        session.updateItem(id, label, width, depth, rotationDeg)

    fun styleItem(id: String, color: Long?, postSize: Double?, postSpacing: Double?, gaps: List<Double>) =
        session.styleItem(id, color, postSize, postSpacing, gaps)

    fun styleSlot(id: String, label: String, color: Long?) = session.styleSlot(id, label, color)

    fun buildItem(id: String, wallThickness: Double?, height: Double?, flipHinge: Boolean, flipSwing: Boolean, snap: Boolean) =
        session.buildItem(id, wallThickness, height, flipHinge, flipSwing, snap)

    fun duplicateItem(id: String) {
        val st = session.state.value
        val src = st.items.firstOrNull { it.id == id } ?: return
        val asset = dev.btcad.measure.OutdoorAssets.byId(src.asset) ?: return
        val (w, d) = st.itemSize(id)!!
        val copy = session.addItem(asset, src.center + Vec2(w * 0.25 + 0.5, -(d * 0.25 + 0.5)))
        session.updateItem(copy.id, src.label, w, d, src.rotationDeg)
        session.styleItem(copy.id, src.color, src.postSize, src.postSpacing, src.gaps)
        session.buildItem(copy.id, src.wallThickness, src.height, src.flipHinge, src.flipSwing, src.snap)
        _ui.update { it.copy(itemOpen = copy.id) }
    }

    fun removeItem(id: String) {
        session.removeItem(id)
        _ui.update { it.copy(itemOpen = null) }
        _effects.trySend(PlanEffect.Message("Item deleted. Tap Undo to bring it back."))
    }

    /** Makes one size of the item the active slot, so the next laser reading sets it. */
    fun measureItem(slotId: String) {
        session.select(slotId)
        _ui.update { it.copy(itemOpen = null) }
    }

    // ---- measuring ---------------------------------------------------------------------------------------------

    fun select(id: String?) = session.select(id)
    fun skip() = session.skip()
    fun undo() = session.undo()
    fun startQueueUnmeasured() = session.startQueue(session.state.value.slots.filter { it.status == SlotStatus.UNMEASURED && it.points.size == 2 }.map { it.id })
    /** Walks an area's missing sides and diagonals with the guided queue (F-10, F-30). */
    fun measureArea(slotIds: List<String>) = session.startQueue(slotIds)
    fun resolve(slotId: String, choice: ConflictChoice) = session.resolveConflict(slotId, choice)

    fun applyMeasurement(slotId: String) {
        val ok = session.applyMeasurement(slotId)
        _effects.trySend(PlanEffect.Message(
            if (ok) "Redrawn to the measurement. Tap Undo to go back."
            else "Not redrawn: the lengths don't fit together, or this side needs a measured diagonal of the area too.",
        ))
    }
    fun assignInbox(readingId: String, slotId: String) = session.assignInbox(readingId, slotId)

    fun deleteReadings(ids: Set<String>) {
        if (ids.isEmpty()) return
        session.deleteReadings(ids)
        _effects.trySend(PlanEffect.Message(if (ids.size == 1) "Reading deleted" else "${ids.size} readings deleted", undo = true))
    }

    /** From the list: selects the line and pops it on the plan; [keep] leaves it enlarged until the next plan tap. */
    fun showOnPlan(id: String, keep: Boolean) {
        session.select(id)
        _ui.update { it.copy(marked = if (keep) id else null, flash = id to android.os.SystemClock.elapsedRealtime()) }
    }

    /**
     * Swipe to delete in the list (F-12): a measured line loses its readings (back to unmeasured);
     * an unmeasured line you drew is removed. Lines of items and DXF dimensions stay, they belong to the drawing.
     */
    fun clearSlot(id: String) {
        val st = session.state.value
        val s = st.slot(id) ?: return
        val name = st.nameOf(s)
        val rs = st.readingsOf(id)
        val ownedByItem = st.items.any { id == it.widthSlot || id == it.depthSlot }
        when {
            rs.isNotEmpty() -> { session.deleteReadings(rs.map { it.id }); _effects.trySend(PlanEffect.Message("Reading of $name deleted", undo = true)) }
            s.origin == SlotOrigin.DXF_DIMENSION || ownedByItem -> _effects.trySend(PlanEffect.Message("$name has no reading to delete. Remove the item itself on the plan."))
            else -> {
                if (s.kind == SlotKind.POLYGON) session.removeArea(id) else session.removeSlot(id)
                _effects.trySend(PlanEffect.Message("$name deleted", undo = true))
            }
        }
    }

    fun trigger() = viewModelScope.launch {
        if (!container.device.trigger()) _effects.trySend(PlanEffect.Message("This meter cannot be triggered remotely — press its measure key"))
    }

    fun openKeypad(slotId: String?) = _ui.update { it.copy(keypadForSlot = slotId ?: "") }
    fun closeKeypad() = _ui.update { it.copy(keypadForSlot = null) }

    /** Manual or tape entry (F-08/F-09). An empty slot id creates a geometry-less slot of [kind]. */
    fun submitManual(slotId: String, input: String, unit: LengthUnit, kind: SlotKind, label: String?, source: ReadingSource): Boolean {
        val ok = if (slotId.isEmpty()) session.addManualSlotWithReading(kind, label, input, unit, source) != null
        else session.addManualReading(slotId, input, unit, source)
        if (ok) closeKeypad()
        return ok
    }

    // ---- settings ----------------------------------------------------------------------------------------------

    fun setTheme(t: PlanTheme) { _ui.update { it.copy(theme = t) }; saveView() }
    fun setTolerance(t: Tolerance) {
        session.setTolerance(t)
        _ui.update { it.copy(tolerance = t) }
    }
    fun toggleDecimalComma() {
        _ui.update { it.copy(decimalComma = !it.decimalComma) }
        saveView()
    }
    /** Renames a surface (area) or an item from the layers sheet. */
    fun renameObject(id: String, name: String) {
        val st = session.state.value
        st.items.firstOrNull { it.id == id }?.let { i ->
            val (w, d) = st.itemSize(id) ?: return
            session.updateItem(id, name, w, d, i.rotationDeg); return
        }
        st.slot(id)?.let { session.styleSlot(id, name, it.color) }
    }

    fun restack(id: String, up: Boolean, newUndoStep: Boolean = true) = session.restack(id, up, newUndoStep)

    fun toggleLayer(name: String) = _ui.update { it.copy(hiddenLayers = it.hiddenLayers.let { h -> if (name in h) h - name else h + name }) }
    fun setDemo(on: Boolean) = container.setDemo(on)

    // ---- photos (F-33) ----

    /** Folder of the open plan's photos; null while no plan is loaded. */
    fun photoDir(): java.io.File? = projectKey.value?.let(container.projects::photoDir)

    /** Where the camera app writes the next photo, shared through the FileProvider. */
    fun cameraTarget(): Uri? {
        val dir = photoDir() ?: return null
        dir.mkdirs()
        val f = java.io.File(dir, "camera.jpg").apply { delete() }
        val app = getApplication<Application>()
        return androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.files", f)
    }

    fun onCameraResult(saved: Boolean) = viewModelScope.launch {
        // after a process death the result arrives before the plan has reloaded: wait for its key
        val key = withTimeoutOrNull(60_000) { projectKey.filterNotNull().first() } ?: return@launch
        val f = java.io.File(container.projects.photoDir(key), "camera.jpg")
        if (saved) addPhoto { f.inputStream() } else f.delete()
    }

    fun onGalleryPicked(uri: Uri) = addPhoto { getApplication<Application>().contentResolver.openInputStream(uri) }

    private fun addPhoto(open: () -> java.io.InputStream?) {
        val dir = photoDir() ?: return
        viewModelScope.launch {
            val incoming = java.io.File(dir, "incoming.jpg")
            val ok = withContext(Dispatchers.IO) { dev.btcad.app.photo.PhotoFiles.normalize(open, incoming).also { java.io.File(dir, "camera.jpg").delete() } }
            if (!ok) {
                _effects.trySend(PlanEffect.Message("Couldn't read that photo. Try another one."))
                return@launch
            }
            val p = session.addPhoto(slotId = session.state.value.activeSlotId)
            withContext(Dispatchers.IO) { incoming.renameTo(java.io.File(dir, p.file)) }
            _ui.update { it.copy(photoOpen = p.id) }
        }
    }

    /** The first photo whose pin (F-33) is within [radius] of [world]; pins win over the line under them. */
    private fun photoPinNear(world: Vec2, radius: Double): String? {
        val st = session.state.value
        return st.photos.filter { it.slotId != null }
            .mapNotNull { p -> st.slot(p.slotId!!)?.let(::photoPinAt)?.let { p.id to it.distanceTo(world) } }
            .filter { it.second <= radius }
            .minByOrNull { it.second }?.first
    }

    fun openPhoto(id: String) = _ui.update { it.copy(photoOpen = id) }
    fun closePhoto() = _ui.update { it.copy(photoOpen = null) }

    fun savePhoto(id: String, note: String, slotId: String?, marked: android.graphics.Bitmap?, backToOriginal: Boolean) {
        val dir = photoDir() ?: return
        val p = session.state.value.photos.firstOrNull { it.id == id } ?: return
        closePhoto()
        viewModelScope.launch {
            val markedFile = java.io.File(dir, p.copy(marked = true).shownFile)
            val nowMarked = withContext(Dispatchers.IO) {
                when {
                    marked != null -> dev.btcad.app.photo.PhotoFiles.writeJpeg(marked, markedFile)
                    backToOriginal -> { markedFile.delete(); false }
                    else -> p.marked
                }
            }
            session.updatePhoto(id, note, slotId, nowMarked)
            _effects.trySend(PlanEffect.Message("Photo saved"))
        }
    }

    fun deletePhoto(id: String) {
        closePhoto()
        session.removePhoto(id) // files stay, so Undo brings the photo back
        _effects.trySend(PlanEffect.Message("Photo deleted. Tap Undo to bring it back."))
    }

    fun export() = viewModelScope.launch {
        val src = sourceBytes ?: return@launch
        if (session.state.value.readings.none { it.slotId != null } && session.state.value.items.isEmpty() && !_ui.value.sketch) {
            _effects.trySend(PlanEffect.Message("Nothing measured yet — nothing to export"))
            return@launch
        }
        val st = session.state.value // one snapshot, so DXF and CSV always agree
        val comma = _ui.value.decimalComma
        val ui = _ui.value
        val meter = (container.deviceState.value as? ConnectionState.Ready)?.name
        val (dxf, csv) = try {
            withContext(Dispatchers.Default) { Exporter.dxf(src, st, comma, unitScale) to Exporter.csv(st, comma) }
        } catch (e: Exception) { // e.g. a truncated source DXF: say why instead of crashing
            _effects.trySend(PlanEffect.Message("Export failed: ${e.message ?: e}"))
            return@launch
        }
        val pdf = withContext(Dispatchers.Default) {
            val report = Report.build(st, ui.fileName ?: "plan.dxf", ui.tolerance, meter, comma)
            val dir = photoDir()
            ReportPdf.render(report, st, ui.render) { file -> dir?.let { dev.btcad.app.photo.PhotoFiles.load(java.io.File(it, file), 1400) } }
        }
        val base = (ui.fileName ?: "plan.dxf").removeSuffix(".dxf").removeSuffix(".DXF")
        _effects.trySend(PlanEffect.ExportReady(dxf, pdf, csv, base))
    }

    override fun onCleared() {
        container.demo.nextTriggerValue = { 1.0 } // the app-scoped demo meter must not keep this ViewModel alive
    }
}

enum class GridStyle { OFF, DOTS, LINES }

val PlanUiState.effectiveGrid: GridStyle get() = grid ?: if (sketch) GridStyle.DOTS else GridStyle.OFF

/** Smallest gap between grid lines on screen, and the snap radius, both in dp. */
const val GRID_GAP_DP = 14.0
const val SNAP_RADIUS_DP = 24.0

/** Grid spacing in metres: the finest round step at least [minGapMetres] apart. Major lines are 10 × this. */
fun gridMinor(minGapMetres: Double): Double =
    listOf(0.05, 0.1, 0.5, 1.0, 5.0, 10.0, 50.0, 100.0, 500.0, 1000.0).firstOrNull { it >= minGapMetres } ?: 5000.0

/** What a long press landed on (F-54). */
sealed interface ContextTarget {
    data class Item(val id: String) : ContextTarget
    data class Point(val at: Vec2, val slotId: String) : ContextTarget
    data class Line(val id: String) : ContextTarget
    data class Area(val id: String) : ContextTarget
}
