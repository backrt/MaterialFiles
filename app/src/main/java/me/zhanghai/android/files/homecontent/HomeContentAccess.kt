package me.zhanghai.android.files.homecontent

import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.lifecycle.MutableLiveData
import me.zhanghai.android.files.app.application

internal object HomeContentAccess {
    val invalidations = MutableLiveData<Unit>()
    val grants = HomeContentGrants<HomeContentEntry>(SystemClock::elapsedRealtime)

    @Suppress("DEPRECATION")
    fun resolveTrustedHostPackage(sendingUid: Int): String? {
        val packageManager = application.packageManager
        return resolveTrustedHostPackage(
            sendingUid,
            packageManager::getPackagesForUid,
            { packageName ->
                try {
                    val info = packageManager.getPackageInfo(packageName, 0)
                    HomeHostPackage(info.sharedUserId, info.applicationInfo?.enabled == true)
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                }
            },
            {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                packageManager.queryIntentActivities(intent, 0).asSequence()
                    .mapNotNull { it.activityInfo }
                    .map { HomeHostActivity(it.packageName, it.enabled, it.exported) }
            }
        )
    }

    @Synchronized
    fun <T> withHost(callerUid: Int, operation: () -> T): T? {
        if (resolveTrustedHostPackage(callerUid) == null) return null
        return operation()
    }

    @Synchronized
    fun takeAction(id: String?, callerUid: Int?): HomeContentEntry? =
        grants.takeAction(id, callerUid) { resolveTrustedHostPackage(it) != null }

    @Synchronized
    fun invalidate() {
        grants.revoke()
        HomeContentCovers.clear()
        invalidations.postValue(Unit)
    }
}
