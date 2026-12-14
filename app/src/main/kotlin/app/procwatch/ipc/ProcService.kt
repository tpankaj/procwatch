package app.procwatch.ipc

import android.os.Process
import app.procwatch.IProcService
import app.procwatch.core.parse.ProcFsReader
import java.util.concurrent.TimeUnit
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

    private companion object {
        val PACKAGE_NAME = Regex("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*$")
    }
}
