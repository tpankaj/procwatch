package app.procwatch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.procwatch.data.PackageInfoCache

/** What each app used over time, as recorded by Android: CPU time since charge, memory over N hours. */
@Composable
fun HistoryScreen(historyViewModel: HistoryViewModel, packages: PackageInfoCache, onOpen: (String) -> Unit) {
    var showMemory by rememberSaveable { mutableStateOf(false) }
    var hours by rememberSaveable { mutableIntStateOf(24) }
    val cpu by historyViewModel.cpu.collectAsStateWithLifecycle()
    val memory by historyViewModel.memory.collectAsStateWithLifecycle()

    LaunchedEffect(showMemory, hours) {
        if (showMemory) historyViewModel.loadMemory(hours) else historyViewModel.loadCpu()
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!showMemory, onClick = { showMemory = false }, label = { Text("CPU time") })
            FilterChip(showMemory, onClick = { showMemory = true }, label = { Text("Memory") })
        }
        if (showMemory) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (h in listOf(3, 12, 24)) {
                    FilterChip(hours == h, onClick = { hours = h }, label = { Text("Last $h h") })
                }
            }
        }
        if (showMemory) {
            LoadView(memory[hours] ?: Load.Idle, onRetry = { historyViewModel.loadMemory(hours, force = true) }) { MemoryList(it, packages, onOpen) }
        } else {
            LoadView(cpu, onRetry = { historyViewModel.loadCpu(force = true) }) { CpuList(it, packages, onOpen) }
        }
    }
}

@Composable
private fun <T> LoadView(state: Load<T>, onRetry: () -> Unit, content: @Composable (T) -> Unit) {
    when (state) {
        is Load.Done -> content(state.value)
        is Load.Failed -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(state.message)
            OutlinedButton(onClick = onRetry) { Text("Try again") }
        }
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

@Composable
private fun CpuList(h: CpuHistory, packages: PackageInfoCache, onOpen: (String) -> Unit) {
    val max = h.rows.firstOrNull()?.cpu?.totalMs?.coerceAtLeast(1) ?: 1
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "header") {
            Explainer(
                "CPU time each app used since the last full charge" +
                    (h.sinceEpochMs?.let { " (${Format.since(it)})" } ?: "") +
                    ". Total ${Format.cpuMs(h.totalMs)} across all apps. Includes apps that have since closed.",
            )
        }
        items(h.rows, key = { "cpu/${it.uid}" }) { row ->
            HistoryRow(
                packageName = row.packageName,
                label = row.label,
                subtitle = "user ${Format.cpuMs(row.cpu.userMs)} · system ${Format.cpuMs(row.cpu.systemMs)}",
                value = Format.cpuMs(row.cpu.totalMs),
                fraction = row.cpu.totalMs.toFloat() / max,
                packages = packages,
                onClick = row.packageName?.let { pkg -> { onOpen("pkg:$pkg") } },
            )
        }
    }
}

@Composable
private fun MemoryList(h: MemoryHistory, packages: PackageInfoCache, onOpen: (String) -> Unit) {
    val max = h.rows.firstOrNull()?.app?.avgPssKb?.coerceAtLeast(1) ?: 1
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "header") {
            Explainer(
                "Average memory (PSS) of each app over the last ${h.hours} hours, counting the time it wasn't " +
                    "running as zero, and its peak. Android samples this in the background by itself.",
            )
        }
        items(h.rows, key = { "mem/${it.app.packageName}" }) { row ->
            val a = row.app
            HistoryRow(
                packageName = a.packageName,
                label = row.label,
                subtitle = "Running ${Format.percent(a.runPercent)} of the time · on screen ${Format.percent(a.topPercent)} · " +
                    "peak ${Format.memory(a.peakPssKb)}",
                value = Format.memory(a.avgPssKb),
                fraction = a.avgPssKb.toFloat() / max,
                packages = packages,
                onClick = { onOpen("pkg:${a.packageName}") },
            )
        }
    }
}

@Composable
private fun Explainer(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun HistoryRow(
    packageName: String?,
    label: String,
    subtitle: String,
    value: String,
    fraction: Float,
    packages: PackageInfoCache,
    onClick: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(packageName, label, packages)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
        }
    }
}
