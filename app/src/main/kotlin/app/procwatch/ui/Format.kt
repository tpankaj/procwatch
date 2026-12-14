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
