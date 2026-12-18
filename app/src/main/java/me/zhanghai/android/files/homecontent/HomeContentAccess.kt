package me.zhanghai.android.files.homecontent

import android.content.ComponentName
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
        return try {
            resolveTrustedHostPackage(
                sendingUid,
                packageManager::getPackagesForUid,
                { packageName ->
                    val info = packageManager.getPackageInfo(packageName, 0)
                    HomeHostPackage(info.sharedUserId, info.applicationInfo?.enabled == true)
                },
                { category ->
                    val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
                    packageManager.queryIntentActivities(intent, 0).asSequence()
                        .mapNotNull { it.activityInfo }
                        .map { HomeHostActivity(it.packageName, it.name, it.enabled, it.exported) }
                },
                { packageName, className ->
                    packageManager.getComponentEnabledSetting(ComponentName(packageName, className))
                }
            )
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        }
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
