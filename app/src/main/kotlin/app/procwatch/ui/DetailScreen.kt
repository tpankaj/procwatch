package app.procwatch.ui

import app.procwatch.core.parse.ProcStart
import app.procwatch.core.parse.StartReasons
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.parse.MemoryBreakdown

/**
 * One app (or system process): live numbers and charts, what Android recorded about it
 * (CPU time since charge, memory over 24 h), a PSS breakdown, actions and its processes.
 * Works for apps that aren't running too, when opened from History.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    key: String,
    viewModel: MonitorViewModel,
    historyViewModel: HistoryViewModel,
    m: Measurement?,
) {
    // Remember the last time we saw the group so the screen survives the app exiting.
    var lastSeen by remember(key) { mutableStateOf<GroupUi?>(null) }
    // The group in the current sample, paired with that sample.
    val current = m?.let { mm -> mm.find(key)?.let { it to mm } }
    val live = current?.first
    if (live != null) lastSeen = live
    val gu = live ?: lastSeen
    val packageName = gu?.group?.packageName ?: key.removePrefix("pkg:").takeIf { key.startsWith("pkg:") }
    val label = gu?.group?.label ?: packageName?.let(viewModel.packages::label) ?: key
    val appUid = packageName?.let(viewModel.packages::facts)?.uid
        ?: gu?.group?.takeIf { it.kind == GroupKind.APP }?.processes?.firstOrNull()?.process?.uid

    val cpuHistory by historyViewModel.cpu.collectAsStateWithLifecycle()
    val memHistory by historyViewModel.memory.collectAsStateWithLifecycle()
    val detailMemory by viewModel.detailMemory.collectAsStateWithLifecycle()
    val detailStarts by viewModel.detailStarts.collectAsStateWithLifecycle()
    val isApp = gu?.group?.kind == GroupKind.APP || (gu == null && packageName != null)
    LaunchedEffect(key) {
        if (packageName != null) {
            historyViewModel.loadCpu()
            historyViewModel.loadMemory(24)
            if (isApp) viewModel.loadStarts(packageName)
        }
    }
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(label, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = viewModel::closeDetail) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item(key = "header") {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(packageName, label, viewModel.packages, size = 48.dp)
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(label, style = MaterialTheme.typography.titleLarge)
                        Text(
                            when {
                                live != null -> subtitleOf(live.group)
                                packageName != null -> "$packageName · not running right now"
                                else -> "Not running right now"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (current != null) {
                val (liveGroup, sample) = current
                item(key = "waste") { Column(Modifier.padding(horizontal = 16.dp)) { WasteLines(liveGroup.waste) } }
                item(key = "now") { LiveCard(liveGroup, sample, viewModel) }
            }
            if (packageName != null && isApp) {
                item(key = "starts") { StartsCard(detailStarts, live != null) { viewModel.loadStarts(packageName) } }
            }
            if (packageName != null) {
                item(key = "recorded") { RecordedCard(appUid, packageName, cpuHistory, memHistory[24] ?: Load.Idle) }
            }
            if (live != null && live.group.kind != GroupKind.KERNEL) {
                item(key = "breakdown") { BreakdownCard(detailMemory) { viewModel.measureDetailMemory(live.group) } }
            }
            if (gu != null && gu.group.kind == GroupKind.APP) {
                item(key = "actions") {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            if (live != null) {
                                StopControls(
                                    live,
                                    onStop = { viewModel.requestStop(live, it) },
                                    onNeverKill = { never -> packageName?.let { viewModel.setNeverKill(it, never) } },
                                )
                            }
                            LinkButton("Open Android's App info") {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()),
                                )
                            }
                        }
                    }
                }
            }
            if (current != null) {
                val (liveGroup, sample) = current
                item(key = "procs-h") { SectionHeader("Processes") }
                items(liveGroup.group.processes.sortedByDescending { it.cpuPercent }, key = { "p/${it.process.pid}" }) {
                    ProcessRow(it, sample, showCpu = !sample.isFirst)
                }
            }
        }
    }
}

@Composable
private fun LiveCard(gu: GroupUi, m: Measurement, viewModel: MonitorViewModel) {
    val series = viewModel.history.series(gu.group.key)
    val scale = LocalCpuScale.current
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Right now", style = MaterialTheme.typography.titleSmall)
            Stat(
                "CPU",
                if (m.isFirst) "measuring…" else "${Format.percent(gu.group.cpuPercent * scale)} of ${if (scale > 1) "one core" else "the whole phone"}",
            )
            Stat("Memory", "${Format.memory(gu.memoryKb)} ${if (m.usingPss) "PSS" else "RSS"}")
            Stat("CPU time", "${Format.cpuTime(gu.group.cpuTicks)} since its processes started")
            val cpuValues = series.map { (it.cpuPercent * scale).toFloat() }
            Text("CPU", style = MaterialTheme.typography.labelMedium)
            Sparkline(cpuValues, maxValue = maxOf(5f, (cpuValues.maxOrNull() ?: 0f) * 1.2f))
            Text("Memory", style = MaterialTheme.typography.labelMedium)
            val memValues = series.map { it.memoryKb.toFloat() }
            Sparkline(memValues, maxValue = (memValues.maxOrNull() ?: 1f) * 1.2f, color = MaterialTheme.colorScheme.tertiary)
            ChartCaption(series, "peak CPU ${Format.percent(cpuValues.maxOrNull()?.toDouble() ?: 0.0)}, peak memory ${Format.memory(memValues.maxOrNull()?.toLong() ?: 0)}")
        }
    }
}

@Composable
private fun RecordedCard(uid: Int?, packageName: String, cpu: Load<CpuHistory>, memory: Load<MemoryHistory>) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Recorded by Android", style = MaterialTheme.typography.titleSmall)
            when (cpu) {
                is Load.Done -> {
                    val row = uid?.let { cpu.value.forUid(it) }
                    val since = cpu.value.sinceEpochMs?.let { " (since ${Format.since(it)})" } ?: ""
                    if (row == null) {
                        Stat("CPU time", "none since the last full charge$since")
                    } else {
                        Stat(
                            "CPU time",
                            "${Format.cpuMs(row.cpu.totalMs)} since the last full charge$since, " +
                                "#${cpu.value.rankOf(row.uid)} of ${cpu.value.rows.size}",
                        )
                    }
                }
                is Load.Failed -> Stat("CPU time", cpu.message)
                else -> Stat("CPU time", "loading…")
            }
            when (memory) {
                is Load.Done -> {
                    val row = memory.value.forPackage(packageName)
                    if (row == null) {
                        Stat("Memory", "not recorded in the last ${memory.value.hours} h")
                    } else {
                        val a = row.app
                        Stat(
                            "Memory",
                            "average ${Format.memory(a.avgPssKb)}, peak up to ${Format.memory(a.peakPssKb)} over the last " +
                                "${memory.value.hours} h. Running ${Format.percent(a.runPercent)} of the time, " +
                                "on screen ${Format.percent(a.topPercent)}.",
                        )
                    }
                }
                is Load.Failed -> Stat("Memory", memory.message)
                else -> Stat("Memory", "loading…")
            }
        }
    }
}

@Composable
private fun BreakdownCard(state: DetailMemory, onMeasure: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Memory breakdown (PSS)", style = MaterialTheme.typography.titleSmall)
            when (state) {
                DetailMemory.Idle -> {
                    Text(
                        "PSS splits shared memory fairly between the apps using it, so it's more accurate than " +
                            "the live number. Measuring takes a second.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = onMeasure) { Text("Measure") }
                }
                DetailMemory.Loading -> CircularProgressIndicator()
                is DetailMemory.Failed -> {
                    Text(state.message, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = onMeasure) { Text("Try again") }
                }
                is DetailMemory.Done -> {
                    Breakdown(state.breakdown)
                    Text(
                        "Across ${state.processes} process${if (state.processes == 1) "" else "es"}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onMeasure) { Text("Measure again") }
                }
            }
        }
    }
}

@Composable
private fun Breakdown(b: MemoryBreakdown) {
    Stat("Java heap", Format.memory(b.javaHeapKb))
    Stat("Native heap", Format.memory(b.nativeHeapKb))
    Stat("Code", Format.memory(b.codeKb))
    Stat("Graphics", Format.memory(b.graphicsKb))
    Stat("Stack", Format.memory(b.stackKb))
    Stat("Other", Format.memory(b.privateOtherKb))
    Stat("System", Format.memory(b.systemKb))
    Stat("Total", Format.memory(b.totalPssKb), bold = true)
    if (b.totalSwapPssKb > 0) Stat("In zRAM", Format.memory(b.totalSwapPssKb))
}

@Composable
fun Stat(label: String, value: String, bold: Boolean = false) {
    Row {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(96.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** When and why Android started this app's processes, from its event log. */
