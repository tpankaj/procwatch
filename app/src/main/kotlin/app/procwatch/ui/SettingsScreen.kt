package app.procwatch.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.procwatch.BuildConfig
import app.procwatch.data.Settings
import app.procwatch.data.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: MonitorViewModel) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val update = viewModel::updateSettings
    val context = LocalContext.current
    var exporting by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        exporting = true
        viewModel.exportDiagnostics(uri) { ok ->
            exporting = false
            Toast.makeText(context, if (ok) "Diagnostics saved" else "Couldn't save diagnostics", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.showOverlay(Overlay.NONE) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item { SectionHeader("Monitoring") }
            item {
                Choice("Refresh every", Settings.INTERVALS, s.intervalSeconds, { "$it s" }) { v -> update { it.copy(intervalSeconds = v) } }
            }
            item {
                Toggle(
                    "CPU % per core",
                    "Show app CPU like the top command: 100% = one core fully busy. Off: share of the whole phone (all cores).",
                    s.cpuPerCore,
                ) { v -> update { it.copy(cpuPerCore = v) } }
            }
            item {
                Toggle(
                    "Accurate memory (PSS)",
                    "Measures PSS for every process every 30 s with dumpsys meminfo. More accurate than RSS, which counts " +
                        "shared memory once per app, but costs some CPU while ProcWatch is open.",
                    s.usePss,
                ) { v -> update { it.copy(usePss = v) } }
            }
            item {
                Toggle("Hide idle apps", "Hide cached apps and system processes that use no CPU.", s.hideIdle) { v -> update { it.copy(hideIdle = v) } }
            }

            item { SectionHeader("Wasteful apps") }
            item {
                Choice("Background CPU above", Settings.CPU_THRESHOLDS, s.backgroundCpuThreshold, { "$it%" }) { v ->
                    update { it.copy(backgroundCpuThreshold = v) }
                }
            }
            item {
                Text(
                    "Average over 2 minutes, as a share of the whole phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            item {
                Choice("Memory above (when low)", Settings.MEMORY_THRESHOLDS, s.memoryThresholdMb, { if (it >= 1000) "${it / 1000} GB" else "$it MB" }) { v ->
                    update { it.copy(memoryThresholdMb = v) }
                }
            }

            item { SectionHeader("Stopping apps") }
            item {
                Toggle(
                    "Confirm before stopping",
                    "Ask before stopping apps you installed. System apps and apps in use always ask.",
                    s.confirmKillable,
                ) { v -> update { it.copy(confirmKillable = v) } }
            }
            item {
                Text(
                    if (s.neverKill.isEmpty()) "Never-kill list: empty. Add apps from their Stop buttons." else "Never-kill list",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(s.neverKill.sorted(), key = { "nk/$it" }) { pkg ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(pkg, pkg, viewModel.packages, size = 32.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(viewModel.packages.label(pkg), style = MaterialTheme.typography.bodyMedium)
                        Text(pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { viewModel.setNeverKill(pkg, false) }) { Icon(Icons.Default.Close, contentDescription = "Remove") }
                }
            }
            item {
                Clickable("Check protection rules", "See which installed apps are protected, need a confirmation, or can be stopped, and why.") {
                    viewModel.showOverlay(Overlay.AUDIT)
                }
            }

            item { SectionHeader("Appearance") }
            item {
                Choice("Theme", ThemeMode.entries, s.theme, {
                    when (it) {
                        ThemeMode.SYSTEM -> "System"
                        ThemeMode.LIGHT -> "Light"
                        ThemeMode.DARK -> "Dark"
                    }
                }) { v -> update { it.copy(theme = v) } }
            }

            item { SectionHeader("Troubleshooting") }
            item {
                Clickable(
                    if (exporting) "Saving diagnostics…" else "Save diagnostics",
                    "Saves a text file with this phone's raw dumpsys output and what ProcWatch read from it, to check " +
                        "numbers that look wrong. It lists your installed apps and their usage; it stays on the phone " +
                        "unless you share it.",
                ) {
                    if (!exporting) exportLauncher.launch("procwatch-diagnostics.txt")
                }
            }
            item {
                Text(
                    "ProcWatch ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun Toggle(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun <T> Choice(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options.size) { i ->
                val o = options[i]
                FilterChip(o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) })
            }
        }
    }
}

@Composable
private fun Clickable(title: String, description: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
