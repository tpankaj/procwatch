package app.procwatch.ui

import android.app.Application
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.procwatch.ProcWatchApp
import app.procwatch.core.parse.AppMemoryHistory
import app.procwatch.core.parse.BatteryStatsParser
import app.procwatch.core.parse.CpuTime
import app.procwatch.core.parse.ProcStatsParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Load<out T> {
    data object Idle : Load<Nothing>
    data object Loading : Load<Nothing>
    data class Done<T>(val value: T, val atMs: Long) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

data class CpuRow(val uid: Int, val packageName: String?, val label: String, val cpu: CpuTime)

data class CpuHistory(val sinceEpochMs: Long?, val rows: List<CpuRow>) {
    val totalMs: Long = rows.sumOf { it.cpu.totalMs }
    fun forUid(uid: Int): CpuRow? = rows.firstOrNull { it.uid == uid }
    fun rankOf(uid: Int): Int? = rows.indexOfFirst { it.uid == uid }.takeIf { it >= 0 }?.plus(1)
}

data class MemoryRow(val label: String, val app: AppMemoryHistory)

data class MemoryHistory(val hours: Int, val rows: List<MemoryRow>) {
    fun forPackage(pkg: String): MemoryRow? = rows.firstOrNull { it.app.packageName == pkg }
}

/**
 * Loads the usage history Android records by itself: CPU time per app since the last full charge
 * (batterystats) and memory over the last hours (procstats). Read on demand; cached for a minute.
 */
class HistoryViewModel(app: Application) : AndroidViewModel(app) {
    private val procWatch = app as ProcWatchApp
    private val backend = procWatch.backend
    private val packages = procWatch.packages

    @VisibleForTesting internal val _cpu = MutableStateFlow<Load<CpuHistory>>(Load.Idle)
    val cpu: StateFlow<Load<CpuHistory>> = _cpu

    @VisibleForTesting internal val _memory = MutableStateFlow<Map<Int, Load<MemoryHistory>>>(emptyMap())
    val memory: StateFlow<Map<Int, Load<MemoryHistory>>> = _memory

    fun loadCpu(force: Boolean = false) {
        if (!needsLoad(_cpu.value, force)) return
        _cpu.value = Load.Loading
        viewModelScope.launch {
            val text = backend.dumpsys("batterystats", "-c")
            _cpu.value = if (text == null) {
                Load.Failed("Couldn't read battery stats. Is Shizuku running?")
            } else {
                Load.Done(withContext(Dispatchers.Default) { buildCpu(text) }, SystemClock.elapsedRealtime())
            }
        }
    }

    fun loadMemory(hours: Int, force: Boolean = false) {
        if (!needsLoad(_memory.value[hours] ?: Load.Idle, force)) return
        _memory.update { it + (hours to Load.Loading) }
        viewModelScope.launch {
            val text = backend.dumpsys("procstats", "--hours", hours.toString())
            val result: Load<MemoryHistory> = if (text == null) {
                Load.Failed("Couldn't read memory history. Is Shizuku running?")
            } else {
                val report = withContext(Dispatchers.Default) { ProcStatsParser.parse(text) }
                if (report.apps.isEmpty()) {
                    Load.Failed("Android has no memory history yet. It's collected in the background over a few hours.")
                } else {
                    val rows = withContext(Dispatchers.IO) {
                        report.apps.map { MemoryRow(packages.label(it.packageName), it) }.sortedByDescending { it.app.avgPssKb }
                    }
                    Load.Done(MemoryHistory(report.hours ?: hours, rows), SystemClock.elapsedRealtime())
                }
            }
            _memory.update { it + (hours to result) }
        }
    }

    private fun needsLoad(current: Load<*>, force: Boolean): Boolean = when (current) {
        Load.Loading -> false
        is Load.Done -> force || SystemClock.elapsedRealtime() - current.atMs > CACHE_MS
        else -> true
    }

    private fun buildCpu(text: String): CpuHistory {
        val parsed = BatteryStatsParser.parse(text)
        val rows = parsed.perUid
            .filter { it.value.totalMs > 0 }
            .map { (uid, cpu) ->
                val appId = uid % 100_000
                val pkgs = if (appId >= 10_000) {
                    packages.packagesForUid(uid).ifEmpty { parsed.uidPackages[uid] ?: emptyList() }
                } else {
                    emptyList()
                }
                val pkg = pkgs.minOrNull()
                val label = when {
                    pkg != null -> packages.label(pkg) + if (pkgs.size > 1) " (+${pkgs.size - 1} shared)" else ""
                    else -> systemUidName(uid)
                }
                CpuRow(uid, pkg, label, cpu)
            }
            .sortedByDescending { it.cpu.totalMs }
        return CpuHistory(parsed.sinceEpochMs, rows)
    }

    private companion object {
        const val CACHE_MS = 60_000L

        fun systemUidName(uid: Int): String = when (uid % 100_000) {
            0 -> "Kernel and root processes"
            1000 -> "Android system"
            1001 -> "Phone and mobile network"
            1002 -> "Bluetooth"
            1010 -> "Wi-Fi"
            1013 -> "Media server"
            1019 -> "DRM"
            1027 -> "NFC"
            1041 -> "Audio server"
            1046 -> "Media codecs"
            1047 -> "Camera server"
            1066 -> "Statistics daemon"
            1073 -> "Network stack"
            2000 -> "Shell (includes Shizuku and ProcWatch's monitor)"
            9999 -> "Unprivileged system processes"
            else -> "System user $uid"
        }
    }
}