@Composable
fun StartsCard(state: DetailStarts, running: Boolean, onRefresh: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Why it started", style = MaterialTheme.typography.titleSmall)
            when (state) {
                DetailStarts.Loading -> CircularProgressIndicator()
                is DetailStarts.Failed -> {
                    Text(state.message, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = onRefresh) { Text("Try again") }
                }
                is DetailStarts.Done -> StartsBody(state, running, onRefresh)
            }
        }
    }
}

@Composable
private fun StartsBody(state: DetailStarts.Done, running: Boolean, onRefresh: () -> Unit) {
    val since = state.logSinceMs?.let { "since ${Format.since(it)}" } ?: "in Android's log"
    val starts = state.starts
    if (starts.isEmpty()) {
        Text(
            if (running) {
                "No starts $since. It was started before Android's log begins, so the reason isn't recorded."
            } else {
                "Not started $since."
            },
            style = MaterialTheme.typography.bodyMedium,
        )
    } else {
        val counts = starts.groupingBy { StartReasons.summaryKey(it) }.eachCount().entries.sortedByDescending { it.value }
        Text(
            "Started ${starts.size} ${if (starts.size == 1) "time" else "times"} $since",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            counts.joinToString("\n") { (k, n) -> "$n × $k" },
            style = MaterialTheme.typography.bodySmall,
        )
        starts.take(MAX_STARTS_SHOWN).forEach { StartRow(it) }
        if (starts.size > MAX_STARTS_SHOWN) {
            Text(
                "+ ${starts.size - MAX_STARTS_SHOWN} earlier",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Text(
        "From Android's own log, which keeps a few hours to a day. It records what was started, not which " +
            "app asked; causes marked \"likely\" are guesses from the part of the app that was started. " +
            "Turning off background usage doesn't stop starts caused by other apps or the system; archiving or " +
            "disabling the app does.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedButton(onClick = onRefresh) { Text("Refresh") }
}

@Composable
private fun StartRow(s: ProcStart) {
    val e = StartReasons.explain(s)
    Column {
        Row {
            Text(
                e.likely?.let { "Likely: $it" } ?: e.reason.replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                s.timeMs?.let { Format.ago(it) } ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val details = buildList {
            if (e.likely != null) add("Android: started ${e.reason}")
            if (s.componentClass.isNotEmpty()) add(s.componentClass.substringAfterLast('.'))
            if (s.processName != s.packageName) add("process ${s.processName.substringAfter(':')}")
        }
        if (details.isNotEmpty()) {
            Text(
                details.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val MAX_STARTS_SHOWN = 8
