package dev.btcad.app.device

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.SystemClock
import dev.btcad.measure.device.BleProfile
import dev.btcad.measure.device.BleProfiles
import dev.btcad.measure.device.ConnectionState
import dev.btcad.measure.device.DeviceReading
import dev.btcad.measure.device.FrameAssembler
import dev.btcad.measure.device.FrameParser
import dev.btcad.measure.device.GenericAsciiParser
import dev.btcad.measure.device.LaserDevice
import dev.btcad.measure.device.MeterEdge
import dev.btcad.measure.device.ZbEdge
import dev.btcad.measure.device.ZbKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

data class ScannedDevice(val name: String?, val address: String, val rssi: Int, val serviceUuids: List<String>) {
    /** Exposes a known serial profile in its advertisement (not all meters advertise their service). */
    val knownProfile: BleProfile? get() = BleProfiles.match(serviceUuids)
}

private const val BATTERY_SERVICE = "0000180f-0000-1000-8000-00805f9b34fb"
private const val BATTERY_LEVEL = "00002a19-0000-1000-8000-00805f9b34fb"
private const val OP_TIMEOUT_MS = 3_000L
private const val CONNECT_WATCHDOG_MS = 20_000L
// ZB-08 ignores the measure write until its laser is on; 600 ms worked every time on the real meter
private const val ARM_DELAY_MS = 600L
// one harmless key every 30 s: the ZB-08 dims at 30 s idle and switches off at 2 min (user's choice, checked on the real meter)
private const val KEEP_AWAKE_MS = 30_000L
private const val KEY_GAP_MS = 600L

/**
 * BLE client for laser meters (BLE_PROTOCOL.md). The A-100's exact GATT layout is still unconfirmed, so after
 * discovery we pick the first known [BleProfiles] service; if none matches we subscribe to every notify
 * characteristic outside the standard 0x180x services ("learn" mode) and let the generic parser try.
 * Raw bytes are always exposed (Learn device view).
 *
 * Threading: all mutable state is confined to [gattThread]. GATT callbacks only post onto it, and every callback
 * is dropped unless it comes from the current [gatt] instance, so a stale link cannot publish state.
 *
 * Permissions (BLUETOOTH_SCAN / CONNECT) are requested by the UI before any call here.
 */
