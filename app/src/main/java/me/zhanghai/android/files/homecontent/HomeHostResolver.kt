package me.zhanghai.android.files.homecontent

internal data class HomeHostPackage(val sharedUserId: String?, val enabled: Boolean)

internal data class HomeHostActivity(
    val packageName: String, val enabled: Boolean, val exported: Boolean
)

internal fun resolveTrustedHostPackage(
    sendingUid: Int,
    packagesForUid: (Int) -> Array<String>?,
    packageInfo: (String) -> HomeHostPackage?,
    homeActivities: () -> Sequence<HomeHostActivity>
): String? {
    if (sendingUid <= 0) return null
    val packageName = packagesForUid(sendingUid)?.singleOrNull() ?: return null
    val info = packageInfo(packageName) ?: return null
    if (info.sharedUserId != null || !info.enabled) return null
    return packageName.takeIf {
        homeActivities().any { it.packageName == packageName && it.enabled && it.exported }
    }
}
