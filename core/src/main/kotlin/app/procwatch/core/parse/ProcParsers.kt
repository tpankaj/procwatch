package app.procwatch.core.parse

/** Parsed fields of /proc/<pid>/stat that we need. */
data class PidStat(
    val pid: Int,
    val comm: String,
    val ppid: Int,
    val cpuTicks: Long,
    val startTime: Long,
    val isKernelThread: Boolean,
)

data class PidStatus(val uid: Int, val rssKb: Long, val swapKb: Long)

data class CpuTotals(val totalTicks: Long, val idleTicks: Long, val cpuCount: Int)

object ProcParsers {
    private const val PF_KTHREAD = 0x00200000L

    /** Parses the aggregate "cpu" line and counts the per-core "cpuN" lines of /proc/stat. */
    fun parseProcStat(text: String): CpuTotals {
        var total = 0L
        var idle = 0L
        var cores = 0
        for (line in text.lineSequence()) {
            if (line.startsWith("cpu ")) {
                // user nice system idle iowait irq softirq steal [guest guest_nice]
                // guest time is already counted in user/nice, so only the first 8 are summed.
                val f = line.substring(4).trim().split(WS).map { it.toLong() }
                total = f.take(8).sum()
                idle = f[3] + f.getOrElse(4) { 0L }
            } else if (line.startsWith("cpu") && line.length > 3 && line[3].isDigit()) {
                cores++
            }
        }
        return CpuTotals(total, idle, cores.coerceAtLeast(1))
    }

    /** Returns /proc/meminfo as key -> value in kB. */
    fun parseMeminfo(text: String): Map<String, Long> {
        val out = HashMap<String, Long>()
        for (line in text.lineSequence()) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val value = line.substring(colon + 1).trim().split(WS).firstOrNull()?.toLongOrNull() ?: continue
            out[line.substring(0, colon)] = value
        }
        return out
    }

    /**
     * Parses /proc/<pid>/stat. The command name is wrapped in parentheses and may itself contain
     * spaces or parentheses, so everything after the *last* ')' is split into fields.
     */
    fun parsePidStat(text: String): PidStat? {
        val open = text.indexOf('(')
        val close = text.lastIndexOf(')')
        if (open < 0 || close < open) return null
        val pid = text.substring(0, open).trim().toIntOrNull() ?: return null
        val comm = text.substring(open + 1, close)
        // rest[0] is field 3 (state); field N is rest[N - 3].
        val rest = text.substring(close + 1).trim().split(WS)
        if (rest.size < 20) return null
        val ppid = rest[1].toInt()
        val flags = rest[6].toLong()
        val utime = rest[11].toLong()
        val stime = rest[12].toLong()
        val startTime = rest[19].toLong()
        return PidStat(pid, comm, ppid, utime + stime, startTime, flags and PF_KTHREAD != 0L)
    }

    /** Parses the real uid, VmRSS and VmSwap lines of /proc/<pid>/status. */
    fun parsePidStatus(text: String): PidStatus? {
        var uid = -1
        var rss = 0L
        var swap = 0L
        for (line in text.lineSequence()) {
            when {
                line.startsWith("Uid:") -> uid = line.substring(4).trim().split(WS)[0].toInt()
                line.startsWith("VmRSS:") -> rss = kb(line)
                line.startsWith("VmSwap:") -> swap = kb(line)
            }
        }
        return if (uid < 0) null else PidStatus(uid, rss, swap)
    }

    /** First NUL-separated argument of /proc/<pid>/cmdline, or null when it is empty. */
    fun parseCmdline(bytes: ByteArray): String? {
        val end = bytes.indexOf(0.toByte()).let { if (it < 0) bytes.size else it }
        val s = String(bytes, 0, end, Charsets.UTF_8).trim()
        return s.ifEmpty { null }
    }

    private fun kb(line: String): Long =
        line.substringAfter(':').trim().split(WS).firstOrNull()?.toLongOrNull() ?: 0L

    private val WS = Regex("\\s+")
}
