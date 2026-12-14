package app.procwatch.core.model

/** Device-wide counters read from /proc/stat and /proc/meminfo. CPU values are in clock ticks (USER_HZ). */
data class SystemStats(
    val totalTicks: Long,
    val idleTicks: Long,
    val cpuCount: Int,
    val memTotalKb: Long,
    val memAvailableKb: Long,
    val swapTotalKb: Long,
    val swapFreeKb: Long,
)

/** One process as read from /proc/<pid>. [cpuTicks] is utime + stime since the process started. */
data class RawProcess(
    val pid: Int,
    val ppid: Int,
    val uid: Int,
    val name: String,
    val startTime: Long,
    val cpuTicks: Long,
    val rssKb: Long,
    val swapKb: Long,
    val isKernelThread: Boolean,
    /** /proc/<pid>/oom_score_adj: Android's importance ranking for the process (see [ProcState]). */
    val oomAdj: Int = OOM_ADJ_UNKNOWN,
)

const val OOM_ADJ_UNKNOWN = Int.MIN_VALUE

data class RawSnapshot(
    val system: SystemStats,
    val processes: List<RawProcess>,
)

/** Linux USER_HZ: the unit of every tick counter in /proc. Fixed at 100 on Android. */
const val TICKS_PER_SECOND = 100L
