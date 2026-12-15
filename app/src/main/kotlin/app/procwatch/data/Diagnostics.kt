package app.procwatch.data

import android.os.Build
import app.procwatch.BuildConfig
import app.procwatch.backend.ShizukuBackend
import app.procwatch.core.parse.BatteryStatsParser
import app.procwatch.core.parse.MeminfoParser
import app.procwatch.core.parse.ProcStatsParser
import java.io.Writer

/**
 * Writes a text report for checking the dumpsys parsers against this phone: versions, what each
 * parser found, and trimmed raw output. Contains installed package names and usage numbers, and
 * stays on the phone unless the user shares the file.
 */
object Diagnostics {
    private const val RAW_LIMIT = 200_000

    suspend fun write(out: Writer, backend: ShizukuBackend, sampleAppPid: Int?) {
        out.appendLine("ProcWatch diagnostics")
        out.appendLine("app ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        out.appendLine("device ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.DISPLAY}")
        out.appendLine("shizuku ${backend.status.value}, service uid ${backend.serviceUid()}")

        val snapshot = backend.snapshot()
        if (snapshot != null) {
            val s = snapshot.system
            out.appendLine("snapshot: ${snapshot.processes.size} processes, ${s.cpuCount} cores, mem ${s.memTotalKb} kB total / ${s.memAvailableKb} kB available, swap ${s.swapTotalKb} kB")
            out.appendLine("processes with oom_score_adj: ${snapshot.processes.count { it.oomAdj != app.procwatch.core.model.OOM_ADJ_UNKNOWN }}")
        }

        val meminfo = backend.dumpsys("meminfo")
        out.appendLine("\n== meminfo: ${meminfo?.let { MeminfoParser.parsePssByProcess(it).size } ?: "failed"} processes with PSS parsed")
        out.appendLine("ram summary: ${meminfo?.let { MeminfoParser.parseRamSummary(it) } ?: "not parsed"}")
        meminfo?.let { out.appendLine(it.take(RAW_LIMIT)) }

        if (sampleAppPid != null) {
            val one = backend.dumpsys("meminfo", sampleAppPid.toString())
            out.appendLine("\n== meminfo $sampleAppPid: summary ${one?.let { MeminfoParser.parseAppSummary(it) } ?: "not parsed"}")
            one?.let { out.appendLine(it.take(RAW_LIMIT)) }
        }

        val battery = backend.dumpsys("batterystats", "-c")
        val parsed = battery?.let { BatteryStatsParser.parse(it) }
        out.appendLine("\n== batterystats -c: ${parsed?.perUid?.size ?: "failed"} uids with CPU time, since ${parsed?.sinceEpochMs}")
        // Only the rows the parser uses; the full checkin output is large and includes history.
        battery?.lineSequence()
            ?.filter { line -> line.split(',').getOrNull(3) in setOf("vers", "bt", "cpu", "uid") }
            ?.take(3000)
            ?.forEach { out.appendLine(it) }

        val procstats = backend.dumpsys("procstats", "--hours", "3")
        out.appendLine("\n== procstats --hours 3: ${procstats?.let { ProcStatsParser.parse(it).apps.size } ?: "failed"} packages parsed")
        procstats?.let { out.appendLine(it.take(RAW_LIMIT)) }

        // Process starts carry only package and class names, no personal data.
        val startLog = backend.procStartLog()
        val starts = startLog?.let { app.procwatch.core.parse.ProcStartParser.parse(it) }
        out.appendLine("\n== am_proc_start: ${startLog?.lines()?.count { it.isNotBlank() } ?: "failed"} lines, ${starts?.size} parsed, ${starts?.count { it.timeMs == null } ?: 0} without time")
        startLog?.lines()?.takeLast(40)?.forEach { out.appendLine(it) }
    }
}
