package app.procwatch.core

import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.aggregate.UsageGroup
import app.procwatch.core.calc.ProcessUsage
import app.procwatch.core.kill.KillTracker
import app.procwatch.core.kill.StopAction
import app.procwatch.core.kill.StopOutcome
import app.procwatch.core.model.RawProcess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KillTrackerTest {
    private fun group(vararg procs: Pair<Int, Long>) = UsageGroup(
        "pkg:com.foo", GroupKind.APP, "com.foo", "Foo",
        procs.map { (pid, start) -> ProcessUsage(RawProcess(pid, 1, 10100, "com.foo", start, 0, 100, 0, false, 900), 0.0) },
    )

    @Test fun goneThenRestarted() {
        val t = KillTracker()
        t.recordStop(group(10 to 500L), StopAction.FORCE_STOP, nowTicks = 1000)
        assertEquals(StopOutcome.Pending, t.all["com.foo"]!!.outcome)

        t.update(emptyList())
        assertEquals(StopOutcome.Gone, t.all["com.foo"]!!.outcome)

        val changed = t.update(listOf(group(42 to 1450L)))
        assertEquals(1, changed.size)
        assertEquals(StopOutcome.Restarted(4), t.all["com.foo"]!!.outcome)
        assertEquals(1, t.all["com.foo"]!!.restarts)

        // Staying restarted doesn't count again.
        t.update(listOf(group(42 to 1450L)))
        assertEquals(1, t.all["com.foo"]!!.restarts)
    }

    @Test fun survivorsAreReported() {
        val t = KillTracker()
        t.recordStop(group(10 to 500L), StopAction.STOP_BACKGROUND, nowTicks = 1000)
        t.update(listOf(group(10 to 500L)))
        assertEquals(StopOutcome.Survived, t.all["com.foo"]!!.outcome)
    }

    @Test fun repeatedStopsCountRestarts() {
        val t = KillTracker()
        t.recordStop(group(10 to 500L), StopAction.FORCE_STOP, 1000)
        t.update(listOf(group(11 to 1100L)))
        t.recordStop(group(11 to 1100L), StopAction.FORCE_STOP, 2000)
        assertEquals(StopOutcome.Pending, t.all["com.foo"]!!.outcome)
        t.update(listOf(group(12 to 2300L)))
        val rec = t.all["com.foo"]!!
        assertEquals(2, rec.stops)
        assertEquals(2, rec.restarts)
        assertTrue(rec.outcome is StopOutcome.Restarted)
    }
}
