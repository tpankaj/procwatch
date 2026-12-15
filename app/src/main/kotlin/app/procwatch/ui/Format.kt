package app.procwatch.ui

import app.procwatch.core.model.TICKS_PER_SECOND
import java.util.Locale

object Format {
    fun memory(kb: Long): String = when {
        kb >= 1024L * 1024 -> String.format(Locale.US, "%.1f GB", kb / (1024.0 * 1024))
        kb >= 1024 -> String.format(Locale.US, "%.0f MB", kb / 1024.0)
        else -> "$kb KB"
    }

    fun percent(p: Double): String = when {
        p < 0.05 -> "0%"
        p < 10 -> String.format(Locale.US, "%.1f%%", p)
        else -> String.format(Locale.US, "%.0f%%", p)
    }

    /** CPU time from clock ticks: "4.2s", "3m 07s", "2h 05m". */
    fun cpuTime(ticks: Long): String {
        val seconds = ticks.toDouble() / TICKS_PER_SECOND
        val whole = seconds.toLong()
        return when {
            seconds < 60 -> String.format(Locale.US, "%.1fs", seconds)
            whole < 3600 -> String.format(Locale.US, "%dm %02ds", whole / 60, whole % 60)
            else -> String.format(Locale.US, "%dh %02dm", whole / 3600, (whole % 3600) / 60)
        }
    }

    /** "45 s", "3 min", "1 h 05 min". */
    fun seconds(s: Long): String = when {
        s < 60 -> "$s s"
        s < 3600 -> "${s / 60} min"
        else -> String.format(Locale.US, "%d h %02d min", s / 3600, (s % 3600) / 60)
    }

    /** CPU time from milliseconds, same style as [cpuTime]. */
    fun cpuMs(ms: Long): String = cpuTime(ms * TICKS_PER_SECOND / 1000)

    /** "Today 08:12", "Yesterday 21:04" or "Dec 12, 21:04". */
    fun since(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val zone = java.time.ZoneId.systemDefault()
        val t = java.time.Instant.ofEpochMilli(epochMs).atZone(zone)
        val today = java.time.Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val time = t.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        return when (t.toLocalDate()) {
            today -> "today $time"
            today.minusDays(1) -> "yesterday $time"
            else -> t.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.getDefault()))
        }
    }

    /** "just now", "14 min ago", "3 h 05 min ago"; older than a day falls back to [since]. */
    fun ago(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val s = (nowMs - epochMs) / 1000
        return when {
            s < 60 -> "just now"
            s < 24 * 3600 -> "${seconds(s)} ago"
            else -> since(epochMs, nowMs)
        }
    }

    /** Android-style uid name: 10045 -> "u0_a45", 1000 -> "1000". */
    fun uid(uid: Int): String {
        val user = uid / 100_000
        val appId = uid % 100_000
        return when (appId) {
            in 10_000..19_999 -> "u${user}_a${appId - 10_000}"
            in 90_000..99_999 -> "u${user}_i${appId - 90_000}"
            else -> uid.toString()
        }
    }
}
