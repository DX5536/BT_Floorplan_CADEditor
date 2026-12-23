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
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.setValue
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
import dev.btcad.measure.device.MeterEdge
import dev.btcad.measure.device.ZbKey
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
    val remoteKeys by ble.remoteKeys.collectAsStateWithLifecycle()
    val keepAwake by ble.keepAwake.collectAsStateWithLifecycle()
    val edge by ble.edge.collectAsStateWithLifecycle()
    val checkingEdge by ble.checkingEdge.collectAsStateWithLifecycle()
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
        var devTools by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
        val connected = state is ConnectionState.Ready || state is ConnectionState.Connecting
        Column(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // status first: what is connected and what to do next
            val (headline, hint) = when (val s = state) {
                is ConnectionState.Ready -> "Connected to ${s.name}" to ("Profile ${s.profile}" + (s.batteryPercent?.let { " · battery $it%" } ?: "") + ". Press measure on the meter or Shoot in the app.")
                is ConnectionState.Connecting -> "Connecting…" to "Keep the meter on and close to the phone."
                ConnectionState.Scanning -> "Looking for meters…" to "Turn the meter on. Meters nearby appear below; tap one to connect."
                is ConnectionState.Error -> "Could not connect" to "${s.message}. Turn the meter off and on, then scan again."
                ConnectionState.Disconnected -> (if (demo) "Demo meter on" else "No meter connected") to
                    (if (demo) "Shoot gives the selected line's drawn length ± 6 mm, so you can try the app without hardware." else "Turn the meter on, then tap Scan.")
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Icon(if (state is ConnectionState.Ready) dev.btcad.app.ui.Lucide.BluetoothConnected else dev.btcad.app.ui.Lucide.Bluetooth, null, Modifier.size(28.dp),
                    tint = if (state is ConnectionState.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(12.dp))
                Column {
                    Text(headline, style = MaterialTheme.typography.titleLarge)
                    Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!demo) {
                if (!ble.isBluetoothOn) Text("Bluetooth is off. Turn it on in the quick settings, then scan.", color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { request.launch(perms) }, enabled = state != ConnectionState.Scanning,
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    ) { Text(if (state == ConnectionState.Scanning) "Scanning…" else if (connected) "Scan for another meter" else "Scan") }
                    if (connected) OutlinedButton(onClick = { scope.launch { ble.disconnect() } }, modifier = Modifier.heightIn(min = 56.dp)) { Text("Disconnect") }
                }
                // the screen does not scroll: open developer tools take the list's room, or their buttons end up off screen
                val showNearby = !(connected && (devTools || remoteKeys))
                if (showNearby && results.isNotEmpty()) Text("Meters nearby", style = MaterialTheme.typography.titleSmall)
                if (showNearby) LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    items(results, key = { it.address }) { d ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { scope.launch { ble.connect(d.address) } }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(d.name ?: "Unnamed device", style = MaterialTheme.typography.bodyLarge)
                                Text(d.knownProfile?.let { "Known meter · ${it.name}" } ?: d.address, style = MaterialTheme.typography.bodySmall)
                            }
                            Text("Signal ${d.rssi} dBm", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            if (!demo && remoteKeys && state is ConnectionState.Ready) MeterControls(
                edge = edge, checkingEdge = checkingEdge, onCheckEdge = ble::checkEdge,
                keepAwake = keepAwake, onKeepAwake = ble::setKeepAwake,
                press = { key, long -> scope.launch { ble.pressKey(key, long) } },
            )
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { c.setDemo(!demo) }) {
                Column(Modifier.weight(1f)) {
                    Text("Demo meter", style = MaterialTheme.typography.bodyLarge)
                    Text("Try the app without a laser meter", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = demo, onCheckedChange = { c.setDemo(it) })
            }
            if (!demo) {
                // protocol work for unknown meters: folded away so it does not look like a step everyone must do
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { devTools = !devTools }) {
                    Text("Developer tools: raw Bluetooth frames", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Icon(if (devTools) dev.btcad.app.ui.Lucide.ChevronUp else androidx.compose.material.icons.Icons.Default.KeyboardArrowDown, if (devTools) "Hide" else "Show")
                }
                if (devTools) {
                    Text("For a meter the app does not know yet. Press measure on the meter and note what its display shows next to each frame.", style = MaterialTheme.typography.bodySmall)
                    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // AA-framed commands found in ZHouse; meaning unconfirmed (BLE_PROTOCOL.md §2.2)
                        OutlinedButton(onClick = { scope.launch { ble.send(AaFrame.sumChecked(byteArrayOf(0x00, 0x01, 0xCA.toByte(), 0x00, 0x01, 0x00, 0x00))) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Send AA…CC") }
                        OutlinedButton(onClick = { scope.launch { ble.send(AaFrame.sumChecked(byteArrayOf(0x00, 0x01, 0xCA.toByte(), 0x00, 0x01, 0x00, 0x01))) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Send AA…CD") }
                        OutlinedButton(onClick = { scope.launch { ble.send("g".toByteArray()) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Send g") }
                    }
                    if (raw.isEmpty()) Text("No frames yet.", style = MaterialTheme.typography.bodySmall)
                    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        items(raw) { line -> Text(line, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
}

/**
 * The ZB-08's keys, pressed from the phone (F-07): useful when the meter sits 30 m away on a tripod.
 * The meter reports none of these settings back, so the app cannot show their current state.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MeterControls(
    edge: MeterEdge?, checkingEdge: Boolean, onCheckEdge: () -> Unit,
    keepAwake: Boolean, onKeepAwake: (Boolean) -> Unit, press: (key: Int, long: Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
        Text("Meter controls", style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        checkingEdge -> "Checking the edge… hold the meter still"
                        edge == MeterEdge.REAR -> "Measures from the rear edge"
                        edge == MeterEdge.FRONT -> "Measures from the front edge"
                        else -> "Edge unknown"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    if (edge == null && !checkingEdge) "Point the meter at a wall, hold it still, then tap Check edge."
                    else "Pressed the edge key on the meter itself? Tap Check edge again: the meter does not tell the app.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onCheckEdge, enabled = !checkingEdge, modifier = Modifier.heightIn(min = 56.dp)) { Text("Check edge") }
        }
        Text("Keep the meter's beep on (bP.on in its start-up menu) so you hear every reading.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val m = Modifier.heightIn(min = 56.dp)
            OutlinedButton(onClick = { press(ZbKey.REFERENCE, false) }, modifier = m) { Text("Switch edge") }
            OutlinedButton(onClick = { press(ZbKey.PLUS_MINUS, true) }, modifier = m) { Text("Next unit") }
            OutlinedButton(onClick = { press(ZbKey.FUNCTION, false) }, modifier = m) { Text("Next mode") }
            OutlinedButton(onClick = { press(ZbKey.CLEAR, false) }, modifier = m) { Text("Clear") }
            OutlinedButton(onClick = { press(ZbKey.CLEAR, true) }, modifier = m) { Text("Switch off") }
        }
        Text("The unit only changes the meter's display: the app always receives millimetres.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onKeepAwake(!keepAwake) }) {
            Column(Modifier.weight(1f)) {
                Text("Keep meter awake", style = MaterialTheme.typography.bodyLarge)
                Text("Presses a spare key every 30 s. The meter beeps each time.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = keepAwake, onCheckedChange = onKeepAwake)
        }
    }
}
