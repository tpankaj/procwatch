package app.procwatch.core.aggregate

import app.procwatch.core.calc.ProcessUsage
import app.procwatch.core.model.OOM_ADJ_UNKNOWN
import app.procwatch.core.model.ProcState

enum class GroupKind { APP, SYSTEM_PROCESS, KERNEL }

/** Looks up installed packages. Implemented with PackageManager in the app; faked in tests. */
interface PackageResolver {
    fun isInstalled(packageName: String): Boolean
    fun packagesForUid(uid: Int): List<String>
    fun label(packageName: String): String
}

data class UsageGroup(
    /** Stable id for list keys and expansion state. */
    val key: String,
    val kind: GroupKind,
    val packageName: String?,
    val label: String,
    val processes: List<ProcessUsage>,
) {
    val cpuPercent: Double = processes.sumOf { it.cpuPercent }
    val rssKb: Long = processes.sumOf { it.process.rssKb }
    val cpuTicks: Long = processes.sumOf { it.process.cpuTicks }

    /** The most important state among the group's processes. */
    val state: ProcState = when (kind) {
        GroupKind.KERNEL -> ProcState.KERNEL
        GroupKind.SYSTEM_PROCESS -> ProcState.SYSTEM
        GroupKind.APP -> processes.map { it.process.oomAdj }.filter { it != OOM_ADJ_UNKNOWN }.minOrNull()
            ?.let(ProcState::fromAdj) ?: ProcState.UNKNOWN
    }

    /** Uses no CPU right now and is either cached or a system process: hidden by "Hide idle". */
    val isIdle: Boolean
        get() = cpuPercent < IDLE_CPU_PERCENT &&
            (kind != GroupKind.APP || state == ProcState.CACHED || state == ProcState.UNKNOWN)

    companion object {
        const val IDLE_CPU_PERCENT = 0.1
    }
}

/** Groups processes into one row per app; non-app processes stay one row each; kernel threads share one row. */
object Aggregator {
    private const val FIRST_APP_ID = 10_000
    private const val LAST_APP_ID = 19_999
    private const val PER_USER_RANGE = 100_000

    fun group(processes: List<ProcessUsage>, resolver: PackageResolver): List<UsageGroup> {
        val apps = LinkedHashMap<String, MutableList<ProcessUsage>>()
        val kernel = ArrayList<ProcessUsage>()
        val singles = ArrayList<UsageGroup>()

        for (u in processes) {
            val p = u.process
            if (p.isKernelThread) { kernel += u; continue }
            val pkg = packageFor(p.name, p.uid, resolver)
            if (pkg != null) {
                apps.getOrPut(pkg) { ArrayList() } += u
            } else {
                singles += UsageGroup("pid:${p.pid}", GroupKind.SYSTEM_PROCESS, null, displayName(p.name), listOf(u))
            }
        }

        val out = ArrayList<UsageGroup>(apps.size + singles.size + 1)
        apps.forEach { (pkg, procs) -> out += UsageGroup("pkg:$pkg", GroupKind.APP, pkg, resolver.label(pkg), procs) }
        out += singles
        if (kernel.isNotEmpty()) out += UsageGroup("kernel", GroupKind.KERNEL, null, "Kernel threads", kernel)
        return out
    }

    /**
     * Android names app processes after their package ("com.foo" or "com.foo:remote"), which also
     * covers isolated/sandboxed processes (e.g. Chrome renderers) that run under a separate uid.
     * Otherwise fall back to the uid's packages for ordinary app uids.
     */
    internal fun packageFor(name: String, uid: Int, resolver: PackageResolver): String? {
        if (!name.startsWith("/")) {
            val prefix = name.substringBefore(':')
            if (prefix.isNotEmpty() && resolver.isInstalled(prefix)) return prefix
        }
        val appId = uid % PER_USER_RANGE
        if (appId in FIRST_APP_ID..LAST_APP_ID) {
            return resolver.packagesForUid(uid).minOrNull()
        }
        return null
    }

    /** "/system/bin/surfaceflinger" -> "surfaceflinger". */
    fun displayName(name: String): String = if (name.startsWith("/")) name.substringAfterLast('/') else name
}
