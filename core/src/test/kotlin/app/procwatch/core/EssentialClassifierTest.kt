package app.procwatch.core

import app.procwatch.core.aggregate.GroupKind
import app.procwatch.core.classify.DeviceRoles
import app.procwatch.core.classify.EssentialClassifier
import app.procwatch.core.classify.PackageFacts
import app.procwatch.core.classify.Tier
import app.procwatch.core.model.ProcState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EssentialClassifierTest {
    private val roles = DeviceRoles(
        launcher = "com.google.android.apps.nexuslauncher",
        keyboards = setOf("com.google.android.inputmethod.latin"),
        dialer = "com.google.android.dialer",
        sms = "com.google.android.apps.messaging",
        accessibility = setOf("com.example.a11y"),
        deviceAdmins = setOf("com.example.mdm"),
        wallpaper = "com.example.livewall",
        self = "app.procwatch",
    )

    private fun user(pkg: String, uid: Int = 10200) = PackageFacts(pkg, uid, false, false, false)
    private fun system(pkg: String, persistent: Boolean = false, uid: Int = 10050) =
        PackageFacts(pkg, uid, true, false, persistent)

    private fun tier(facts: PackageFacts?, state: ProcState = ProcState.CACHED, kind: GroupKind = GroupKind.APP, never: Set<String> = emptySet()) =
        EssentialClassifier.classify(kind, facts, state, roles, never).tier

    @Test fun coreSystemIsProtected() {
        assertEquals(Tier.PROTECTED, tier(null, kind = GroupKind.SYSTEM_PROCESS))
        assertEquals(Tier.PROTECTED, tier(null, kind = GroupKind.KERNEL))
        assertEquals(Tier.PROTECTED, tier(system("com.android.systemui")))
        assertEquals(Tier.PROTECTED, tier(system("com.android.providers.media.module")))
        assertEquals(Tier.PROTECTED, tier(system("com.android.settings", uid = 1000)))
        assertEquals(Tier.PROTECTED, tier(system("com.example.always", persistent = true)))
        assertEquals(Tier.PROTECTED, tier(system("com.google.android.as")))
        assertEquals(Tier.PROTECTED, tier(user("moe.shizuku.privileged.api")))
        assertEquals(Tier.PROTECTED, tier(user("app.procwatch")))
    }

    @Test fun currentRoleHoldersAreProtected() {
        for (pkg in listOf(
            "com.google.android.apps.nexuslauncher", "com.google.android.inputmethod.latin", "com.google.android.dialer",
            "com.google.android.apps.messaging", "com.example.a11y", "com.example.mdm", "com.example.livewall",
        )) assertEquals(pkg, Tier.PROTECTED, tier(user(pkg)))
    }

    @Test fun neverKillListCannotUnprotect() {
        assertEquals(Tier.NEVER_KILL, tier(user("com.spotify.music"), never = setOf("com.spotify.music")))
        assertEquals(Tier.PROTECTED, tier(system("com.android.systemui"), never = setOf("com.android.systemui")))
    }

    @Test fun cautionForGmsSystemAppsAndInUseApps() {
        assertEquals(Tier.CAUTION, tier(system("com.google.android.gms")))
        assertEquals(Tier.CAUTION, tier(system("com.google.android.youtube")))
        assertEquals(Tier.CAUTION, tier(user("com.spotify.music"), state = ProcState.PERCEPTIBLE))
        assertEquals(Tier.CAUTION, tier(user("com.instagram.android"), state = ProcState.ON_SCREEN))
    }

    @Test fun userAppsInBackgroundAreKillable() {
        val c = EssentialClassifier.classify(GroupKind.APP, user("com.instagram.android"), ProcState.SERVICE, roles, emptySet())
        assertEquals(Tier.KILLABLE, c.tier)
        assertTrue(c.canStop)
        assertFalse(EssentialClassifier.classify(GroupKind.APP, system("android"), ProcState.SYSTEM, roles, emptySet()).canStop)
    }
}
