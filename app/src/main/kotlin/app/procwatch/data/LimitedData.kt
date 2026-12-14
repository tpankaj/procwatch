package app.procwatch.data

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

data class UsageRow(val packageName: String, val label: String, val foregroundMs: Long, val foregroundServiceMs: Long, val lastUsedMs: Long)

data class LimitedSnapshot(
    val memTotalKb: Long,
    val memAvailableKb: Long,
    val lowMemory: Boolean,
    val hasUsageAccess: Boolean,
    /** Apps used in the last 24 h, most screen time first. */
    val usage: List<UsageRow>,
)

/** What a normal app can still see without Shizuku: device memory and per-app screen time. */
object LimitedData {
    fun load(context: Context, packages: PackageInfoCache): LimitedSnapshot {
        val am = context.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        val access = hasUsageAccess(context)
        val usage = if (!access) {
            emptyList()
        } else {
            val usm = context.getSystemService(UsageStatsManager::class.java)
            val end = System.currentTimeMillis()
            usm.queryAndAggregateUsageStats(end - DAY_MS, end).values
                .filter { it.totalTimeInForeground > 0 || it.totalTimeForegroundServiceUsed > 0 }
                .map {
                    UsageRow(it.packageName, packages.label(it.packageName), it.totalTimeInForeground, it.totalTimeForegroundServiceUsed, it.lastTimeUsed)
                }
                .sortedByDescending { it.foregroundMs }
        }
        return LimitedSnapshot(mi.totalMem / 1024, mi.availMem / 1024, mi.lowMemory, access, usage)
    }

    @Suppress("DEPRECATION") // unsafeCheckOpNoThrow is the call that works across Android 14–16
    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
            AppOpsManager.MODE_ALLOWED
    }

    private const val DAY_MS = 24 * 60 * 60 * 1000L
}
