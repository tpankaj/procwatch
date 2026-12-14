package app.procwatch.core.parse

data class CpuTime(val userMs: Long, val systemMs: Long) {
    val totalMs: Long get() = userMs + systemMs
}

/** CPU time per uid since the battery stats were last reset (the last full charge). */
data class BatteryCpu(
    /** Wall-clock time (epoch ms) the stats start from, if reported. */
    val sinceEpochMs: Long?,
    val perUid: Map<Int, CpuTime>,
    /** uid -> package names, as listed by batterystats itself. */
    val uidPackages: Map<Int, List<String>>,
)

/**
 * Parses `dumpsys batterystats -c` (the comma-separated "checkin" format). Only rows of the
 * "l" (since last charge) category are used. Relevant rows:
 *   9,0,i,uid,<uid>,<package>
 *   9,0,l,bt,<startCount>,<batteryRealtime>,<batteryUptime>,<totalRealtime>,<totalUptime>,<startClockTime>,...
 *   9,<uid>,l,cpu,<userMs>,<systemMs>,<power>
 */
object BatteryStatsParser {
    fun parse(text: String): BatteryCpu {
        var since: Long? = null
        val cpu = HashMap<Int, CpuTime>()
        val pkgs = HashMap<Int, MutableList<String>>()
        for (line in text.lineSequence()) {
            val f = line.split(',')
            if (f.size < 5) continue
            when {
                f[2] == "i" && f[3] == "uid" && f.size >= 6 ->
                    f[4].toIntOrNull()?.let { pkgs.getOrPut(it) { ArrayList() } += f[5] }
                f[2] == "l" && f[3] == "bt" && f.size >= 10 ->
                    since = f[9].toLongOrNull()?.takeIf { it > 0 }
                f[2] == "l" && f[3] == "cpu" && f.size >= 6 -> {
                    val uid = f[1].toIntOrNull() ?: continue
                    val user = f[4].toLongOrNull() ?: continue
                    val sys = f[5].toLongOrNull() ?: continue
                    val prev = cpu[uid]
                    cpu[uid] = if (prev == null) CpuTime(user, sys) else CpuTime(prev.userMs + user, prev.systemMs + sys)
                }
            }
        }
        return BatteryCpu(since, cpu, pkgs)
    }
}
