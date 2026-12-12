package dev.btcad.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.btcad.app.plan.PlanViewModel
import dev.btcad.measure.device.DeviceReading
import dev.btcad.measure.device.DeviceValueKind
import dev.btcad.measure.ReadingSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper

/** F-14: measurements survive Android killing the app; a new ViewModel finds the plan and the readings again. */
@RunWith(AndroidJUnit4::class)
class AutosaveTest {
    @org.junit.Before @org.junit.After fun clean() = clearProjects()

    private fun settle(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!cond()) {
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS) // Robolectric time only moves when told: lets the autosave debounce fire
            Thread.sleep(20)
        }
    }

    @Test fun `a killed session comes back with its plan and readings`() {
        val app = ApplicationProvider.getApplicationContext<App>()
        val first = PlanViewModel(app)
        first.openSample()
        settle("plan") { first.ui.value.render != null }
        val slot = first.sessionState.value.slots.first().id
        first.session.select(slot)
        first.session.onDeviceReading(DeviceReading(DeviceValueKind.LENGTH, 4.321, ReadingSource.LASER, ""))
        val file = java.io.File(app.filesDir, "projects")
        settle("autosave") { file.listFiles().orEmpty().any { it.name.endsWith(".btcad") && "4.321" in it.readText() } }

        // "process death": nothing in memory survives but the files
        val second = PlanViewModel(app)
        settle("resume") { second.ui.value.render != null && second.sessionState.value.readings.isNotEmpty() }
        assertEquals("sample_plan.dxf", second.ui.value.fileName)
        val r = second.sessionState.value.readings.single()
        assertEquals(slot, r.slotId)
        assertEquals(4.321, r.value, 1e-12)
        assertNotNull(second.sessionState.value.slot(slot)?.effectiveValue)
    }
}
