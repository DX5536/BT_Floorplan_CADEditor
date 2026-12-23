package dev.btcad.app.device

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.btcad.app.container
import dev.btcad.app.ui.Lucide
import dev.btcad.measure.device.AaFrame
import dev.btcad.measure.device.ConnectionState
import dev.btcad.measure.device.Hex
import dev.btcad.measure.device.MeterEdge
import dev.btcad.measure.device.ZbKey
import kotlinx.coroutines.launch

/** Scan / connect / remote keys / demo toggle, and the raw-frame view for unknown meters (BLE_PROTOCOL.md §5). */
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
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        permissionDenied = !granted.values.all { it }
        if (!permissionDenied) ble.startScan()
    }
    val scan = { request.launch(perms) }
    val context = LocalContext.current
    // the radio can be switched from quick settings while this screen is open
    var bluetoothOn by remember { mutableStateOf(ble.isBluetoothOn) }
    DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context, intent: android.content.Intent) { bluetoothOn = ble.isBluetoothOn }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            context, receiver, android.content.IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Laser meter") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { p ->
        var devTools by rememberSaveable { mutableStateOf(false) }
        val ready = state as? ConnectionState.Ready
        Column(
            Modifier.padding(p).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StatusCard(state, demo, bluetoothOn = bluetoothOn, onScan = scan, onDisconnect = { scope.launch { ble.disconnect() } })

            if (permissionDenied && !demo) Card {
                Text("Nearby devices permission is off, so the app can't find the meter. Turn it on in the app's settings.")
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(android.net.Uri.fromParts("package", context.packageName, null)),
                        )
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text("Open app settings") }
            }

            if (!demo && ready != null && remoteKeys) {
                EdgeCard(edge, checkingEdge, onCheck = ble::checkEdge, onSwitch = { scope.launch { ble.pressKey(ZbKey.REFERENCE) } })
                KeysCard(keepAwake, ble::setKeepAwake) { key, long -> scope.launch { ble.pressKey(key, long) } }
            }

            if (!demo && ready == null && results.isNotEmpty()) {
                Card {
                    Section("Meters nearby")
                    results.sortedWith(compareBy({ it.name == null }, { -it.rssi })).forEach { d ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { scope.launch { ble.connect(d.address) } },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(d.name ?: "Unnamed device", style = MaterialTheme.typography.bodyLarge)
                                d.knownProfile?.let { Text("Known meter · ${it.name}",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                            Text("${d.rssi} dBm", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
            if (!demo && ready != null) TextButton(onClick = scan, modifier = Modifier.heightIn(min = 48.dp)) { Text("Use another meter") }

            HorizontalDivider()
            SwitchRow("Demo meter", "Try the app without a laser meter", demo) { c.setDemo(it) }
            if (!demo) {
                // protocol work for unknown meters: folded away so it does not look like a step everyone must do
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { devTools = !devTools },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Developer tools: raw Bluetooth frames", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Icon(if (devTools) Lucide.ChevronUp else Icons.Default.KeyboardArrowDown, if (devTools) "Hide" else "Show")
                }
                if (devTools) DevTools(raw, send = { bytes -> scope.launch { ble.send(bytes) } })
            }
        }
    }
}

/** What is connected and the one thing to do next. */
@Composable
private fun StatusCard(state: ConnectionState, demo: Boolean, bluetoothOn: Boolean, onScan: () -> Unit, onDisconnect: () -> Unit) {
    val (headline, hint) = when (state) {
        is ConnectionState.Ready -> state.name to "Press measure on the meter, or Shoot in the app."
        is ConnectionState.Connecting -> "Connecting…" to "Keep the meter on and close to the phone."
        ConnectionState.Scanning -> "Looking for meters…" to "Turn the meter on. Tap it below when it appears."
        is ConnectionState.Error -> "Could not connect" to "${state.message}. Turn the meter off and on, then scan again."
        ConnectionState.Disconnected -> (if (demo) "Demo meter on" else "No meter connected") to
            (if (demo) "Shoot gives the selected line's drawn length ± 6 mm." else "Turn the meter on, then scan.")
    }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (state is ConnectionState.Ready) Lucide.BluetoothConnected else Lucide.Bluetooth, null, Modifier.size(28.dp),
                tint = if (state is ConnectionState.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(headline, style = MaterialTheme.typography.titleLarge)
                if (state is ConnectionState.Ready) Text(
                    "connected · ${state.profile}" + (state.batteryPercent?.let { " · $it %" } ?: ""),
                    style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state is ConnectionState.Connecting || state == ConnectionState.Scanning) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!demo && !bluetoothOn) Text("Bluetooth is off. Turn it on in the quick settings.", color = MaterialTheme.colorScheme.error)
        if (!demo) when (state) {
            is ConnectionState.Ready, is ConnectionState.Connecting ->
                OutlinedButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Disconnect") }
            // stays in place while scanning, so the list below does not jump when the scan ends
            else -> Button(onClick = onScan, enabled = state != ConnectionState.Scanning, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(if (state == ConnectionState.Scanning) "Scanning…" else "Scan for meters")
            }
        }
    }
}

/**
 * Reference edge as a two-way switch (F-07). The meter never reports it: the app finds it with a check on connect
 * and flips its own copy when it presses the edge key; a press on the meter itself needs a new check.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EdgeCard(edge: MeterEdge?, checking: Boolean, onCheck: () -> Unit, onSwitch: () -> Unit) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Section("Measures from", Modifier.weight(1f))
            if (checking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else TextButton(onClick = onCheck, modifier = Modifier.heightIn(min = 48.dp)) { Text("Check again") }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(MeterEdge.FRONT to "Front edge", MeterEdge.REAR to "Rear edge").forEachIndexed { i, (e, label) ->
                SegmentedButton(
                    selected = edge == e, enabled = !checking,
                    // unknown edge: either button runs the check instead of guessing
                    onClick = { if (edge == null) onCheck() else if (edge != e) onSwitch() },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                    modifier = Modifier.heightIn(min = 56.dp),
                ) { Text(label) }
            }
        }
        Text(
            when {
                checking -> "Checking… hold the meter still, pointed at a wall."
                edge == null -> "Unknown. Point the meter at a wall and tap a button to check."
                else -> "Pressed the edge key on the meter itself? Tap Check again."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The ZB-08's other keys, pressed from the phone for a meter on a tripod far away (F-07). */
@Composable
private fun KeysCard(keepAwake: Boolean, onKeepAwake: (Boolean) -> Unit, press: (key: Int, long: Boolean) -> Unit) {
    var confirmOff by remember { mutableStateOf(false) }
    if (confirmOff) AlertDialog(
        onDismissRequest = { confirmOff = false },
        title = { Text("Switch the meter off?") },
        text = { Text("You need to press its power key to turn it back on.") },
        confirmButton = { TextButton(onClick = { confirmOff = false; press(ZbKey.CLEAR, true) }) { Text("Switch off") } },
        dismissButton = { TextButton(onClick = { confirmOff = false }) { Text("Cancel") } },
    )
    Card {
        Section("Meter keys")
        val key = Modifier.heightIn(min = 56.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { press(ZbKey.PLUS_MINUS, true) }, modifier = key.weight(1f)) { Text("Next unit") }
            FilledTonalButton(onClick = { press(ZbKey.FUNCTION, false) }, modifier = key.weight(1f)) { Text("Next mode") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { press(ZbKey.CLEAR, false) }, modifier = key.weight(1f)) { Text("Clear") }
            OutlinedButton(
                onClick = { confirmOff = true }, modifier = key.weight(1f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
            ) { Text("Switch off", color = MaterialTheme.colorScheme.error) }
        }
        Text("Units only change the meter's display; the app always gets millimetres. Keep the beep on (bP.on) to hear each reading.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider()
        SwitchRow("Keep meter awake", "Presses a spare key every 30 s. It beeps each time.", keepAwake, onKeepAwake)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DevTools(raw: List<String>, send: (ByteArray) -> Unit) {
    Text("For a meter the app does not know yet. Press measure on the meter and note what its display shows next to each frame.",
        style = MaterialTheme.typography.bodySmall)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // AA-framed commands found in ZHouse; meaning unconfirmed (BLE_PROTOCOL.md §2.2)
        val m = Modifier.heightIn(min = 48.dp)
        OutlinedButton(onClick = { send(AaFrame.sumChecked(byteArrayOf(0x00, 0x01, 0xCA.toByte(), 0x00, 0x01, 0x00, 0x00))) }, modifier = m) { Text("Send AA…CC") }
        OutlinedButton(onClick = { send(AaFrame.sumChecked(byteArrayOf(0x00, 0x01, 0xCA.toByte(), 0x00, 0x01, 0x00, 0x01))) }, modifier = m) { Text("Send AA…CD") }
        OutlinedButton(onClick = { send("g".toByteArray()) }, modifier = m) { Text("Send g") }
    }
    if (raw.isEmpty()) Text("No frames yet.", style = MaterialTheme.typography.bodySmall)
    // shortcut: newest 60 frames only, plain Column inside the scrolling screen; a nested lazy list cannot scroll here
    raw.take(60).forEach { line -> Text(line, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
}

/** The plan card's look (DESIGN.md "Instrument"): 14 dp radius, hairline edge, no elevation. */
@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) = Surface(
    shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content) }

@Composable
private fun Section(title: String, modifier: Modifier = Modifier) =
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = modifier)

@Composable
private fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
