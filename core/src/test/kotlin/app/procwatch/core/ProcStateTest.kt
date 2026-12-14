package app.procwatch.core

import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.aggregate.UsageGroup
import app.procwatch.core.calc.ProcessUsage
import app.procwatch.core.model.OOM_ADJ_UNKNOWN
import app.procwatch.core.model.ProcState
import app.procwatch.core.model.RawProcess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcStateTest {
    @Test fun mapsAndroidAdjustmentLevels() {
        assertEquals(ProcState.SYSTEM, ProcState.fromAdj(-1000))
        assertEquals(ProcState.SYSTEM, ProcState.fromAdj(-800))
        assertEquals(ProcState.ON_SCREEN, ProcState.fromAdj(0))
        assertEquals(ProcState.ON_SCREEN, ProcState.fromAdj(100))
        assertEquals(ProcState.PERCEPTIBLE, ProcState.fromAdj(200))
        assertEquals(ProcState.PERCEPTIBLE, ProcState.fromAdj(250))
        assertEquals(ProcState.BACKGROUND, ProcState.fromAdj(300))
        assertEquals(ProcState.SERVICE, ProcState.fromAdj(500))
        assertEquals(ProcState.HOME, ProcState.fromAdj(600))
        assertEquals(ProcState.RECENT, ProcState.fromAdj(700))
        assertEquals(ProcState.SERVICE, ProcState.fromAdj(800))
        assertEquals(ProcState.CACHED, ProcState.fromAdj(905))
        assertEquals(ProcState.CACHED, ProcState.fromAdj(999))
        assertEquals(ProcState.UNKNOWN, ProcState.fromAdj(OOM_ADJ_UNKNOWN))
    }

    private fun usage(adj: Int, cpu: Double) =
        ProcessUsage(RawProcess(1, 1, 10100, "com.foo", 1, 1, 100, 0, false, adj), cpu)

    @Test fun groupTakesMostImportantProcessState() {
        val g = UsageGroup("pkg:com.foo", GroupKind.APP, "com.foo", "Foo", listOf(usage(950, 0.0), usage(200, 0.0)))
        assertEquals(ProcState.PERCEPTIBLE, g.state)
    }

    @Test fun idleMeansCachedAndNotUsingCpu() {
        val cached = UsageGroup("a", GroupKind.APP, "a", "A", listOf(usage(950, 0.0)))
        val cachedBusy = UsageGroup("b", GroupKind.APP, "b", "B", listOf(usage(950, 2.0)))
        val service = UsageGroup("c", GroupKind.APP, "c", "C", listOf(usage(500, 0.0)))
        val daemon = UsageGroup("d", GroupKind.SYSTEM_PROCESS, null, "d", listOf(usage(-1000, 0.0)))
        assertTrue(cached.isIdle)
        assertFalse(cachedBusy.isIdle)
        assertFalse(service.isIdle)
        assertTrue(daemon.isIdle)
    }
}
