package app.procwatch.core.parse

/**
 * One process start from Android's event log (`am_proc_start`), as printed by
 * `logcat -b events -v epoch`:
 *
 * `1734260000.123  1523  1600 I am_proc_start: [0,12345,10234,com.example,service,{com.example/com.example.SyncService}]`
 *
 * Fields: user, pid, uid, process name, hosting type (why ActivityManager started it), component.
 */
data class ProcStart(
    /** Wall-clock time in ms, or null when the line had no epoch timestamp. */
    val timeMs: Long?,
    val pid: Int,
    val uid: Int,
    val processName: String,
    /** ActivityManager's HostingRecord type: "service", "broadcast", "content provider", ... */
    val hostingType: String,
    /** The component that was started, e.g. "com.example/com.example.SyncService"; empty if none. */
    val component: String,
) {
    /** Package part of [processName] ("com.example:remote" -> "com.example"). */
    val packageName: String get() = processName.substringBefore(':')

    /** Class part of [component], without the package ("com.example/.Svc" -> "com.example.Svc"). */
    val componentClass: String get() {
        val pkg = component.substringBefore('/')
        val cls = component.substringAfter('/', "")
        return if (cls.startsWith(".")) pkg + cls else cls
    }
}

object ProcStartParser {
    private val LINE = Regex("""^\s*(?:(\d+)\.(\d+)\s+)?.*\bam_proc_start\s*:\s*\[(.*)]\s*$""")

    /** Every `am_proc_start` line in [text], oldest first, skipping lines that don't parse. */
    fun parse(text: String): List<ProcStart> = text.lineSequence().mapNotNull(::parseLine).toList()

    fun parseLine(line: String): ProcStart? {
        val m = LINE.find(line) ?: return null
        val time = m.groupValues[1].takeIf { it.isNotEmpty() }?.let { secs ->
            val frac = m.groupValues[2].padEnd(3, '0').take(3)
            secs.toLong() * 1000 + frac.toLong()
        }
        // Process names and component names never contain commas, so a plain split is safe.
        // Android 5+ logs 6 fields (with the user id first); older versions log 5.
        val f = m.groupValues[3].split(',').map { it.trim() }
        val o = when {
            f.size >= 6 -> 1
            f.size == 5 -> 0
            else -> return null
        }
        val pid = f[o].toIntOrNull() ?: return null
        val uid = f[o + 1].toIntOrNull() ?: return null
        val component = f.drop(o + 4).joinToString(",").removePrefix("{").removeSuffix("}")
        return ProcStart(time, pid, uid, f[o + 2], f[o + 3], component)
    }
}

/** A start explained in plain words: [reason] is what Android says, [likely] our guess at the cause. */
data class StartExplanation(val reason: String, val likely: String?)

object StartReasons {
    /** Plain-language explanation of [s]. [likely] is a guess from the component's name. */
    fun explain(s: ProcStart): StartExplanation = StartExplanation(reasonOf(s.hostingType), likelyCause(s))

    /** A short key used to group starts by cause in a summary ("push message", "account sync", ...). */
    fun summaryKey(s: ProcStart): String = likelyCause(s) ?: reasonOf(s.hostingType)

    private fun reasonOf(type: String): String = when (type.trim().lowercase()) {
        "activity", "top-activity", "next-activity", "next-top-activity", "pre-top-activity" -> "to show a screen"
        "service" -> "to run one of its services"
        "broadcast" -> "to receive a broadcast"
        "content provider" -> "because something read its data (content provider)"
        "backup" -> "for Android's backup"
        "restart" -> "Android restarted it after it crashed or was killed"
        "added application" -> "as a persistent app"
        "link fail" -> "after its connection to the system broke"
        "system", "" -> "by the system"
        else -> "for \"$type\""
    }

    /**
     * Guess from the component's class name. Only well-known library classes and obvious naming
     * patterns: wrong guesses would be worse than none.
     */
    private fun likelyCause(s: ProcStart): String? {
        val c = s.componentClass
        val type = s.hostingType.trim().lowercase()
        if (c.isEmpty()) return null
        val lc = c.lowercase()
        return when {
            c == "com.google.firebase.iid.FirebaseInstanceIdReceiver" ||
                lc.contains("firebasemessagingservice") || lc.contains("gcmreceiver") ||
                lc.contains("c2dm") || lc.endsWith("pushreceiver") || lc.contains("fcmlistener") -> "push message"
            c.startsWith("androidx.work.impl.background.systemjob.") ||
                c.startsWith("androidx.work.impl.background.systemalarm.") ||
                c.startsWith("androidx.work.impl.utils.ForceStopRunnable") ||
                c.startsWith("androidx.work.impl.diagnostics.") -> "scheduled background work (WorkManager)"
            c.startsWith("com.google.android.gms.gcm.") || lc.contains("jobdispatcher") ||
                (type == "service" && lc.endsWith("jobservice")) -> "scheduled background job"
            lc.contains("syncadapter") || (type == "service" && lc.endsWith("syncservice")) -> "account sync"
            lc.contains("authenticator") -> "account check (authenticator)"
            lc.contains("widget") -> "home-screen widget"
            lc.contains("mediabrowser") || lc.contains("mediasession") ||
                (type == "service" && (lc.endsWith("musicservice") || lc.endsWith("playbackservice") || lc.endsWith("mediaservice"))) ->
                "media controls (resume playback)"
            lc.contains("choosertarget") -> "share sheet"
            lc.contains("notificationlistener") -> "notification access"
            lc.contains("accessibility") -> "accessibility service"
            lc.contains("autofill") -> "autofill"
            lc.endsWith("tileservice") -> "Quick Settings tile"
            lc.contains("backupagent") -> "Android's backup"
            lc.contains("installreferrer") -> "Play Store install info"
            type == "broadcast" && (lc.contains("packagereplaced") || lc.contains("updatereceiver") || lc.contains("upgradereceiver")) ->
                "app update"
            type == "broadcast" && lc.contains("boot") -> "phone startup"
            type == "broadcast" && (lc.contains("locale") || lc.contains("timezone") || lc.contains("timechange")) ->
                "time or language change"
            type == "broadcast" && (lc.contains("connectivity") || lc.contains("network")) -> "network change"
            type == "broadcast" && lc.contains("alarm") -> "alarm"
            else -> null
        }
    }
}
