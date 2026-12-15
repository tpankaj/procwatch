package app.procwatch

import app.procwatch.core.parse.ProcStartParser
import app.procwatch.ui.DetailStarts
import app.procwatch.ui.StartsCard
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import app.procwatch.core.parse.RamSummary
import app.procwatch.ui.BULK_PRESELECT_KB
import app.procwatch.ui.BulkStopDialog
import app.procwatch.ui.PendingBulkStop
import app.procwatch.ui.RamBreakdownCard
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.procwatch.backend.ShizukuStatus
import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.aggregate.UsageGroup
import app.procwatch.core.calc.ProcessUsage
import app.procwatch.core.classify.DeviceRoles
import app.procwatch.core.classify.EssentialClassifier
import app.procwatch.core.classify.PackageFacts
import app.procwatch.core.kill.StopAction
import app.procwatch.core.model.RawProcess
import app.procwatch.core.model.SystemStats
import app.procwatch.core.parse.AppMemoryHistory
import app.procwatch.core.parse.CpuTime
import app.procwatch.core.waste.WasteReason
import app.procwatch.ui.AuditScreen
import app.procwatch.ui.ConfirmStopDialog
import app.procwatch.ui.CpuHistory
import app.procwatch.ui.CpuRow
import app.procwatch.ui.DetailScreen
import app.procwatch.ui.GroupUi
import app.procwatch.ui.HistoryScreen
import app.procwatch.ui.HistoryViewModel
import app.procwatch.ui.LimitedScreen
import app.procwatch.ui.Load
import app.procwatch.ui.Measurement
import app.procwatch.ui.MemoryHistory
import app.procwatch.ui.MemoryRow
import app.procwatch.ui.MonitorUi
import app.procwatch.ui.MonitorViewModel
import app.procwatch.ui.OverviewScreen
import app.procwatch.ui.PendingStop
import app.procwatch.ui.ProcessesScreen
import app.procwatch.ui.SettingsScreen
import app.procwatch.ui.SetupScreen
import app.procwatch.ui.theme.ProcWatchTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders each screen with fake data to PNGs in app/build/screenshots, to check layouts without a
 * device. Not an assertion-based test: it fails only if a screen crashes while rendering.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ProcWatchApp>()
    private val out = File("build/screenshots").apply { mkdirs() }

    /** Renders [content] and saves the top window (the activity, or a dialog when [dialog]) as a PNG. */
    private fun shoot(
        name: String,
        dialog: Boolean = false,
        settleMs: Long = 0,
        before: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        rule.setContent { ProcWatchTheme { content() } }
        rule.waitForIdle()
        before()
        rule.waitForIdle()
        if (settleMs > 0) {
            // Let background (Dispatchers.IO) loads finish, then let Compose apply them.
            Thread.sleep(settleMs)
            rule.waitForIdle()
        }
        val roots = rootViews()
        val view = if (dialog) roots.last() else roots.first()
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        if (dialog) canvas.drawColor(Color.DKGRAY)
        view.draw(canvas)
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** All window root views, oldest first (activity, then dialogs). */
    @Suppress("UNCHECKED_CAST")
    private fun rootViews(): List<View> {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val instance = wmg.getMethod("getInstance").invoke(null)
        val field = wmg.getDeclaredField("mViews").apply { isAccessible = true }
        return (field.get(instance) as List<View>).toList()
    }

    // --- fake data ---------------------------------------------------------------------------

    private val roles = DeviceRoles(launcher = "com.google.android.apps.nexuslauncher", self = "app.procwatch")
    private val system = SystemStats(0, 0, 8, 15_728_640, 5_400_000, 8_388_608, 6_000_000)

    private fun usage(pid: Int, name: String, uid: Int, cpu: Double, rssMb: Long, adj: Int, kthread: Boolean = false) =
        ProcessUsage(RawProcess(pid, 1, uid, name, 1000, (cpu * 4000).toLong() + pid, rssMb * 1024, 0, kthread, adj), cpu)

    private fun gu(
        kind: GroupKind,
        pkg: String?,
        label: String,
        procs: List<ProcessUsage>,
        facts: PackageFacts? = pkg?.let { PackageFacts(it, procs.first().process.uid, false, false, false) },
        waste: List<WasteReason> = emptyList(),
    ): GroupUi {
        val key = if (pkg != null) "pkg:$pkg" else if (kind == GroupKind.KERNEL) "kernel" else "pid:${procs.first().process.pid}"
        val g = UsageGroup(key, kind, pkg, label, procs)
        return GroupUi(g, EssentialClassifier.classify(kind, facts, g.state, roles, emptySet()), null, g.rssKb, waste)
    }

    private val groups = listOf(
        gu(
            GroupKind.APP, "com.instagram.android", "Instagram",
            listOf(usage(4321, "com.instagram.android", 10250, 7.8, 412, 500), usage(4400, "com.instagram.android:mqtt", 10250, 0.4, 85, 500)),
            waste = listOf(WasteReason.BackgroundCpu(7.1, 120)),
        ),
        gu(GroupKind.SYSTEM_PROCESS, null, "surfaceflinger", listOf(usage(789, "/system/bin/surfaceflinger", 1000, 4.2, 96, -1000))),
        gu(
            GroupKind.APP, "com.google.android.gms", "Google Play services",
            listOf(usage(3012, "com.google.android.gms.persistent", 10127, 1.9, 310, -800), usage(3100, "com.google.android.gms", 10127, 0.6, 190, 500)),
            facts = PackageFacts("com.google.android.gms", 10127, true, true, false),
        ),
        gu(GroupKind.APP, "com.spotify.music", "Spotify", listOf(usage(5000, "com.spotify.music", 10300, 1.2, 260, 200))),
        gu(GroupKind.APP, "app.procwatch", "ProcWatch", listOf(usage(6000, "app.procwatch", 10400, 0.9, 150, 0))),
        gu(GroupKind.KERNEL, null, "Kernel threads", listOf(usage(45, "kswapd0", 0, 0.8, 0, -1000, true), usage(46, "kworker/0:1", 0, 0.2, 0, -1000, true))),
        gu(GroupKind.APP, "com.whatsapp", "WhatsApp", listOf(usage(7000, "com.whatsapp", 10500, 0.0, 180, 950))),
        gu(GroupKind.APP, "com.reddit.frontpage", "Reddit", listOf(usage(7100, "com.reddit.frontpage", 10510, 0.0, 340, 935))),
        gu(GroupKind.APP, "com.ubercab", "Uber", listOf(usage(7200, "com.ubercab", 10520, 0.0, 220, 960))),
        gu(
            GroupKind.APP, "com.google.android.youtube", "YouTube",
            listOf(usage(7300, "com.google.android.youtube", 10530, 0.0, 290, 945)),
            facts = PackageFacts("com.google.android.youtube", 10530, true, true, false),
        ),
    )

    private val ram = RamSummary(
        totalKb = 15_509_220, cachedPssKb = 4_328_236, cachedKernelKb = 345_152, freeKb = 141_516,
        usedPssKb = 7_147_844, kernelKb = 1_219_080, lostKb = 1_963_812, zramPhysicalKb = 1_104_820, gpuKb = 812_876,
    )

    private fun measurement() = Measurement(
        system, 23.5, groups, 812, false, SystemClock.elapsedRealtime(), emptyMap(),
        ram = ram, reservedKb = 16L * 1024 * 1024 - system.memTotalKb,
    )

    private fun monitor(): MonitorViewModel {
        val vm = MonitorViewModel(app)
        var t = 0L
        repeat(90) { i ->
            t += 2000
            vm.history.add(
                t, 15.0 + 10 * kotlin.math.sin(i / 8.0), 9_800_000L + i * 4_000,
                groups.associate { it.group.key to (it.group.cpuPercent * (1 + 0.3 * kotlin.math.sin(i / 5.0)) to it.memoryKb) },
            )
        }
        return vm
    }

    private fun history(): HistoryViewModel {
        val h = HistoryViewModel(app)
        val now = SystemClock.elapsedRealtime()
        h._cpu.value = Load.Done(
            CpuHistory(
                System.currentTimeMillis() - 9 * 3600_000,
                listOf(
                    CpuRow(1000, null, "Android system", CpuTime(3_400_000, 1_900_000)),
                    CpuRow(10250, "com.instagram.android", "Instagram", CpuTime(1_200_000, 300_000)),
                    CpuRow(10127, "com.google.android.gms", "Google Play services", CpuTime(800_000, 400_000)),
                    CpuRow(0, null, "Kernel and root processes", CpuTime(200_000, 700_000)),
                ),
            ),
            now,
        )
        h._memory.value = mapOf(
            24 to Load.Done(
                MemoryHistory(
                    24,
                    listOf(
                        MemoryRow("Google Play services", AppMemoryHistory("com.google.android.gms", 100.0, 1.5, 140 * 1024, 211 * 1024, emptyList())),
                        MemoryRow("Instagram", AppMemoryHistory("com.instagram.android", 40.0, 3.0, 19 * 1024, 395 * 1024, emptyList())),
                    ),
                ),
                now,
            ),
        )
        return h
    }

    // --- screens -----------------------------------------------------------------------------

    @Test fun setup() = shoot("01-setup") { SetupScreen(ShizukuStatus.NotRunning, {}, {}, {}) }

    @Test fun overview() {
        val vm = monitor()
        shoot("02-overview") { OverviewScreen(vm, measurement()) }
    }

    @Test fun processes() {
        val vm = monitor()
        vm.toggleExpanded("pkg:com.instagram.android")
        val m = measurement()
        shoot("03-processes") { ProcessesScreen(vm, MonitorUi(m, m.groups.dropLast(1), 1), m) }
    }

    @Test fun detail() {
        val vm = monitor()
        val h = history()
        shoot("04-detail") { DetailScreen("pkg:com.instagram.android", vm, h, measurement()) }
    }

    @Test fun historyCpu() {
        val h = history()
        shoot("05-history-cpu") { HistoryScreen(h, app.packages) {} }
    }

    @Test fun settings() {
        val vm = monitor()
        shoot("06-settings") { SettingsScreen(vm) }
    }

    @Test fun limited() = shoot("07-limited", settleMs = 1500) { LimitedScreen(app.packages) {} }

    @Test fun audit() {
        val vm = monitor()
        shoot("09-audit", settleMs = 1500) { AuditScreen(vm) }
    }

    @Test fun historyMemory() {
        val h = history()
        shoot("10-history-memory", before = { rule.onNodeWithText("Memory").performClick() }) {
            HistoryScreen(h, app.packages) {}
        }
    }

    @Test fun ramBreakdown() {
        val vm = monitor()
        shoot("11-ram-breakdown") { Column(Modifier.verticalScroll(rememberScrollState())) { RamBreakdownCard(vm, measurement()) } }
    }

    @Test fun bulkStopDialog() {
        val m = measurement()
        shoot("12-bulk-stop", dialog = true) {
            val targets = m.stoppableCached
            val selected = targets.filter { it.memoryKb >= BULK_PRESELECT_KB }.mapNotNull { it.group.packageName }.toSet()
            BulkStopDialog(PendingBulkStop(targets, selected, 1), {}, {}, {}, {})
        }
    }

    @Test fun whyStarted() {
        val now = System.currentTimeMillis()
        val log = listOf(
            "${(now - 14 * 60_000) / 1000}.000 1523 1600 I am_proc_start: [0,7101,10510,com.reddit.frontpage,broadcast,{com.reddit.frontpage/com.google.firebase.iid.FirebaseInstanceIdReceiver}]",
            "${(now - 31 * 60_000) / 1000}.000 1523 1600 I am_proc_start: [0,7050,10510,com.reddit.frontpage,content provider,{com.reddit.frontpage/com.reddit.data.SearchSuggestionsProvider}]",
            "${(now - 47 * 60_000) / 1000}.000 1523 1600 I am_proc_start: [0,6990,10510,com.reddit.frontpage,broadcast,{com.reddit.frontpage/com.google.firebase.iid.FirebaseInstanceIdReceiver}]",
            "${(now - 3 * 3600_000) / 1000}.000 1523 1600 I am_proc_start: [0,6000,10510,com.reddit.frontpage:sync,service,{com.reddit.frontpage/com.reddit.sync.SyncService}]",
        ).joinToString("\n")
        val starts = ProcStartParser.parse(log) // already newest first, as the view model gives it
        val state = DetailStarts.Done(starts, now - 9 * 3600_000)
        shoot("13-why-started") {
            Column(Modifier.verticalScroll(rememberScrollState())) { StartsCard(state, running = true) {} }
        }
    }

    @Test fun confirmDialog() {
        val gms = groups[2]
        shoot("08-confirm-stop", dialog = true) {
            ConfirmStopDialog(PendingStop(gms, StopAction.FORCE_STOP), {}, {})
        }
    }
}
