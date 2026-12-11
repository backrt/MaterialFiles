package me.zhanghai.android.files.homecontent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class HomeContentGrantsTest {
    @Test
    fun acceptsOnlyTheProtocolViewIntentWithOneExtra() {
        assertTrue(acceptsActionIntent(VIEW_ACTION, false, setOf(ACTION_ID)))
        assertFalse(acceptsActionIntent("android.intent.action.MAIN", false, setOf(ACTION_ID)))
        assertFalse(acceptsActionIntent(VIEW_ACTION, true, setOf(ACTION_ID)))
        assertFalse(acceptsActionIntent(VIEW_ACTION, false, setOf(ACTION_ID, "path")))
        assertFalse(acceptsActionIntent(VIEW_ACTION, false, null))
    }

    @Test
    fun acceptsInstalledHostUidWithoutLocalConsent() {
        val hostUid = 10201
        val hostPackages = arrayOf("com.gentv.tv")
        assertTrue(isHostUid(hostUid, hostUid, hostPackages))
        assertFalse(isHostUid(10302, hostUid, hostPackages))
        assertFalse(isHostUid(-1, hostUid, hostPackages))
        assertFalse(isHostUid(hostUid, hostUid, null))
        assertFalse(isHostUid(hostUid, hostUid, arrayOf("com.example.other")))
        assertFalse(isHostUid(hostUid, hostUid, arrayOf("com.gentv.tv", "com.example.other")))
    }

    @Test
    fun routeResolvesOnlyIssuedIdsForCorrectUidAndConsumesThemOnce() {
        val grants = HomeContentGrants<HomeTarget<String, String>> { 0 }
        val directory = HomeTarget.Directory<String, String>("/private/folder")
        val file = HomeTarget.File("/private/video", "video/mp4")
        val dirGrant = HomeContentGrants.Entry<HomeTarget<String, String>>(directory)
        val fileGrant = HomeContentGrants.Entry<HomeTarget<String, String>>(file)
        val shortcutGrant = HomeContentGrants.Entry<HomeTarget<String, String>>(HomeShortcut.ADD_STORAGE)
        grants.publish(100, listOf(dirGrant, fileGrant, shortcutGrant))

        assertNull(grants.takeAction(directory.path, 100, null))
        assertNull(grants.takeAction(UUID.randomUUID().toString(), 100, 100))
        assertNull(grants.takeAction(dirGrant.actionId, 101, null))
        assertNull(grants.takeAction(dirGrant.actionId, 100, 101))
        assertNull(grants.takeAction(dirGrant.imageId, 100, 100))
        assertEquals(directory, grants.takeAction(dirGrant.actionId, 100, 100))
        assertNull(grants.takeAction(dirGrant.actionId, 100, 100))
        assertEquals(file, grants.takeAction(fileGrant.actionId, 100, null))
        assertNull(grants.takeAction(shortcutGrant.actionId, 100, 101))
        assertEquals(HomeShortcut.ADD_STORAGE, grants.takeAction(shortcutGrant.actionId, 100, 100))
        assertNull(grants.takeAction(shortcutGrant.actionId, 100, 100))
    }

    @Test
    fun unbindRevokesImagesImmediatelyAndAllowsOnlyInFlightClickGrace() {
        var now = 0L
        val grants = HomeContentGrants<String> { now }
        val first = HomeContentGrants.Entry("first")
        val second = HomeContentGrants.Entry("second")
        grants.publish(100, listOf(first, second))
        assertNull(grants.image(first.imageId, 101))
        assertEquals("first", grants.image(first.imageId, 100))
        grants.unbind()
        assertNull(grants.image(first.imageId, 100))
        now = 500
        assertEquals("first", grants.takeAction(first.actionId, 100, null))
        now = 1_000
        assertNull(grants.takeAction(second.actionId, 100, null))
    }

    @Test
    fun grantsExpireAndRevocationRemovesAnyRemainingAccess() {
        var now = 0L
        val grants = HomeContentGrants<String> { now }
        val first = HomeContentGrants.Entry("first")
        grants.publish(100, listOf(first))
        now = TTL_SECONDS * 1_000L
        assertNull(grants.image(first.imageId, 100))
        assertNull(grants.takeAction(first.actionId, 100, 100))

        val second = HomeContentGrants.Entry("second")
        grants.publish(100, listOf(second))
        grants.revoke()
        assertNull(grants.image(second.imageId, 100))
        assertNull(grants.takeAction(second.actionId, 100, null))
    }
}
