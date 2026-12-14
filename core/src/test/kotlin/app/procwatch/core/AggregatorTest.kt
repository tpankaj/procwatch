package app.procwatch.core

import app.procwatch.core.aggregate.Aggregator
import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.aggregate.PackageResolver
import app.procwatch.core.calc.ProcessUsage
import app.procwatch.core.model.RawProcess
import org.junit.Assert.assertEquals
import org.junit.Test

class AggregatorTest {
    private val resolver = object : PackageResolver {
        val installed = setOf("com.android.chrome", "com.foo", "com.android.settings")
        override fun isInstalled(packageName: String) = packageName in installed
        override fun packagesForUid(uid: Int) = when (uid) {
            10050 -> listOf("com.foo")
            10060 -> listOf("com.shared.b", "com.shared.a")
            else -> emptyList()
        }
        override fun label(packageName: String) = packageName.substringAfterLast('.').uppercase()
    }

    private fun u(pid: Int, name: String, uid: Int, cpu: Double, rss: Long = 100, kthread: Boolean = false) =
        ProcessUsage(RawProcess(pid, 1, uid, name, 1, 10, rss, 0, kthread), cpu)

    @Test fun groupsByPackageIncludingIsolatedAndSystemUidApps() {
        val groups = Aggregator.group(
            listOf(
                u(1, "com.android.chrome", 10100, 1.0),
                u(2, "com.android.chrome:sandboxed_process0:org.chromium.X", 99001, 2.0), // isolated uid
                u(3, "com.android.settings", 1000, 0.5), // app running as the system uid
                u(4, "/system/bin/surfaceflinger", 1000, 3.0),
                u(5, "kswapd0", 0, 4.0, rss = 0, kthread = true),
                u(6, "kworker/0:1", 0, 1.0, rss = 0, kthread = true),
                u(7, "worker_proc", 10050, 0.1), // name isn't a package: resolved by uid
            ),
            resolver,
        )
        val byKey = groups.associateBy { it.key }
        val chrome = byKey.getValue("pkg:com.android.chrome")
        assertEquals(2, chrome.processes.size)
        assertEquals(3.0, chrome.cpuPercent, 1e-9)
        assertEquals(200L, chrome.rssKb)
        assertEquals(GroupKind.APP, byKey.getValue("pkg:com.android.settings").kind)
        assertEquals("surfaceflinger", byKey.getValue("pid:4").label)
        assertEquals(GroupKind.SYSTEM_PROCESS, byKey.getValue("pid:4").kind)
        assertEquals(5.0, byKey.getValue("kernel").cpuPercent, 1e-9)
        assertEquals("pkg:com.foo", groups.first { 7 in it.processes.map { p -> p.process.pid } }.key)
    }

    @Test fun sharedUidPicksStableFirstPackage() {
        assertEquals("com.shared.a", Aggregator.packageFor("shared_worker", 10060, resolver))
    }

    @Test fun secondaryUserUidStillCountsAsApp() {
        // uid 1010050 = user 10, appId 10050
        val r = object : PackageResolver by resolver {
            override fun packagesForUid(uid: Int) = if (uid == 1010050) listOf("com.foo") else emptyList()
        }
        assertEquals("com.foo", Aggregator.packageFor("bg", 1010050, r))
    }

    @Test fun nativeDaemonIsNotAnApp() {
        assertEquals(null, Aggregator.packageFor("/vendor/bin/hw/android.hardware.x", 1000, resolver))
    }
}
