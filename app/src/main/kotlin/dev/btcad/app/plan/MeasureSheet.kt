package dev.btcad.app.plan

import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.btcad.app.ui.LocalPalette
import dev.btcad.measure.ConflictChoice
import dev.btcad.measure.Format
import dev.btcad.measure.LengthUnit
import dev.btcad.measure.MeasurementSlot
import dev.btcad.measure.ReadingSource
import dev.btcad.measure.SessionState
import dev.btcad.measure.AreaCheck
import dev.btcad.measure.displayName
import dev.btcad.measure.nameOf
import dev.btcad.measure.SlotKind
import dev.btcad.measure.SlotOrigin
import dev.btcad.measure.SlotStatus

private val Mono = TextStyle(fontFamily = dev.btcad.app.ui.MonoFamily, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")

enum class SlotFilter { ALL, UNMEASURED, MEASURED, CONFLICT }

/** Sheet content: active slot + live value (peek), then the filterable measurement list (F-12). */
@Composable
fun MeasureSheetContent(
    session: SessionState,
    comma: Boolean,
    onSelect: (String) -> Unit,
    onKeypad: (String?) -> Unit,
    onTrigger: () -> Unit,
    onSkip: () -> Unit,
    onResolve: (String, ConflictChoice) -> Unit,
    onAssignInbox: (String, String) -> Unit,
    /** Inbox readings deleted with the bin or a multi-select (one undo step). */
    onDeleteReadings: (Set<String>) -> Unit = {},
    /** The slot that got the last reading: shown when nothing is selected, so the result doesn't vanish. */
    lastLanded: MeasurementSlot? = null,
    /** Starts the guided queue over an area's missing lengths. */
    onMeasureArea: (List<String>) -> Unit = {},
    /** Opens name and colour for an area (F-47). */
    onStyleArea: (String) -> Unit = {},
    toleranceMetres: Double = 0.005,
    modifier: Modifier = Modifier,
    photoDir: java.io.File? = null,
    onOpenPhoto: (String) -> Unit = {},
    /** "Use the measurement" on a red row (F-55): the drawing is redrawn to fit. */
    onApplyMeasurement: (String) -> Unit = {},
    /** Row tapped: pop it on the plan for a moment, then come back to the list. */
    onShow: (String) -> Unit = onSelect,
    /** Row swiped left to right: go to the plan with the line enlarged. */
    onMark: (String) -> Unit = onSelect,
    /** Row swiped right to left: delete its reading, or the line itself when it has none. */
    onClear: (String) -> Unit = {},
) {
    val active = session.activeSlot
    // a red row opened in the list (only reachable with the sheet slid up: a deliberate step, never a peek tap)
    var openIssue by rememberSaveable { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf(SlotFilter.ALL) }
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (active == null && lastLanded != null) LastResult(lastLanded, session.nameOf(lastLanded), comma) { onSelect(lastLanded.id) }
        else ActiveSlotHeader(active, session, comma, toleranceMetres, onMeasureArea, onStyleArea)
        Spacer(Modifier.padding(2.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            BigButton("Keypad", Icons.Default.Dialpad, Modifier.weight(1f)) { onKeypad(active?.id) }
            BigButton("Shoot", Icons.Default.Bolt, Modifier.weight(1.4f), primary = true, onClick = onTrigger)
            BigButton("Skip", Icons.Default.SkipNext, Modifier.weight(1f), onClick = onSkip)
        }
        if (active?.status == SlotStatus.CONFLICT && session.readingsOf(active.id).size > 1) {
            // label above, three equal buttons below: in one row "average" was squeezed into a letter-per-line sliver
            Text("Readings disagree. Keep:", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ConflictChoice.entries.forEach { c -> OutlinedButton(onClick = { onResolve(active.id, c) }, modifier = Modifier.weight(1f)) { Text(c.name.lowercase(), maxLines = 1) } }
            }
        }
        if (session.inbox.isNotEmpty()) InboxList(session.inbox, comma, onAssign = { id -> active?.let { onAssignInbox(id, it.id) } }, onDelete = onDeleteReadings)
        if (session.photos.isNotEmpty() && photoDir != null) PhotoStrip(session, photoDir, onOpenPhoto)
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        // scrolls sideways: with four filters the last chip used to be squeezed into a tall sliver
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SlotFilter.entries.forEach { f ->
                val n = session.slots.count { matches(it, f) }
                FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text("${f.name.lowercase()} $n") })
            }
        }
        Text("Tap to show on the plan · swipe → to mark it · swipe ← to delete · hold to type a value",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        // takes what is left of the sheet, so the last rows never end up below the screen
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            items(session.slots.filter { matches(it, filter) }, key = { it.id }) { s ->
                SwipeRow(onMark = { onMark(s.id) }, onClear = { onClear(s.id) }) {
                    SlotRow(s, session.nameOf(s), s.id == session.activeSlotId, comma, onHold = { onSelect(s.id); onKeypad(s.id) }) {
                        onShow(s.id)
                        openIssue = if (s.status == SlotStatus.CONFLICT && openIssue != s.id) s.id else null
                    }
                }
                if (openIssue == s.id && s.status == SlotStatus.CONFLICT) IssuePanel(s, session, comma, toleranceMetres) { onApplyMeasurement(s.id); openIssue = null }
            }
        }
    }
}

