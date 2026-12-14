package app.procwatch.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Settings(
    val neverKill: Set<String> = emptySet(),
    val hideIdle: Boolean = true,
    /** Ask before stopping apps you installed (system apps always ask). */
    val confirmKillable: Boolean = true,
    /** Show PSS (measured every 30 s with dumpsys meminfo) instead of RSS in the list. */
    val usePss: Boolean = false,
)

/** Small key-value settings in SharedPreferences, exposed as a StateFlow. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private fun load() = Settings(
        neverKill = prefs.getStringSet(KEY_NEVER_KILL, emptySet())!!.toSet(),
        hideIdle = prefs.getBoolean(KEY_HIDE_IDLE, true),
        confirmKillable = prefs.getBoolean(KEY_CONFIRM, true),
        usePss = prefs.getBoolean(KEY_USE_PSS, false),
    )

    @Synchronized
    fun update(change: (Settings) -> Settings) {
        val s = change(_settings.value)
        prefs.edit {
            putStringSet(KEY_NEVER_KILL, s.neverKill)
            putBoolean(KEY_HIDE_IDLE, s.hideIdle)
            putBoolean(KEY_CONFIRM, s.confirmKillable)
            putBoolean(KEY_USE_PSS, s.usePss)
        }
        _settings.value = s
    }

    private companion object {
        const val KEY_NEVER_KILL = "never_kill"
        const val KEY_HIDE_IDLE = "hide_idle"
        const val KEY_CONFIRM = "confirm_killable"
        const val KEY_USE_PSS = "use_pss"
    }
}
