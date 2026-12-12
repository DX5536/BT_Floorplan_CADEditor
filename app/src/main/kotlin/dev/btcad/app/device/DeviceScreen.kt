package dev.btcad.app.device

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.btcad.app.container
import dev.btcad.measure.device.AaFrame
import dev.btcad.measure.device.ConnectionState
import dev.btcad.measure.device.Hex
import kotlinx.coroutines.launch

/** Scan / connect / demo toggle, and the "Learn device" raw view (BLE_PROTOCOL.md §5). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceScreen(onBack: () -> Unit) {
    val c = LocalContext.current.container
    val ble = c.ble
    val state by c.deviceState.collectAsStateWithLifecycle()
    val demo by c.demoMode.collectAsStateWithLifecycle()
    val results by ble.scanResults.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val raw = remember { mutableStateListOf<String>() }
    LaunchedEffect(Unit) {
        ble.rawFrames.collect { b ->
            raw.add(0, Hex.of(b) + "   |" + String(b, Charsets.ISO_8859_1).map { if (it.code in 32..126) it else '.' }.joinToString("") + "|")
            if (raw.size > 200) raw.removeAt(raw.lastIndex)
        }
    }

    val perms = if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) ble.startScan()
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Laser meter") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                when (val s = state) {
                    is ConnectionState.Ready -> "Connected: ${s.name} · profile ${s.profile}" + (s.batteryPercent?.let { " · $it%" } ?: "")
                    is ConnectionState.Connecting -> "Connecting to ${s.address}…"
                    ConnectionState.Scanning -> "Scanning…"
                    is ConnectionState.Error -> "Error: ${s.message}"
                    ConnectionState.Disconnected -> "Not connected"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Demo meter (no hardware)", Modifier.weight(1f))
                Switch(checked = demo, onCheckedChange = { c.setDemo(it) })
            }
            if (!demo) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { request.launch(perms) }, modifier = Modifier.heightIn(min = 56.dp)) { Text("Scan") }
                    OutlinedButton(onClick = { scope.launch { ble.disconnect() } }, modifier = Modifier.heightIn(min = 56.dp)) { Text("Disconnect") }
                }
                if (!ble.isBluetoothOn) Text("Bluetooth is off", color = MaterialTheme.colorScheme.error)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                    items(results, key = { it.address }) { d ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { scope.launch { ble.connect(d.address) } }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(d.name ?: "(no name)", style = MaterialTheme.typography.bodyLarge)
                                Text(d.address + (d.knownProfile?.let { " · ${it.name}" } ?: ""), style = MaterialTheme.typography.bodySmall)
                            }
                            Text("${d.rssi} dBm", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                HorizontalDivider()
                Text("Learn device: raw notifications", style = MaterialTheme.typography.titleSmall)
                Text("Press measure on the meter and note what the display shows next to each frame. Copy these into BLE_PROTOCOL.md §4.", style = MaterialTheme.typography.bodySmall)
                // wraps instead of squeezing the last button into a vertical strip on narrow phones
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // AA-framed commands found in ZHouse; meaning unconfirmed (BLE_PROTOCOL.md §2.2)
                    OutlinedButton(onClick = { scope.launch { ble.send(AaFrame.sumChecked(byteArrayOf(0x00, 0x01, 0xCA.toByte(), 0x00, 0x01, 0x00, 0x00))) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Send AA…CC") }
                    OutlinedButton(onClick = { scope.launch { ble.send(AaFrame.sumChecked(byteArrayOf(0x00, 0x01, 0xCA.toByte(), 0x00, 0x01, 0x00, 0x01))) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Send AA…CD") }
                    OutlinedButton(onClick = { scope.launch { ble.send("g".toByteArray()) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Send g") }
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                    items(raw) { line -> Text(line, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                }
            } else {
                Text("The demo meter answers “Shoot” with the selected slot's drawn length ± 6 mm.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.weight(1f))
            }
        }
    }
}
