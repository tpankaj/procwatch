package app.procwatch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.procwatch.core.aggregate.GroupKind

/** Device totals with recent charts, apps that need attention, and the top CPU and memory users. */
@Composable
fun OverviewScreen(viewModel: MonitorViewModel, m: Measurement) {
    val device = viewModel.history.device()
    val s = m.system
    val attention = m.groups.filter { it.waste.isNotEmpty() }.sortedByDescending { it.group.cpuPercent }
    val topCpu = m.groups.sortedByDescending { it.group.cpuPercent }.take(5)
    val topMemory = m.groups.filter { it.group.kind != GroupKind.KERNEL }.sortedByDescending { it.memoryKb }.take(5)
    val open = { gu: GroupUi -> viewModel.openDetail(gu.group.key) }

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "cpu") {
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val cpu = m.deviceCpuPercent
                    LabeledBar(
                        "CPU",
                        if (cpu == null) "measuring…" else "${Format.percent(cpu)} of ${s.cpuCount} cores in use",
                        ((cpu ?: 0.0) / 100).toFloat(),
                    )
                    Sparkline(device.map { it.cpuPercent.toFloat() }, maxValue = 100f)
                    ChartCaption(device, "0–100%")
                }
            }
        }
        item(key = "ram") {
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val used = s.memTotalKb - s.memAvailableKb
                    LabeledBar(
                        "RAM",
                        "${Format.memory(used)} used · ${Format.memory(s.memAvailableKb)} available of ${Format.memory(s.memTotalKb)}",
                        if (s.memTotalKb > 0) used.toFloat() / s.memTotalKb else 0f,
                    )
                    Sparkline(device.map { it.memoryKb.toFloat() }, maxValue = s.memTotalKb.toFloat())
                    ChartCaption(device, "0–${Format.memory(s.memTotalKb)}")
                    if (s.swapTotalKb > 0) {
                        val swap = s.swapTotalKb - s.swapFreeKb
                        LabeledBar("zRAM", "${Format.memory(swap)} of ${Format.memory(s.swapTotalKb)} compressed swap", swap.toFloat() / s.swapTotalKb)
                    }
                    Text(
                        "${m.processCount} processes · ${m.groups.count { it.group.kind == GroupKind.APP }} apps in memory · " +
                            "available = free plus what Android can reclaim without killing anything",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item(key = "ram-breakdown") { RamBreakdownCard(viewModel, m) }
        item(key = "attention-h") { SectionHeader("Needs attention") }
        if (attention.isEmpty()) {
            item(key = "attention-none") {
                Text(
                    if (m.isFirst || device.size < 30) {
                        "Watching… Apps are flagged after about a minute of high CPU use in the background."
                    } else {
                        "Nothing is using much CPU in the background right now. See above for what is holding RAM."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        items(attention, key = { "attention/${it.group.key}" }) { GroupSummaryRow(it, viewModel.packages, !m.isFirst, { open(it) }) }
        item(key = "cpu-h") { SectionHeader("Top CPU right now") }
        items(topCpu, key = { "cpu/${it.group.key}" }) { GroupSummaryRow(it, viewModel.packages, !m.isFirst, { open(it) }) }
        item(key = "mem-h") { SectionHeader(if (m.usingPss) "Top memory (PSS)" else "Top memory (RSS)") }
        items(topMemory, key = { "mem/${it.group.key}" }) { GroupSummaryRow(it, viewModel.packages, !m.isFirst, { open(it) }) }
    }
}

@Composable
fun ChartCaption(points: List<app.procwatch.core.history.Point>, range: String) {
    val seconds = if (points.size < 2) 0 else (points.last().timeMs - points.first().timeMs) / 1000
    Text(
        if (points.size < 2) "Chart fills in while ProcWatch is open" else "Last ${Format.seconds(seconds)} while open · $range",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Android's own breakdown of where RAM goes (from `dumpsys meminfo`), including the parts that
 * belong to no app, plus the "stop all cached apps" action.
 */
@Composable
fun RamBreakdownCard(viewModel: MonitorViewModel, m: Measurement) {
    val stopping by viewModel.bulkStopping.collectAsStateWithLifecycle()
    val pending by viewModel.pendingBulkStop.collectAsStateWithLifecycle()
    pending?.let {
        BulkStopDialog(it, viewModel::toggleBulkSelection, viewModel::setBulkSelection, viewModel::confirmBulkStop, viewModel::cancelBulkStop)
    }

    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Where your RAM is", style = MaterialTheme.typography.titleMedium)
            val r = m.ram
            if (r == null) {
                Text(
                    "Measuring… Android takes a few seconds to add this up.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                // Advertised size (e.g. 16 GB) when known, else what the kernel sees.
                val whole = m.reservedKb?.let { m.system.memTotalKb + it } ?: r.totalKb
                val swapUsed = m.system.swapTotalKb - m.system.swapFreeKb
                BreakdownRow("Apps and system in use", r.usedPssKb, whole,
                    "Processes Android counts as active: the app on screen, system services, keyboard, launcher")
                BreakdownRow("Cached apps", r.cachedPssKb, whole,
                    "Idle apps kept for quick relaunch. Android kills these first when it needs RAM")
                BreakdownRow("Kernel", r.kernelKb, whole, "The Linux kernel's own memory: page tables, buffers, stacks")
                BreakdownRow(
                    "GPU, drivers and untracked", r.lostKb, whole,
                    "Memory no process owns, mostly graphics and hardware buffers" +
                        (r.gpuKb?.let { " (GPU alone: ${Format.memory(it)})" } ?: ""),
                )
                if (r.zramPhysicalKb > 0) {
                    BreakdownRow("Compressed swap (zram)", r.zramPhysicalKb, whole,
                        "RAM holding ${Format.memory(swapUsed)} of app memory, compressed")
                }
                m.reservedKb?.let {
                    BreakdownRow("Reserved at boot", it, whole,
                        "Never visible to Android: modem, firmware and other hardware carve-outs")
                }
                BreakdownRow("File cache", r.cachedKernelKb, whole, "Copies of files; dropped instantly when RAM is needed")
                BreakdownRow("Free", r.freeKb, whole, "Not used at all")
                Text(
                    "Android's own accounting, refreshed every minute. App figures count compressed memory at " +
                        "its full size, so the rows can add up to more than ${Format.memory(whole)}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val targets = m.stoppableCached
            FilledTonalButton(
                onClick = { viewModel.requestStopCached(m) },
                enabled = targets.isNotEmpty() && !stopping,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    when {
                        stopping -> "Stopping…"
                        targets.isEmpty() -> "No cached apps that are safe to stop"
                        else -> "Free up RAM: choose from ${targets.size} cached ${if (targets.size == 1) "app" else "apps"}"
                    },
                )
            }
        }
    }
}

@Composable
private fun BreakdownRow(label: String, kb: Long, wholeKb: Long, note: String) {
    Column {
        Row {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(Format.memory(kb), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(
            progress = { if (wholeKb > 0) (kb.toFloat() / wholeKb).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            drawStopIndicator = {},
        )
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun BulkStopDialog(
    p: PendingBulkStop,
    onToggle: (String) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val n = p.chosen.size
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Free up RAM") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Pick which cached apps to stop. Apps of ${Format.memory(BULK_PRESELECT_KB)} or more are " +
                        "ticked to start with. They can start again when a notification or scheduled job needs them.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row {
                    TextButton(onClick = { onSelectAll(true) }) { Text("Select all") }
                    TextButton(onClick = { onSelectAll(false) }) { Text("Select none") }
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(p.groups, key = { it.group.key }) { gu ->
                        val pkg = gu.group.packageName ?: return@items
                        Row(
                            Modifier.fillMaxWidth().toggleable(pkg in p.selected, role = Role.Checkbox) { onToggle(pkg) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = pkg in p.selected, onCheckedChange = null, modifier = Modifier.padding(8.dp))
                            Text(gu.group.label, modifier = Modifier.weight(1f))
                            Text(Format.memory(gu.memoryKb), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (p.skippedCount > 0) {
                    Text(
                        "Not listed: ${p.skippedCount} other cached ${if (p.skippedCount == 1) "app" else "apps"} " +
                            "(system apps, Play services, protected apps and your never-kill list).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = n > 0) {
                Text(if (n == 0) "Stop" else "Stop $n · ${Format.memory(p.memoryKb)}")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
