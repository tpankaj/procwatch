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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import app.procwatch.core.classify.Tier
import app.procwatch.core.kill.StopAction
import app.procwatch.core.kill.StopOutcome
import app.procwatch.core.model.ProcState
import app.procwatch.data.PackageInfoCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorScreen(viewModel: MonitorViewModel) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val controls by viewModel.controlState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pendingStop by viewModel.pendingStop.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showSnackbar(it) } }

    pendingStop?.let { ConfirmStopDialog(it, onConfirm = viewModel::confirmStop, onDismiss = viewModel::cancelStop) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("ProcWatch") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val m = ui.measurement
            if (m == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Reading processes…") }
                return@Column
            }
            SystemSummary(m)
            Controls(
                controls = controls,
                hideIdle = settings.hideIdle,
                onQuery = viewModel::setQuery,
                onSort = viewModel::setSort,
                onFilter = viewModel::setFilter,
                onHideIdle = viewModel::setHideIdle,
            )
            HorizontalDivider()
            ProcessList(ui, controls, m.isFirst, viewModel)
        }
    }
}

@Composable
private fun ProcessList(ui: MonitorUi, controls: Controls, isFirst: Boolean, viewModel: MonitorViewModel) {
    LazyColumn(Modifier.fillMaxSize()) {
        if (ui.visibleGroups.isEmpty()) {
            item { Text("Nothing to show", Modifier.padding(24.dp)) }
        }
        for (gu in ui.visibleGroups) {
            val group = gu.group
            val expanded = group.key in controls.expanded
            item(key = group.key) {
                GroupRow(gu, expanded, viewModel.packages, showCpu = !isFirst) { viewModel.toggleExpanded(group.key) }
            }
            if (expanded) {
                item(key = "${group.key}/actions") {
                    ActionsRow(
                        gu,
                        onStop = { viewModel.requestStop(gu, it) },
                        onNeverKill = { never -> group.packageName?.let { viewModel.setNeverKill(it, never) } },
                    )
                }
                items(
                    group.processes.sortedByDescending { it.cpuPercent },
                    key = { "${group.key}/${it.process.pid}" },
                ) { ProcessRow(it, showCpu = !isFirst) }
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

@Composable
private fun ActionsRow(gu: GroupUi, onStop: (StopAction) -> Unit, onNeverKill: (Boolean) -> Unit) {
    val c = gu.classification
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(start = 68.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (icon, tint) = when (c.tier) {
                Tier.PROTECTED, Tier.NEVER_KILL -> Icons.Default.Lock to MaterialTheme.colorScheme.onSurfaceVariant
                Tier.CAUTION -> Icons.Default.Warning to MaterialTheme.colorScheme.tertiary
                Tier.KILLABLE -> null to MaterialTheme.colorScheme.onSurfaceVariant
            }
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                when (c.tier) {
                    Tier.PROTECTED -> "Protected: ${c.reason}"
                    Tier.NEVER_KILL -> c.reason
                    Tier.CAUTION -> "Careful: ${c.reason}"
                    Tier.KILLABLE -> c.reason
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        gu.stop?.let { StopStatus(it.outcome, it.stops, it.restarts) }
        if (c.canStop) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onStop(StopAction.STOP_BACKGROUND) }) { Text("Stop") }
                OutlinedButton(onClick = { onStop(StopAction.FORCE_STOP) }) { Text("Force stop") }
            }
        }
        if (c.tier == Tier.NEVER_KILL) {
            TextButton(onClick = { onNeverKill(false) }) { Text("Remove from never-kill list") }
        } else if (c.canStop) {
            TextButton(onClick = { onNeverKill(true) }) { Text("Never kill this app") }
        }
    }
}

@Composable
private fun StopStatus(outcome: StopOutcome, stops: Int, restarts: Int) {
    val text = when (outcome) {
        StopOutcome.Pending -> "Stopping…"
        StopOutcome.Gone -> "Stopped and not running."
        StopOutcome.Survived -> "Still running after the stop: Android kept it alive."
        is StopOutcome.Restarted -> "Started again ${outcome.afterSeconds} s after being stopped."
    } + if (stops > 1) " Stopped $stops times, came back $restarts." else ""
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun ConfirmStopDialog(p: PendingStop, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val g = p.group.group
    val force = p.action == StopAction.FORCE_STOP
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (force) "Force stop ${g.label}?" else "Stop ${g.label}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (p.group.classification.tier == Tier.CAUTION) {
                    Text("Careful: ${p.group.classification.reason}.", fontWeight = FontWeight.SemiBold)
                }
                Text(
                    if (force) {
                        "Ends all of its processes and cancels its alarms, scheduled jobs and notifications " +
                            "until you open it again, like Settings → Apps → Force stop."
                    } else {
                        "Ends its background processes. It can start again normally, for example when a " +
                            "notification arrives."
                    },
                )
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(if (force) "Force stop" else "Stop") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
            val apps = m.groups.count { it.group.kind == GroupKind.APP }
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
    hideIdle: Boolean,
    onQuery: (String) -> Unit,
    onSort: (SortBy) -> Unit,
    onFilter: (Filter) -> Unit,
    onHideIdle: (Boolean) -> Unit,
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
                FilterChip(hideIdle, onClick = { onHideIdle(!hideIdle) }, label = { Text("Hide idle") })
            }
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
    gu: GroupUi,
    expanded: Boolean,
    packages: PackageInfoCache,
    showCpu: Boolean,
    onClick: () -> Unit,
) {
    val group = gu.group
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
                GroupKind.APP -> buildString {
                    if (group.state != ProcState.UNKNOWN) append(group.state.label).append(" · ")
                    append(group.packageName)
                    if (group.processes.size > 1) append(" · ${group.processes.size} processes")
                }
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
