package dev.btcad.app.plan

import androidx.compose.ui.graphics.luminance
import android.graphics.Paint
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntSize
import dev.btcad.app.ui.CanvasPalette
import dev.btcad.app.ui.LocalPalette
import dev.btcad.app.ui.palette
import dev.btcad.geometry.AxisLock
import dev.btcad.geometry.Preview
import dev.btcad.geometry.SnapKind
import dev.btcad.geometry.Vec2
import dev.btcad.measure.Format
import dev.btcad.measure.MeasurementSlot
import dev.btcad.measure.SessionState
import dev.btcad.measure.SlotKind
import dev.btcad.measure.SlotOrigin
import dev.btcad.measure.SlotStatus
import dev.btcad.measure.OutdoorAssets
import dev.btcad.measure.itemCorners
import dev.btcad.measure.itemSize
import dev.btcad.measure.postOffsets
import dev.btcad.measure.SketchItem
import dev.btcad.measure.SymbolLine
import dev.btcad.measure.door
import dev.btcad.measure.itemSymbol
import dev.btcad.measure.itemWalls
import dev.btcad.measure.toWorld
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeJoin
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Screen = rotate(local) * scale (y flipped) + offset. Local = world − model origin (N-02). */
@Stable
class Viewport {
    var scale by mutableFloatStateOf(1f)
    /** View rotation in radians, counter-clockwise; non-zero only for the north-up view (F-50). */
    var rotation by mutableFloatStateOf(0f)
        private set
    var offset by mutableStateOf(Offset.Zero)
    var fitted by mutableStateOf(false)
    /** Canvas size in px, so the view model can drop new items in the middle of what the user sees. */
    var size by mutableStateOf(IntSize.Zero)

    fun toScreen(m: RenderModel, w: Vec2): Offset = localToScreen(w.x - m.origin.x, w.y - m.origin.y)

    fun toWorld(m: RenderModel, s: Offset): Vec2 = screenToLocal(s).let { Vec2(m.origin.x + it.x, m.origin.y + it.y) }

    fun localToScreen(x: Double, y: Double): Offset {
        val c = cos(rotation.toDouble()); val s = sin(rotation.toDouble())
        val rx = x * c - y * s; val ry = x * s + y * c
        return Offset((rx * scale).toFloat() + offset.x, (-ry * scale).toFloat() + offset.y)
    }

    private fun screenToLocal(p: Offset): Vec2 {
        val rx = (p.x - offset.x) / scale.toDouble(); val ry = -(p.y - offset.y) / scale.toDouble()
        val c = cos(rotation.toDouble()); val s = sin(rotation.toDouble())
        return Vec2(rx * c + ry * s, -rx * s + ry * c)
    }

    /** Turns the view about the screen point [pivot], keeping the plan under it in place. */
    fun rotateTo(radians: Float, pivot: Offset) {
        if (radians == rotation) return
        val l = screenToLocal(pivot)
        rotation = radians
        offset += pivot - localToScreen(l.x, l.y)
    }

    /** Fits the drawing into the part of the canvas not covered by the chips (top) and the sheet + mode rail (bottom). */
    fun fit(m: RenderModel, size: IntSize, coveredTop: Float = 0f, coveredBottom: Float = 0f, bounds: dev.btcad.geometry.Box = m.bounds) {
        if (size.width == 0) return
        val w = size.width.toFloat()
        val h = (size.height - coveredTop - coveredBottom).coerceAtLeast(size.height * 0.3f)
        // bounds may start away from the model origin (sketch items outside the drawing); rotated with the view
        val c = cos(rotation.toDouble()); val s = sin(rotation.toDouble())
        val xs = ArrayList<Double>(4); val ys = ArrayList<Double>(4)
        for (x in listOf(bounds.minX, bounds.maxX)) for (y in listOf(bounds.minY, bounds.maxY)) {
            val lx = x - m.origin.x; val ly = y - m.origin.y
            xs += lx * c - ly * s; ys += lx * s + ly * c
        }
        val bw = max(xs.max() - xs.min(), 1.0).toFloat()
        val bh = max(ys.max() - ys.min(), 1.0).toFloat()
        scale = min(w / bw, h / bh) * 0.9f
        val cx = ((xs.max() + xs.min()) / 2).toFloat(); val cy = ((ys.max() + ys.min()) / 2).toFloat()
        offset = Offset(w / 2f - cx * scale, coveredTop + h / 2f + cy * scale)
        fitted = true
    }

    fun zoomAround(focus: Offset, factor: Float) {
        val newScale = (scale * factor).coerceIn(0.5f, 20_000f)
        val f = newScale / scale
        offset = focus + (offset - focus) * f
        scale = newScale
    }
}

private val EaseOutQuint = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val EaseOutQuart = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)

