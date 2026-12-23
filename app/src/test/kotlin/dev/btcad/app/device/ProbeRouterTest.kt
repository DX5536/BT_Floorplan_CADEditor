package dev.btcad.app.device

import dev.btcad.measure.ReadingSource
import dev.btcad.measure.device.DeviceReading
import dev.btcad.measure.device.DeviceValueKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** N-06: user readings always reach the log; only the edge check's own shots are kept out of it. */
class ProbeRouterTest {
    private var checking = false
    private var clock = 0L
    private val router = ProbeRouter(checking = { checking }, now = { clock })
    private fun shot(m: Double) = DeviceReading(DeviceValueKind.LENGTH, m, ReadingSource.LASER, "")

    @Test fun `readings outside a check are the user's`() {
        assertTrue(router.route(shot(1.0)))
    }

    @Test fun `a check shot answers the probe and is not emitted`() {
        checking = true
        val d = router.expect()
        assertFalse(router.route(shot(2.0)))
        assertEquals(2.0, d.getCompleted().value, 0.0)
    }

    @Test fun `a check shot that answers after the timeout is dropped`() {
        checking = true
        router.expect()
        router.timedOut()
        checking = false // the check gave up and ended
        clock += 1_500
        assertFalse(router.route(shot(3.0)))
        clock += 2_000
        assertTrue(router.route(shot(4.0)))
    }
}
