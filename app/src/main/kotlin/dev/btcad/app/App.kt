package dev.btcad.app

import android.app.Application
import android.content.Context
import dev.btcad.app.device.BleLaserDevice
import dev.btcad.measure.device.ConnectionState
import dev.btcad.measure.device.DeviceReading
import dev.btcad.measure.device.FakeLaserDevice
import dev.btcad.measure.device.LaserDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.util.Log
import java.io.File

class App : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

val Context.container: AppContainer get() = (applicationContext as App).container

/** Manual DI (ARCHITECTURE §1): one place that owns long-lived objects. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val ble = BleLaserDevice(context, appScope)
    val demo = FakeLaserDevice()
    val readingLog = ReadingLog(File(context.filesDir, "readings.log"))
    val projects = ProjectStore(File(context.filesDir, "projects"))

    private val useDemo = MutableStateFlow(false)
    val demoMode: StateFlow<Boolean> = useDemo

    /** The device the UI talks to: real BLE, or the demo meter (F-38). */
    val device: LaserDevice get() = if (useDemo.value) demo else ble

    val deviceState: StateFlow<ConnectionState> = useDemo
        .flatMapLatest { if (it) demo.state else ble.state }
        .stateIn(appScope, SharingStarted.Eagerly, ConnectionState.Disconnected)

    private val _logged = MutableSharedFlow<DeviceReading>(extraBufferCapacity = 256)

    /**
     * Device readings *after* they are in the reading log (N-06). Logging runs here, in the app scope, so it
     * never waits for the UI and never depends on a screen being visible.
     */
    val readings: SharedFlow<DeviceReading> = _logged.asSharedFlow()

    init {
        appScope.launch {
            useDemo.flatMapLatest { if (it) demo.readings else ble.readings }.collect { r ->
                withContext(Dispatchers.IO) { readingLog.append(r) }
                _logged.emit(r)
            }
        }
    }

    /** Readings that do not come from [device], e.g. a meter in keyboard mode (F-39): logged first, like the rest (N-06). */
    fun inject(r: DeviceReading) = appScope.launch {
        withContext(Dispatchers.IO) { readingLog.append(r) }
        _logged.emit(r)
    }

    fun setDemo(on: Boolean) {
        useDemo.value = on
        if (on) appScope.launch { demo.connect("DEMO") }
    }
}

/**
 * Append-only log of every device value *before* the UI handles it (N-06): a reading is never lost, even if the
 * app dies mid-session. One line per reading: epochMillis;kind;value;source;rawHex
 */
class ReadingLog(private val file: File) {
    @Synchronized
    fun append(r: DeviceReading) {
        try {
            file.appendText("${System.currentTimeMillis()};${r.kind};${r.value};${r.source};${r.rawHex}\n")
        } catch (e: java.io.IOException) {
            Log.e("ReadingLog", "could not persist reading", e) // e.g. disk full: keep measuring, the session still has it
        }
    }
}