@Composable
fun PlanCanvas(
    model: RenderModel,
    session: SessionState,
    ui: PlanUiState,
    viewport: Viewport,
    onTap: (Vec2, Double) -> Unit,
    /** Returns false when the drag should pan the plan instead. */
    onDragStart: (Vec2, Double) -> Boolean,
    onDragMove: (Vec2, Double) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    /** Press and hold without moving (F-54): world point, hit radius, screen position for the menu. */
    onLongPress: (Vec2, Double, Offset) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier,
    coveredTop: Dp = 0.dp,
    coveredBottom: Dp = 0.dp,
) {
    // the user's text size and line thickness (overflow menu) on top of the theme's own scales
    val palette = ui.theme.palette().let { p ->
        remember(p, ui.textScale, ui.lineScale) {
            p.copy(labelScale = p.labelScale * ui.textScale, strokeScale = p.strokeScale * ui.lineScale, minLineWidthPx = p.minLineWidthPx * ui.lineScale)
        }
    }
    val density = LocalDensity.current
    val context = LocalContext.current
    val reducedMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val snapRadiusPx = with(density) { SNAP_RADIUS_DP.toFloat() * this.density }
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val mode by rememberUpdatedState(ui.mode)
    val cbTap by rememberUpdatedState(onTap)
    val cbLong by rememberUpdatedState(onLongPress)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val cbStart by rememberUpdatedState(onDragStart)
    val cbMove by rememberUpdatedState(onDragMove)
    val cbEnd by rememberUpdatedState(onDragEnd)
    val cbCancel by rememberUpdatedState(onDragCancel)
    var finger by remember { mutableStateOf<Offset?>(null) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    val topPx = with(density) { coveredTop.toPx() }
    // north-up view (F-50): turn about the screen centre so the part being looked at stays put
    val targetRotation = session.northDeg?.takeIf { ui.northUp }?.let { Math.toRadians(90.0 - it).toFloat() } ?: 0f
    LaunchedEffect(targetRotation, size) {
        if (size.width > 0) viewport.rotateTo(targetRotation, Offset(size.width / 2f, size.height / 2f))
    }
    val bottomPx = with(density) { coveredBottom.toPx() }
    LaunchedEffect(model, size, viewport.fitted) {
        if (!viewport.fitted) {
            // sketches grow beyond the (empty) drawing: fit to what was drawn on it too
            val own = session.slots.flatMap { it.points } + session.items.flatMap { session.itemCorners(it.id).orEmpty() }
            // a new sketch's page is an empty 30 × 20 m: fit to the drawing alone, so one room fills the screen
            val blank = model.batches.isEmpty() && model.texts.isEmpty() && model.shapes.isEmpty()
            val bounds = dev.btcad.geometry.Box.of(own)?.let { b ->
                if (!blank) b.union(model.bounds)
                else b.center.let { c -> val r = maxOf(b.width, b.height, 2.0) * 0.6; dev.btcad.geometry.Box(c.x - r, c.y - r, c.x + r, c.y + r) }
            } ?: model.bounds
            viewport.fit(model, size, topPx, bottomPx, bounds)
        }
    }

    // Hero motion (DESIGN §8): a pulse travels A→B on the slot that just got a reading.
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(ui.landed) {
        // only fresh readings: returning to this screen must not replay an old pulse
        if (ui.landed != null && SystemClock.elapsedRealtime() - ui.landedAt < 1_000) {
            if (reducedMotion) pulse.snapTo(1f) else { pulse.snapTo(0f); pulse.animateTo(1f, tween(320, easing = EaseOutQuint)) }
        }
    }
    // A line shown from the list (F-12): brought into view if it is off screen, then a short pop 1 → highlight size → 1
    val pop = remember { Animatable(1f) }
    LaunchedEffect(ui.flash) {
        val (id, at) = ui.flash ?: return@LaunchedEffect
        if (SystemClock.elapsedRealtime() - at > 2_000) return@LaunchedEffect // not again when coming back to this screen
        session.slot(id)?.points?.takeIf { it.isNotEmpty() }?.let { pts ->
            val mid = viewport.toScreen(model, Vec2(pts.map { it.x }.average(), pts.map { it.y }.average()))
            val w = viewport.size.width.toFloat(); val h = viewport.size.height.toFloat()
            // the slid-down sheet still covers the lower part, so "in view" is the upper 70 %
            if (w > 0 && (mid.x !in w * 0.1f..w * 0.9f || mid.y !in h * 0.1f..h * 0.7f)) viewport.offset += Offset(w / 2, h * 0.4f) - mid
        }
        if (reducedMotion) { pop.snapTo(0.5f); kotlinx.coroutines.delay(600); pop.snapTo(1f) } // held, not animated
        else { pop.snapTo(0f); pop.animateTo(1f, tween(600, easing = EaseOutQuart)) }
    }
    // Snap acquired: glyph scales 0.6 → 1 in 90 ms
    val snapScale = remember { Animatable(1f) }
    val snapKey = ui.preview?.snap?.point
    LaunchedEffect(snapKey) {
        if (snapKey != null && !reducedMotion) { snapScale.snapTo(0.6f); snapScale.animateTo(1f, tween(90, easing = EaseOutQuart)) }
    }

    // ISO 3098 lettering (osifont, LGPL-3 + font exception, docs/THIRD_PARTY.md) for all text on the plan, like a printed DIN drawing
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val isoFont = remember { androidx.core.content.res.ResourcesCompat.getFont(ctx, dev.btcad.app.R.font.osifont) ?: android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL) }
    val textPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = isoFont } }
    val haloPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND } }
    val linePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    // dimension text in the same lettering; slightly emboldened so thin strokes survive sunlight
    val monoPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = isoFont; isFakeBoldText = true; letterSpacing = 0.03f } }

    Canvas(
        modifier
            .fillMaxSize()
            .onSizeChanged { size = it; viewport.size = it }
            .pointerInput(model) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = down.position
                    var multi = false
                    var dragging = false
                    var rubberBand = false // a 2-point line is being drawn, or an item dragged, and not yet finished
                    var held = false
                    val t0 = android.os.SystemClock.uptimeMillis()
                    try {
                    while (true) {
                        // still and unmoved: wait only until the long-press time, then open the context menu
                        val left = viewConfiguration.longPressTimeoutMillis - (android.os.SystemClock.uptimeMillis() - t0)
                        val ev = if (held || dragging || multi) awaitPointerEvent()
                        else withTimeoutOrNull(left.coerceAtLeast(1)) { awaitPointerEvent() }
                        if (ev == null) {
                            held = true
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            cbLong(viewport.toWorld(model, start), (snapRadiusPx / viewport.scale).toDouble(), start)
                            continue
                        }
                        val pressed = ev.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            if (rubberBand) { rubberBand = false; finger = null; cbCancel() }
                            dragging = false
                            multi = true
                            val zoom = ev.calculateZoom()
                            val pan = ev.calculatePan()
                            val c = ev.calculateCentroid()
                            viewport.offset += pan
                            if (zoom != 1f) viewport.zoomAround(c, zoom)
                            ev.changes.forEach { it.consume() }
                        } else if (!multi) {
                            val ch = pressed.first()
                            val r = (snapRadiusPx / viewport.scale).toDouble()
                            if (!dragging && (ch.position - start).getDistance() > touchSlop) {
                                dragging = true
                                rubberBand = cbStart(viewport.toWorld(model, start), r)
                            }
                            if (dragging) {
                                if (rubberBand) {
                                    if (mode == Mode.TWO_POINT) finger = ch.position
                                    cbMove(viewport.toWorld(model, ch.position), r)
                                } else {
                                    viewport.offset += ch.positionChange()
                                }
                                ch.consume()
                            }
                        }
                    }
                    val r = (snapRadiusPx / viewport.scale).toDouble()
                    if (!dragging && !multi && !held) cbTap(viewport.toWorld(model, start), r)
                    if (rubberBand) { rubberBand = false; cbEnd() }
                    } finally {
                        finger = null
                        if (rubberBand) cbCancel() // gesture cancelled mid-drag
                    }
                }
            },
    ) {
        drawRect(palette.background)
        val pxPerDp = density.density
        // a turned dot grid reads as scattered specks, so a turned view always gets lines
        if (ui.effectiveGrid != GridStyle.OFF) drawGrid(model, viewport, palette, pxPerDp, ui.effectiveGrid == GridStyle.LINES || viewport.rotation != 0f)
        drawScene(model, session, ui, viewport, palette, pxPerDp, textPaint, haloPaint, linePaint, monoPaint, pulse.value, snapScale.value, pop = pop.value)
        // map conventions: scale bottom-left above the mode rail, north arrow top-right under the tool buttons
        drawScaleBar(viewport, palette, pxPerDp, monoPaint, haloPaint, size.height - with(density) { coveredBottom.toPx() } - 20 * pxPerDp)
        session.northDeg?.let { drawNorthArrow(it, viewport, palette, pxPerDp, monoPaint, haloPaint) }

        // Loupe: 120 dp circle, 2.5×, 96 dp above the finger while placing a point (DESIGN §6)
        val f = finger
        if (f != null && ui.preview != null) {
            val radius = 60 * pxPerDp
            val center = Offset(f.x, max(radius + 8 * pxPerDp, f.y - 96 * pxPerDp))
            val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, radius)) }
            clipPath(circle) {
                drawRect(palette.background)
                val zoom = 2.5f
                val target = ui.preview.end
                val loupeVp = Viewport().apply {
                    scale = viewport.scale * zoom
                    rotateTo(viewport.rotation, Offset.Zero)
                    offset = center - localToScreen(target.x - model.origin.x, target.y - model.origin.y)
                }
                drawScene(model, session, ui, loupeVp, palette, pxPerDp, textPaint, haloPaint, linePaint, monoPaint, 1f, 1f, labels = false)
                drawLine(palette.snap.copy(alpha = 0.5f), center - Offset(10 * pxPerDp, 0f), center + Offset(10 * pxPerDp, 0f), 1 * pxPerDp)
                drawLine(palette.snap.copy(alpha = 0.5f), center - Offset(0f, 10 * pxPerDp), center + Offset(0f, 10 * pxPerDp), 1 * pxPerDp)
            }
            drawCircle(palette.defaultLine, radius, center, style = Stroke(2 * pxPerDp))
        }
    }
}

