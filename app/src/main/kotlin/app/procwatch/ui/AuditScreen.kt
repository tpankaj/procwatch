package app.procwatch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.procwatch.core.classify.Tier

/** Every installed app with the tier the kill-protection rules give it, so the rules can be checked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditScreen(viewModel: MonitorViewModel) {
    val entries by produceState<List<AuditEntry>?>(initialValue = null) { value = viewModel.auditInstalledApps() }
    var tier by rememberSaveable { mutableStateOf(Tier.PROTECTED) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Protection rules") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.showOverlay(Overlay.SETTINGS) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        val list = entries
        if (list == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        val counts = list.groupingBy { it.classification.tier }.eachCount()
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                Text(
                    "How each installed app is treated when it isn't on screen or playing. Apps in use always need a " +
                        "confirmation; protected apps can never be stopped from ProcWatch.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            item {
                LazyRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(Tier.entries.size) { i ->
                        val t = Tier.entries[i]
                        FilterChip(t == tier, onClick = { tier = t }, label = { Text("${tierName(t)} (${counts[t] ?: 0})") })
                    }
                }
            }
            items(list.filter { it.classification.tier == tier }, key = { it.packageName }) { e ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(e.packageName, e.label, viewModel.packages, size = 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${e.packageName} · ${e.classification.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

fun tierName(t: Tier): String = when (t) {
    Tier.PROTECTED -> "Protected"
    Tier.NEVER_KILL -> "Never kill"
    Tier.CAUTION -> "Ask first"
    Tier.KILLABLE -> "Can stop"
}
