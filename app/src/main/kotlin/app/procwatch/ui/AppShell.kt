package app.procwatch.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Top-level layout once Shizuku is connected: three tabs, plus the detail screen on top. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppShell(viewModel: MonitorViewModel, historyViewModel: HistoryViewModel) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val tab by viewModel.tab.collectAsStateWithLifecycle()
    val detailKey by viewModel.detailKey.collectAsStateWithLifecycle()
    val pendingStop by viewModel.pendingStop.collectAsStateWithLifecycle()
    val overlay by viewModel.overlay.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val cpuScale = if (settings.cpuPerCore) (ui.measurement?.system?.cpuCount ?: 1).toDouble() else 1.0
    CompositionLocalProvider(LocalCpuScale provides cpuScale) {
        ShellContent(viewModel, historyViewModel, ui, tab, detailKey, pendingStop, overlay)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShellContent(
    viewModel: MonitorViewModel,
    historyViewModel: HistoryViewModel,
    ui: MonitorUi,
    tab: Tab,
    detailKey: String?,
    pendingStop: PendingStop?,
    overlay: Overlay,
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showSnackbar(it) } }

    pendingStop?.let { ConfirmStopDialog(it, onConfirm = viewModel::confirmStop, onDismiss = viewModel::cancelStop) }

    when (overlay) {
        Overlay.SETTINGS -> {
            BackHandler { viewModel.showOverlay(Overlay.NONE) }
            SettingsScreen(viewModel)
            return
        }
        Overlay.AUDIT -> {
            BackHandler { viewModel.showOverlay(Overlay.SETTINGS) }
            AuditScreen(viewModel)
            return
        }
        Overlay.NONE -> Unit
    }

    val key = detailKey
    if (key != null) {
        BackHandler(onBack = viewModel::closeDetail)
        Box {
            DetailScreen(key, viewModel, historyViewModel, ui.measurement)
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (tab) {
                            Tab.OVERVIEW -> "ProcWatch"
                            Tab.PROCESSES -> "Processes"
                            Tab.HISTORY -> "History"
                        },
                    )
                },
                actions = {
                    if (tab == Tab.HISTORY) {
                        IconButton(onClick = {
                            historyViewModel.loadCpu(force = true)
                            historyViewModel.memory.value.keys.forEach { historyViewModel.loadMemory(it, force = true) }
                        }) { Icon(Icons.Default.Refresh, contentDescription = "Reload") }
                    }
                    IconButton(onClick = { viewModel.showOverlay(Overlay.SETTINGS) }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == Tab.OVERVIEW, onClick = { viewModel.selectTab(Tab.OVERVIEW) }, icon = { Icon(Icons.Default.Home, null) }, label = { Text("Overview") })
                NavigationBarItem(tab == Tab.PROCESSES, onClick = { viewModel.selectTab(Tab.PROCESSES) }, icon = { Icon(Icons.AutoMirrored.Filled.List, null) }, label = { Text("Processes") })
                NavigationBarItem(tab == Tab.HISTORY, onClick = { viewModel.selectTab(Tab.HISTORY) }, icon = { Icon(Icons.Default.DateRange, null) }, label = { Text("History") })
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            val m = ui.measurement
            when {
                tab == Tab.HISTORY -> HistoryScreen(historyViewModel, viewModel.packages, onOpen = viewModel::openDetail)
                m == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Reading processes…") }
                tab == Tab.OVERVIEW -> OverviewScreen(viewModel, m)
                else -> ProcessesScreen(viewModel, ui, m)
            }
        }
    }
}
