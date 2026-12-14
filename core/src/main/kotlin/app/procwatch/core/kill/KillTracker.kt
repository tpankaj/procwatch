package app.procwatch.core.kill

import app.procwatch.core.aggregate.UsageGroup
import app.procwatch.core.model.TICKS_PER_SECOND

enum class StopAction { STOP_BACKGROUND, FORCE_STOP }

/** What happened to an app after it was last stopped. */
sealed interface StopOutcome {
    /** No sample taken since the stop. */
    data object Pending : StopOutcome
    /** No process of the app is running. */
    data object Gone : StopOutcome
    /** Processes from before the stop are still alive (Android refused, e.g. "Stop background" on a busy app). */
    data object Survived : StopOutcome
    /** A new process started after the stop. */
    data class Restarted(val afterSeconds: Long) : StopOutcome
}

data class StopRecord(
    val packageName: String,
    val action: StopAction,
    /** Boot-time clock (elapsedRealtime) of the stop, in ticks, comparable with process start times. */
    val atTicks: Long,
    val stops: Int,
    /** How many stops were followed by the app coming back. */
    val restarts: Int,
    val outcome: StopOutcome,
    internal val before: Set<Long>,
)

/**
 * Remembers apps stopped during this session and works out from later samples whether they
 * actually went away and whether they started again on their own.
 */
class KillTracker {
    private val records = LinkedHashMap<String, StopRecord>()

    val all: Map<String, StopRecord> get() = records

    /** Call right after stopping [group]; [nowTicks] = elapsedRealtime / 10. */
    fun recordStop(group: UsageGroup, action: StopAction, nowTicks: Long) {
        val pkg = group.packageName ?: return
        val prev = records[pkg]
        records[pkg] = StopRecord(
            packageName = pkg,
            action = action,
            atTicks = nowTicks,
            stops = (prev?.stops ?: 0) + 1,
            restarts = prev?.restarts ?: 0,
            outcome = StopOutcome.Pending,
            before = group.processes.mapTo(HashSet()) { identity(it.process.pid, it.process.startTime) },
        )
    }

    /** Updates every record from the latest grouped sample. Returns records whose outcome changed. */
    fun update(groups: List<UsageGroup>): List<StopRecord> {
        if (records.isEmpty()) return emptyList()
        val byPkg = groups.filter { it.packageName != null }.associateBy { it.packageName!! }
        val changed = ArrayList<StopRecord>()
        for ((pkg, rec) in records.entries.toList()) {
            val procs = byPkg[pkg]?.processes?.map { it.process } ?: emptyList()
            val survivors = procs.any { identity(it.pid, it.startTime) in rec.before }
            val newcomers = procs.filter { identity(it.pid, it.startTime) !in rec.before && it.startTime >= rec.atTicks - 1 }
            val outcome = when {
                newcomers.isNotEmpty() -> StopOutcome.Restarted(
                    ((newcomers.minOf { it.startTime } - rec.atTicks) / TICKS_PER_SECOND).coerceAtLeast(0),
                )
                survivors -> StopOutcome.Survived
                else -> StopOutcome.Gone
            }
            // Once an app came back, keep that outcome until it's stopped again.
            if (rec.outcome is StopOutcome.Restarted || outcome == rec.outcome) continue
            val restarts = rec.restarts + if (outcome is StopOutcome.Restarted) 1 else 0
            val updated = rec.copy(outcome = outcome, restarts = restarts)
            records[pkg] = updated
            changed += updated
        }
        return changed
    }

    private fun identity(pid: Int, startTime: Long): Long = (startTime shl 22) xor pid.toLong()
}
