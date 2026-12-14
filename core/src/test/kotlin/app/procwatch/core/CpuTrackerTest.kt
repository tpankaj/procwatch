package app.procwatch.core

import app.procwatch.core.calc.CpuTracker
import app.procwatch.core.model.RawProcess
import app.procwatch.core.model.RawSnapshot
import app.procwatch.core.model.SystemStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CpuTrackerTest {
    private fun sys(total: Long, idle: Long) = SystemStats(total, idle, 8, 0, 0, 0, 0)
    private fun proc(pid: Int, ticks: Long, start: Long = 1) =
        RawProcess(pid, 1, 10000, "p$pid", start, ticks, 0, 0, false)

    @Test fun firstSampleHasNoPercentages() {
        val s = CpuTracker().update(RawSnapshot(sys(1000, 800), listOf(proc(1, 50))))
        assertTrue(s.isFirst)
        assertNull(s.deviceCpuPercent)
        assertEquals(0.0, s.processes[0].cpuPercent, 0.0)
    }

    @Test fun percentagesAreShareOfAllCores() {
        val t = CpuTracker()
        t.update(RawSnapshot(sys(1000, 800), listOf(proc(1, 50))))
        val s = t.update(RawSnapshot(sys(2000, 1500), listOf(proc(1, 150))))
        assertEquals(30.0, s.deviceCpuPercent!!, 1e-9) // 300 busy of 1000
        assertEquals(10.0, s.processes[0].cpuPercent, 1e-9) // 100 of 1000
    }

    @Test fun reusedPidCountsAsNewProcess() {
        val t = CpuTracker()
        t.update(RawSnapshot(sys(1000, 800), listOf(proc(1, 5000, start = 1))))
        // Same pid, different start time: the old 5000 ticks must not be subtracted (or produce a negative).
        val s = t.update(RawSnapshot(sys(2000, 1500), listOf(proc(1, 40, start = 99))))
        assertEquals(4.0, s.processes[0].cpuPercent, 1e-9)
    }

    @Test fun newProcessUsesAllItsTicks() {
        val t = CpuTracker()
        t.update(RawSnapshot(sys(1000, 800), emptyList()))
        val s = t.update(RawSnapshot(sys(2000, 1500), listOf(proc(7, 25))))
        assertEquals(2.5, s.processes[0].cpuPercent, 1e-9)
    }
}
