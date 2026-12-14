package app.procwatch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
                        "${Format.memory(used)} used · ${Format.memory(s.memAvailableKb)} free of ${Format.memory(s.memTotalKb)}",
                        if (s.memTotalKb > 0) used.toFloat() / s.memTotalKb else 0f,
                    )
                    Sparkline(device.map { it.memoryKb.toFloat() }, maxValue = s.memTotalKb.toFloat())
                    ChartCaption(device, "0–${Format.memory(s.memTotalKb)}")
                    if (s.swapTotalKb > 0) {
                        val swap = s.swapTotalKb - s.swapFreeKb
                        LabeledBar("zRAM", "${Format.memory(swap)} of ${Format.memory(s.swapTotalKb)} compressed swap", swap.toFloat() / s.swapTotalKb)
                    }
                    Text(
                        "${m.processCount} processes · ${m.groups.count { it.group.kind == GroupKind.APP }} apps in memory",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item(key = "attention-h") { SectionHeader("Needs attention") }
        if (attention.isEmpty()) {
            item(key = "attention-none") {
                Text(
                    if (m.isFirst || device.size < 30) {
                        "Watching… Apps are flagged after about a minute of high CPU use in the background."
                    } else {
                        "Nothing wasteful right now. Apps in memory but idle are normal: Android keeps them to reopen quickly."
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
