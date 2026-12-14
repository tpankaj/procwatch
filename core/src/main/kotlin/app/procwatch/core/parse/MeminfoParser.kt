package app.procwatch.core.parse

/** Memory breakdown of one process from `dumpsys meminfo <pid>` ("App Summary"), in kB of PSS. */
data class MemoryBreakdown(
    val javaHeapKb: Long = 0,
    val nativeHeapKb: Long = 0,
    val codeKb: Long = 0,
    val stackKb: Long = 0,
    val graphicsKb: Long = 0,
    val privateOtherKb: Long = 0,
    val systemKb: Long = 0,
    val totalPssKb: Long = 0,
    val totalSwapPssKb: Long = 0,
) {
    operator fun plus(o: MemoryBreakdown) = MemoryBreakdown(
        javaHeapKb + o.javaHeapKb, nativeHeapKb + o.nativeHeapKb, codeKb + o.codeKb, stackKb + o.stackKb,
        graphicsKb + o.graphicsKb, privateOtherKb + o.privateOtherKb, systemKb + o.systemKb,
        totalPssKb + o.totalPssKb, totalSwapPssKb + o.totalSwapPssKb,
    )
}

object MeminfoParser {
    private val PSS_LINE = Regex("""^\s*([\d,]+)K: .*\(pid (\d+)""")
    private val SUMMARY_LINE = Regex("""^\s*([A-Za-z ]+):\s+(\d+)""")
    private val TOTAL_PSS = Regex("""TOTAL PSS:\s+(\d+)""")
    private val TOTAL_OLD = Regex("""^\s*TOTAL:\s+(\d+)""")
    private val TOTAL_SWAP = Regex("""TOTAL SWAP(?: PSS)?:\s+(\d+)""")

    /** pid -> PSS kB from the "Total PSS by process:" section of a plain `dumpsys meminfo`. */
    fun parsePssByProcess(text: String): Map<Int, Long> {
        val out = HashMap<Int, Long>()
        var inSection = false
        for (line in text.lineSequence()) {
            val t = line.trim()
            if (!inSection) {
                if (t.startsWith("Total PSS by process")) inSection = true
                continue
            }
            if (t.isEmpty()) break
            val m = PSS_LINE.find(line) ?: continue
            out[m.groupValues[2].toInt()] = m.groupValues[1].replace(",", "").toLong()
        }
        return out
    }

    /** Parses the "App Summary" block of `dumpsys meminfo <pid>`; null if it isn't there. */
    fun parseAppSummary(text: String): MemoryBreakdown? {
        val start = text.indexOf("App Summary")
        if (start < 0) return null
        var b = MemoryBreakdown()
        var sawTotal = false
        for (line in text.substring(start).lineSequence().drop(1)) {
            TOTAL_PSS.find(line)?.let { b = b.copy(totalPssKb = it.groupValues[1].toLong()); sawTotal = true }
                ?: TOTAL_OLD.find(line)?.let { b = b.copy(totalPssKb = it.groupValues[1].toLong()); sawTotal = true }
            TOTAL_SWAP.find(line)?.let { b = b.copy(totalSwapPssKb = it.groupValues[1].toLong()) }
            if (sawTotal) break
            val m = SUMMARY_LINE.find(line) ?: continue
            val v = m.groupValues[2].toLong()
            b = when (m.groupValues[1].trim()) {
                "Java Heap" -> b.copy(javaHeapKb = v)
                "Native Heap" -> b.copy(nativeHeapKb = v)
                "Code" -> b.copy(codeKb = v)
                "Stack" -> b.copy(stackKb = v)
                "Graphics" -> b.copy(graphicsKb = v)
                "Private Other" -> b.copy(privateOtherKb = v)
                "System" -> b.copy(systemKb = v)
                else -> b
            }
        }
        return if (sawTotal) b else null
    }
}
