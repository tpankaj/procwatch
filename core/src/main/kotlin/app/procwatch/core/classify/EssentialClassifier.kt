package app.procwatch.core.classify

import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.model.ProcState

/** What the UI lets you do to an app. Ordered from most to least protected. */
enum class Tier { PROTECTED, NEVER_KILL, CAUTION, KILLABLE }

data class Classification(val tier: Tier, val reason: String) {
    val canStop: Boolean get() = tier == Tier.CAUTION || tier == Tier.KILLABLE
}

/** Facts about an installed package, from its ApplicationInfo. */
data class PackageFacts(
    val packageName: String,
    val uid: Int,
    val isSystem: Boolean,
    val isUpdatedSystem: Boolean,
    val isPersistent: Boolean,
)

/** Apps currently holding a role the phone can't work without. */
data class DeviceRoles(
    val launcher: String? = null,
    val keyboards: Set<String> = emptySet(),
    val dialer: String? = null,
    val sms: String? = null,
    val accessibility: Set<String> = emptySet(),
    val deviceAdmins: Set<String> = emptySet(),
    val wallpaper: String? = null,
    val self: String = "",
)

/**
 * Decides which apps may be stopped. Rules are applied in order; the first match wins:
 * protected rules, then the user's never-kill list (which can't make a protected app killable),
 * then caution rules, else killable.
 */
object EssentialClassifier {

    private val PROTECTED_EXACT = mapOf(
        "android" to "The Android system itself",
        "com.android.systemui" to "System UI: status bar, notifications, navigation",
        "com.android.phone" to "Phone and mobile network service",
        "com.android.server.telecom" to "Call management",
        "com.android.bluetooth" to "Bluetooth",
        "com.android.nfc" to "NFC and tap-to-pay",
        "com.android.se" to "Secure element (payments)",
        "com.android.shell" to "System shell",
        "com.android.externalstorage" to "Storage access",
        "com.android.location.fused" to "Location",
        "com.android.keychain" to "Certificates and keys",
        "com.android.carrierconfig" to "Carrier configuration",
        "com.android.inputdevices" to "Input devices",
        "com.android.permissioncontroller" to "Permission controller",
        "com.google.android.permissioncontroller" to "Permission controller",
        "com.google.android.as" to "Android System Intelligence",
        "com.google.android.as.oss" to "Private Compute Services",
        "com.google.android.euicc" to "eSIM manager",
        "com.google.android.ext.services" to "Android services library",
        "com.google.android.ext.shared" to "Android shared library",
        "moe.shizuku.privileged.api" to "Shizuku: ProcWatch needs it to work",
    )

    private val PROTECTED_PREFIXES = mapOf(
        "com.android.providers." to "System data provider (contacts, media, settings…)",
        "com.google.android.providers." to "System data provider",
        "com.android.networkstack" to "Network stack",
        "com.google.android.networkstack" to "Network stack",
        "com.android.cellbroadcast" to "Emergency alerts",
        "com.google.android.cellbroadcast" to "Emergency alerts",
    )

    private val CAUTION_EXACT = mapOf(
        "com.google.android.gms" to "Google Play services: notifications, location and sign-in depend on it",
        "com.android.vending" to "Play Store: app updates",
        "com.google.android.ims" to "Carrier Services: Wi-Fi calling, VoLTE and RCS messages",
        "com.google.android.apps.wellbeing" to "Digital Wellbeing: screen-time limits",
    )

    fun classify(
        kind: GroupKind,
        facts: PackageFacts?,
        state: ProcState,
        roles: DeviceRoles,
        neverKill: Set<String>,
    ): Classification {
        if (kind == GroupKind.KERNEL) return Classification(Tier.PROTECTED, "Linux kernel threads")
        if (kind == GroupKind.SYSTEM_PROCESS || facts == null) {
            return Classification(Tier.PROTECTED, "Core system process")
        }
        val pkg = facts.packageName
        protectedReason(facts, roles)?.let { return Classification(Tier.PROTECTED, it) }
        if (pkg in neverKill) return Classification(Tier.NEVER_KILL, "On your never-kill list")

        CAUTION_EXACT[pkg]?.let { return Classification(Tier.CAUTION, it) }
        when (state) {
            ProcState.ON_SCREEN -> return Classification(Tier.CAUTION, "On screen right now")
            ProcState.PERCEPTIBLE ->
                return Classification(Tier.CAUTION, "Doing something you'd notice: playing audio, navigating or a foreground service")
            else -> Unit
        }
        if (facts.isSystem || facts.isUpdatedSystem) {
            return Classification(Tier.CAUTION, "Pre-installed system app")
        }
        return Classification(Tier.KILLABLE, "App you installed")
    }

    private fun protectedReason(f: PackageFacts, roles: DeviceRoles): String? {
        val pkg = f.packageName
        PROTECTED_EXACT[pkg]?.let { return it }
        PROTECTED_PREFIXES.entries.firstOrNull { pkg.startsWith(it.key) }?.let { return it.value }
        if (pkg == roles.self) return "ProcWatch itself"
        if (f.uid % 100_000 < 10_000) return "Runs as a core system user"
        if (f.isPersistent) return "Persistent system app (always running)"
        if (pkg == roles.launcher) return "Your home screen"
        if (pkg in roles.keyboards) return "Your keyboard"
        if (pkg == roles.dialer) return "Your phone app"
        if (pkg == roles.sms) return "Your SMS app"
        if (pkg in roles.accessibility) return "Active accessibility service"
        if (pkg in roles.deviceAdmins) return "Device administrator"
        if (pkg == roles.wallpaper) return "Your live wallpaper"
        return null
    }
}
