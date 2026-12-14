package app.procwatch.core.calc

import app.procwatch.core.model.RawProcess
import app.procwatch.core.model.RawSnapshot
import app.procwatch.core.model.SystemStats

data class ProcessUsage(
    val process: RawProcess,
    /** Share of the whole device's CPU capacity (all cores) used since the previous sample. */
    val cpuPercent: Double,
)

data class Sample(
    val system: SystemStats,
    /** Busy share of all cores since the previous sample; null on the first sample. */
    val deviceCpuPercent: Double?,
    val processes: List<ProcessUsage>,
    /** True when there was no previous sample, so every CPU % is still 0. */
    val isFirst: Boolean,
)

/**
 * Turns successive cumulative tick counters into CPU percentages. Processes are matched by
 * (pid, start time), so a recycled pid is treated as a new process rather than a huge delta.
 */
class CpuTracker {
    private var prevSystem: SystemStats? = null
    private var prevProcs: Map<Int, RawProcess> = emptyMap()

    fun update(snapshot: RawSnapshot): Sample {
        val prevSys = prevSystem
        val totalDelta = prevSys?.let { snapshot.system.totalTicks - it.totalTicks } ?: 0L
        val deviceCpu = if (prevSys != null && totalDelta > 0) {
            val idleDelta = snapshot.system.idleTicks - prevSys.idleTicks
            ((totalDelta - idleDelta) * 100.0 / totalDelta).coerceIn(0.0, 100.0)
        } else null

        val usages = snapshot.processes.map { p ->
            val pct = if (prevSys == null || totalDelta <= 0) 0.0 else {
                val before = prevProcs[p.pid]
                // A process we haven't seen started after the previous sample: all its ticks are new.
                val baseTicks = if (before != null && before.startTime == p.startTime) before.cpuTicks else 0L
                ((p.cpuTicks - baseTicks).coerceAtLeast(0) * 100.0 / totalDelta).coerceIn(0.0, 100.0)
            }
            ProcessUsage(p, pct)
        }

        prevSystem = snapshot.system
        prevProcs = snapshot.processes.associateBy { it.pid }
        return Sample(snapshot.system, deviceCpu, usages, isFirst = prevSys == null)
    }
}
