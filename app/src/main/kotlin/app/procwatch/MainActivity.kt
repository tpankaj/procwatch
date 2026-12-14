package app.procwatch

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.procwatch.backend.ShizukuStatus
import app.procwatch.ui.AppShell
import app.procwatch.ui.HistoryViewModel
import app.procwatch.ui.LimitedScreen
import app.procwatch.ui.MonitorViewModel
import app.procwatch.ui.SetupScreen
import app.procwatch.ui.theme.ProcWatchTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MonitorViewModel by viewModels()
    private val historyViewModel: HistoryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            ProcWatchTheme(settings.theme) {
                val status by viewModel.status.collectAsStateWithLifecycle()
                val limited by viewModel.limitedMode.collectAsStateWithLifecycle()
                when {
                    status == ShizukuStatus.Ready -> AppShell(viewModel, historyViewModel)
                    limited -> {
                        BackHandler { viewModel.setLimitedMode(false) }
                        LimitedScreen(viewModel.packages, onSetUpShizuku = { viewModel.setLimitedMode(false) })
                    }
                    else -> SetupScreen(
                        status = status,
                        onRequestPermission = viewModel::requestPermission,
                        onCheckAgain = viewModel::refreshShizuku,
                        onLimitedMode = { viewModel.setLimitedMode(true) },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The user may have just started Shizuku or changed its permission in another app.
        viewModel.refreshShizuku()
        // Default apps (launcher, keyboard…) may have changed while we were away.
        viewModel.refreshRoles()
    }
}
