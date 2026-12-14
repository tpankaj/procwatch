package app.procwatch.core.model

/**
 * What Android's activity manager is doing with a process, derived from its oom_score_adj
 * (frameworks/base ProcessList.java). Lower adj = more important to the user.
 */
enum class ProcState(val label: String, val rank: Int) {
    /** Native daemons and persistent system processes (negative adj). */
    SYSTEM("System", 0),
    /** Foreground or visible (adj 0–100). */
    ON_SCREEN("On screen", 1),
    /** Not visible but noticeable: music, navigation, a foreground-service notification (adj 101–299). */
    PERCEPTIBLE("Active in background", 2),
    /** Backup or heavy-weight app (adj 300–499). */
    BACKGROUND("Background", 3),
    /** Running a background service (adj 500–599 and 800–899). */
    SERVICE("Background service", 4),
    /** The launcher while it isn't showing (adj 600). */
    HOME("Launcher", 5),
    /** The app you used just before the current one (adj 700). */
    RECENT("Recently used", 6),
    /** Kept in memory only to reopen fast; frozen, uses no CPU (adj 900+). */
    CACHED("Cached (idle)", 7),
    KERNEL("Kernel", 8),
    UNKNOWN("Unknown", 9),
    ;

    companion object {
        fun fromAdj(adj: Int): ProcState = when {
            adj == OOM_ADJ_UNKNOWN -> UNKNOWN
            adj < 0 -> SYSTEM
            adj <= 100 -> ON_SCREEN
            adj < 300 -> PERCEPTIBLE
            adj < 500 -> BACKGROUND
            adj < 600 -> SERVICE
            adj < 700 -> HOME
            adj < 800 -> RECENT
            adj < 900 -> SERVICE
            else -> CACHED
        }
    }
}
