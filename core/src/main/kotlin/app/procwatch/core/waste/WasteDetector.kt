package app.procwatch.core.waste

import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.aggregate.UsageGroup
import app.procwatch.core.history.HistoryBuffer
import app.procwatch.core.kill.StopRecord
import app.procwatch.core.model.ProcState
import app.procwatch.core.model.SystemStats

data class WasteThresholds(
    /** Average CPU (share of the whole device) that counts as a background hog. */
    val backgroundCpuPercent: Double = 5.0,
    val windowMs: Long = 2 * 60_000L,
    /** Minimum history before judging, so one spike right after opening doesn't count. */
    val minDataMs: Long = 60_000L,
    val restartCount: Int = 2,
    val memoryMb: Long = 500,
    /** "Memory pressure" = MemAvailable below this share of MemTotal. */
    val lowMemoryFraction: Double = 0.10,
)

sealed interface WasteReason {
    data class BackgroundCpu(val avgPercent: Double, val windowSeconds: Long) : WasteReason
    data class RestartChurn(val restarts: Int) : WasteReason
    data class MemoryHog(val memoryKb: Long) : WasteReason
}

/** Flags apps that are actually wasteful, rather than merely present in memory. */
object WasteDetector {
    fun detect(
        groups: List<UsageGroup>,
        memoryKb: (UsageGroup) -> Long,
        history: HistoryBuffer,
        stops: Map<String, StopRecord>,
        system: SystemStats,
        nowMs: Long,
        t: WasteThresholds,
    ): Map<String, List<WasteReason>> {
        val lowMemory = system.memTotalKb > 0 && system.memAvailableKb < system.memTotalKb * t.lowMemoryFraction
        val out = HashMap<String, List<WasteReason>>()
        for (g in groups) {
            if (g.kind != GroupKind.APP) continue
            val reasons = ArrayList<WasteReason>(1)
            if (g.state != ProcState.ON_SCREEN) {
                history.averageCpu(g.key, nowMs, t.windowMs)?.let { (avg, covered) ->
                    if (covered >= t.minDataMs && avg >= t.backgroundCpuPercent) {
                        reasons += WasteReason.BackgroundCpu(avg, covered / 1000)
                    }
                }
            }
            val restarts = g.packageName?.let { stops[it]?.restarts } ?: 0
            if (restarts >= t.restartCount) reasons += WasteReason.RestartChurn(restarts)
            val mem = memoryKb(g)
            if (lowMemory && g.state != ProcState.ON_SCREEN && mem >= t.memoryMb * 1024) {
                reasons += WasteReason.MemoryHog(mem)
            }
            if (reasons.isNotEmpty()) out[g.key] = reasons
        }
        return out
    }
}
