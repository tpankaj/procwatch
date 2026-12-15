package app.procwatch.backend

import app.procwatch.core.parse.ProcStart
import app.procwatch.core.parse.ProcStartParser
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.util.Log
import app.procwatch.BuildConfig
import app.procwatch.IProcService
import app.procwatch.core.kill.StopAction
import app.procwatch.core.model.RawSnapshot
import app.procwatch.ipc.ProcService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

sealed interface ShizukuStatus {
    data object NotInstalled : ShizukuStatus
    data object NotRunning : ShizukuStatus
    data object NeedsPermission : ShizukuStatus
    /** The user chose "Deny" (don't ask again); it must be allowed from inside Shizuku. */
    data object PermissionDenied : ShizukuStatus
    data object TooOld : ShizukuStatus
    data object Connecting : ShizukuStatus
    data object Ready : ShizukuStatus
    data class Failed(val message: String) : ShizukuStatus
}

/**
 * Tracks Shizuku's state and binds [ProcService] inside it once we have permission.
 * All Shizuku callbacks arrive on the main thread.
 */
class ShizukuBackend(private val context: Context) {
    private val _status = MutableStateFlow<ShizukuStatus>(ShizukuStatus.NotRunning)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    @Volatile private var service: IProcService? = null
    private var bindRequested = false

    private val serviceArgs = Shizuku.UserServiceArgs(ComponentName(BuildConfig.APPLICATION_ID, ProcService::class.java.name))
        .daemon(false) // stop the service when this app's process dies
        .processNameSuffix("procsvc")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null || !binder.pingBinder()) {
                _status.value = ShizukuStatus.Failed("The monitoring service did not start.")
                bindRequested = false
                return
            }
            service = IProcService.Stub.asInterface(binder)
            _status.value = ShizukuStatus.Ready
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bindRequested = false
            refresh()
        }
    }

    fun start() {
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener {
            service = null
            bindRequested = false
            refresh()
        }
        Shizuku.addRequestPermissionResultListener { _, _ -> refresh() }
        refresh()
    }

    /** Re-evaluates the state; safe to call often (e.g. every time the screen resumes). */
    fun refresh() {
        if (!Shizuku.pingBinder()) {
            service = null
            bindRequested = false
            _status.value = if (isShizukuInstalled()) ShizukuStatus.NotRunning else ShizukuStatus.NotInstalled
            return
        }
        if (Shizuku.isPreV11()) {
            _status.value = ShizukuStatus.TooOld
            return
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            _status.value = if (Shizuku.shouldShowRequestPermissionRationale()) {
                ShizukuStatus.PermissionDenied
            } else {
                ShizukuStatus.NeedsPermission
            }
            return
        }
        if (service != null) {
            _status.value = ShizukuStatus.Ready
            return
        }
        if (!bindRequested) {
            bindRequested = true
            _status.value = ShizukuStatus.Connecting
            try {
                Shizuku.bindUserService(serviceArgs, connection)
            } catch (t: Throwable) {
                Log.e(TAG, "bindUserService failed", t)
                bindRequested = false
                _status.value = ShizukuStatus.Failed(t.message ?: t.javaClass.simpleName)
            }
        }
    }

    fun requestPermission() {
        if (Shizuku.pingBinder()) Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
    }

    /** The uid the monitoring service runs as (2000 = shell, 0 = root), or null if not connected. */
    suspend fun serviceUid(): Int? = withContext(Dispatchers.IO) {
        try {
            service?.serviceUid()
        } catch (e: RemoteException) {
            null
        }
    }

    /** Reads one snapshot of every process, or null if the service is gone. */
    suspend fun snapshot(): RawSnapshot? = withContext(Dispatchers.IO) {
        val s = service ?: return@withContext null
        try {
            s.snapshot().snapshot
        } catch (e: RemoteException) {
            Log.w(TAG, "snapshot failed", e)
            null
        }
    }

    /** Stops [packageName] for [userId]. Returns null on success, else an error message. */
    suspend fun stopApp(packageName: String, userId: Int, action: StopAction): String? = withContext(Dispatchers.IO) {
        val s = service ?: return@withContext "Shizuku isn't connected"
        val verb = when (action) {
            StopAction.STOP_BACKGROUND -> "kill"
            StopAction.FORCE_STOP -> "force-stop"
        }
        try {
            s.am(verb, packageName, userId)
        } catch (e: Exception) {
            Log.w(TAG, "am $verb failed", e)
            e.message ?: e.javaClass.simpleName
        }
    }

    /** Runs `dumpsys <args>` in the service and returns its output, or null if it failed. */
    suspend fun dumpsys(vararg args: String): String? = withContext(Dispatchers.IO) {
        val s = service ?: return@withContext null
        try {
            s.dumpsys(arrayOf(*args)).let { pfd ->
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                    val bytes = input.readNBytes(MAX_DUMPSYS_BYTES)
                    String(bytes, Charsets.UTF_8)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "dumpsys ${args.joinToString(" ")} failed", e)
            null
        }
    }

    /** Every process start in Android's event log (oldest first), or null if it couldn't be read. */
    suspend fun procStarts(): List<ProcStart>? = procStartLog()?.let(ProcStartParser::parse)

    /** The raw am_proc_start lines of Android's event log, or null if they couldn't be read. */
    suspend fun procStartLog(): String? = withContext(Dispatchers.IO) {
        val s = service ?: return@withContext null
        try {
            ParcelFileDescriptor.AutoCloseInputStream(s.procStartLog()).use { input ->
                String(input.readNBytes(MAX_DUMPSYS_BYTES), Charsets.UTF_8)
            }
        } catch (e: Exception) {
            Log.w(TAG, "reading process starts failed", e)
            null
        }
    }

    private fun isShizukuInstalled(): Boolean = try {
        context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val PERMISSION_REQUEST_CODE = 1
        private const val TAG = "ShizukuBackend"
        private const val MAX_DUMPSYS_BYTES = 32 * 1024 * 1024
    }
}