@SuppressLint("MissingPermission")
@OptIn(ExperimentalCoroutinesApi::class)
class BleLaserDevice(
    private val context: Context,
    parentScope: CoroutineScope = CoroutineScope(SupervisorJob()),
    private val parser: FrameParser = GenericAsciiParser(),
) : LaserDevice {
    private val gattThread = Dispatchers.Default.limitedParallelism(1)
    private val scope = CoroutineScope(parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job]) + gattThread)
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val adapter get() = manager?.adapter

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val state: StateFlow<ConnectionState> = _state.asStateFlow()
    private val _readings = MutableSharedFlow<DeviceReading>(extraBufferCapacity = 64)
    override val readings: SharedFlow<DeviceReading> = _readings.asSharedFlow()
    private val _raw = MutableSharedFlow<ByteArray>(extraBufferCapacity = 256)
    override val rawFrames: SharedFlow<ByteArray> = _raw.asSharedFlow()

    private val _scan = MutableStateFlow<List<ScannedDevice>>(emptyList())
    val scanResults: StateFlow<List<ScannedDevice>> = _scan.asStateFlow()
    private val _remoteKeys = MutableStateFlow(false)
    /** The connected meter takes key presses from the app ([pressKey]). */
    val remoteKeys: StateFlow<Boolean> = _remoteKeys.asStateFlow()
    private val _keepAwake = MutableStateFlow(true) // on by default: a meter that switches itself off mid-survey costs more than the beeps
    // shortcut: not persisted, back on after an app restart even if switched off; move to DataStore if users want it to stay off
    val keepAwake: StateFlow<Boolean> = _keepAwake.asStateFlow()
    fun setKeepAwake(on: Boolean) { _keepAwake.value = on }
    private val _edge = MutableStateFlow<MeterEdge?>(null)
    /** The meter's reference edge as far as the app knows; null = not checked yet, or the check failed. */
    val edge: StateFlow<MeterEdge?> = _edge.asStateFlow()
    private val _checkingEdge = MutableStateFlow(false)
    val checkingEdge: StateFlow<Boolean> = _checkingEdge.asStateFlow()

    // ---- state confined to gattThread ----
    private var gatt: BluetoothGatt? = null
    private var profile: BleProfile? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var wantedAddress: String? = null
    private var reconnectAttempt = 0
    private var reconnectJob: Job? = null
    private var watchdogJob: Job? = null
    private var setUpJob: Job? = null
    private var flushJob: Job? = null
    private var awakeJob: Job? = null
    private var edgeJob: Job? = null
    private val router = ProbeRouter(checking = { _checkingEdge.value })
    private var scanStopJob: Job? = null
    private var scanning = false
    private var lastBattery: Int? = null
    /** One assembler per characteristic, so fragments from different characteristics never interleave. */
    private val assemblers = HashMap<UUID, FrameAssembler>()

    /** Serialises GATT operations: Android allows only one outstanding op per connection. */
    private val gattOps = Mutex()
    private class PendingOp(val key: UUID, val result: CompletableDeferred<Int> = CompletableDeferred())
    private var pendingOp: PendingOp? = null

    val isBluetoothOn: Boolean get() = adapter?.isEnabled == true

    private fun post(block: () -> Unit) { scope.launch { block() } }

    // ---- scanning --------------------------------------------------------------------------------------------

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val d = ScannedDevice(
                result.scanRecord?.deviceName ?: result.device.name,
                result.device.address, result.rssi,
                result.scanRecord?.serviceUuids.orEmpty().map { it.uuid.toString() },
            )
            // No name filter: the A-100's advertised name is unknown. Known profiles and named devices first.
            _scan.value = (_scan.value.filterNot { it.address == d.address } + d)
                .sortedWith(compareByDescending<ScannedDevice> { it.knownProfile != null }.thenByDescending { it.name != null }.thenByDescending { it.rssi })
        }

        override fun onScanFailed(errorCode: Int) = post {
            scanning = false
            // never hide a live link behind a scan error
            if (_state.value == ConnectionState.Scanning || _state.value == ConnectionState.Disconnected) {
                _state.value = ConnectionState.Error("Scan failed ($errorCode)")
            }
        }
    }

    fun startScan() = post {
        val scanner = adapter?.bluetoothLeScanner ?: run {
            if (_state.value !is ConnectionState.Ready) _state.value = ConnectionState.Error("Bluetooth is off")
            return@post
        }
        if (scanning) runCatching { scanner.stopScan(scanCallback) }
        _scan.value = emptyList()
        if (_state.value is ConnectionState.Disconnected || _state.value is ConnectionState.Error) _state.value = ConnectionState.Scanning
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback)
        scanning = true
        scanStopJob?.cancel()
        scanStopJob = scope.launch { delay(15_000); stopScanNow() }
    }

    fun stopScan() = post { stopScanNow() }

    private fun stopScanNow() {
        scanStopJob?.cancel()
        if (scanning) runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        scanning = false
        if (_state.value == ConnectionState.Scanning) _state.value = ConnectionState.Disconnected
    }

    // ---- connection ------------------------------------------------------------------------------------------

    override suspend fun connect(address: String): Unit = withContext(gattThread) {
        stopScanNow()
        wantedAddress = address
        reconnectAttempt = 0
        reconnectJob?.cancel()
        openGatt(address)
    }

    override suspend fun disconnect(): Unit = withContext(gattThread) {
        wantedAddress = null
        closeGatt()
        _state.value = ConnectionState.Disconnected
    }

    private fun openGatt(address: String) {
        val device: BluetoothDevice = adapter?.getRemoteDevice(address) ?: return
        closeGatt()
        _state.value = ConnectionState.Connecting(address)
        val g = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        gatt = g
        // Some stacks never call back (no MTU answer, no discovery). Give up and retry instead of hanging.
        watchdogJob = scope.launch {
            delay(CONNECT_WATCHDOG_MS)
            if (gatt === g && _state.value !is ConnectionState.Ready) onLinkLost(g, "Connection timed out")
        }
    }

    /** Tears down the current link and everything that belongs to it. */
    private fun closeGatt() {
        reconnectJob?.cancel()
        watchdogJob?.cancel()
        setUpJob?.cancel()
        flushJob?.cancel()
        awakeJob?.cancel()
        edgeJob?.cancel()
        router.clear()
        _edge.value = null
        _checkingEdge.value = false
        _remoteKeys.value = false
        pendingOp?.result?.cancel()
        pendingOp = null
        assemblers.clear()
        gatt?.let { runCatching { it.disconnect() }; runCatching { it.close() } }
        gatt = null
        writeChar = null
        profile = null
    }

    /** One reconnect attempt per lost link, with exponential backoff that survives across attempts. */
    private fun onLinkLost(g: BluetoothGatt, reason: String?) {
        if (g !== gatt) return
        closeGatt()
        val address = wantedAddress
        if (address == null) { _state.value = ConnectionState.Disconnected; return }
        _state.value = if (reason != null && reconnectAttempt == 0) ConnectionState.Error(reason) else ConnectionState.Connecting(address)
        val wait = (1_000L shl reconnectAttempt.coerceAtMost(5)).coerceAtMost(30_000L)
        reconnectAttempt++
        reconnectJob = scope.launch {
            delay(wait)
            if (wantedAddress == address && gatt == null) openGatt(address)
        }
    }

    /** Remote shot (F-07). Only profiles with a known trigger command support it. */
    override suspend fun trigger(): Boolean = withContext(gattThread) {
        if (_checkingEdge.value) return@withContext false // the shot would be taken as a check shot
        val p = profile ?: return@withContext false
        val cmd = p.triggerCommand ?: return@withContext false
        p.armCommand?.let { if (!writeNow(it)) return@withContext false; delay(ARM_DELAY_MS) }
        writeNow(cmd)
    }

    /** A key on the meter, pressed from the app (ZB-08: reference edge, unit, mode, clear, off). */
    suspend fun pressKey(key: Int, long: Boolean = false): Boolean {
        if (_checkingEdge.value || !_remoteKeys.value || !send(ZbKey.press(key, long))) return false
        if (key == ZbKey.REFERENCE && !long) _edge.value = _edge.value?.other
        return true
    }

    /**
     * Finds the reference edge: shot, switch edge, shot, switch back, clear the meter. The two shots never
     * reach the sketch or the reading log (the user asked for them not to be kept). The meter must stay still.
     */
    fun checkEdge() {
        if (!_remoteKeys.value) return
        edgeJob?.cancel()
        edgeJob = scope.launch {
            _checkingEdge.value = true
            try {
                _edge.value = detectEdge()
            } finally {
                router.clear()
                _checkingEdge.value = false
            }
        }
    }

    private suspend fun detectEdge(): MeterEdge? {
        val before = privateShot() ?: return null
        if (!writeNow(ZbKey.press(ZbKey.REFERENCE))) return null
        delay(KEY_GAP_MS)
        val after = privateShot()
        writeNow(ZbKey.press(ZbKey.REFERENCE)) // back to the edge the user had
        delay(KEY_GAP_MS)
        writeNow(ZbKey.press(ZbKey.CLEAR)) // fresh start on the meter's display
        return after?.let { ZbEdge.edgeBefore(before.value, it.value) }
    }

    private suspend fun privateShot(): DeviceReading? {
        val p = profile ?: return null
        val cmd = p.triggerCommand ?: return null
        val d = router.expect()
        p.armCommand?.let { if (!writeNow(it)) return null; delay(ARM_DELAY_MS) }
        if (!writeNow(cmd)) return null
        return withTimeoutOrNull(3_000) { d.await() }.also { if (it == null) router.timedOut() else router.clear() }
    }

    /** Send arbitrary bytes (Learn device screen, e.g. the AA-framed commands from BLE_PROTOCOL.md). */
    suspend fun send(bytes: ByteArray): Boolean = withContext(gattThread) { writeNow(bytes) }

    private suspend fun writeNow(bytes: ByteArray): Boolean {
        val g = gatt ?: return false
        val c = writeChar ?: return false
        val noResponse = c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
        val type = if (noResponse) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val status = awaitOp(c.uuid) {
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(c, bytes, type) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                run { c.writeType = type; c.value = bytes; g.writeCharacteristic(c) }
            }
        }
        return status == BluetoothGatt.GATT_SUCCESS
    }

    /**
     * Runs one GATT operation and waits for the callback that belongs to it ([key] = characteristic or descriptor
     * UUID). Returns the GATT status, or null if the op could not be started or timed out.
     */
    private suspend fun awaitOp(key: UUID, start: () -> Boolean): Int? = gattOps.withLock {
        val op = PendingOp(key)
        pendingOp = op
        try {
            if (!start()) return@withLock null
            withTimeoutOrNull(OP_TIMEOUT_MS) { op.result.await() }
        } finally {
            if (pendingOp === op) pendingOp = null
        }
    }

    private fun completeOp(key: UUID, status: Int) {
        val op = pendingOp ?: return
        if (op.key == key) op.result.complete(status)
    }

    private suspend fun setUp(g: BluetoothGatt) {
        val services = g.services
        val p = BleProfiles.match(services.map { it.uuid.toString() }, services.flatMap { s -> s.characteristics.map { it.uuid.toString() } })
        fun standard(c: BluetoothGattCharacteristic) = c.service.uuid.toString().startsWith("0000180")
        val notifyChars: List<BluetoothGattCharacteristic>
        val write: BluetoothGattCharacteristic?
        if (p != null) {
            // look in every service: a profile may have been matched by characteristic only
            fun find(u: String) = services.firstNotNullOfOrNull { it.getCharacteristic(UUID.fromString(u)) }
            write = p.write.firstNotNullOfOrNull(::find)
            notifyChars = p.notify.mapNotNull(::find)
        } else {
            // learn mode: every notifiable characteristic outside the generic GAP/GATT/battery/device-info services
            val all = services.flatMap { it.characteristics }.filterNot(::standard)
            write = all.firstOrNull { it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0 }
            notifyChars = all.filter { it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0 }
        }
        if (g !== gatt) return
        profile = p
        writeChar = write

        val failed = notifyChars.filter { c -> enableNotify(g, c) != BluetoothGatt.GATT_SUCCESS }
        if (g !== gatt) return
        g.getService(UUID.fromString(BATTERY_SERVICE))?.getCharacteristic(UUID.fromString(BATTERY_LEVEL))?.let { b ->
            awaitOp(b.uuid) { @Suppress("DEPRECATION") g.readCharacteristic(b) }
        }
        if (g !== gatt) return
        p?.setupCommand?.let { writeNow(it) }
        if (g !== gatt) return
        if (notifyChars.isNotEmpty() && failed.size == notifyChars.size) {
            // e.g. insufficient authentication: no readings would ever arrive, so say so instead of "Ready"
            onLinkLost(g, "Could not enable notifications")
            return
        }
        watchdogJob?.cancel()
        reconnectAttempt = 0
        _state.value = ConnectionState.Ready(g.device.name ?: "Laser meter", g.device.address, p?.name ?: "learn (unknown profile)", lastBattery)
        _remoteKeys.value = p?.remoteKeys == true
        // the meter starts on the rear edge, but it may have been switched before connecting
        if (p?.remoteKeys == true) checkEdge()
        awakeJob?.cancel()
        p?.keepAwakeCommand?.let { cmd ->
            awakeJob = scope.launch {
                while (isActive) {
                    delay(KEEP_AWAKE_MS)
                    if (_keepAwake.value) writeNow(cmd)
                }
            }
        }
        flushJob?.cancel()
        // binary meters send one frame per notification and never use the assemblers: no 20 Hz wake-ups for them
        if (p?.parser == null) flushJob = scope.launch {
            while (isActive) {
                delay(50)
                val now = SystemClock.elapsedRealtime()
                assemblers.values.forEach { a -> a.flushIfIdle(now).forEach(::handleFrame) }
            }
        }
    }

    private suspend fun enableNotify(g: BluetoothGatt, c: BluetoothGattCharacteristic): Int? {
        g.setCharacteristicNotification(c, true)
        val cccd = c.getDescriptor(UUID.fromString(BleProfiles.CCCD)) ?: return BluetoothGatt.GATT_SUCCESS
        val value = if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        // keyed by the characteristic: descriptor UUIDs (all 0x2902) would not tell ops apart
        return awaitOp(c.uuid) {
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                run { cccd.value = value; g.writeDescriptor(cccd) }
            }
        }
    }

    private fun onBytes(c: UUID, bytes: ByteArray) {
        if (c.toString() == BATTERY_LEVEL) {
            if (bytes.isNotEmpty()) updateBattery(bytes[0].toInt() and 0xFF)
            return
        }
        _raw.tryEmit(bytes)
        // binary meters: one notification = one frame (N-06: the reading log persists what handleFrame emits)
        profile?.parser?.let { binary ->
            binary.parse(bytes)?.let { r -> if (router.route(r)) _readings.tryEmit(r) else android.util.Log.i("BleLaserDevice", "check shot kept out of the log") }
            return
        }
        assemblers.getOrPut(c) { FrameAssembler() }.feed(bytes, SystemClock.elapsedRealtime()).forEach(::handleFrame)
    }

    private fun updateBattery(percent: Int) {
        lastBattery = percent
        (_state.value as? ConnectionState.Ready)?.let { _state.value = it.copy(batteryPercent = percent) }
    }

    private fun handleFrame(frame: ByteArray) {
        parser.parse(frame)?.let { _readings.tryEmit(it) }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) = post {
            if (g !== gatt) return@post
            when (newState) {
                BluetoothProfile.STATE_CONNECTED ->
                    // a larger MTU keeps a reading in one notification; if the request can't start, go on without it
                    if (!g.requestMtu(247)) g.discoverServices()
                BluetoothProfile.STATE_DISCONNECTED -> onLinkLost(g, if (status != BluetoothGatt.GATT_SUCCESS) "Link lost ($status)" else null)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) = post {
            if (g === gatt) g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = post {
            if (g !== gatt) return@post
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onLinkLost(g, "Service discovery failed ($status)")
                return@post
            }
            setUpJob?.cancel()
            setUpJob = scope.launch { setUp(g) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = post {
            if (g === gatt) completeOp(d.characteristic.uuid, status)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = post {
            if (g === gatt) completeOp(c.uuid, status)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            val v = c.value?.copyOf() ?: ByteArray(0)
            post { onRead(g, c, v, status) }
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) =
            post { onRead(g, c, value, status) }

        private fun onRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            if (g !== gatt) return
            if (c.uuid.toString() == BATTERY_LEVEL && value.isNotEmpty()) lastBattery = value[0].toInt() and 0xFF
            completeOp(c.uuid, status)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= 33) return
            @Suppress("DEPRECATION")
            val v = c.value?.copyOf() ?: return // copy now: the stack reuses the buffer
            post { if (g === gatt) onBytes(c.uuid, v) }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) =
            post { if (g === gatt) onBytes(c.uuid, value) }
    }
}
