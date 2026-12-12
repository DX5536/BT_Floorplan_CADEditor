package dev.btcad.app.plan

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import dev.btcad.measure.GeoPoint

/** Optional site position from the phone's GPS (F-52); only fetched when the user taps the button. */
@Composable
fun SiteLocationDialog(site: GeoPoint?, onSet: (GeoPoint?) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun fetch() {
        busy = true; error = null
        currentLocation(context) { p ->
            busy = false
            if (p == null) error = "No position yet. Turn on location, step outside, then try again." else onSet(p)
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.any { it }) fetch() else error = "Location permission was not given, so the position stays empty."
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Site location") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (site == null) {
                    Text("Stand on the site and use the phone's position. It is saved with this plan and goes into the PDF report and the AI prompt, so you or an AI agent can look the place up. Nothing is sent anywhere.")
                } else {
                    Text(site.text, style = MaterialTheme.typography.titleLarge)
                    site.accuracyM?.let { Text("Accuracy about ±${Math.round(it)} m", style = MaterialTheme.typography.bodyMedium) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("Site location", site.text))
                        }) { Text("Copy") }
                        OutlinedButton(onClick = {
                            val uri = Uri.parse("geo:${site.lat},${site.lon}?q=${site.lat},${site.lon}(Site)")
                            try { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (_: android.content.ActivityNotFoundException) { error = "No map app found." }
                        }) { Text("Open in maps") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(if (busy) 0.8f else 1f), onClick = {
                        val granted = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                            .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
                        if (granted) fetch() else ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    }) { Text(if (busy) "Finding your position…" else if (site == null) "Use the phone's location" else "Update from the phone") }
                    if (busy) CircularProgressIndicator(Modifier.size(24.dp))
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (site != null) TextButton(onClick = { onSet(null) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text("Remove the location from this plan")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

// shortcut: one fresh fix from GPS (or the network when GPS is off), no averaging; upgrade to averaged fixes if ±5 m is not enough
@SuppressLint("MissingPermission")
private fun currentLocation(context: Context, onResult: (GeoPoint?) -> Unit) {
    val lm = context.getSystemService(LocationManager::class.java)
    val provider = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).firstOrNull { lm.isProviderEnabled(it) }
        ?: return onResult(null)
    LocationManagerCompat.getCurrentLocation(lm, provider, null as androidx.core.os.CancellationSignal?, ContextCompat.getMainExecutor(context)) { loc ->
        onResult(loc?.let { GeoPoint(it.latitude, it.longitude, if (it.hasAccuracy()) it.accuracy.toDouble() else null) })
    }
}
