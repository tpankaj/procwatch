package app.procwatch.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import app.procwatch.core.aggregate.PackageResolver
import java.util.concurrent.ConcurrentHashMap

/** PackageManager lookups with caching, since every sample asks about ~1,000 processes. */
class PackageInfoCache(context: Context) : PackageResolver {
    private val pm = context.packageManager

    @Volatile private var installed: Set<String> = emptySet()
    @Volatile private var installedAt = 0L
    private val uidPackages = ConcurrentHashMap<Int, List<String>>()
    private val labels = ConcurrentHashMap<String, String>()
    private val icons = LruCache<String, ImageBitmap>(200)

    override fun isInstalled(packageName: String): Boolean {
        if (packageName in installed) return true
        // Reload occasionally so apps installed while the monitor is open are picked up.
        val now = SystemClock.elapsedRealtime()
        if (now - installedAt > RELOAD_MS) {
            installedAt = now
            installed = pm.getInstalledApplications(0).mapTo(HashSet()) { it.packageName }
            uidPackages.clear()
        }
        return packageName in installed
    }

    override fun packagesForUid(uid: Int): List<String> =
        uidPackages.getOrPut(uid) { pm.getPackagesForUid(uid)?.toList() ?: emptyList() }

    override fun label(packageName: String): String = labels.getOrPut(packageName) {
        try {
            pm.getApplicationInfo(packageName, 0).loadLabel(pm).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }
    }

    /** Loads (and caches) a small icon. Call off the main thread. */
    fun icon(packageName: String, sizePx: Int): ImageBitmap? {
        icons.get(packageName)?.let { return it }
        return try {
            pm.getApplicationIcon(packageName).toBitmap(sizePx, sizePx).asImageBitmap().also { icons.put(packageName, it) }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    private companion object {
        const val RELOAD_MS = 30_000L
    }
}
