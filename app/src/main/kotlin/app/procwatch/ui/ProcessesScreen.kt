package app.procwatch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.procwatch.core.calc.ProcessUsage

/** The full, searchable list of apps and processes. */
@Composable
fun ProcessesScreen(viewModel: MonitorViewModel, ui: MonitorUi, m: Measurement) {
    val controls by viewModel.controlState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Controls(
            controls = controls,
            hideIdle = settings.hideIdle,
            onQuery = viewModel::setQuery,
            onSort = viewModel::setSort,
            onFilter = viewModel::setFilter,
            onHideIdle = viewModel::setHideIdle,
        )
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize()) {
            if (ui.visibleGroups.isEmpty()) {
                item { Text("Nothing to show", Modifier.padding(24.dp)) }
            }
            for (gu in ui.visibleGroups) {
                val group = gu.group
                val expanded = group.key in controls.expanded
                item(key = group.key) {
                    GroupSummaryRow(gu, viewModel.packages, showCpu = !m.isFirst, onClick = { viewModel.toggleExpanded(group.key) }) {
                        Icon(
                            if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (expanded) "Collapse" else "Show processes and actions",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (expanded) {
                    item(key = "${group.key}/actions") {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(start = 68.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                        ) {
                            StopControls(
                                gu,
                                onStop = { viewModel.requestStop(gu, it) },
                                onNeverKill = { never -> group.packageName?.let { viewModel.setNeverKill(it, never) } },
                            )
                            TextButton(onClick = { viewModel.openDetail(group.key) }) { Text("Details and history") }
                        }
                    }
                    items(
                        group.processes.sortedByDescending { it.cpuPercent },
                        key = { "${group.key}/${it.process.pid}" },
                    ) { ProcessRow(it, m, showCpu = !m.isFirst) }
                }
            }
            if (ui.hiddenIdleCount > 0) {
                item(key = "hidden-idle") {
                    Text(
                        "${ui.hiddenIdleCount} idle apps and processes hidden. They're cached or waiting and use no CPU.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun ProcessRow(usage: ProcessUsage, m: Measurement, showCpu: Boolean) {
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
        UsageNumbers(cpuPercent = usage.cpuPercent, memoryKb = m.memoryOf(p.pid, p.rssKb), showCpu = showCpu, bold = false)
    }
}

@Composable
private fun Controls(
    controls: Controls,
    hideIdle: Boolean,
    onQuery: (String) -> Unit,
    onSort: (SortBy) -> Unit,
    onFilter: (Filter) -> Unit,
    onHideIdle: (Boolean) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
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
            item { FilterChip(controls.sort == SortBy.CPU, onClick = { onSort(SortBy.CPU) }, label = { Text("CPU") }) }
            item { FilterChip(controls.sort == SortBy.MEMORY, onClick = { onSort(SortBy.MEMORY) }, label = { Text("Memory") }) }
            item { FilterChip(controls.sort == SortBy.NAME, onClick = { onSort(SortBy.NAME) }, label = { Text("Name") }) }
            item { Spacer(Modifier.width(8.dp)) }
            item { FilterChip(hideIdle, onClick = { onHideIdle(!hideIdle) }, label = { Text("Hide idle") }) }
            item { FilterChip(controls.filter == Filter.ALL, onClick = { onFilter(Filter.ALL) }, label = { Text("All") }) }
            item { FilterChip(controls.filter == Filter.APPS, onClick = { onFilter(Filter.APPS) }, label = { Text("Apps") }) }
            item { FilterChip(controls.filter == Filter.SYSTEM, onClick = { onFilter(Filter.SYSTEM) }, label = { Text("System") }) }
        }
    }
}