private fun DrawScope.drawScene(
    model: RenderModel,
    allSession: SessionState,
    ui: PlanUiState,
    vp: Viewport,
    palette: CanvasPalette,
    dp: Float,
    textPaint: Paint,
    haloPaint: Paint,
    linePaint: Paint,
    monoPaint: Paint,
    pulse: Float,
    snapScale: Float,
    labels: Boolean = true,
    /** Progress 0 → 1 of the pop on [PlanUiState.flash]. */
    pop: Float = 1f,
) {
    // objects hidden in the layers sheet (an item hides with its size lines)
    val session = visibleObjects(allSession, ui.hiddenLayers)
    // --- base drawing, in local metres with one canvas matrix ---
    val canvas = drawContext.canvas.nativeCanvas
    canvas.save()
    canvas.translate(vp.offset.x, vp.offset.y)
    canvas.scale(vp.scale, -vp.scale)
    canvas.rotate(Math.toDegrees(vp.rotation.toDouble()).toFloat())
    for (b in model.batches) {
        if (b.layer in ui.hiddenLayers) continue
        linePaint.color = palette.layerColor(b.aci).let { if (b.dashed) it.copy(alpha = 0.55f) else it }.toArgb()
        linePaint.strokeWidth = palette.minLineWidthPx / vp.scale
        canvas.drawLines(b.lines, linePaint)
    }
    canvas.restore()

    // --- drawing texts, screen space, culled by size; their boxes keep result labels off them ---
    val textBoxes = ArrayList<android.graphics.RectF>()
    if (labels) for (t in model.texts) {
        if (t.layer in ui.hiddenLayers) continue
        val px = t.height * vp.scale
        if (px < 6f * dp * 0.6f || px > 400f) continue
        val sp = vp.localToScreen(t.x.toDouble(), t.y.toDouble())
        val sx = sp.x
        val sy = sp.y
        if (sx < -500 || sy < -200 || sx > size.width + 500 || sy > size.height + 200) continue
        textPaint.textSize = px
        textPaint.color = palette.layerColor(t.aci).toArgb()
        textPaint.textAlign = when (t.halign) { 1, 4 -> Paint.Align.CENTER; 2 -> Paint.Align.RIGHT; else -> Paint.Align.LEFT }
        canvas.save()
        canvas.rotate(-t.rotationDeg - Math.toDegrees(vp.rotation.toDouble()).toFloat(), sx, sy)
        canvas.drawText(t.text, sx, sy, textPaint)
        canvas.restore()
        val w = textPaint.measureText(t.text)
        val along = when (textPaint.textAlign) { Paint.Align.CENTER -> 0f; Paint.Align.RIGHT -> -w / 2; else -> w / 2 }
        textBoxes += rotatedBox(sx, sy, along, -0.35f * px, w / 2, px / 2, -t.rotationDeg)
    }

    // --- sketch items (F-44), under the slots so their measured edges stay visible ---
    drawItems(model, session, ui, vp, palette, dp, monoPaint, haloPaint, labels)

    // --- measurement slots overlay ---
    val active = session.activeSlotId
    // areas underneath, so their outline never hides the status colour of a measured side
    for (s in session.slots.sortedBy { if (it.kind == SlotKind.POLYGON) 0 else 1 }) {
        if (s.points.size < 2) continue
        val pts = (if (s.kind == SlotKind.POLYGON) s.points + s.points.first() else s.points).map { vp.toScreen(model, it) }
        val isActive = s.id == active
        // shown from the list: enlarged by the user's highlight size (setting), with a pop on top
        val bump = if (ui.flash?.first == s.id) kotlin.math.sin(Math.PI * pop).toFloat() else 0f
        val emph = when {
            ui.marked == s.id -> ui.highlightScale * (1 + 0.2f * bump)
            else -> 1 + (ui.highlightScale - 1) * bump
        }
        val color = when {
            // a conflict stays red even when selected (the thicker line and glow still mark the selection)
            isActive && s.status != SlotStatus.CONFLICT -> palette.active
            s.origin == SlotOrigin.AUTO_CONNECT && s.status == SlotStatus.UNMEASURED -> palette.computed
            else -> palette.status(s.status)
        }
        if (s.kind == SlotKind.POLYGON) {
            val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
            // the surface's own colour (picked or automatic, F-47); the outline keeps the status colour
            drawPath(path, palette.fill(s.color?.let { Color(it) } ?: autoAreaColor(s.id), 0.28f))
        }
        val effect = when {
            s.status == SlotStatus.UNMEASURED && s.origin == SlotOrigin.AUTO_CONNECT -> PathEffect.dashPathEffect(floatArrayOf(2 * dp, 4 * dp))
            s.status == SlotStatus.UNMEASURED -> PathEffect.dashPathEffect(floatArrayOf(8 * dp, 5 * dp))
            else -> null
        }
        for (i in 0 until pts.size - 1) {
            if (isActive || emph > 1f) drawLine(color.copy(alpha = 0.25f), pts[i], pts[i + 1], 10 * dp * palette.strokeScale * emph, StrokeCap.Round)
            drawLine(color, pts[i], pts[i + 1], (if (isActive) 3.5f else 2.5f) * dp * palette.strokeScale * emph, StrokeCap.Round, pathEffect = effect)
        }
        // shortcut: the length label keeps its size; scale it too if the bigger line alone proves hard to spot
        pts.take(if (s.kind == SlotKind.POLYGON) pts.size - 1 else pts.size).forEach { drawCircle(color, 3.5f * dp * palette.strokeScale * emph, it) }

        // hero pulse on the slot that just received a reading
        if (ui.landed?.first == s.id && pulse < 1f && s.kind != SlotKind.POLYGON) {
            val p = pts[0] + (pts[1] - pts[0]) * pulse
            drawCircle(color.copy(alpha = 0.35f * (1 - pulse) + 0.2f), 12 * dp * (1 - pulse * 0.5f), p)
            drawCircle(color, 4 * dp, p)
        }

    }

    // --- labels: active slot and areas first, then the rest; a label that would overlap a placed one is skipped ---
    // photo pins (F-33) sit beside a distance, on the side its label avoids (labels go above the line first);
    // they are placed before the labels, so a label never ends up under a pin
    val pins = if (!labels) emptyList() else session.photos.filter { it.slotId != null }.groupBy { it.slotId!! }
        .mapNotNull { (slotId, photos) ->
            val s = session.slot(slotId) ?: return@mapNotNull null
            val at = vp.toScreen(model, photoPinAt(s) ?: return@mapNotNull null)
            if (s.kind == SlotKind.POLYGON) return@mapNotNull at to photos.size
            val a = vp.toScreen(model, s.points[0])
            val b = vp.toScreen(model, s.points[1])
            var ang = kotlin.math.atan2(b.y - a.y, b.x - a.x)
            if (ang > Math.PI / 2) ang -= Math.PI.toFloat() else if (ang < -Math.PI / 2) ang += Math.PI.toFloat()
            (at + Offset(-sin(ang), cos(ang)) * (18 * dp)) to photos.size
        }
    if (labels) {
        val placed = ArrayList<android.graphics.RectF>()
        pins.forEach { (at, _) -> placed += android.graphics.RectF(at.x - 17 * dp, at.y - 17 * dp, at.x + 17 * dp, at.y + 17 * dp) }
        val order = session.slots.filter { it.points.size >= 2 }
            .sortedBy {
                when {
                    it.id == active -> 0
                    it.status != SlotStatus.UNMEASURED -> 1 // results matter most
                    it.kind == SlotKind.POLYGON -> 2
                    else -> 3
                }
            }
        for (s in order) {
            val pts = s.points.map { vp.toScreen(model, it) }
            val color = if (s.id == active && s.status != SlotStatus.CONFLICT) palette.active else palette.status(s.status)
            if (s.kind == SlotKind.POLYGON) {
                val c = Offset(pts.map { it.x }.average().toFloat(), pts.map { it.y }.average().toFloat())
                // the surface's name with its area, one label so collision checks keep them together (F-47)
                val area = Format.area(s.drawnArea ?: 0.0, ui.decimalComma)
                drawLabel(canvas, s.label?.let { "$it · $area" } ?: area, c, color, 14 * dp, monoPaint, haloPaint, palette, 0f, placed = placed)
            } else {
                slotLabel(s, pts[0], pts[1], color, ui.decimalComma, dp, monoPaint, haloPaint, palette, placed, textBoxes)
            }
        }
    }

    // --- photo pins (F-33): one per measurement with photos, a count when there are several ---
    if (pins.isNotEmpty()) {
        val pinPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        pins.forEach { (at, count) -> drawPhotoPin(canvas, at, count, dp, pinPaint, palette) }
    }

    // --- picked points (polygon / auto-connect / first point) ---
    val picked = ui.picked.map { vp.toScreen(model, it) }
    if (ui.mode == Mode.POLYGON && picked.size >= 2) {
        for (i in 0 until picked.size - 1) drawLine(palette.snap, picked[i], picked[i + 1], 2 * dp)
    }
    picked.forEachIndexed { i, p ->
        drawCircle(palette.snap, 6 * dp, p, style = Stroke(2.5f * dp))
        if (ui.mode != Mode.TWO_POINT) drawLabel(canvas, "${i + 1}", p + Offset(0f, -12 * dp), palette.snap, 12 * dp, monoPaint, haloPaint, palette, 0f)
    }

    drawFencePosts(model, session, vp, palette, dp)

    // ends of the selected line numbered 1 → 2: the direction its compass bearing is read in (F-50)
    session.activeSlot?.takeIf { it.kind != SlotKind.POLYGON && it.points.size >= 2 && ui.mode == Mode.SELECT }?.let { s ->
        val p1 = vp.toScreen(model, s.points[0]); val p2 = vp.toScreen(model, s.points[1])
        val d = (p2 - p1).let { if (it.getDistance() > 0f) it / it.getDistance() else Offset(1f, 0f) }
        // filled badges: readable even when another label sits close
        for ((n, at) in listOf("1" to p1 - d * (16 * dp), "2" to p2 + d * (16 * dp))) {
            drawCircle(palette.active, 9 * dp, at)
            drawLabel(canvas, n, at + Offset(0f, 4 * dp), palette.labelHalo, 12 * dp, monoPaint, haloPaint, palette.copy(labelHalo = palette.active), 0f)
        }
    }

    // --- rubber band preview (F-06) ---
    ui.preview?.let { pv ->
        // locked angle: a guide ray far past the finger, like a laser line (F-42)
        ui.angleLockDeg?.let { deg ->
            val a = vp.toScreen(model, pv.start)
            val r = Math.toRadians(deg)
            val far = a + Offset(cos(r).toFloat(), -sin(r).toFloat()) * (size.width + size.height).toFloat()
            drawLine(palette.snap.copy(alpha = 0.45f), a, far, 1.5f * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * dp, 4 * dp)))
        }
        drawPreview(model, pv, vp, palette, dp, snapScale, monoPaint, haloPaint, ui.decimalComma)
    }
}

