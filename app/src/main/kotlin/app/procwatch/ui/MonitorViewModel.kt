package app.procwatch.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.procwatch.ProcWatchApp
import app.procwatch.backend.ShizukuStatus
import app.procwatch.core.aggregate.Aggregator
import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.aggregate.UsageGroup
import app.procwatch.core.calc.CpuTracker
import app.procwatch.core.classify.Classification
import app.procwatch.core.classify.DeviceRoles
import app.procwatch.core.classify.EssentialClassifier
import app.procwatch.core.classify.Tier
import app.procwatch.core.kill.KillTracker
import app.procwatch.core.kill.StopAction
import app.procwatch.core.kill.StopOutcome
import app.procwatch.core.kill.StopRecord
import app.procwatch.core.model.SystemStats
import app.procwatch.core.history.HistoryBuffer
import app.procwatch.core.parse.MemoryBreakdown
import app.procwatch.core.parse.MeminfoParser
import app.procwatch.core.waste.WasteDetector
import app.procwatch.core.waste.WasteReason
import app.procwatch.core.waste.WasteThresholds
import app.procwatch.core.model.TICKS_PER_SECOND
import app.procwatch.data.Diagnostics
import app.procwatch.data.RolesLoader
import app.procwatch.core.model.ProcState
import app.procwatch.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SortBy { CPU, MEMORY, NAME }
enum class Filter { ALL, APPS, SYSTEM }

data class Controls(
    val sort: SortBy = SortBy.CPU,
    val filter: Filter = Filter.ALL,
    val query: String = "",
    val expanded: Set<String> = emptySet(),
)

/** One group as shown in the list, with what the user may do to it. */
data class GroupUi(
    val group: UsageGroup,
    val classification: Classification,
    val stop: StopRecord?,
    /** PSS when measured (PSS mode), else RSS. */
    val memoryKb: Long = group.rssKb,
    val waste: List<WasteReason> = emptyList(),
)

/** One processed sample: device totals plus every group, before sorting/filtering. */
data class Measurement(
    val system: SystemStats,
    val deviceCpuPercent: Double?,
    val groups: List<GroupUi>,
    val processCount: Int,
    val isFirst: Boolean,
    val timeMs: Long,
    /** pid -> PSS kB, when PSS mode is on and a measurement is available. */
    val pssByPid: Map<Int, Long>,
) {
    val usingPss: Boolean get() = pssByPid.isNotEmpty()
    fun memoryOf(pid: Int, rssKb: Long): Long = pssByPid[pid] ?: rssKb
    fun find(key: String): GroupUi? = groups.firstOrNull { it.group.key == key }
}

enum class Tab { OVERVIEW, PROCESSES, HISTORY }

data class AuditEntry(val packageName: String, val label: String, val classification: Classification)

/** Full-screen pages opened from the top bar. */
enum class Overlay { NONE, SETTINGS, AUDIT }

/** PSS breakdown of an app's processes, measured on demand for the detail screen. */
sealed interface DetailMemory {
    data object Idle : DetailMemory
    data object Loading : DetailMemory
    data class Done(val breakdown: MemoryBreakdown, val processes: Int) : DetailMemory
    data class Failed(val message: String) : DetailMemory
}

data class MonitorUi(
    val measurement: Measurement?,
    val visibleGroups: List<GroupUi>,
    val hiddenIdleCount: Int,
)

/** A stop the user asked for that needs confirming first. */
data class PendingStop(val group: GroupUi, val action: StopAction)

class MonitorViewModel(app: Application) : AndroidViewModel(app) {
    private val procWatch = app as ProcWatchApp
    private val backend = procWatch.backend
    private val settingsStore = procWatch.settings
    val packages = procWatch.packages

    val status: StateFlow<ShizukuStatus> = backend.status
    val settings: StateFlow<Settings> = settingsStore.settings

    private val controls = MutableStateFlow(Controls())

    /** Read directly by inputs (e.g. the search field) so typing never waits on a sample. */
    val controlState: StateFlow<Controls> = controls

