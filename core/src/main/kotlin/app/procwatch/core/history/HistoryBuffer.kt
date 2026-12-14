package app.procwatch.core.history

data class Point(val timeMs: Long, val cpuPercent: Double, val memoryKb: Long)

/**
 * Recent samples per group and for the whole device, kept in memory while the app is open.
 * Thread-safe: one writer (the sampler) and readers on the UI thread.
 */
class HistoryBuffer(private val keepMs: Long = 15 * 60_000L) {
    private val series = HashMap<String, ArrayDeque<Point>>()
    private val device = ArrayDeque<Point>()

    @Synchronized
    fun add(timeMs: Long, deviceCpu: Double, deviceMemKb: Long, groups: Map<String, Pair<Double, Long>>) {
        device.addLast(Point(timeMs, deviceCpu, deviceMemKb))
        for ((key, v) in groups) {
            series.getOrPut(key) { ArrayDeque() }.addLast(Point(timeMs, v.first, v.second))
        }
        val cutoff = timeMs - keepMs
        while (device.isNotEmpty() && device.first().timeMs < cutoff) device.removeFirst()
        val it = series.values.iterator()
        while (it.hasNext()) {
            val q = it.next()
            while (q.isNotEmpty() && q.first().timeMs < cutoff) q.removeFirst()
            if (q.isEmpty()) it.remove()
        }
    }

    @Synchronized
    fun series(key: String): List<Point> = series[key]?.toList() ?: emptyList()

    @Synchronized
    fun device(): List<Point> = device.toList()

    /** Average CPU % of [key] over the last [windowMs], and how much of the window has data. */
    @Synchronized
    fun averageCpu(key: String, nowMs: Long, windowMs: Long): Pair<Double, Long>? {
        val q = series[key] ?: return null
        val pts = q.filter { it.timeMs >= nowMs - windowMs }
        if (pts.isEmpty()) return null
        return pts.sumOf { it.cpuPercent } / pts.size to (nowMs - pts.first().timeMs)
    }

    @Synchronized
    fun clear() {
        series.clear()
        device.clear()
    }
}