/** Readings without a slot: tap to place on the selected slot, bin to delete one, hold to select several (F-12). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun InboxList(inbox: List<dev.btcad.measure.Reading>, comma: Boolean, onAssign: (String) -> Unit, onDelete: (Set<String>) -> Unit) {
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var all by rememberSaveable { mutableStateOf(false) }
    val ids = inbox.mapTo(HashSet()) { it.id }
    val sel = picked.filterTo(mutableSetOf()) { it in ids } // a reading placed or undone elsewhere drops out of the selection
    val selecting = sel.isNotEmpty()
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (selecting) {
            Text("${sel.size} selected", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { picked = ids }) { Text("All ${inbox.size}") } // also the rows hidden behind "Show all"
            TextButton(onClick = { picked = emptySet() }) { Text("Cancel") }
            TextButton(onClick = { onDelete(sel); picked = emptySet() }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
        } else Text("Inbox (${inbox.size}) · tap to use, hold to select", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
    }
    (if (all) inbox else inbox.takeLast(5)).forEach { r ->
        val on = r.id in sel
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).combinedClickable(
                onClick = { if (selecting) picked = if (on) sel - r.id else sel + r.id else onAssign(r.id) },
                onLongClick = { picked = sel + r.id },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) androidx.compose.material3.Checkbox(on, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
            val value = Format.metres(r.value, comma)
            Text("$value  ${r.source.name.lowercase()}", style = Mono, modifier = Modifier.weight(1f))
            if (!selecting) androidx.compose.material3.IconButton(onClick = { onDelete(setOf(r.id)) }) {
                Icon(dev.btcad.app.ui.Lucide.Trash, "Delete $value", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (inbox.size > 5 && !selecting) TextButton(onClick = { all = !all }) { Text(if (all) "Show the last 5" else "Show all ${inbox.size}") }
}

@Composable
private fun PhotoStrip(session: SessionState, dir: java.io.File, onOpen: (String) -> Unit) {
    Text("Photos (${session.photos.size})", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(session.photos, key = { _, p -> p.id }) { i, p ->
            var thumb by remember(p.shownFile) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
            LaunchedEffect(p.shownFile) {
                thumb = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    dev.btcad.app.photo.PhotoFiles.load(java.io.File(dir, p.shownFile), 240)?.asImageBitmap()
                }
            }
            Box(
                Modifier.size(72.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(onClickLabel = "Edit photo P${i + 1}") { onOpen(p.id) },
            ) {
                thumb?.let { Image(it, "Photo P${i + 1}" + (p.note?.let { n -> ": $n" } ?: ""), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Text(
                    "P${i + 1}", style = MaterialTheme.typography.labelMedium, color = Color.White,
                    modifier = Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

private fun matches(s: MeasurementSlot, f: SlotFilter) = when (f) {
    SlotFilter.ALL -> true
    SlotFilter.UNMEASURED -> s.status == SlotStatus.UNMEASURED
    SlotFilter.MEASURED -> s.status == SlotStatus.OK || s.status == SlotStatus.MEASURED || s.status == SlotStatus.WARN
    SlotFilter.CONFLICT -> s.status == SlotStatus.CONFLICT
}

/** What a surveyor calls it; internal ids only as a tie-breaker. */
internal fun displayName(s: MeasurementSlot): String = s.displayName()

