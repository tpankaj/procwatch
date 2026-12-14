package app.procwatch.core.parse

/** One process from the "Per-Package Stats" section of `dumpsys procstats --hours N`. */
data class ProcStatsProcess(
    val packageName: String,
    val processName: String,
    /** % of the window the process was running at all. */
    val runPercent: Double,
    /** % of the window it was the top (on-screen) app. */
    val topPercent: Double,
    val pssMinKb: Long?,
    val pssAvgKb: Long?,
    val pssMaxKb: Long?,
)

/** Memory use of one app over the window, combined from its processes. */
data class AppMemoryHistory(
    val packageName: String,
    /** % of the window any of its processes ran (the longest-running process). */
    val runPercent: Double,
    val topPercent: Double,
    /** Average PSS across the whole window (each process weighted by how long it ran). */
    val avgPssKb: Long,
    /** Sum of each process's peak PSS: an upper bound for the app's peak. */
    val peakPssKb: Long,
    val processes: List<ProcStatsProcess>,
)

data class ProcStatsReport(val hours: Int?, val apps: List<AppMemoryHistory>)

object ProcStatsParser {
    private val HOURS = Regex("""AGGREGATED OVER LAST (\d+) HOURS""")
    private val ENTITY = Regex("""^(\s*)\* (\S+) / (u\d+\S*|\d+) / v\S*:?\s*$""")
    private val STATE = Regex("""^\s+([A-Za-z() ]+?):\s+([\d.]+)%(?:\s+\((.*)\))?\s*$""")
    private val SIZE = Regex("""([\d.]+)\s*(B|KB|MB|GB|TB|K|M|G)""")

    fun parse(text: String): ProcStatsReport {
        val hours = HOURS.find(text)?.groupValues?.get(1)?.toIntOrNull()
        val procs = ArrayList<ProcStatsProcess>()
        var inSection = false
        var pkg: String? = null
        var pkgIndent = -1
        var proc: String? = null
        var run = 0.0
        var top = 0.0
        var pss: Triple<Long, Long, Long>? = null

        fun flush() {
            val p = pkg
            val name = proc
            if (p != null && name != null) {
                procs += ProcStatsProcess(p, name, run, top, pss?.first, pss?.second, pss?.third)
            }
            proc = null; run = 0.0; top = 0.0; pss = null
        }

        for (line in text.lineSequence()) {
            if (!inSection) {
                if (line.startsWith("Per-Package Stats")) inSection = true
                continue
            }
            if (line.isNotBlank() && !line[0].isWhitespace()) break // next top-level section
            val entity = ENTITY.find(line)
            if (entity != null) {
                val indent = entity.groupValues[1].length
                if (pkg == null || indent <= pkgIndent) {
                    flush()
                    pkg = entity.groupValues[2]
                    pkgIndent = indent
                } else {
                    flush()
                    proc = entity.groupValues[2]
                }
                continue
            }
            if (line.trimStart().startsWith("* ")) {
                flush() // a service/receiver entry: its lines don't belong to a process
                continue
            }
            if (proc == null) continue
            val st = STATE.find(line) ?: continue
            val pct = st.groupValues[2].toDoubleOrNull() ?: continue
            when (st.groupValues[1].trim()) {
                "TOTAL" -> {
                    run = pct
                    pss = parseTriple(st.groupValues[3])
                }
                "Top" -> top = pct
            }
        }
        flush()

        val apps = procs.groupBy { it.packageName }.map { (p, ps) ->
            AppMemoryHistory(
                packageName = p,
                runPercent = ps.maxOf { it.runPercent },
                topPercent = ps.maxOf { it.topPercent },
                avgPssKb = ps.sumOf { (it.pssAvgKb ?: 0) * it.runPercent / 100.0 }.toLong(),
                peakPssKb = ps.sumOf { it.pssMaxKb ?: 0 },
                processes = ps,
            )
        }
        return ProcStatsReport(hours, apps)
    }

    /** "79MB-91MB-104MB/62MB-…" -> first (PSS) min, avg, max in kB. */
    private fun parseTriple(s: String): Triple<Long, Long, Long>? {
        if (s.isBlank()) return null
        val parts = s.substringBefore('/').substringBefore(" over").split('-')
        if (parts.size != 3) return null
        val v = parts.map { toKb(it) ?: return null }
        return Triple(v[0], v[1], v[2])
    }

    internal fun toKb(s: String): Long? {
        val m = SIZE.find(s.trim()) ?: return null
        val n = m.groupValues[1].toDoubleOrNull() ?: return null
        val kb = when (m.groupValues[2]) {
            "B" -> n / 1024
            "KB", "K" -> n
            "MB", "M" -> n * 1024
            "GB", "G" -> n * 1024 * 1024
            "TB" -> n * 1024 * 1024 * 1024
            else -> return null
        }
        return kb.toLong()
    }
}
