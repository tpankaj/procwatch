package app.procwatch.ipc

import android.os.Process
import app.procwatch.IProcService
import app.procwatch.core.parse.ProcFsReader
import kotlin.system.exitProcess

/**
 * Shizuku "user service": Shizuku starts this class in a separate process with the shell (adb)
 * identity. The shell user is in the readproc group, so /proc shows every process on the device.
 * There is no Android Context here; only plain file I/O.
 */
class ProcService : IProcService.Stub() {
    private val reader = ProcFsReader()

    override fun destroy() {
        exitProcess(0)
    }

    override fun snapshot(): SnapshotParcel = SnapshotParcel(reader.read())

    override fun serviceUid(): Int = Process.myUid()
}