@Composable
private fun LastResult(s: MeasurementSlot, name: String, comma: Boolean, onMeasureAgain: () -> Unit) {
    val color = LocalPalette.current.status(s.status)
    Text("Last result · $name", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    Row(verticalAlignment = Alignment.Bottom) {
        Text(s.effectiveValue?.let { readout(Format.metres(it, comma)) } ?: AnnotatedString(""), style = Mono.copy(fontSize = 40.sp, lineHeight = 44.sp), color = color)
        Spacer(Modifier.width(12.dp))
        s.delta?.let { Text("Δ " + Format.delta(it, comma) + " " + glyph(s.status), style = Mono.copy(fontSize = 16.sp), color = color, modifier = Modifier.padding(bottom = 8.dp)) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Tap the next dimension on the plan", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        TextButton(onClick = onMeasureAgain, modifier = Modifier.heightIn(min = 48.dp)) { Text("Measure again") }
    }
}

@Composable
private fun ActiveSlotHeader(active: MeasurementSlot?, session: SessionState, comma: Boolean, tolerance: Double, onMeasureArea: (List<String>) -> Unit, onStyleArea: (String) -> Unit) {
    val palette = LocalPalette.current
    if (active == null) {
        Text("Tap a line, or draw one in 2-Point", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 12.dp))
        return
    }
    if (active.kind == SlotKind.POLYGON) {
        AreaHeader(active, session, comma, tolerance, onMeasureArea, onStyleArea)
        return
    }
    val color = if (active.status == SlotStatus.UNMEASURED) palette.active else palette.status(active.status)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(session.nameOf(active), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (session.queue.isNotEmpty()) Text("Guided · ${session.queue.count { session.slot(it)?.effectiveValue == null }} left  ", style = MaterialTheme.typography.labelLarge, color = palette.active)
        active.delta?.let { Text("Δ " + Format.delta(it, comma) + " " + glyph(active.status), style = Mono.copy(fontSize = 16.sp), color = color) }
    }
    // live value: digits roll to the new reading (DESIGN §8 hero)
    val target = (active.effectiveValue ?: 0.0).toFloat()
    val shown by animateFloatAsState(target, tween(320), label = "reading")
    val last = session.readingsOf(active.id).lastOrNull()
    // nothing measured yet: dash and hint centred on each other, not hint hanging off the dash's baseline
    Row(verticalAlignment = if (active.effectiveValue == null) Alignment.CenterVertically else Alignment.Bottom) {
        Text(
            if (active.effectiveValue == null) AnnotatedString("—") else readout(Format.metres(shown.toDouble(), comma)),
            style = Mono.copy(fontSize = 46.sp, lineHeight = 50.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
            color = if (active.effectiveValue == null) MaterialTheme.colorScheme.onSurfaceVariant else color,
            modifier = Modifier.semantics { contentDescription = "Measured ${active.effectiveValue ?: "nothing yet"}" },
        )
        Spacer(Modifier.width(12.dp))
        Text(last?.source?.name?.lowercase() ?: "Shoot with the meter, or use the keypad", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = if (last == null) 0.dp else 8.dp))
    }
    val drawn = if (active.drawnValue.isNaN()) "–" else Format.metres(active.drawnValue, comma)
    val ann = active.annotatedValue?.let { " · written ${Format.metres(it, comma)}" } ?: ""
    // compass bearing of the line once the plan has a north (F-50)
    val bearing = session.northDeg?.takeIf { active.points.size >= 2 }?.let { n -> " · bearing %.1f°".format(java.util.Locale.ROOT, dev.btcad.measure.bearingOf(n, active.points[0], active.points[1])).let { if (comma) it.replace('.', ',') else it } } ?: ""
    Text(
        (if (active.origin == dev.btcad.measure.SlotOrigin.SKETCH) "sketched " else "drawn ") + "$drawn$ann$bearing" + (active.note?.let { " · $it" } ?: ""),
        style = Mono.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** An area: measured area once its sides and diagonals are in, and whether the corners are square (F-10, F-22). */
@Composable
private fun AreaHeader(area: MeasurementSlot, session: SessionState, comma: Boolean, tolerance: Double, onMeasureArea: (List<String>) -> Unit, onStyleArea: (String) -> Unit) {
    val palette = LocalPalette.current
    val check = remember(area, session) { AreaCheck.of(area, session) }
    val total = area.points.size + area.diagonalsNeeded
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(session.nameOf(area), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        // swatch + pencil: rename and colour the surface (F-47)
        androidx.compose.material3.IconButton(onClick = { onStyleArea(area.id) }) {
            Icon(dev.btcad.app.ui.Lucide.Palette, "Name and colour", tint = area.color?.let { Color(it) } ?: autoAreaColor(area.id))
        }
        Text("${total - check.missing} of $total measured", style = MaterialTheme.typography.labelLarge, color = palette.active)
    }
    val measured = check.measuredArea
    Text(
        Format.area(measured ?: area.drawnArea ?: 0.0, comma),
        // smaller than a length: the area header has one more line and must keep the big buttons in the peek
        style = Mono.copy(fontSize = 30.sp, lineHeight = 34.sp),
        color = if (measured == null) MaterialTheme.colorScheme.onSurfaceVariant else palette.status(SlotStatus.MEASURED),
    )
    val line = when {
        check.doesNotFit -> "These lengths cannot form the shape — re-measure the sides"
        measured != null -> "measured · drawn ${Format.area(area.drawnArea ?: 0.0, comma)}"
        else -> "drawn area · measure all sides and ${area.diagonalsNeeded} ${if (area.diagonalsNeeded == 1) "diagonal" else "diagonals"} for the real one"
    }
    Text(line, style = MaterialTheme.typography.bodySmall, color = if (check.doesNotFit) palette.status(SlotStatus.CONFLICT) else Color.Unspecified)
    check.outOfSquare?.let { d ->
        val mm = Math.round(d * 1000)
        val deg = String.format(if (comma) java.util.Locale.GERMANY else java.util.Locale.US, "%+.2f°", check.cornerAngleDelta ?: 0.0)
        val bad = kotlin.math.abs(d) > tolerance
        Text(
            if (mm == 0L) "Corner 2 is square (diagonal fits)" else "Out of square: ${if (mm > 0) "+" else ""}$mm mm on the diagonal · corner 2 $deg",
            style = MaterialTheme.typography.bodyMedium,
            color = if (bad) palette.status(SlotStatus.WARN) else palette.status(SlotStatus.OK),
        )
    }
    if (check.toMeasure.isNotEmpty()) {
        TextButton(onClick = { onMeasureArea(check.toMeasure) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Measure its ${check.toMeasure.size} missing lengths") }
    }
}

/** "10,578 m" with the unit at half size, like an instrument display: the digits are what you read. */
private fun readout(text: String) = buildAnnotatedString {
    val cut = text.lastIndexOf(' ').takeIf { it > 0 } ?: text.length
    append(text.substring(0, cut))
    withStyle(SpanStyle(fontSize = 22.sp, fontWeight = FontWeight.Medium)) { append(text.substring(cut)) }
}

private fun glyph(s: SlotStatus) = when (s) {
    SlotStatus.UNMEASURED -> "○"; SlotStatus.OK, SlotStatus.MEASURED -> "✓"; SlotStatus.WARN -> "!"; SlotStatus.CONFLICT -> "✕"
}

/**
 * Swipe a list row (F-12): left to right marks it on the plan, right to left deletes. The row always springs back;
 * the list itself shows the result (gone, or unmeasured), and Undo in the snackbar brings it back.
 */
@Composable
private fun SwipeRow(onMark: () -> Unit, onClear: () -> Unit, content: @Composable () -> Unit) {
    val state = androidx.compose.material3.rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        when (v) {
            androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd -> onMark()
            androidx.compose.material3.SwipeToDismissBoxValue.EndToStart -> onClear()
            else -> {}
        }
        false
    })
    androidx.compose.material3.SwipeToDismissBox(state, backgroundContent = {
        val toEnd = state.dismissDirection == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd
        val cs = MaterialTheme.colorScheme
        Row(
            Modifier.fillMaxSize().background(if (toEnd) cs.primaryContainer else cs.errorContainer).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (toEnd) Arrangement.Start else Arrangement.End,
        ) {
            if (toEnd) Icon(dev.btcad.app.ui.Lucide.Crosshair, "Mark on the plan", tint = cs.onPrimaryContainer)
            else Icon(dev.btcad.app.ui.Lucide.Trash, "Delete", tint = cs.onErrorContainer)
        }
    }) {
        // TalkBack and switch users get the swipes as actions
        Box(Modifier.background(MaterialTheme.colorScheme.surface).semantics {
            customActions = listOf(CustomAccessibilityAction("Mark on the plan") { onMark(); true }, CustomAccessibilityAction("Delete") { onClear(); true })
        }) { content() }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SlotRow(s: MeasurementSlot, name: String, active: Boolean, comma: Boolean, onHold: () -> Unit = {}, onClick: () -> Unit) {
    val palette = LocalPalette.current
    // a red row stays red when selected, so the problem never looks fixed
    val color = if (active && s.status != SlotStatus.CONFLICT) palette.active else palette.status(s.status)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .combinedClickable(onClickLabel = if (s.status == SlotStatus.CONFLICT) "show what disagrees" else "show on the plan", onLongClickLabel = "type a value", onLongClick = onHold, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(glyph(s.status), color = color, style = Mono.copy(fontSize = 20.sp), modifier = Modifier.width(32.dp))
        Column(Modifier.weight(1f)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            val drawn = if (s.drawnValue.isNaN()) "" else (if (s.origin == dev.btcad.measure.SlotOrigin.SKETCH) "sketched " else "drawn ") + Format.metres(s.drawnValue, comma)
            Text(if (s.kind == SlotKind.POLYGON) Format.area(s.drawnArea ?: 0.0, comma) else drawn, style = MaterialTheme.typography.bodySmall)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(s.effectiveValue?.let { Format.metres(it, comma) } ?: "", style = Mono)
            s.delta?.let { Text("Δ" + Format.delta(it, comma), style = Mono.copy(fontSize = 12.sp), color = color) }
        }
    }
}

@Composable
private fun BigButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, primary: Boolean = false, onClick: () -> Unit) {
    // icon above the label: fits three 56 dp+ glove targets in one row without wrapping the label
    val pad = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 6.dp)
    val content: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(icon, null); Text(label, maxLines = 1) }
    }
    // instrument keys: square-ish, filled; the signal colour only on Shoot
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    val colors = if (primary) androidx.compose.material3.ButtonDefaults.buttonColors()
    else androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface)
    Button(onClick, modifier.heightIn(min = 56.dp), shape = shape, colors = colors, contentPadding = pad) { content() }
}

