package app.procwatch.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.procwatch.ProcWatchApp
import app.procwatch.backend.ShizukuStatus
import app.procwatch.core.aggregate.Aggregator
import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.aggregate.UsageGroup
import app.procwatch.core.calc.CpuTracker
import app.procwatch.core.model.SystemStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

enum class SortBy { CPU, MEMORY, NAME }
enum class Filter { ALL, APPS, SYSTEM }

data class Controls(
    val sort: SortBy = SortBy.CPU,
    val filter: Filter = Filter.ALL,
    val query: String = "",
    val expanded: Set<String> = emptySet(),
)

/** One processed sample: device totals plus every group, before sorting/filtering. */
data class Measurement(
    val system: SystemStats,
    val deviceCpuPercent: Double?,
    val groups: List<UsageGroup>,
    val processCount: Int,
    val isFirst: Boolean,
)

data class MonitorUi(
    val measurement: Measurement?,
    val visibleGroups: List<UsageGroup>,
    val controls: Controls,
)

class MonitorViewModel(app: Application) : AndroidViewModel(app) {
    private val procWatch = app as ProcWatchApp
    private val backend = procWatch.backend
    val packages = procWatch.packages

    val status: StateFlow<ShizukuStatus> = backend.status

    private val controls = MutableStateFlow(Controls())

    /** Read directly by inputs (e.g. the search field) so typing never waits on a sample. */
    val controlState: StateFlow<Controls> = controls

    /**
     * Samples only while the screen is subscribed (WhileSubscribed), so nothing runs while the
     * app is in the background.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val measurements: Flow<Measurement?> = backend.status
        .map { it == ShizukuStatus.Ready }
        .distinctUntilChanged()
        .flatMapLatest { ready -> if (ready) sampleLoop() else flowOf(null) }

    val ui: StateFlow<MonitorUi> = combine(measurements, controls) { m, c ->
        MonitorUi(m, m?.let { present(it.groups, c) } ?: emptyList(), c)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MonitorUi(null, emptyList(), Controls()))

    private fun sampleLoop(): Flow<Measurement> = flow {
        val tracker = CpuTracker()
        var first = true
        while (true) {
            val raw = backend.snapshot()
            if (raw != null) {
                val sample = tracker.update(raw)
                val groups = Aggregator.group(sample.processes, packages)
                emit(Measurement(sample.system, sample.deviceCpuPercent, groups, raw.processes.size, sample.isFirst))
            }
            // Take the second sample quickly so CPU % appears without a long wait.
            delay(if (first) FIRST_INTERVAL_MS else INTERVAL_MS)
            first = false
        }
    }.flowOn(Dispatchers.Default)

    private fun present(groups: List<UsageGroup>, c: Controls): List<UsageGroup> {
        val q = c.query.trim()
        return groups
            .filter {
                when (c.filter) {
                    Filter.ALL -> true
                    Filter.APPS -> it.kind == GroupKind.APP
                    Filter.SYSTEM -> it.kind != GroupKind.APP
                }
            }
            .filter {
                q.isEmpty() || it.label.contains(q, ignoreCase = true) ||
                    it.packageName?.contains(q, ignoreCase = true) == true ||
                    it.processes.any { p -> p.process.name.contains(q, ignoreCase = true) }
            }
            .sortedWith(
                when (c.sort) {
                    SortBy.CPU -> compareByDescending<UsageGroup> { it.cpuPercent }.thenByDescending { it.rssKb }
                    SortBy.MEMORY -> compareByDescending { it.rssKb }
                    SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.label }
                },
            )
    }

    fun setSort(sort: SortBy) = controls.update { it.copy(sort = sort) }
    fun setFilter(filter: Filter) = controls.update { it.copy(filter = filter) }
    fun setQuery(query: String) = controls.update { it.copy(query = query) }
    fun toggleExpanded(key: String) = controls.update {
        it.copy(expanded = if (key in it.expanded) it.expanded - key else it.expanded + key)
    }

    fun refreshShizuku() = backend.refresh()
    fun requestPermission() = backend.requestPermission()

    private companion object {
        const val FIRST_INTERVAL_MS = 700L
        const val INTERVAL_MS = 2_000L
    }
}
