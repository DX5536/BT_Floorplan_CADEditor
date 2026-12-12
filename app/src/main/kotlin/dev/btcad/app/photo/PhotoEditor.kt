package dev.btcad.app.photo

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.btcad.measure.Photo
import kotlin.math.min

enum class MarkTool(val label: String) { PEN("Pen"), RULER("Ruler"), TEXT("Text") }

/**
 * Full-screen photo markup (F-33): draw, add a length or a word, write a note, link the photo to a measurement.
 * Marks are drawn in image pixels; Save hands back a flattened copy, the original file is never changed.
 */
@Composable
fun PhotoEditor(
    photo: Photo,
    number: Int,
    /** What the photo shows now: the marked-up copy if there is one. */
    base: Bitmap,
    loadOriginal: () -> Bitmap?,
    linkedName: String?,
    /** The selected measurement, offered as a link target. */
    selected: Pair<String, String>?,
    onSave: (note: String, slotId: String?, marked: Bitmap?, backToOriginal: Boolean) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    var image by remember { mutableStateOf(base) }
    var backToOriginal by remember { mutableStateOf(false) }
    val marks = remember { mutableStateListOf<Mark>() }
    var tool by remember { mutableStateOf(MarkTool.PEN) }
    var note by remember { mutableStateOf(photo.note.orEmpty()) }
    var slotId by remember { mutableStateOf(photo.slotId) }
    var slotName by remember { mutableStateOf(linkedName) }
    var asking by remember { mutableStateOf<Mark?>(null) } // a ruler or label waiting for its text
    var draft by remember { mutableStateOf<Mark?>(null) } // the stroke or line under the finger

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close without saving") }
                    Text("Photo P$number", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Delete photo") }
                    Button(
                        onClick = { onSave(note, slotId, if (marks.isEmpty()) null else MarkPainter.flatten(image, marks), backToOriginal) },
                        modifier = Modifier.padding(end = 8.dp),
                    ) { Text("Save") }
                }

                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
                    val density = LocalDensity.current
                    val boxW = with(density) { maxWidth.toPx() }
                    val boxH = with(density) { maxHeight.toPx() }
                    val scale = min(boxW / image.width, boxH / image.height)
                    val ox = (boxW - image.width * scale) / 2
                    val oy = (boxH - image.height * scale) / 2
                    fun toImage(x: Float, y: Float) = ((x - ox) / scale).coerceIn(0f, image.width.toFloat()) to ((y - oy) / scale).coerceIn(0f, image.height.toFloat())
                    val gestures = Modifier.pointerInput(tool, image) {
                        if (tool == MarkTool.TEXT) {
                            detectTapGestures { o -> val (x, y) = toImage(o.x, o.y); asking = Mark.Label(x, y, "") }
                        } else {
                            detectDragGestures(
                                onDragStart = { o ->
                                    val (x, y) = toImage(o.x, o.y)
                                    draft = if (tool == MarkTool.PEN) Mark.Pen(listOf(x to y)) else Mark.Ruler(x, y, x, y, "")
                                },
                                onDrag = { change, _ ->
                                    val (x, y) = toImage(change.position.x, change.position.y)
                                    draft = when (val d = draft) {
                                        is Mark.Pen -> d.copy(points = d.points + (x to y))
                                        is Mark.Ruler -> d.copy(bx = x, by = y)
                                        else -> d
                                    }
                                },
                                onDragEnd = {
                                    when (val d = draft) {
                                        is Mark.Pen -> marks += d
                                        is Mark.Ruler -> asking = d
                                        else -> Unit
                                    }
                                    draft = null
                                },
                                onDragCancel = { draft = null },
                            )
                        }
                    }
                    Image(
                        image.asImageBitmap(), contentDescription = "Photo P$number", contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().testTag("photo-canvas").then(gestures).drawWithContent {
                            drawContent()
                            drawIntoCanvas { c ->
                                val n = c.nativeCanvas
                                n.save()
                                n.translate(ox, oy)
                                n.scale(scale, scale)
                                MarkPainter.draw(n, marks + listOfNotNull(draft), image.width, image.height)
                                n.restore()
                            }
                        },
                    )
                }

                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MarkTool.entries.forEach { t ->
                            FilterChip(selected = tool == t, onClick = { tool = t }, label = { Text(t.label) }, modifier = Modifier.heightIn(min = 48.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        IconButton(onClick = { marks.removeLastOrNull() }, enabled = marks.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo last mark") }
                        TextButton(
                            onClick = { loadOriginal()?.let { image = it; marks.clear(); backToOriginal = true } },
                            enabled = photo.marked && !backToOriginal || marks.isNotEmpty(),
                        ) { Text("Start over") }
                    }
                    Text(
                        when (tool) {
                            MarkTool.PEN -> "Draw with your finger."
                            MarkTool.RULER -> "Drag along an edge, then type its length."
                            MarkTool.TEXT -> "Tap where the text goes."
                        },
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp),
                    )
                    OutlinedTextField(
                        value = note, onValueChange = { note = it.take(500) },
                        label = { Text("Note") }, placeholder = { Text("What is special here?") },
                        maxLines = 3, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(slotName?.let { "Linked to $it" } ?: "Not linked to a measurement", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        when {
                            slotId != null -> TextButton(onClick = { slotId = null; slotName = null }) { Text("Unlink") }
                            selected != null -> TextButton(onClick = { slotId = selected.first; slotName = selected.second }) { Text("Link to selected") }
                        }
                    }
                }
            }
        }
    }

    asking?.let { pending ->
        var text by remember(pending) { mutableStateOf("") }
        val ruler = pending is Mark.Ruler
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(if (ruler) "Length" else "Text") },
            text = {
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(40) }, singleLine = true,
                    placeholder = { Text(if (ruler) "e.g. 1,20" else "e.g. pipe behind wall") },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val t = text.trim()
                    // a bare number on a ruler is a length in metres
                    val label = if (ruler && t.replace(',', '.').toDoubleOrNull() != null) "$t m" else t
                    when (pending) {
                        is Mark.Ruler -> marks += pending.copy(label = label)
                        is Mark.Label -> if (label.isNotEmpty()) marks += pending.copy(text = label)
                        else -> Unit
                    }
                    asking = null
                }) { Text(if (ruler) "Add length" else "Add text") }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } },
        )
    }
}
