package me.zhanghai.android.files.homecontent

import android.content.Intent
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED

private const val ORIGINAL_HOST_PACKAGE = "com.gentv.tv"
private val HOME_CATEGORIES = listOf(
    Intent.CATEGORY_HOME, "android.intent.category.COMMON_HOME", "android.intent.category.HOME.CC"
)

internal data class HomeHostPackage(val sharedUserId: String?, val enabled: Boolean)

internal data class HomeHostActivity(
    val packageName: String?, val className: String?, val enabled: Boolean, val exported: Boolean
)

internal fun resolveTrustedHostPackage(
    sendingUid: Int,
    packagesForUid: (Int) -> Array<out String?>?,
    packageInfo: (String) -> HomeHostPackage?,
    homeActivities: (String) -> Sequence<HomeHostActivity>,
    componentEnabledSetting: (packageName: String, className: String) -> Int
): String? {
    if (sendingUid <= 0) return null
    val packageName = packagesForUid(sendingUid)?.singleOrNull()?.takeIf { it.isNotEmpty() }
        ?: return null
    val info = packageInfo(packageName) ?: return null
    if (info.sharedUserId != null || !info.enabled) return null

    // Some TV ROMs hide HOME activities even while GenTV is running.
    if (packageName == ORIGINAL_HOST_PACKAGE) return packageName

    for (category in HOME_CATEGORIES) {
        for (activity in homeActivities(category)) {
            val className = activity.className
            if (activity.packageName != packageName || !activity.exported || className.isNullOrEmpty()) {
                continue
            }
            val enabled = when (componentEnabledSetting(packageName, className)) {
                COMPONENT_ENABLED_STATE_ENABLED -> true
                COMPONENT_ENABLED_STATE_DEFAULT -> activity.enabled
                else -> false
            }
            if (enabled) return packageName
        }
    }
    return null
}
