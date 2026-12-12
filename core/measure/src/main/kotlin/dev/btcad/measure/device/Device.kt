package dev.btcad.measure.device

import dev.btcad.measure.ReadingSource
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

public sealed interface ConnectionState {
    public data object Disconnected : ConnectionState
    public data object Scanning : ConnectionState
    public data class Connecting(val address: String) : ConnectionState
    public data class Ready(val name: String, val address: String, val profile: String, val batteryPercent: Int? = null) : ConnectionState
    public data class Error(val message: String) : ConnectionState
}

public enum class DeviceValueKind { LENGTH, ANGLE, UNKNOWN }

/** A value decoded from the meter. Lengths are in metres, angles in degrees. */
public data class DeviceReading(
    val kind: DeviceValueKind,
    val value: Double,
    val source: ReadingSource,
    val rawHex: String,
    /** Parsed without an explicit unit: the UI asks the user to confirm. */
    val needsConfirmation: Boolean = false,
)

/** Everything the UI knows about a laser meter. BLE, fake and future transports implement this (ARCHITECTURE §5). */
public interface LaserDevice {
    public val state: StateFlow<ConnectionState>
    public val readings: SharedFlow<DeviceReading>
    /** Raw notifications for the "Learn device" screen. */
    public val rawFrames: SharedFlow<ByteArray>
    public suspend fun connect(address: String)
    public suspend fun trigger(): Boolean
    public suspend fun disconnect()
}

/** Device-less demo/test device (F-38). */
public class FakeLaserDevice : LaserDevice {
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val state: StateFlow<ConnectionState> = _state.asStateFlow()
    private val _readings = MutableSharedFlow<DeviceReading>(extraBufferCapacity = 64)
    override val readings: SharedFlow<DeviceReading> = _readings.asSharedFlow()
    private val _raw = MutableSharedFlow<ByteArray>(extraBufferCapacity = 64)
    override val rawFrames: SharedFlow<ByteArray> = _raw.asSharedFlow()

    /** Value the next [trigger] reports; the demo UI sets it to the active slot's drawn value ± noise. */
    public var nextTriggerValue: () -> Double = { 1.0 }

    override suspend fun connect(address: String) {
        _state.value = ConnectionState.Ready("Demo meter", address, "simulated", batteryPercent = 100)
    }

    override suspend fun trigger(): Boolean {
        if (_state.value !is ConnectionState.Ready) return false
        emitLength(nextTriggerValue())
        return true
    }

    override suspend fun disconnect() {
        _state.value = ConnectionState.Disconnected
    }

    public suspend fun emitLength(metres: Double, source: ReadingSource = ReadingSource.LASER) {
        val ascii = "%.3fm\r\n".format(java.util.Locale.ROOT, metres).toByteArray()
        _raw.emit(ascii)
        _readings.emit(DeviceReading(DeviceValueKind.LENGTH, metres, source, Hex.of(ascii)))
    }
}