private fun DrawScope.drawItems(
    model: RenderModel, session: SessionState, ui: PlanUiState, vp: Viewport, palette: CanvasPalette, dp: Float,
    mono: Paint, halo: Paint, labels: Boolean,
) {
    for (item in session.items) {
        val (w, d) = session.itemSize(item.id) ?: continue
        val color = palette.ink(item.color?.let { Color(it) } ?: itemColor(OutdoorAssets.byId(item.asset)?.group))
        val selected = item.id == ui.itemOpen
        val c = vp.toScreen(model, item.center)
        val posts = item.postOffsets(w)
        if (posts.isNotEmpty()) {
            // fence: rails along the run, square posts at their real size (F-46)
            val r = Math.toRadians(item.rotationDeg)
            val ux = Vec2(kotlin.math.cos(r), kotlin.math.sin(r))
            val start = item.center - ux * (w / 2)
            drawLine(color, vp.toScreen(model, start), vp.toScreen(model, start + ux * w), maxOf(2f * dp, (d * vp.scale).toFloat()), StrokeCap.Butt)
            if (selected) drawLine(palette.active.copy(alpha = 0.3f), vp.toScreen(model, start), vp.toScreen(model, start + ux * w), 12 * dp, StrokeCap.Round)
            drawFencePosts(model, session, vp, palette, dp, item.id)
        } else if (item.round) {
            val r = (w / 2 * vp.scale).toFloat()
            drawCircle(palette.fill(color, 0.16f), r, c)
            drawCircle(color, r, c, style = Stroke((if (selected) 3f else 1.5f) * dp))
            drawCircle(color, 2.5f * dp, c) // trunk / centre
        } else if (item.door != null) {
            // F-58: cut the opening out of the wall band, then the door's plan symbol
            val t = item.wallThickness ?: 0.0
            if (t > 1e-4) drawPath(polyPath(dev.btcad.measure.corners(item.center, w, t + 0.004, item.rotationDeg).map { vp.toScreen(model, it) }), palette.background)
            drawSymbol(model, vp, item, session.itemSymbol(item.id), color, (if (selected) 2.5f else 1.5f) * dp, dp)
        } else {
            val pts = session.itemCorners(item.id)!!.map { vp.toScreen(model, it) }
            val path = polyPath(pts)
            val walls = session.itemWalls(item.id)
            if (walls != null) {
                // F-57: the wall band between the outer and inner outline, solid like a CAD section
                drawPath(polyPath(walls.second.map { vp.toScreen(model, it) }), palette.fill(color, 0.10f))
                val band = polyPath(walls.first.map { vp.toScreen(model, it) }).apply { addPath(polyPath(walls.second.map { vp.toScreen(model, it) })); fillType = PathFillType.EvenOdd }
                drawPath(band, color.copy(alpha = 0.75f))
                drawPath(polyPath(walls.first.map { vp.toScreen(model, it) }), color, style = Stroke((if (selected) 3f else 1.5f) * dp))
                drawPath(polyPath(walls.second.map { vp.toScreen(model, it) }), color, style = Stroke(1f * dp))
            } else {
                // walls are solid; everything else a light footprint
                drawPath(path, if (item.asset.endsWith("wall")) color.copy(alpha = 0.75f) else palette.fill(color, 0.16f))
                drawPath(path, color, style = Stroke((if (selected) 3f else 1.5f) * dp))
            }
            drawSymbol(model, vp, item, session.itemSymbol(item.id), color, 1f * dp, dp)
        }
        if (selected) drawCircle(palette.active.copy(alpha = 0.18f), 10 * dp, c)
        if (labels) {
            val px = (minOf(w, d) * vp.scale).toFloat()
            mono.textSize = 11 * dp
            if (px > 24 * dp && mono.measureText(item.label) < (w * vp.scale).toFloat() * 1.4f) {
                drawLabel(drawContext.canvas.nativeCanvas, item.label, c + Offset(0f, -6 * dp), color, 11 * dp, mono, halo, palette, 0f)
            }
        }
    }
}