    private val _pendingStop = MutableStateFlow<PendingStop?>(null)
    val pendingStop: StateFlow<PendingStop?> = _pendingStop

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private val _tab = MutableStateFlow(Tab.OVERVIEW)
    val tab: StateFlow<Tab> = _tab
    private val _detailKey = MutableStateFlow<String?>(null)
    val detailKey: StateFlow<String?> = _detailKey
    private val _overlay = MutableStateFlow(Overlay.NONE)
    val overlay: StateFlow<Overlay> = _overlay
    private val _limitedMode = MutableStateFlow(false)
    val limitedMode: StateFlow<Boolean> = _limitedMode
    private val _detailMemory = MutableStateFlow<DetailMemory>(DetailMemory.Idle)
    val detailMemory: StateFlow<DetailMemory> = _detailMemory

    val history = HistoryBuffer()
    @Volatile private var pssByPid: Map<Int, Long> = emptyMap()
    @Volatile private var pssMeasuredAt = 0L
    @Volatile private var pssLoading = false

    @Volatile private var roles: DeviceRoles = DeviceRoles(self = app.packageName)
    private val killTracker = KillTracker()

    /**
     * Samples only while the screen is subscribed (WhileSubscribed), so nothing runs while the
     * app is in the background.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val measurements: Flow<Measurement?> = backend.status
        .map { it == ShizukuStatus.Ready }
        .distinctUntilChanged()
        .flatMapLatest { ready -> if (ready) sampleLoop() else flowOf(null) }

    val ui: StateFlow<MonitorUi> = combine(measurements, controls, settings) { m, c, s ->
        if (m == null) {
            MonitorUi(null, emptyList(), 0)
        } else {
            val filtered = filter(m.groups, c)
            val visible = if (s.hideIdle && c.query.isBlank()) filtered.filterNot { it.group.isIdle } else filtered
            MonitorUi(m, sort(visible, c.sort), filtered.size - visible.size)
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MonitorUi(null, emptyList(), 0))

    init {
        refreshRoles()
    }

    private fun sampleLoop(): Flow<Measurement> = flow {
        val tracker = CpuTracker()
        var first = true
        while (true) {
            val raw = backend.snapshot()
            if (raw != null) {
                val now = SystemClock.elapsedRealtime()
                val sample = tracker.update(raw)
                val groups = Aggregator.group(sample.processes, packages)
                val changes = synchronized(killTracker) { killTracker.update(groups) }
                changes.forEach { report(it) }
                maybeMeasurePss(now)
                val pss = if (settings.value.usePss) pssByPid else emptyMap()
                val memOf = { g: UsageGroup -> g.processes.sumOf { pss[it.process.pid] ?: it.process.rssKb } }
                if (!sample.isFirst) {
                    history.add(
                        now,
                        sample.deviceCpuPercent ?: 0.0,
                        sample.system.memTotalKb - sample.system.memAvailableKb,
                        groups.associate { it.key to (it.cpuPercent to memOf(it)) },
                    )
                }
                val stops = synchronized(killTracker) { killTracker.all.toMap() }
                val st = settings.value
                val thresholds = WasteThresholds(
                    backgroundCpuPercent = st.backgroundCpuThreshold.toDouble(),
                    memoryMb = st.memoryThresholdMb.toLong(),
                )
                val waste = WasteDetector.detect(groups, memOf, history, stops, sample.system, now, thresholds)
                emit(
                    Measurement(
                        sample.system, sample.deviceCpuPercent, decorate(groups, stops, memOf, waste),
                        raw.processes.size, sample.isFirst, now, pss,
                    ),
                )
            }
            // Take the second sample quickly so CPU % appears without a long wait.
            delay(if (first) FIRST_INTERVAL_MS else settings.value.intervalSeconds * 1000L)
            first = false
        }
    }.flowOn(Dispatchers.Default)

    private fun decorate(
        groups: List<UsageGroup>,
        stops: Map<String, StopRecord>,
        memOf: (UsageGroup) -> Long,
        waste: Map<String, List<WasteReason>>,
    ): List<GroupUi> {
        val neverKill = settings.value.neverKill
        return groups.map { g ->
            val facts = g.packageName?.let(packages::facts)
            GroupUi(
                group = g,
                classification = EssentialClassifier.classify(g.kind, facts, g.state, roles, neverKill),
                stop = g.packageName?.let(stops::get),
                memoryKb = memOf(g),
                waste = waste[g.key] ?: emptyList(),
            )
        }
    }

    /** In PSS mode, refreshes the pid -> PSS map every 30 s without holding up sampling. */
    private fun maybeMeasurePss(now: Long) {
        if (!settings.value.usePss || pssLoading || now - pssMeasuredAt < PSS_INTERVAL_MS) return
        pssLoading = true
        viewModelScope.launch {
            try {
                backend.dumpsys("meminfo")?.let { text ->
                    val parsed = withContext(Dispatchers.Default) { MeminfoParser.parsePssByProcess(text) }
                    if (parsed.isNotEmpty()) pssByPid = parsed
                }
            } finally {
                pssMeasuredAt = SystemClock.elapsedRealtime()
                pssLoading = false
            }
        }
    }

