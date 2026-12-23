package dev.btcad.app.plan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Wheel colours in hue order, for the wheel and the "Custom" swatch. */
internal val Rainbow = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)

/** Reads "#4CAF50", "4caf50", "#4CF" or "76, 175, 80" (RGB 0–255) into an opaque ARGB colour; null if neither. */
fun parseColor(text: String): Long? {
    val t = text.trim()
    val rgb = t.split(',', ' ', ';').filter { it.isNotBlank() }
    if (rgb.size == 3) {
        val v = rgb.map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return null }
        return 0xFF000000 or (v[0].toLong() shl 16) or (v[1].toLong() shl 8) or v[2].toLong()
    }
    val hex = t.removePrefix("#")
    val full = when (hex.length) {
        3 -> hex.map { "$it$it" }.joinToString("")
        6 -> hex
        else -> return null
    }
    return full.toLongOrNull(16)?.let { 0xFF000000 or it }
}

fun hexOf(c: Long): String = "#%06X".format(c and 0xFFFFFF)

/** F-47: any colour, by dragging the wheel, the brightness slider, or typing hex or R, G, B. */
@Composable
fun CustomColorDialog(start: Long, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(start.toInt(), it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2].coerceAtLeast(0.2f)) }
    fun current(): Long = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)).toLong() and 0xFFFFFFFF
    var text by remember { mutableStateOf(hexOf(start)) }
    val typed = parseColor(text)
    fun fromWheel() { text = hexOf(current()) }
    fun pickAt(p: Offset, r: Float) { // angle is hue, distance from the centre is saturation
        hue = ((Math.toDegrees(atan2(p.y - r, p.x - r).toDouble()) + 360) % 360).toFloat()
        sat = (hypot(p.x - r, p.y - r) / r).coerceIn(0f, 1f)
        fromWheel()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom colour") },
        text = {
            // scrolls so the keyboard never hides the buttons on a small phone
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(
                    Modifier.size(200.dp)
                        .pointerInput(Unit) { detectTapGestures { pickAt(it, size.width / 2f) } }
                        .pointerInput(Unit) { detectDragGestures { change, _ -> pickAt(change.position, size.width / 2f) } },
                ) {
                    val r = size.minDimension / 2f
                    drawCircle(Brush.sweepGradient(Rainbow, center), r)
                    drawCircle(Brush.radialGradient(listOf(Color.White, Color.Transparent), center, r), r)
                    drawCircle(Color.Black.copy(alpha = 1f - value), r) // brightness
                    val a = Math.toRadians(hue.toDouble())
                    val knob = Offset(center.x + (cos(a) * sat * r).toFloat(), center.y + (sin(a) * sat * r).toFloat())
                    drawCircle(Color(current()), 14.dp.toPx(), knob)
                    drawCircle(Color.White, 14.dp.toPx(), knob, style = Stroke(3.dp.toPx()))
                }
                Text("Brightness", style = MaterialTheme.typography.labelLarge, modifier = Modifier.fillMaxWidth())
                Slider(value, { value = it; fromWheel() }, valueRange = 0.05f..1f)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = CircleShape, color = Color(typed ?: current()), modifier = Modifier.size(48.dp)) {}
                    OutlinedTextField(
                        text, { t ->
                            text = t
                            parseColor(t)?.let { c -> // typing moves the wheel too
                                val f = FloatArray(3); android.graphics.Color.colorToHSV(c.toInt(), f)
                                hue = f[0]; sat = f[1]; value = f[2]
                            }
                        },
                        label = { Text("Hex or R, G, B") },
                        isError = typed == null,
                        supportingText = { if (typed == null) Text("Type #4CAF50 or 76, 175, 80") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(typed ?: current()); onDismiss() }, enabled = typed != null) { Text("Use colour") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Swatch that opens the picker: the custom colour once one is chosen, else a rainbow ring. */
@Composable
internal fun CustomSwatch(custom: Long?, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = CircleShape, color = Color.Transparent,
        border = if (custom != null) androidx.compose.foundation.BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface) else null,
        modifier = Modifier.size(48.dp).semantics { contentDescription = if (custom != null) "Custom colour ${hexOf(custom)}, selected" else "Custom colour" },
    ) {
        Canvas(Modifier.size(48.dp)) {
            if (custom != null) drawCircle(Color(custom)) else {
                drawCircle(Brush.sweepGradient(Rainbow, center))
                drawCircle(Color.White, size.minDimension / 4f)
            }
        }
    }
}
