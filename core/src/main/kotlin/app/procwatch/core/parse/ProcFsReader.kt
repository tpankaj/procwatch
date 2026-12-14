package app.procwatch.core.parse

import app.procwatch.core.model.OOM_ADJ_UNKNOWN
import app.procwatch.core.model.RawProcess
import app.procwatch.core.model.RawSnapshot
import app.procwatch.core.model.SystemStats
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * Reads a full snapshot of /proc. Only processes visible to the caller are returned, so this
 * needs the shell or root identity (it runs inside the Shizuku user service) to see every app.
 */
class ProcFsReader(private val root: File = File("/proc")) {

    fun read(): RawSnapshot {
        val cpu = ProcParsers.parseProcStat(readText(File(root, "stat")) ?: "")
        val mem = ProcParsers.parseMeminfo(readText(File(root, "meminfo")) ?: "")
        val system = SystemStats(
            totalTicks = cpu.totalTicks,
            idleTicks = cpu.idleTicks,
            cpuCount = cpu.cpuCount,
            memTotalKb = mem["MemTotal"] ?: 0,
            memAvailableKb = mem["MemAvailable"] ?: 0,
            swapTotalKb = mem["SwapTotal"] ?: 0,
            swapFreeKb = mem["SwapFree"] ?: 0,
        )
        val pids = root.list()?.mapNotNull { it.toIntOrNull() } ?: emptyList()
        return RawSnapshot(system, pids.mapNotNull(::readProcess))
    }

    /** Returns null when the process exits while it is being read, or is not visible. */
    private fun readProcess(pid: Int): RawProcess? {
        val dir = File(root, pid.toString())
        val stat = readText(File(dir, "stat"))?.let(ProcParsers::parsePidStat) ?: return null
        if (stat.isKernelThread) {
            return RawProcess(pid, stat.ppid, 0, stat.comm, stat.startTime, stat.cpuTicks, 0, 0, true)
        }
        val status = readText(File(dir, "status"))?.let(ProcParsers::parsePidStatus) ?: return null
        val name = readBytes(File(dir, "cmdline"))?.let(ProcParsers::parseCmdline) ?: stat.comm
        return RawProcess(
            pid = pid,
            ppid = stat.ppid,
            uid = status.uid,
            name = name,
            startTime = stat.startTime,
            cpuTicks = stat.cpuTicks,
            rssKb = status.rssKb,
            swapKb = status.swapKb,
            isKernelThread = false,
            oomAdj = readText(File(dir, "oom_score_adj"))?.trim()?.toIntOrNull() ?: OOM_ADJ_UNKNOWN,
        )
    }

    // /proc files report a size of 0, so read until EOF instead of trusting File.length().
    private fun readBytes(f: File): ByteArray? =
        try { FileInputStream(f).use { it.readBytes() } } catch (_: IOException) { null }

    private fun readText(f: File): String? = readBytes(f)?.toString(Charsets.UTF_8)
}