private fun polyPath(pts: List<Offset>) = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }

/** A door or furniture symbol (F-58/F-60), local metres turned into screen strokes. */
private fun DrawScope.drawSymbol(model: RenderModel, vp: Viewport, item: SketchItem, lines: List<SymbolLine>, color: Color, width: Float, dp: Float) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(4 * dp, 3 * dp))
    for (l in lines) {
        val pts = l.points.map { vp.toScreen(model, item.toWorld(it)) }
        val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; if (l.closed) close() }
        drawPath(path, color, style = Stroke(width, join = StrokeJoin.Round, pathEffect = if (l.dashed) dash else null))
    }
}

/** Metre dots for sketches, with every fifth metre stronger: rough sizes can be read off the paper. */
private fun DrawScope.drawGrid(model: RenderModel, vp: Viewport, palette: CanvasPalette, dp: Float, lines: Boolean) {
    // world box of the four screen corners (the view may be rotated)
    val cs = listOf(Offset.Zero, Offset(size.width, 0f), Offset(0f, size.height), Offset(size.width, size.height)).map { vp.toWorld(model, it) }
    val tl = Vec2(cs.minOf { it.x }, cs.maxOf { it.y })
    val br = Vec2(cs.maxOf { it.x }, cs.minOf { it.y })
    // same step as snap-to-grid, so a snapped point always lands on a visible dot or line
    val minor = gridMinor(GRID_GAP_DP * dp / vp.scale)
    for ((step, major) in listOf(minor to false, minor * 10 to true)) {
        val color = palette.defaultLine.copy(alpha = if (lines) (if (major) 0.30f else 0.13f) else (if (major) 0.55f else 0.35f))
        if (lines) {
            val w = (if (major) 1.2f else 0.8f) * dp
            var x = kotlin.math.floor(tl.x / step) * step
            while (x <= br.x) { drawLine(color, vp.toScreen(model, Vec2(x, br.y)), vp.toScreen(model, Vec2(x, tl.y)), w); x += step }
            var y = kotlin.math.floor(br.y / step) * step
            while (y <= tl.y) { drawLine(color, vp.toScreen(model, Vec2(tl.x, y)), vp.toScreen(model, Vec2(br.x, y)), w); y += step }
        } else {
            val radius = (if (major) 1.8f else 1.1f) * dp
            var x = kotlin.math.floor(tl.x / step) * step
            while (x <= br.x) {
                var y = kotlin.math.floor(br.y / step) * step
                while (y <= tl.y) { drawCircle(color, radius, vp.toScreen(model, Vec2(x, y))); y += step }
                x += step
            }
        }
    }
}

