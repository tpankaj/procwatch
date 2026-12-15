package app.procwatch.ipc

import android.os.ParcelFileDescriptor
import android.os.Process
import app.procwatch.IProcService
import app.procwatch.core.parse.ProcFsReader
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Shizuku "user service": Shizuku starts this class in a separate process with the shell (adb)
 * identity. The shell user is in the readproc group, so /proc shows every process on the device,
 * and it may run `am force-stop`. There is no Android Context here; only file I/O and commands.
 */
class ProcService : IProcService.Stub() {
    private val reader = ProcFsReader()

    override fun destroy() {
        exitProcess(0)
    }

    override fun snapshot(): SnapshotParcel = SnapshotParcel(reader.read())

    override fun serviceUid(): Int = Process.myUid()

    override fun am(verb: String, packageName: String, userId: Int): String? {
        require(verb == "force-stop" || verb == "kill") { "unsupported verb $verb" }
        require(PACKAGE_NAME.matches(packageName)) { "bad package name" }
        // No shell is involved: arguments go straight to the am binary.
        val p = ProcessBuilder("/system/bin/am", verb, "--user", userId.toString(), packageName)
            .redirectErrorStream(true)
            .start()
        val finished = p.waitFor(15, TimeUnit.SECONDS)
        val out = p.inputStream.bufferedReader().readText().trim()
        return when {
            !finished -> { p.destroy(); "am $verb timed out" }
            p.exitValue() != 0 || out.contains("Error", ignoreCase = true) || out.contains("Exception") ->
                out.ifEmpty { "am $verb failed (exit ${p.exitValue()})" }
            else -> null
        }
    }

    override fun dumpsys(args: Array<String>): ParcelFileDescriptor {
        require(args.isNotEmpty() && args[0] in DUMPSYS_SERVICES) { "dumpsys service not allowed" }
        require(args.all { DUMPSYS_ARG.matches(it) }) { "bad dumpsys argument" }
        val process = ProcessBuilder(listOf("/system/bin/dumpsys") + args).redirectErrorStream(true).start()
        val (read, write) = ParcelFileDescriptor.createPipe()
        thread(name = "dumpsys-${args[0]}", isDaemon = true) {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { out -> process.inputStream.copyTo(out) }
            } catch (_: IOException) {
                // The reader went away (e.g. the screen closed); nothing to do.
            } finally {
                process.destroy()
            }
        }
        return read
    }

    override fun procStartLog(): ParcelFileDescriptor {
        val process = ProcessBuilder(
            "/system/bin/logcat", "-b", "events", "-d", "-v", "epoch", "am_proc_start:I", "*:S",
        ).redirectErrorStream(true).start()
        val (read, write) = ParcelFileDescriptor.createPipe()
        thread(name = "logcat-proc-start", isDaemon = true) {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(write).bufferedWriter().use { out ->
                    // Pass on only process-start lines, even if the filter above was ignored.
                    process.inputStream.bufferedReader().forEachLine { line ->
                        if (line.contains("am_proc_start")) {
                            out.write(line)
                            out.newLine()
                        }
                    }
                }
            } catch (_: IOException) {
                // The reader went away; nothing to do.
            } finally {
                process.destroy()
            }
        }
        return read
    }

    private companion object {
        val DUMPSYS_SERVICES = setOf("meminfo", "batterystats", "procstats")
        val DUMPSYS_ARG = Regex("^[A-Za-z0-9_.:-]+$")
        val PACKAGE_NAME = Regex("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*$")
    }
}
