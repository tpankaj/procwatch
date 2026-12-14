package app.procwatch.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.procwatch.backend.ShizukuBackend
import app.procwatch.backend.ShizukuStatus

@Composable
fun SetupScreen(
    status: ShizukuStatus,
    onRequestPermission: () -> Unit,
    onCheckAgain: () -> Unit,
    onLimitedMode: () -> Unit,
) {
    val context = LocalContext.current
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("ProcWatch needs Shizuku", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Android doesn't let normal apps see other apps' CPU and memory. Shizuku gives " +
                    "ProcWatch the same access as a USB debugging (adb) session, without root.",
                style = MaterialTheme.typography.bodyMedium,
            )

            when (status) {
                ShizukuStatus.NotInstalled -> {
                    Step("1. Install Shizuku from Google Play.")
                    Button(onClick = { openStore(context) }) { Text("Get Shizuku") }
                    OutlinedButton(onClick = onCheckAgain) { Text("I've installed it") }
                }
                ShizukuStatus.NotRunning -> {
                    Step(
                        "Shizuku is installed but not running. It stops after every reboot.\n\n" +
                            "1. Connect to Wi-Fi.\n" +
                            "2. Open Shizuku and tap \"Start\" under \"Start via Wireless debugging\".\n" +
                            "3. The first time, tap \"Pairing\" and follow its steps: Settings → System → " +
                            "Developer options → Wireless debugging → Pair device with pairing code.\n" +
                            "4. Come back here.",
                    )
                    Button(onClick = { openShizuku(context) }) { Text("Open Shizuku") }
                    OutlinedButton(onClick = onCheckAgain) { Text("Check again") }
                }
                ShizukuStatus.NeedsPermission -> {
                    Step("Shizuku is running. Allow ProcWatch to use it.")
                    Button(onClick = onRequestPermission) { Text("Allow access") }
                }
                ShizukuStatus.PermissionDenied -> {
                    Step("Access was denied. In Shizuku, open \"Authorized applications\" and turn on ProcWatch.")
                    Button(onClick = { openShizuku(context) }) { Text("Open Shizuku") }
                    OutlinedButton(onClick = onCheckAgain) { Text("Check again") }
                }
                ShizukuStatus.TooOld -> {
                    Step("Your Shizuku version is too old. Update it from Google Play.")
                    Button(onClick = { openStore(context) }) { Text("Update Shizuku") }
                }
                ShizukuStatus.Connecting -> {
                    CircularProgressIndicator()
                    Step("Starting the monitor…")
                }
                is ShizukuStatus.Failed -> {
                    Step("Couldn't start the monitor: ${status.message}")
                    Button(onClick = onCheckAgain) { Text("Try again") }
                }
                ShizukuStatus.Ready -> Unit
            }

            if (status != ShizukuStatus.Connecting) {
                TextButton(onClick = onLimitedMode) { Text("Continue without Shizuku (limited)") }
            }
        }
    }
}

@Composable
private fun Step(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge)
}

private fun openShizuku(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage(ShizukuBackend.SHIZUKU_PACKAGE)
    if (intent != null) context.startActivity(intent) else openStore(context)
}

private fun openStore(context: Context) {
    val pkg = ShizukuBackend.SHIZUKU_PACKAGE
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=$pkg".toUri()))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=$pkg".toUri()))
    }
}
