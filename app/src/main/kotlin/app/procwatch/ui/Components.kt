package app.procwatch.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.aggregate.UsageGroup
import app.procwatch.core.classify.Tier
import app.procwatch.core.kill.StopAction
import app.procwatch.core.kill.StopOutcome
import app.procwatch.core.model.ProcState
import app.procwatch.core.waste.WasteReason
import app.procwatch.data.PackageInfoCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Multiplier for app CPU percentages: 1 = share of the whole phone (default), core count = share
 * of one core (the "CPU % per core" setting). Device-wide CPU is always shown as a share of the phone.
 */
val LocalCpuScale = compositionLocalOf { 1.0 }

fun describe(reason: WasteReason, cpuScale: Double = 1.0): String = when (reason) {
    is WasteReason.BackgroundCpu ->
        "Using ${Format.percent(reason.avgPercent * cpuScale)} CPU in the background (average over ${Format.seconds(reason.windowSeconds)})"
    is WasteReason.RestartChurn -> "Started again by itself after ${reason.restarts} stops"
    is WasteReason.MemoryHog -> "Holding ${Format.memory(reason.memoryKb)} while memory is low"
}

fun subtitleOf(group: UsageGroup): String = when (group.kind) {
    GroupKind.APP -> buildString {
        if (group.state != ProcState.UNKNOWN) append(group.state.label).append(" · ")
        append(group.packageName)
        if (group.processes.size > 1) append(" · ${group.processes.size} processes")
    }
    GroupKind.SYSTEM_PROCESS -> "System process · pid ${group.processes.first().process.pid}"
    GroupKind.KERNEL -> "${group.processes.size} threads"
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
fun WasteLines(reasons: List<WasteReason>) {
    val scale = LocalCpuScale.current
    for (r in reasons) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(describe(r, scale), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

/** A tappable app/process row with icon, name, subtitle and current CPU and memory. */
@Composable
fun GroupSummaryRow(
    gu: GroupUi,
    packages: PackageInfoCache,
    showCpu: Boolean,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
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
            Text(
                subtitleOf(group),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            WasteLines(gu.waste)
        }
        Spacer(Modifier.width(8.dp))
        UsageNumbers(cpuPercent = group.cpuPercent, memoryKb = gu.memoryKb, showCpu = showCpu, bold = true)
        trailing()
    }
}

@Composable
fun UsageNumbers(cpuPercent: Double, memoryKb: Long, showCpu: Boolean, bold: Boolean) {
    Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(76.dp)) {
        Text(
            if (showCpu) Format.percent(cpuPercent * LocalCpuScale.current) else "–",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.End,
        )
        Text(
            if (memoryKb > 0) Format.memory(memoryKb) else "–",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
fun AppIcon(packageName: String?, fallbackLabel: String, packages: PackageInfoCache, size: Dp = 40.dp) {
    val sizePx = with(LocalDensity.current) { size.roundToPx() }
    val icon by produceState<ImageBitmap?>(initialValue = null, packageName) {
        value = packageName?.let { withContext(Dispatchers.IO) { packages.icon(it, sizePx) } }
    }
    val bitmap = icon
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = Modifier.size(size))
    } else {
        Box(
            Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                fallbackLabel.firstOrNull()?.uppercase() ?: "?",
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
fun GroupIcon(group: UsageGroup, packages: PackageInfoCache, size: Dp = 40.dp) {
    AppIcon(group.packageName, if (group.kind == GroupKind.KERNEL) "K" else group.label, packages, size)
}

@Composable
fun LabeledBar(label: String, value: String, fraction: Float) {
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

/**
 * Line chart of evenly spaced samples, scaled to [maxValue] (or the data's max). Draws nothing
 * meaningful with fewer than two points.
 */
@Composable
fun Sparkline(
    values: List<Float>,
    modifier: Modifier = Modifier,
    maxValue: Float? = null,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(72.dp)) {
        drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
        if (values.size < 2) return@Canvas
        val top = (maxValue ?: values.max()).coerceAtLeast(0.0001f)
        val stepX = size.width / (values.size - 1)
        val line = Path()
        values.forEachIndexed { i, v ->
            val x = i * stepX
            val y = size.height * (1f - (v / top).coerceIn(0f, 1f))
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(fill, color.copy(alpha = 0.15f))
        drawPath(line, color, style = Stroke(width = 2.dp.toPx()))
    }
}

/** Tier explanation, stop outcome, and Stop / Force stop / never-kill buttons. */
@Composable
fun StopControls(
    gu: GroupUi,
    onStop: (StopAction) -> Unit,
    onNeverKill: (Boolean) -> Unit,
    extraLinks: @Composable RowScope.() -> Unit = {},
) {
    val c = gu.classification
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val icon = when (c.tier) {
                Tier.PROTECTED, Tier.NEVER_KILL -> Icons.Default.Lock
                Tier.CAUTION -> Icons.Default.Warning
                Tier.KILLABLE -> null
            }
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (c.tier == Tier.CAUTION) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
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
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (c.tier == Tier.NEVER_KILL) {
                LinkButton("Remove from never-kill list") { onNeverKill(false) }
            } else if (c.canStop) {
                LinkButton("Never kill this app") { onNeverKill(true) }
            }
            extraLinks()
        }
    }
}

/** A text button without side padding, so it lines up with the text above it. */
@Composable
fun LinkButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp)) { Text(text) }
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
fun ConfirmStopDialog(p: PendingStop, onConfirm: () -> Unit, onDismiss: () -> Unit) {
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
