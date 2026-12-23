package dev.btcad.app

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import dev.btcad.measure.device.KeyboardWedge
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.btcad.app.device.DeviceScreen
import dev.btcad.app.plan.PlanScreen
import dev.btcad.app.plan.PlanViewModel
import dev.btcad.app.ui.BtCadTheme
import kotlinx.coroutines.launch

/** singleTask (manifest): one activity, one session, one reading collector. */
class MainActivity : ComponentActivity() {
    private val vm: PlanViewModel by viewModels()
    private val wedge = KeyboardWedge()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openFrom(intent)
        setContent {
            val ui by vm.ui.collectAsStateWithLifecycle()
            // "device", "settings" or null for the plan
            var screen by rememberSaveable { mutableStateOf<String?>(null) }
            BtCadTheme(ui.theme) {
                if (screen != null) BackHandler { screen = null }
                when (screen) {
                    "device" -> DeviceScreen(onBack = { screen = null })
                    "settings" -> dev.btcad.app.plan.SettingsScreen(vm, onBack = { screen = null })
                    "3d" -> dev.btcad.app.plan.View3dScreen(vm, onBack = { screen = null })
                    else -> PlanScreen(vm, onOpenDevice = { screen = "device" }, onOpenSettings = { screen = "settings" }, onOpen3d = { screen = "3d" })
                }
            }
        }
    }

    override fun onDestroy() {
        // leaving the app (not a rotation): let the meter go, or it beeps every 30 s in the bag and reconnects forever
        if (isFinishing) container.appScope.launch { container.ble.disconnect() }
        super.onDestroy()
    }

    /**
     * Meters in keyboard mode (F-39). Only keys no view consumed get here, so a focused text field (the keypad
     * dialog) keeps its input. Keys that are not part of a meter burst are passed on as usual.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        when (keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_TAB ->
                wedge.onEnter(now)?.let { r -> container.inject(r); return true }
            else -> event.unicodeChar.takeIf { it > 0 }?.let { wedge.onChar(it.toChar(), now) }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** Consumed here, once, so recomposition or screen changes can never re-import the same file. */
    private fun openFrom(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) intent.data?.let(vm::open)
    }
}
