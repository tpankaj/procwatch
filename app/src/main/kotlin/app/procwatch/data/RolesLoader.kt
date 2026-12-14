package app.procwatch.data

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.WallpaperManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import app.procwatch.core.classify.DeviceRoles

/** Reads which apps currently hold roles the phone depends on. Each lookup fails independently. */
object RolesLoader {
    fun load(context: Context): DeviceRoles {
        val pm = context.packageManager
        return DeviceRoles(
            launcher = runCatching {
                pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
                    ?.activityInfo?.packageName
            }.getOrNull(),
            keyboards = runCatching {
                context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.mapTo(HashSet()) { it.packageName }
            }.getOrDefault(emptySet()),
            dialer = runCatching { context.getSystemService(TelecomManager::class.java).defaultDialerPackage }.getOrNull(),
            sms = runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull(),
            accessibility = runCatching {
                context.getSystemService(AccessibilityManager::class.java)
                    .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                    .mapTo(HashSet()) { it.resolveInfo.serviceInfo.packageName }
            }.getOrDefault(emptySet()),
            deviceAdmins = runCatching {
                context.getSystemService(DevicePolicyManager::class.java).activeAdmins?.mapTo(HashSet()) { it.packageName }
            }.getOrNull() ?: emptySet(),
            wallpaper = runCatching { WallpaperManager.getInstance(context).wallpaperInfo?.packageName }.getOrNull(),
            self = context.packageName,
        )
    }
}