/** Manual / tape entry (F-08, F-09). slotId "" = new geometry-less slot (wall thickness etc.). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun KeypadDialog(
    slot: MeasurementSlot?,
    onDismiss: () -> Unit,
    /** The name the sheet shows ("Area 1 diagonal 1–4"); the stored label can be an old id like "S67 …". */
    title: String? = null,
    onSubmit: (input: String, unit: LengthUnit, kind: SlotKind, label: String?, source: ReadingSource) -> Boolean,
) {
    var input by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf(LengthUnit.M) }
    var kind by remember { mutableStateOf(slot?.kind ?: SlotKind.WALL_THICKNESS) }
    var label by remember { mutableStateOf("") }
    var source by remember { mutableStateOf(ReadingSource.MANUAL) }
    var error by remember { mutableStateOf(false) }
    // F-62: the ZB-08 shows its tilt but never sends it, so it is typed off the meter's screen
    var tilt by remember { mutableStateOf("") }
    var height by remember { mutableStateOf(slot?.kind == SlotKind.HEIGHT) }
    val tiltDeg = tilt.trim().replace(',', '.').replace("°", "").toDoubleOrNull()
    fun submit(): Boolean {
        if (tilt.isBlank()) return onSubmit(input, unit, kind, label.ifBlank { null }, source)
        val part = tiltDeg?.let { t -> dev.btcad.measure.ManualInput.parseMetres(input, unit)?.let { dev.btcad.measure.ManualInput.tilted(it, t, height) } } ?: return false
        return onSubmit(part.toString(), LengthUnit.M, kind, label.ifBlank { null }, source)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title ?: slot?.label ?: if (slot != null) "Enter value" else "New manual measurement") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it; error = false },
                    label = { Text("Value, e.g. 0,24+0,015") }, isError = error, singleLine = true,
                    textStyle = Mono.copy(fontSize = 24.sp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), // digits first, still has + for sums like 0,24+0,015
                    supportingText = { if (error) Text("Not a valid length") },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(LengthUnit.M, LengthUnit.CM, LengthUnit.MM).forEach { u ->
                        FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u.symbol) })
                    }
                }
                OutlinedTextField(
                    value = tilt, onValueChange = { tilt = it; error = false }, label = { Text("Tilt on the meter (optional)") }, suffix = { Text("°") },
                    singleLine = true, isError = tilt.isNotBlank() && tiltDeg == null,
                    supportingText = { Text("For a shot that was not level: the angle at the top of the meter's screen") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
                if (tilt.isNotBlank()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !height, onClick = { height = false }, label = { Text("Save the distance across") })
                    FilterChip(selected = height, onClick = { height = true }, label = { Text("Save the height") })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = source == ReadingSource.MANUAL, onClick = { source = ReadingSource.MANUAL }, label = { Text("manual") })
                    FilterChip(selected = source == ReadingSource.TAPE, onClick = { source = ReadingSource.TAPE }, leadingIcon = { Icon(Icons.Default.Straighten, null) }, label = { Text("tape") })
                }
                if (slot == null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(SlotKind.WALL_THICKNESS, SlotKind.OPENING, SlotKind.HEIGHT, SlotKind.OTHER).forEach { k ->
                            FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k.name.lowercase().replace('_', ' ')) })
                        }
                    }
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label (e.g. Außenwand Nord)") }, singleLine = true)
                }
            }
        },
        confirmButton = { TextButton(onClick = { error = !submit() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Under a red row: what disagrees, and the one deliberate button that makes the drawing follow the tape (F-55). */
@Composable
private fun IssuePanel(s: MeasurementSlot, session: SessionState, comma: Boolean, tolerance: Double, onApply: () -> Unit) {
    val v = s.effectiveValue
    // same rule as the session: readings further apart than the tolerance, and no choice made yet
    val readingsDisagree = s.conflictChoice == null && session.readingsOf(s.id).let { rs -> rs.size > 1 && rs.maxOf { it.value } - rs.minOf { it.value } > tolerance }
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.errorContainer, shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(start = 32.dp, bottom = 8.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val partOfArea = session.slots.any { a -> a.kind == SlotKind.POLYGON && s.label?.startsWith(a.id + " ") == true }
            when {
                v == null || s.delta == null || readingsDisagree -> Text("The readings disagree with each other. Pick which one counts with the buttons under Shoot first.", color = MaterialTheme.colorScheme.onErrorContainer)
                s.origin == dev.btcad.measure.SlotOrigin.DXF_DIMENSION -> Text(
                    "Measured ${Format.metres(v, comma)}, the DXF says ${Format.metres(s.drawnValue, comma)}. The DXF stays as it is; the measurement goes into the report and the export.",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                else -> {
                    Text(
                        "Measured ${Format.metres(v, comma)}, drawn ${Format.metres(s.drawnValue, comma)} (Δ ${Format.delta(s.delta!!, comma)}). " +
                            if (partOfArea) "Using the measurement redraws the whole area: corners move, other measured lengths are kept." else "Using the measurement moves the line's end; lines attached to it move too.",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    androidx.compose.material3.Button(onClick = onApply, modifier = Modifier.heightIn(min = 48.dp)) { Text("Use ${Format.metres(v, comma)} and redraw") }
                }
            }
        }
    }
}