/** Scale bar bottom-left just above the mode rail, as on a map: a round length 56–140 dp long. */
private fun DrawScope.drawScaleBar(vp: Viewport, palette: CanvasPalette, dp: Float, mono: Paint, halo: Paint, baseline: Float) {
    val steps = listOf(0.01, 0.02, 0.05, 0.1, 0.2, 0.5, 1.0, 2.0, 5.0, 10.0, 20.0, 50.0, 100.0, 200.0, 500.0, 1000.0)
    val len = steps.firstOrNull { it * vp.scale >= 56 * dp } ?: return
    val px = (len * vp.scale).toFloat()
    val x0 = 16 * dp
    val y = baseline
    val color = palette.defaultLine
    drawLine(palette.labelHalo, Offset(x0, y), Offset(x0 + px, y), 6 * dp, StrokeCap.Round)
    drawLine(color, Offset(x0, y), Offset(x0 + px, y), 2 * dp, StrokeCap.Round)
    drawLine(color, Offset(x0, y - 5 * dp), Offset(x0, y + 1 * dp), 2 * dp, StrokeCap.Round)
    drawLine(color, Offset(x0 + px, y - 5 * dp), Offset(x0 + px, y + 1 * dp), 2 * dp, StrokeCap.Round)
    val text = if (len < 1) "${(len * 100).toInt()} cm" else "${len.toInt()} m"
    drawLabel(drawContext.canvas.nativeCanvas, text, Offset(x0 + px / 2, y - 8 * dp), color, 11 * dp, mono, halo, palette, 0f)
}

private fun DrawScope.drawPreview(model: RenderModel, pv: Preview, vp: Viewport, palette: CanvasPalette, dp: Float, snapScale: Float, mono: Paint, halo: Paint, comma: Boolean) {
    val a = vp.toScreen(model, pv.start)
    val b = vp.toScreen(model, pv.end)
    drawLine(palette.snap, a, b, 2.5f * dp, StrokeCap.Round)
    drawCircle(palette.snap, 4 * dp, a)
    val g = 7 * dp * snapScale
    when (pv.snap?.kind) {
        SnapKind.ENDPOINT -> drawRect(palette.snap, b - Offset(g, g), androidx.compose.ui.geometry.Size(2 * g, 2 * g), style = Stroke(2 * dp))
        SnapKind.MIDPOINT -> drawPath(Path().apply { moveTo(b.x, b.y - g); lineTo(b.x + g, b.y + g); lineTo(b.x - g, b.y + g); close() }, palette.snap, style = Stroke(2 * dp))
        SnapKind.INTERSECTION -> { drawLine(palette.snap, b - Offset(g, g), b + Offset(g, g), 2 * dp); drawLine(palette.snap, b + Offset(-g, g), b + Offset(g, -g), 2 * dp) }
        SnapKind.CENTER -> drawCircle(palette.snap, g, b, style = Stroke(2 * dp))
        SnapKind.NEAREST -> { drawCircle(palette.snap, g * 0.6f, b, style = Stroke(2 * dp)); drawLine(palette.snap, b - Offset(g, -g), b + Offset(g, -g), 2 * dp) }
        else -> drawCircle(palette.snap, 3 * dp, b)
    }
    val lockGlyph = when (pv.lock) {
        AxisLock.HORIZONTAL -> " ↔"; AxisLock.VERTICAL -> " ↕"; AxisLock.PARALLEL -> " ∥"; AxisLock.PERPENDICULAR -> " ⟂"; AxisLock.FREE -> ""
    }
    val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2) + Offset(0f, -14 * dp)
    drawLabel(drawContext.canvas.nativeCanvas, Format.metres(pv.length, comma) + lockGlyph, mid, palette.snap, 14 * dp, mono, halo, palette, 0f)
}

