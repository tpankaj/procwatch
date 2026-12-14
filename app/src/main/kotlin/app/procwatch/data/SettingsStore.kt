package app.procwatch.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Settings(
    val neverKill: Set<String> = emptySet(),
    val hideIdle: Boolean = true,
    /** Ask before stopping apps you installed (system apps always ask). */
    val confirmKillable: Boolean = true,
    /** Show PSS (measured every 30 s with dumpsys meminfo) instead of RSS in the list. */
    val usePss: Boolean = false,
    val intervalSeconds: Int = 2,
    /** Show app CPU as % of one core (like `top`) instead of % of the whole phone. */
    val cpuPerCore: Boolean = false,
    /** Average background CPU (% of the whole phone) that marks an app as wasteful. */
    val backgroundCpuThreshold: Int = 5,
    /** Memory that marks a background app as wasteful while the phone is low on memory. */
    val memoryThresholdMb: Int = 500,
    val theme: ThemeMode = ThemeMode.SYSTEM,
) {
    companion object {
        val INTERVALS = listOf(1, 2, 5, 10)
        val CPU_THRESHOLDS = listOf(2, 5, 10, 20)
        val MEMORY_THRESHOLDS = listOf(250, 500, 1000)
    }
}

/** Small key-value settings in SharedPreferences, exposed as a StateFlow. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private fun load(): Settings {
        val d = Settings()
        return Settings(
            neverKill = prefs.getStringSet("never_kill", emptySet())!!.toSet(),
            hideIdle = prefs.getBoolean("hide_idle", d.hideIdle),
            confirmKillable = prefs.getBoolean("confirm_killable", d.confirmKillable),
            usePss = prefs.getBoolean("use_pss", d.usePss),
            intervalSeconds = prefs.getInt("interval_s", d.intervalSeconds).takeIf { it in Settings.INTERVALS } ?: d.intervalSeconds,
            cpuPerCore = prefs.getBoolean("cpu_per_core", d.cpuPerCore),
            backgroundCpuThreshold = prefs.getInt("bg_cpu", d.backgroundCpuThreshold),
            memoryThresholdMb = prefs.getInt("mem_mb", d.memoryThresholdMb),
            theme = runCatching { ThemeMode.valueOf(prefs.getString("theme", null)!!) }.getOrDefault(d.theme),
        )
    }

    @Synchronized
    fun update(change: (Settings) -> Settings) {
        val s = change(_settings.value)
        prefs.edit {
            putStringSet("never_kill", s.neverKill)
            putBoolean("hide_idle", s.hideIdle)
            putBoolean("confirm_killable", s.confirmKillable)
            putBoolean("use_pss", s.usePss)
            putInt("interval_s", s.intervalSeconds)
            putBoolean("cpu_per_core", s.cpuPerCore)
            putInt("bg_cpu", s.backgroundCpuThreshold)
            putInt("mem_mb", s.memoryThresholdMb)
            putString("theme", s.theme.name)
        }
        _settings.value = s
    }
}
