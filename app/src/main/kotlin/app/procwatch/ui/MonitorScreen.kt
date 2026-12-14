package app.procwatch.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.aggregate.UsageGroup
import app.procwatch.core.calc.ProcessUsage
import app.procwatch.data.PackageInfoCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorScreen(viewModel: MonitorViewModel) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val controls by viewModel.controlState.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopAppBar(title = { Text("ProcWatch") }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val m = ui.measurement
            if (m == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Reading processes…") }
                return@Column
            }
            SystemSummary(m)
            Controls(
                controls = controls,
                onQuery = viewModel::setQuery,
                onSort = viewModel::setSort,
                onFilter = viewModel::setFilter,
            )
            HorizontalDivider()
            LazyColumn(Modifier.fillMaxSize()) {
                if (ui.visibleGroups.isEmpty()) {
                    item { Text("No matches", Modifier.padding(24.dp)) }
                }
                for (group in ui.visibleGroups) {
                    val expanded = group.key in controls.expanded
                    item(key = group.key) {
                        GroupRow(group, expanded, viewModel.packages, showCpu = !m.isFirst) {
                            viewModel.toggleExpanded(group.key)
                        }
                    }
                    if (expanded) {
                        items(
                            group.processes.sortedByDescending { it.cpuPercent },
                            key = { "${group.key}/${it.process.pid}" },
                        ) { ProcessRow(it, showCpu = !m.isFirst) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemSummary(m: Measurement) {
    val s = m.system
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val cpu = m.deviceCpuPercent
            LabeledBar(
                label = "CPU",
                value = if (cpu == null) "measuring…" else "${Format.percent(cpu)} of ${s.cpuCount} cores",
                fraction = ((cpu ?: 0.0) / 100).toFloat(),
            )
            val usedKb = s.memTotalKb - s.memAvailableKb
            LabeledBar(
                label = "RAM",
                value = "${Format.memory(usedKb)} used · ${Format.memory(s.memAvailableKb)} free of ${Format.memory(s.memTotalKb)}",
                fraction = if (s.memTotalKb > 0) usedKb.toFloat() / s.memTotalKb else 0f,
            )
            if (s.swapTotalKb > 0) {
                val swapUsed = s.swapTotalKb - s.swapFreeKb
                LabeledBar(
                    label = "zRAM",
                    value = "${Format.memory(swapUsed)} of ${Format.memory(s.swapTotalKb)} compressed swap",
                    fraction = swapUsed.toFloat() / s.swapTotalKb,
                )
            }
            val apps = m.groups.count { it.kind == GroupKind.APP }
            Text(
                "${m.processCount} processes · $apps apps running",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LabeledBar(label: String, value: String, fraction: Float) {
    Column {
        Row {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(48.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
            drawStopIndicator = {},
        )
    }
}

@Composable
private fun Controls(
    controls: Controls,
    onQuery: (String) -> Unit,
    onSort: (SortBy) -> Unit,
    onFilter: (Filter) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = controls.query,
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Search apps and processes") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (controls.query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) { Icon(Icons.Default.Clear, contentDescription = "Clear search") }
                }
            },
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            item {
                FilterChip(controls.sort == SortBy.CPU, onClick = { onSort(SortBy.CPU) }, label = { Text("CPU") })
            }
            item {
                FilterChip(controls.sort == SortBy.MEMORY, onClick = { onSort(SortBy.MEMORY) }, label = { Text("Memory") })
            }
            item {
                FilterChip(controls.sort == SortBy.NAME, onClick = { onSort(SortBy.NAME) }, label = { Text("Name") })
            }
            item { Spacer(Modifier.width(8.dp)) }
            item {
                FilterChip(controls.filter == Filter.ALL, onClick = { onFilter(Filter.ALL) }, label = { Text("All") })
            }
            item {
                FilterChip(controls.filter == Filter.APPS, onClick = { onFilter(Filter.APPS) }, label = { Text("Apps") })
            }
            item {
                FilterChip(controls.filter == Filter.SYSTEM, onClick = { onFilter(Filter.SYSTEM) }, label = { Text("System") })
            }
        }
    }
}

@Composable
private fun GroupRow(
    group: UsageGroup,
    expanded: Boolean,
    packages: PackageInfoCache,
    showCpu: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GroupIcon(group, packages)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(group.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val subtitle = when (group.kind) {
                GroupKind.APP -> group.packageName + if (group.processes.size > 1) " · ${group.processes.size} processes" else ""
                GroupKind.SYSTEM_PROCESS -> "System process · pid ${group.processes.first().process.pid}"
                GroupKind.KERNEL -> "${group.processes.size} threads"
            }
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        UsageNumbers(cpuPercent = group.cpuPercent, rssKb = group.rssKb, showCpu = showCpu, bold = true)
        Icon(
            if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = if (expanded) "Collapse" else "Show processes",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ProcessRow(usage: ProcessUsage, showCpu: Boolean) {
    val p = usage.process
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(start = 68.dp, end = 40.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "pid ${p.pid} · ${Format.uid(p.uid)} · CPU time ${Format.cpuTime(p.cpuTicks)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        UsageNumbers(cpuPercent = usage.cpuPercent, rssKb = p.rssKb, showCpu = showCpu, bold = false)
    }
}

@Composable
private fun UsageNumbers(cpuPercent: Double, rssKb: Long, showCpu: Boolean, bold: Boolean) {
    Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(76.dp)) {
        Text(
            if (showCpu) Format.percent(cpuPercent) else "–",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.End,
        )
        Text(
            if (rssKb > 0) Format.memory(rssKb) else "–",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun GroupIcon(group: UsageGroup, packages: PackageInfoCache) {
    val sizePx = with(LocalDensity.current) { 40.dp.roundToPx() }
    val pkg = group.packageName
    val icon by produceState<ImageBitmap?>(initialValue = null, pkg) {
        value = pkg?.let { withContext(Dispatchers.IO) { packages.icon(it, sizePx) } }
    }
    val bitmap = icon
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = Modifier.size(40.dp))
    } else {
        val letter = when (group.kind) {
            GroupKind.KERNEL -> "K"
            else -> group.label.firstOrNull()?.uppercase() ?: "?"
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(letter, color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.titleMedium)
        }
    }
}
