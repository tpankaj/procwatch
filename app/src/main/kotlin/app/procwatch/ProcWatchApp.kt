package app.procwatch

import android.app.Application
import app.procwatch.backend.ShizukuBackend
import app.procwatch.data.PackageInfoCache
import app.procwatch.data.SettingsStore

class ProcWatchApp : Application() {
    lateinit var backend: ShizukuBackend
        private set
    lateinit var packages: PackageInfoCache
        private set
    lateinit var settings: SettingsStore
        private set

    override fun onCreate() {
        super.onCreate()
        packages = PackageInfoCache(this)
        settings = SettingsStore(this)
        backend = ShizukuBackend(this).also { it.start() }
    }
}
