package app.procwatch.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.procwatch.data.LimitedData
import app.procwatch.data.LimitedSnapshot
import app.procwatch.data.PackageInfoCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Shown when the user continues without Shizuku: device memory and per-app screen time, which a
 * normal app may read. No per-process CPU/memory and no stopping apps.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LimitedScreen(packages: PackageInfoCache, onSetUpShizuku: () -> Unit) {
    val context = LocalContext.current
    var reload by remember { mutableIntStateOf(0) }
    var data by remember { mutableStateOf<LimitedSnapshot?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reload++ }
    LaunchedEffect(reload) { data = withContext(Dispatchers.IO) { LimitedData.load(context, packages) } }

    Scaffold(topBar = { TopAppBar(title = { Text("ProcWatch (limited)") }) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Without Shizuku, Android only lets ProcWatch see the phone's total memory and how long " +
                                "you used each app. Per-app CPU and memory, and stopping apps, need Shizuku.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(onClick = onSetUpShizuku) { Text("Set up Shizuku") }
                    }
                }
            }
            val d = data ?: return@LazyColumn
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    val used = d.memTotalKb - d.memAvailableKb
                    LabeledBar(
                        "RAM",
                        "${Format.memory(used)} used · ${Format.memory(d.memAvailableKb)} available of ${Format.memory(d.memTotalKb)}" +
                            if (d.lowMemory) " · low" else "",
                        if (d.memTotalKb > 0) used.toFloat() / d.memTotalKb else 0f,
                    )
                }
            }
            item { SectionHeader("Screen time, last 24 hours") }
            if (!d.hasUsageAccess) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Allow usage access to see how long each app was used.", style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) {
                            Text("Open usage access settings")
                        }
                    }
                }
            } else if (d.usage.isEmpty()) {
                item { Text("No app use recorded yet.", Modifier.padding(16.dp)) }
            }
            items(d.usage, key = { it.packageName }) { u ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(u.packageName, u.label, packages, size = 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(u.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            buildString {
                                append("Last used ${Format.since(u.lastUsedMs)}")
                                if (u.foregroundServiceMs > 0) append(" · background service ${Format.seconds(u.foregroundServiceMs / 1000)}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(Format.seconds(u.foregroundMs / 1000), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
