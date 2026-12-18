package me.zhanghai.android.files.homecontent

import android.content.Intent
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeHostResolverTest {
    private val uid = 10201
    private val launcher = "com.example.gentv.fork"
    private val otherLauncher = "com.example.launcher"
    private val originalLauncher = "com.gentv.tv"
    private val launcherPackage = HomeHostPackage(sharedUserId = null, enabled = true)
    private val launcherActivity = HomeHostActivity(
        launcher, "$launcher.HomeActivity", enabled = true, exported = true
    )

    @Test
    fun resolvesRepackagedLauncherAlongsideOtherHomeApps() {
        val activities = sequenceOf(launcherActivity.copy(packageName = otherLauncher), launcherActivity)
        assertEquals(launcher, resolve(homeActivities = { activities }))
    }

    @Test
    fun queriesEachHomeCategoryInOrderUntilItFindsAMatch() {
        val categories = listOf(
            Intent.CATEGORY_HOME, "android.intent.category.COMMON_HOME", "android.intent.category.HOME.CC"
        )
        for ((index, matchedCategory) in categories.withIndex()) {
            val queried = mutableListOf<String>()
            val result = resolve(homeActivities = { category ->
                queried += category
                if (category == matchedCategory) sequenceOf(launcherActivity) else emptySequence()
            })
            assertEquals(launcher, result)
            assertEquals(categories.take(index + 1), queried)
        }
    }

    @Test
    fun originalHostPassesWithoutHomeResultsOnlyAfterPackageChecks() {
        val packages = arrayOf(originalLauncher)
        val noHomeQuery: (String) -> Sequence<HomeHostActivity> = { error("Unexpected activity query") }
        assertEquals(originalLauncher, resolve(packages, homeActivities = noHomeQuery))
        assertNull(resolve(packages, info = null, homeActivities = noHomeQuery))
        assertNull(resolve(packages, launcherPackage.copy(enabled = false), noHomeQuery))
        assertNull(resolve(packages, launcherPackage.copy(sharedUserId = "com.example.shared"), noHomeQuery))
    }

    @Test
    fun rejectsNonPositiveUidsBeforeLookingUpPackages() {
        for (invalidUid in listOf(-1, 0)) {
            assertNull(
                resolveTrustedHostPackage(
                    invalidUid, { error("Unexpected UID lookup") },
                    { error("Unexpected package lookup") }, { error("Unexpected activity query") },
                    { _, _ -> error("Unexpected component lookup") }
                )
            )
        }
    }

    @Test
    fun rejectsUidWithoutExactlyOnePackage() {
        assertNull(resolve(packages = null))
        assertNull(resolve(packages = emptyArray()))
        assertNull(resolve(packages = arrayOf<String?>(null)))
        assertNull(resolve(packages = arrayOf("")))
        assertNull(resolve(packages = arrayOf(launcher, otherLauncher)))
        assertNull(resolve(packages = arrayOf(originalLauncher, otherLauncher)))
    }

    @Test
    fun rejectsMissingPackageDisabledAppAndDeclaredSharedUserId() {
        assertNull(resolve(info = null))
        assertNull(resolve(info = launcherPackage.copy(enabled = false)))
        assertNull(resolve(info = launcherPackage.copy(sharedUserId = "com.example.shared")))
    }

    @Test
    fun requiresAnEnabledExportedHomeActivityInTheSamePackage() {
        assertNull(resolve(homeActivities = { emptySequence() }))
        assertNull(resolve(homeActivities = { sequenceOf(launcherActivity.copy(enabled = false)) }))
        val invalidActivities = sequenceOf(
            launcherActivity.copy(packageName = otherLauncher), launcherActivity.copy(exported = false),
            launcherActivity.copy(className = null), launcherActivity.copy(className = "")
        )
        assertNull(resolve(
            homeActivities = { invalidActivities },
            componentEnabledSetting = { _, _ -> error("Unexpected component lookup") }
        ))
    }

    @Test
    fun explicitEnabledSettingOverridesDisabledActivityDeclaration() {
        val disabledActivity = launcherActivity.copy(enabled = false)
        val result = resolve(
            homeActivities = { sequenceOf(disabledActivity) },
            componentEnabledSetting = { packageName, className ->
                assertEquals(launcher, packageName)
                assertEquals(launcherActivity.className, className)
                COMPONENT_ENABLED_STATE_ENABLED
            }
        )
        assertEquals(launcher, result)
    }

    @Test
    fun explicitDisabledSettingsOverrideEnabledActivityDeclaration() {
        val disabledSettings = listOf(
            COMPONENT_ENABLED_STATE_DISABLED, COMPONENT_ENABLED_STATE_DISABLED_USER,
            COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED
        )
        for (setting in disabledSettings) {
            assertNull(resolve(componentEnabledSetting = { _, _ -> setting }))
        }
    }

    private fun resolve(
        packages: Array<out String?>? = arrayOf(launcher),
        info: HomeHostPackage? = launcherPackage,
        homeActivities: (String) -> Sequence<HomeHostActivity> = { sequenceOf(launcherActivity) },
        componentEnabledSetting: (String, String) -> Int = { _, _ -> COMPONENT_ENABLED_STATE_DEFAULT }
    ): String? = resolveTrustedHostPackage(
        uid, { if (it == uid) packages else null }, { packageName ->
            check(packageName == launcher || packageName == originalLauncher)
            info
        }, homeActivities, componentEnabledSetting
    )
}
