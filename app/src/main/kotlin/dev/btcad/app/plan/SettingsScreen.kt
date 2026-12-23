package dev.btcad.app.plan

import androidx.compose.foundation.layout.Arrangement
import dev.btcad.app.ui.palette
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.btcad.measure.Tolerance

/** View and measuring settings, moved out of the overflow menu so that one stays about this plan. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: PlanViewModel, onBack: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var customTol by remember { mutableStateOf(false) }
    if (customTol) CustomToleranceDialog(ui.tolerance, ui.decimalComma, onSet = { vm.setTolerance(it); customTol = false }) { customTol = false }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Settings") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { p ->
        Column(Modifier.padding(p).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Section("Drawing")
            Text("Grid", style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                GridStyle.entries.forEachIndexed { i, g ->
                    SegmentedButton(
                        selected = ui.effectiveGrid == g, onClick = { vm.setGrid(g) },
                        shape = SegmentedButtonDefaults.itemShape(i, GridStyle.entries.size),
                    ) { Text(g.name.lowercase().replaceFirstChar { it.uppercase() }) }
                }
            }
            SwitchRow("Snap to grid", "Points you draw jump to the nearest grid point", ui.snapToGrid) { vm.toggleSnapToGrid() }
            for ((name, value) in listOf("Text size" to ui.textScale, "Line thickness" to ui.lineScale)) {
                Text("$name: ${Math.round(value * 100)} %", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                Slider(
                    value = value, valueRange = 0.5f..2f, steps = 5, // 50 % … 200 % in 25 % steps
                    // the default inactive track is secondaryContainer, which is ink here: it made the empty part look full
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                        inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    onValueChange = { v -> if (name == "Text size") vm.setDrawingScale(v, ui.lineScale) else vm.setDrawingScale(ui.textScale, v) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Plan view only, not the DXF or export.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.setDrawingScale(1f, 1f) }, enabled = ui.textScale != 1f || ui.lineScale != 1f) { Text("Reset") }
            }

            // how much bigger a line is drawn when shown from the measuring list (F-12), with a preview in the plan's own colours
            Text("Highlight size: ${Math.round(ui.highlightScale * 100)} %", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            Text("A line you tap or swipe in the measuring list is drawn this much bigger on the plan.", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = ui.highlightScale, valueRange = 1.25f..3f, steps = 6, // 125 % … 300 % in 25 % steps
                colors = androidx.compose.material3.SliderDefaults.colors(
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                    inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                onValueChange = vm::setHighlightScale,
            )
            HighlightPreview(ui.theme.palette(), ui.highlightScale * ui.lineScale, ui.lineScale)

            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            Section("Measuring")
            Text("Tolerance for this plan", style = MaterialTheme.typography.titleSmall)
            Text("Readings further off the drawing than this turn amber; more than 3 times this, red.", style = MaterialTheme.typography.bodySmall)
            Tolerance.PRESETS.forEach { t ->
                RadioRow("${t.name.replaceFirstChar { it.uppercase() }} ±${mm(t.metres, ui.decimalComma)} mm", ui.tolerance == t) { vm.setTolerance(t) }
            }
            val custom = ui.tolerance !in Tolerance.PRESETS
            RadioRow(if (custom) "Custom ±${mm(ui.tolerance.metres, ui.decimalComma)} mm…" else "Custom…", custom) { customTol = true }
            SwitchRow("Decimal comma", if (ui.decimalComma) "Lengths show as 1,575 m" else "Lengths show as 1.575 m", ui.decimalComma) { vm.toggleDecimalComma() }
        }
    }
}

@Composable
private fun Section(title: String) =
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 8.dp))

@Composable
private fun SwitchRow(title: String, sub: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, role = Role.Switch, onValueChange = { onToggle() }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun RadioRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Two lines in the plan's colours: as drawn normally, and as drawn when shown from the list. */
@Composable
private fun HighlightPreview(palette: dev.btcad.app.ui.CanvasPalette, big: Float, normal: Float) {
    androidx.compose.foundation.Canvas(
        Modifier.fillMaxWidth().height(72.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(palette.background)
            .semantics { contentDescription = "Preview: a normal line above, a highlighted line below" },
    ) {
        val dp = density
        fun line(y: Float, color: androidx.compose.ui.graphics.Color, k: Float, glow: Boolean) {
            val a = androidx.compose.ui.geometry.Offset(24 * dp, y); val b = androidx.compose.ui.geometry.Offset(size.width - 24 * dp, y)
            if (glow) drawLine(color.copy(alpha = 0.25f), a, b, 10 * dp * palette.strokeScale * k, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(color, a, b, (if (glow) 3.5f else 2.5f) * dp * palette.strokeScale * k, androidx.compose.ui.graphics.StrokeCap.Round)
            listOf(a, b).forEach { drawCircle(color, 3.5f * dp * palette.strokeScale * k, it) }
        }
        line(size.height * 0.3f, palette.ok, normal, glow = false)
        line(size.height * 0.7f, palette.active, big, glow = true)
    }
}
