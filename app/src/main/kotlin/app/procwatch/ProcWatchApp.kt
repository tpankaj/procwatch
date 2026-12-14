package app.procwatch

import android.app.Application
import app.procwatch.backend.ShizukuBackend
import app.procwatch.data.PackageInfoCache

class ProcWatchApp : Application() {
    lateinit var backend: ShizukuBackend
        private set
    lateinit var packages: PackageInfoCache
        private set

    override fun onCreate() {
        super.onCreate()
        packages = PackageInfoCache(this)
        backend = ShizukuBackend(this).also { it.start() }
    }
}