    private fun report(rec: StopRecord) {
        val label = packages.label(rec.packageName)
        val text = when (val o = rec.outcome) {
            is StopOutcome.Restarted -> "$label started again ${o.afterSeconds} s after being stopped"
            StopOutcome.Survived -> "$label is still running: Android kept it alive. Try Force stop."
            StopOutcome.Gone, StopOutcome.Pending -> return
        }
        _messages.trySend(text)
    }

    private fun filter(groups: List<GroupUi>, c: Controls): List<GroupUi> {
        val q = c.query.trim()
        return groups.filter { gu ->
            val g = gu.group
            val kindOk = when (c.filter) {
                Filter.ALL -> true
                Filter.APPS -> g.kind == GroupKind.APP
                Filter.SYSTEM -> g.kind != GroupKind.APP
            }
            kindOk && (
                q.isEmpty() || g.label.contains(q, ignoreCase = true) ||
                    g.packageName?.contains(q, ignoreCase = true) == true ||
                    g.processes.any { p -> p.process.name.contains(q, ignoreCase = true) }
                )
        }
    }

    private fun sort(groups: List<GroupUi>, sort: SortBy): List<GroupUi> = groups.sortedWith(
        when (sort) {
            SortBy.CPU -> compareByDescending<GroupUi> { it.group.cpuPercent }.thenByDescending { it.memoryKb }
            SortBy.MEMORY -> compareByDescending { it.memoryKb }
            SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.group.label }
        },
    )

    fun setSort(sort: SortBy) = controls.update { it.copy(sort = sort) }
    fun setFilter(filter: Filter) = controls.update { it.copy(filter = filter) }
    fun setQuery(query: String) = controls.update { it.copy(query = query) }
    fun setHideIdle(hide: Boolean) = settingsStore.update { it.copy(hideIdle = hide) }
    fun toggleExpanded(key: String) = controls.update {
        it.copy(expanded = if (key in it.expanded) it.expanded - key else it.expanded + key)
    }

    fun setNeverKill(packageName: String, never: Boolean) = settingsStore.update {
        it.copy(neverKill = if (never) it.neverKill + packageName else it.neverKill - packageName)
    }

    /** Asks for confirmation when needed, otherwise stops right away. */
    fun requestStop(group: GroupUi, action: StopAction) {
        if (!group.classification.canStop) return
        val mustConfirm = group.classification.tier != Tier.KILLABLE || settings.value.confirmKillable
        if (mustConfirm) _pendingStop.value = PendingStop(group, action) else stop(group, action)
    }

    fun confirmStop() {
        val p = _pendingStop.value ?: return
        _pendingStop.value = null
        stop(p.group, p.action)
    }

    fun cancelStop() {
        _pendingStop.value = null
    }

    private fun stop(gu: GroupUi, action: StopAction) {
        val g = gu.group
        val pkg = g.packageName ?: return
        // Re-check at the moment of stopping: never act on a protected app.
        if (!gu.classification.canStop) return
        viewModelScope.launch {
            val userId = g.processes.first().process.uid / 100_000
            val error = backend.stopApp(pkg, userId, action)
            if (error == null) {
                val nowTicks = SystemClock.elapsedRealtime() * TICKS_PER_SECOND / 1000
                synchronized(killTracker) { killTracker.recordStop(g, action, nowTicks) }
                _messages.send(if (action == StopAction.FORCE_STOP) "Force-stopped ${g.label}" else "Stopped ${g.label}")
            } else {
                _messages.send("Couldn't stop ${g.label}: $error")
            }
        }
    }

    fun selectTab(tab: Tab) {
        _tab.value = tab
    }

    fun openDetail(key: String) {
        if (_detailKey.value != key) _detailMemory.value = DetailMemory.Idle
        _detailKey.value = key
    }

    fun closeDetail() {
        _detailKey.value = null
    }

    fun showOverlay(o: Overlay) {
        _overlay.value = o
    }

    fun setLimitedMode(on: Boolean) {
        _limitedMode.value = on
    }

    fun updateSettings(change: (Settings) -> Settings) = settingsStore.update(change)

    /** Measures PSS of each process of [group] with `dumpsys meminfo <pid>` (up to 10 processes). */
    fun measureDetailMemory(group: UsageGroup) {
        _detailMemory.value = DetailMemory.Loading
        viewModelScope.launch {
            val pids = group.processes.filterNot { it.process.isKernelThread }.map { it.process.pid }.take(10)
            var total = MemoryBreakdown()
            var measured = 0
            for (pid in pids) {
                val text = backend.dumpsys("meminfo", pid.toString()) ?: continue
                MeminfoParser.parseAppSummary(text)?.let { total += it; measured++ }
            }
            _detailMemory.value = if (measured > 0) {
                DetailMemory.Done(total, measured)
            } else {
                DetailMemory.Failed("Android didn't report memory details for this app.")
            }
        }
    }

    /** Classifies every installed app (as if in the background) for the protection-rules screen. */
    suspend fun auditInstalledApps(): List<AuditEntry> = withContext(Dispatchers.IO) {
        val pm = getApplication<Application>().packageManager
        val neverKill = settings.value.neverKill
        pm.getInstalledApplications(0).map { ai ->
            val facts = packages.facts(ai.packageName)
            AuditEntry(
                packageName = ai.packageName,
                label = packages.label(ai.packageName),
                classification = EssentialClassifier.classify(GroupKind.APP, facts, ProcState.CACHED, roles, neverKill),
            )
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    /** Writes the diagnostics report to [uri] (picked by the user); [done] runs on the main thread. */
    fun exportDiagnostics(uri: Uri, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    // Use the busiest app process as the sample for the per-process meminfo format.
                    val samplePid = ui.value.measurement?.groups
                        ?.filter { it.group.kind == GroupKind.APP }
                        ?.maxByOrNull { it.memoryKb }
                        ?.group?.processes?.firstOrNull()?.process?.pid
                    getApplication<Application>().contentResolver.openOutputStream(uri)!!.bufferedWriter().use { w ->
                        Diagnostics.write(w, backend, samplePid)
                    }
                }.isSuccess
            }
            done(ok)
        }
    }

    fun refreshShizuku() = backend.refresh()
    fun requestPermission() = backend.requestPermission()

    fun refreshRoles() {
        viewModelScope.launch {
            roles = withContext(Dispatchers.IO) { RolesLoader.load(getApplication()) }
        }
    }

    private companion object {
        const val FIRST_INTERVAL_MS = 700L
        const val PSS_INTERVAL_MS = 30_000L
    }
}
