package app.procwatch

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.procwatch.backend.ShizukuStatus
import app.procwatch.ui.AppShell
import app.procwatch.ui.HistoryViewModel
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
            ProcWatchTheme {
                val status by viewModel.status.collectAsStateWithLifecycle()
                if (status == ShizukuStatus.Ready) {
                    AppShell(viewModel, historyViewModel)
                } else {
                    SetupScreen(
                        status = status,
                        onRequestPermission = viewModel::requestPermission,
                        onCheckAgain = viewModel::refreshShizuku,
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
