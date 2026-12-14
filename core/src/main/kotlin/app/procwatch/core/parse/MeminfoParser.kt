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

/**
 * Android's own whole-device RAM breakdown: the summary at the end of a plain `dumpsys meminfo`
 * ("Total RAM / Free RAM / Used RAM / Lost RAM / ZRAM"). All values in kB.
 */
data class RamSummary(
    val totalKb: Long,
    /** PSS of cached app processes: kept for quick relaunch, killed first when memory is needed. */
    val cachedPssKb: Long,
    /** Kernel file cache that can be dropped on demand. */
    val cachedKernelKb: Long,
    val freeKb: Long,
    /** PSS of every process that is not cached. */
    val usedPssKb: Long,
    /** Kernel memory: slab, page tables, stacks, vmalloc and so on. */
    val kernelKb: Long,
    /** Memory Android can't attribute to anything: mostly GPU, drivers and hardware buffers. */
    val lostKb: Long,
    /** Physical RAM holding compressed swap. */
    val zramPhysicalKb: Long,
    /** GPU memory, when this Android version reports it separately. */
    val gpuKb: Long? = null,
)

object MeminfoParser {
    private val KB = Regex("""(-?[\d,]+)K""")
    private val PART = Regex("""([\d,]+)K\s+([a-z][a-z ]*?)\s*(?=\+|\))""")

    /** Parses the RAM summary of a plain `dumpsys meminfo`; null if it isn't there. */
    fun parseRamSummary(text: String): RamSummary? {
        val lines = HashMap<String, String>()
        for (line in text.lineSequence()) {
            val t = line.trim()
            val colon = t.indexOf(':')
            if (colon <= 0) continue
            val label = t.substring(0, colon)
            if (label in SUMMARY_LABELS && label !in lines) lines[label] = t.substring(colon + 1)
        }
        fun first(label: String): Long? = lines[label]?.let { KB.find(it) }?.let { num(it.groupValues[1]) }
        fun parts(label: String): Map<String, Long> = lines[label]
            ?.let { rest -> PART.findAll(rest).associate { it.groupValues[2].trim() to num(it.groupValues[1]) } }
            ?: emptyMap()

        val total = first("Total RAM") ?: return null
        val free = parts("Free RAM")
        val used = parts("Used RAM")
        return RamSummary(
            totalKb = total,
            cachedPssKb = free["cached pss"] ?: 0,
            cachedKernelKb = free["cached kernel"] ?: 0,
            freeKb = free["free"] ?: 0,
            usedPssKb = used["used pss"] ?: 0,
            kernelKb = used["kernel"] ?: 0,
            lostKb = first("Lost RAM")?.coerceAtLeast(0) ?: 0,
            zramPhysicalKb = first("ZRAM") ?: 0,
            gpuKb = first("GPU"),
        )
    }

    private fun num(s: String) = s.replace(",", "").toLong()

    private val SUMMARY_LABELS = setOf("Total RAM", "Free RAM", "Used RAM", "Lost RAM", "ZRAM", "GPU")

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