private fun DrawScope.slotLabel(
    s: MeasurementSlot, a: Offset, b: Offset, color: Color, comma: Boolean, dp: Float, mono: Paint, halo: Paint, palette: CanvasPalette,
    placed: MutableList<android.graphics.RectF>, textBoxes: List<android.graphics.RectF>,
) {
    if ((b - a).getDistance() < 28 * dp) return
    val glyph = when (s.status) {
        SlotStatus.UNMEASURED -> if (s.origin == SlotOrigin.AUTO_CONNECT) "ƒ " else "○ "
        SlotStatus.OK, SlotStatus.MEASURED -> "✓ "
        SlotStatus.WARN -> "! "
        SlotStatus.CONFLICT -> "✕ "
    }
    val value = s.effectiveValue ?: s.drawnValue
    var text = glyph + Format.metres(value, comma).removeSuffix(" m")
    s.delta?.let { text += " Δ" + Format.delta(it, comma) }
    var ang = Math.toDegrees(kotlin.math.atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
    if (ang > 90) ang -= 180 else if (ang < -90) ang += 180
    val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2)
    val size = 12 * dp
    mono.textSize = size
    val half = mono.measureText(text) / 2
    // above the line, else below it: whichever keeps clear of other labels and of the drawing's own texts
    val ups = listOf(6 * dp, -(0.85f * size + 4 * dp))
    fun boxAt(up: Float) = rotatedBox(mid.x, mid.y, 0f, -(up + 0.35f * size), half, size / 2, ang)
    val up = ups.firstOrNull { u -> boxAt(u).let { bx -> placed.none { android.graphics.RectF.intersects(it, bx) } && textBoxes.none { android.graphics.RectF.intersects(it, bx) } } }
        ?: ups.firstOrNull { u -> placed.none { android.graphics.RectF.intersects(it, boxAt(u)) } }
        ?: return
    placed += boxAt(up)
    drawLabel(drawContext.canvas.nativeCanvas, text, mid, color, size, mono, halo, palette, ang, offsetUp = up)
}

/** Screen box around a text whose centre sits at ([dx], [dy]) in a frame turned by [deg] around ([x], [y]). */
private fun rotatedBox(x: Float, y: Float, dx: Float, dy: Float, halfW: Float, halfH: Float, deg: Float): android.graphics.RectF {
    val r = Math.toRadians(deg.toDouble())
    val c = cos(r).toFloat()
    val s = sin(r).toFloat()
    val cx = x + dx * c - dy * s
    val cy = y + dx * s + dy * c
    val hx = abs(halfW * c) + abs(halfH * s)
    val hy = abs(halfW * s) + abs(halfH * c)
    return android.graphics.RectF(cx - hx, cy - hy, cx + hx, cy + hy)
}

private fun drawLabel(
    canvas: android.graphics.Canvas, text: String, at: Offset, color: Color, baseSizePx: Float,
    paint: Paint, halo: Paint, palette: CanvasPalette, rotationDeg: Float, offsetUp: Float = 0f,
    placed: MutableList<android.graphics.RectF>? = null,
) {
    val sizePx = baseSizePx * palette.labelScale
    paint.textSize = sizePx; paint.textAlign = Paint.Align.CENTER; paint.color = color.toArgb()
    if (placed != null) {
        // axis-aligned box around the rotated label; good enough to stop labels piling up
        val half = paint.measureText(text) / 2
        val r = Math.toRadians(rotationDeg.toDouble())
        val hx = (abs(half * cos(r)) + abs(sizePx * sin(r))).toFloat()
        val hy = (abs(half * sin(r)) + abs(sizePx * cos(r))).toFloat()
        val box = android.graphics.RectF(at.x - hx, at.y - offsetUp - hy, at.x + hx, at.y - offsetUp + hy / 2)
        if (placed.any { android.graphics.RectF.intersects(it, box) }) return
        placed += box
    }
    halo.textSize = sizePx; halo.textAlign = Paint.Align.CENTER; halo.color = palette.labelHalo.toArgb(); halo.strokeWidth = sizePx * 0.28f
    halo.typeface = paint.typeface; halo.isFakeBoldText = paint.isFakeBoldText; halo.letterSpacing = paint.letterSpacing
    canvas.save()
    canvas.rotate(rotationDeg, at.x, at.y)
    canvas.drawText(text, at.x, at.y - offsetUp, halo)
    canvas.drawText(text, at.x, at.y - offsetUp, paint)
    canvas.restore()
}

/**
 * Where the photos of [s] are pinned (F-33): a quarter along a distance, since its label sits at the middle,
 * or halfway from an area's centre (its area label) towards the first corner. The canvas draws a distance's pin
 * 18 dp beside this point, still inside the tap radius used to open it.
 */
