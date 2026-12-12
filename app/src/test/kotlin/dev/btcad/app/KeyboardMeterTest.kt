package dev.btcad.app

import android.view.KeyEvent
import androidx.activity.viewModels
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.btcad.app.plan.PlanViewModel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** F-39: a meter in keyboard mode types "3.245" + Enter; it lands on the selected slot like a BLE reading. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardMeterTest {
    @org.junit.Before @org.junit.After fun clean() = clearProjects()

    private fun settle(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!cond()) {
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)
            Thread.sleep(20)
        }
    }

    @Test fun `typed meter value lands on the active slot`() {
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            lateinit var vm: PlanViewModel
            sc.onActivity { a -> vm = a.viewModels<PlanViewModel>().value; vm.openSample() }
            settle("plan") { vm.ui.value.render != null }
            val slot = vm.sessionState.value.slots.first().id
            vm.session.select(slot)
            sc.onActivity { a ->
                val keys = listOf(KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_PERIOD, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_ENTER)
                for (k in keys) {
                    a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k))
                    a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
                }
            }
            settle("reading") { vm.sessionState.value.readings.isNotEmpty() }
            val r = vm.sessionState.value.readings.single()
            assertEquals(slot, r.slotId)
            assertEquals(3.245, r.value, 1e-12)
        }
    }
}
