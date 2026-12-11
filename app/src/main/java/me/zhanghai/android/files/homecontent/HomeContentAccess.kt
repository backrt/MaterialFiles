package me.zhanghai.android.files.homecontent

import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.lifecycle.MutableLiveData
import me.zhanghai.android.files.app.application

internal object HomeContentAccess {
    val invalidations = MutableLiveData<Unit>()
    val grants = HomeContentGrants<HomeContentEntry>(SystemClock::elapsedRealtime)

    @Suppress("DEPRECATION")
    @Synchronized
    fun <T> withHost(callerUid: Int?, operation: (Int) -> T): T? {
        val packageManager = application.packageManager
        val host = try {
            packageManager.getApplicationInfo(HOST_PACKAGE, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        val uid = callerUid ?: host.uid
        if (!host.enabled || !isHostUid(uid, host.uid, packageManager.getPackagesForUid(uid))) {
            return null
        }
        return operation(uid)
    }

    @Synchronized
    fun invalidate() {
        grants.revoke()
        HomeContentCovers.clear()
        invalidations.postValue(Unit)
    }
}
