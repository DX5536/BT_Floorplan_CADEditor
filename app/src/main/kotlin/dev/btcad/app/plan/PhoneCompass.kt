package dev.btcad.app.plan

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.btcad.measure.blendBearing

/**
 * The phone as a compass (F-51), for when there is no real one. Lie the phone flat on the wall's edge,
 * top edge pointing from end 1 to end 2: the reading is the bearing of its top edge (magnetic north).
 * shortcut: no tilt compensation beyond what the rotation sensor does, and no declination; good to a few degrees.
 */
@Composable
fun PhoneCompass(hint: String, onUse: (Double) -> Unit) {
    val ctx = LocalContext.current
    val sm = remember { ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    val rotation = remember { sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) }
    var bearing by remember { mutableStateOf<Double?>(null) }
    var accuracy by remember { mutableIntStateOf(SensorManager.SENSOR_STATUS_ACCURACY_HIGH) }
    if (rotation == null) {
        Text("This phone has no compass sensor.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    DisposableEffect(Unit) {
        val m = FloatArray(9); val o = FloatArray(3)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (e.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
                SensorManager.getRotationMatrixFromVector(m, e.values)
                SensorManager.getOrientation(m, o)
                val raw = (Math.toDegrees(o[0].toDouble()) + 360.0) % 360.0
                bearing = bearing?.let { blendBearing(it, raw, 0.15) } ?: raw
            }
            override fun onAccuracyChanged(s: Sensor, a: Int) { if (s.type == Sensor.TYPE_MAGNETIC_FIELD) accuracy = a }
        }
        sm.registerListener(listener, rotation, SensorManager.SENSOR_DELAY_UI)
        // the magnetometer only to hear how well it is calibrated
        sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        onDispose { sm.unregisterListener(listener) }
    }
    val shown = bearing?.let { "%.0f°".format(java.util.Locale.ROOT, it) } ?: "…"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(hint, style = MaterialTheme.typography.bodyMedium)
        Text("Phone compass: $shown", style = MaterialTheme.typography.titleLarge)
        if (accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW) {
            Text(
                "The compass needs calibrating: wave the phone in a figure 8, away from metal and cars.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
        }
        OutlinedButton(onClick = { bearing?.let(onUse) }, enabled = bearing != null, modifier = Modifier.fillMaxWidth()) {
            Text("Use $shown")
        }
    }
}
