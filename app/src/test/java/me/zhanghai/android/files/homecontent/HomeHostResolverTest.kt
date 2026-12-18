package me.zhanghai.android.files.homecontent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeHostResolverTest {
    private val uid = 10201
    private val launcher = "com.example.gentv.fork"
    private val otherLauncher = "com.example.launcher"
    private val launcherPackage = HomeHostPackage(sharedUserId = null, enabled = true)
    private val launcherActivity = HomeHostActivity(launcher, enabled = true, exported = true)

    @Test
    fun resolvesRepackagedLauncherAlongsideOtherHomeApps() {
        val activities = sequenceOf(launcherActivity.copy(packageName = otherLauncher), launcherActivity)
        assertEquals(launcher, resolve(activities = activities))
    }

    @Test
    fun rejectsNonPositiveUidsBeforeLookingUpPackages() {
        for (invalidUid in listOf(-1, 0)) {
            assertNull(
                resolveTrustedHostPackage(
                    invalidUid, { error("Unexpected UID lookup") },
                    { error("Unexpected package lookup") }, { error("Unexpected activity query") }
                )
            )
        }
    }

    @Test
    fun rejectsUidWithoutExactlyOnePackage() {
        assertNull(resolve(packages = null))
        assertNull(resolve(packages = emptyArray()))
        assertNull(resolve(packages = arrayOf(launcher, otherLauncher)))
    }

    @Test
    fun rejectsMissingPackageDisabledAppAndDeclaredSharedUserId() {
        assertNull(resolve(info = null))
        assertNull(resolve(info = launcherPackage.copy(enabled = false)))
        assertNull(resolve(info = launcherPackage.copy(sharedUserId = "com.example.shared")))
    }

    @Test
    fun requiresAnEnabledExportedHomeActivityInTheSamePackage() {
        assertNull(resolve(activities = emptySequence()))
        assertNull(resolve(activities = sequenceOf(launcherActivity.copy(packageName = otherLauncher))))
        val disabledOrUnexported = sequenceOf(
            launcherActivity.copy(enabled = false), launcherActivity.copy(exported = false)
        )
        assertNull(resolve(activities = disabledOrUnexported))
    }

    private fun resolve(
        packages: Array<String>? = arrayOf(launcher),
        info: HomeHostPackage? = launcherPackage,
        activities: Sequence<HomeHostActivity> = sequenceOf(launcherActivity)
    ): String? = resolveTrustedHostPackage(
        uid, { if (it == uid) packages else null }, { if (it == launcher) info else null }, { activities }
    )
}
