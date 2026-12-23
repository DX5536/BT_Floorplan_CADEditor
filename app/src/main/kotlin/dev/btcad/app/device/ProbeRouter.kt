package dev.btcad.app.device

import dev.btcad.measure.device.DeviceReading
import kotlinx.coroutines.CompletableDeferred

/**
 * Where a parsed meter reading goes while the edge check may be running. The check's own shots never reach
 * the sketch or the reading log (the N-06 exception in DECISIONS.md); every other reading does.
 */
internal class ProbeRouter(private val checking: () -> Boolean, private val now: () -> Long = System::currentTimeMillis) {
    @Volatile private var probe: CompletableDeferred<DeviceReading>? = null
    /** A check shot that answers after its timeout is still a check shot: readings are dropped until then. */
    @Volatile private var dropUntil = 0L

    /** The next reading answers this check shot. */
    fun expect(): CompletableDeferred<DeviceReading> = CompletableDeferred<DeviceReading>().also { probe = it }

    fun timedOut() {
        probe = null
        dropUntil = now() + LATE_MS
    }

    fun clear() { probe = null }

    /** True when [r] is the user's reading and must be emitted. */
    fun route(r: DeviceReading): Boolean {
        val p = probe
        return when {
            p != null -> { probe = null; p.complete(r); false }
            checking() || now() < dropUntil -> false
            else -> true
        }
    }

    private companion object {
        const val LATE_MS = 3_000L
    }
}