internal fun photoPinAt(s: MeasurementSlot): Vec2? {
    if (s.points.size < 2) return null
    val a = s.points[0]
    if (s.kind != SlotKind.POLYGON) return a + (s.points[1] - a) * 0.25
    val c = Vec2(s.points.sumOf { it.x } / s.points.size, s.points.sumOf { it.y } / s.points.size)
    return c + (a - c) * 0.5
}

/** A dark disc with a small camera, 28 dp across; a count badge when the measurement has several photos. */
private fun drawPhotoPin(canvas: android.graphics.Canvas, at: Offset, count: Int, dp: Float, p: android.graphics.Paint, palette: CanvasPalette) {
    val r = 14 * dp
    p.style = android.graphics.Paint.Style.FILL
    p.color = palette.labelHalo.toArgb()
    canvas.drawCircle(at.x, at.y, r + 2 * dp, p) // halo keeps it readable on dense drawings
    p.color = 0xFF263238.toInt()
    canvas.drawCircle(at.x, at.y, r, p)
    p.color = android.graphics.Color.WHITE
    canvas.drawRoundRect(at.x - 8 * dp, at.y - 5 * dp, at.x + 8 * dp, at.y + 6 * dp, 2 * dp, 2 * dp, p) // body
    canvas.drawRect(at.x - 3 * dp, at.y - 7.5f * dp, at.x + 3 * dp, at.y - 4 * dp, p) // viewfinder hump
    p.color = 0xFF263238.toInt()
    canvas.drawCircle(at.x, at.y + 0.5f * dp, 3.5f * dp, p) // lens
    if (count > 1) {
        val bx = at.x + r * 0.8f
        val by = at.y - r * 0.8f
        p.color = palette.active.toArgb()
        canvas.drawCircle(bx, by, 7 * dp, p)
        p.color = android.graphics.Color.WHITE
        p.textSize = 10 * dp
        p.textAlign = android.graphics.Paint.Align.CENTER
        p.isFakeBoldText = true
        canvas.drawText(count.toString(), bx, by + 3.5f * dp, p)
    }
}

/** Layer key of a surface or item in the layers sheet; the prefix keeps it apart from DXF layer names. */
fun objectLayer(id: String) = "obj:$id"

/** The session without surfaces and items the user hid as layers. */
fun visibleObjects(st: SessionState, hidden: Set<String>): SessionState {
    if (hidden.none { it.startsWith("obj:") }) return st
    val goneItems = st.items.filter { objectLayer(it.id) in hidden }
    val goneSlots = goneItems.flatMap { listOfNotNull(it.widthSlot, it.depthSlot) }.toSet() +
        st.slots.filter { objectLayer(it.id) in hidden }.map { it.id }
    return st.copy(items = st.items - goneItems.toSet(), slots = st.slots.filterNot { it.id in goneSlots })
}

/** North arrow under the scale bar (F-50): points where north is on screen, whatever the view rotation. */
private fun DrawScope.drawNorthArrow(northDeg: Double, vp: Viewport, palette: CanvasPalette, dp: Float, mono: Paint, halo: Paint) {
    // under the tool pill (12 dp margin + 3 × 48 dp buttons + padding)
    val c = Offset(size.width - 40 * dp, 212 * dp)
    val a = Math.toRadians(northDeg) + vp.rotation
    val dir = Offset(cos(a).toFloat(), -sin(a).toFloat())
    val side = Offset(-dir.y, dir.x)
    val r = 16 * dp
    drawCircle(palette.labelHalo, r + 3 * dp, c)
    drawCircle(palette.defaultLine, r, c, style = Stroke(1.5f * dp))
    val tip = c + dir * r
    val head = Path().apply {
        moveTo(tip.x, tip.y)
        (c + side * (r * 0.45f) - dir * (r * 0.5f)).let { lineTo(it.x, it.y) }
        lineTo(c.x, c.y)
        close()
    }
    drawPath(head, palette.defaultLine)
    drawLabel(drawContext.canvas.nativeCanvas, "N", c + dir * (r + 12 * dp) + Offset(0f, 5 * dp), palette.defaultLine, 13 * dp, mono, halo, palette, 0f)
}

/** Square posts at their real size (F-46); drawn again after the size lines so the posts stay on top. */
private fun DrawScope.drawFencePosts(model: RenderModel, session: SessionState, vp: Viewport, palette: CanvasPalette, dp: Float, only: String? = null) {
    for (item in session.items) {
        if (only != null && item.id != only) continue
        val (w, d) = session.itemSize(item.id) ?: continue
        val posts = item.postOffsets(w)
        if (posts.isEmpty()) continue
        val color = palette.ink(item.color?.let { Color(it) } ?: itemColor(OutdoorAssets.byId(item.asset)?.group))
        val r = Math.toRadians(item.rotationDeg)
        val ux = Vec2(kotlin.math.cos(r), kotlin.math.sin(r))
        val start = item.center - ux * (w / 2)
        val ps = item.postSize ?: d
        for (o in posts) {
            val corners = dev.btcad.measure.corners(start + ux * o, ps, ps, item.rotationDeg).map { vp.toScreen(model, it) }
            val half = maxOf(2.5f * dp, (ps * vp.scale / 2).toFloat())
            val p = vp.toScreen(model, start + ux * o)
            if (ps * vp.scale >= 5 * dp) {
                val path = Path().apply { moveTo(corners[0].x, corners[0].y); corners.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                drawPath(path, color)
            } else drawRect(color, Offset(p.x - half, p.y - half), androidx.compose.ui.geometry.Size(half * 2, half * 2))
        }
    }
}

/**
 * Fill for surfaces and item footprints. On a dark plan (Blueprint, Night) the dark-ish pick colours at low alpha
 * all but vanished, so there they are lightened and drawn about twice as strong.
 */
private fun CanvasPalette.fill(c: Color, alpha: Float): Color =
    if (background.luminance() < 0.3f) androidx.compose.ui.graphics.lerp(c, Color.White, 0.3f).copy(alpha = (alpha * 2.2f).coerceAtMost(0.65f))
    else c.copy(alpha = alpha)
