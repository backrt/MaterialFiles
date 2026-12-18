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
    fun routeResolvesOnlyIssuedIdsForCorrectUidAndConsumesThemOnce() {
        val grants = HomeContentGrants<HomeTarget<String, String>> { 0 }
        val directory = HomeTarget.Directory<String, String>("/private/folder")
        val file = HomeTarget.File("/private/video", "video/mp4")
        val dirGrant = HomeContentGrants.Entry<HomeTarget<String, String>>(directory)
        val fileGrant = HomeContentGrants.Entry<HomeTarget<String, String>>(file)
        val shortcutGrant = HomeContentGrants.Entry<HomeTarget<String, String>>(HomeShortcut.ADD_STORAGE)
        grants.publish(100, listOf(dirGrant, fileGrant, shortcutGrant))
        val isTrustedHost: (Int) -> Boolean = { it == 100 }

        assertNull(grants.takeAction(directory.path, null, isTrustedHost))
        assertNull(grants.takeAction(UUID.randomUUID().toString(), 100, isTrustedHost))
        assertNull(grants.takeAction(dirGrant.actionId, 101) { true })
        assertNull(grants.takeAction(dirGrant.imageId, 100, isTrustedHost))
        assertEquals(directory, grants.takeAction(dirGrant.actionId, 100, isTrustedHost))
        assertNull(grants.takeAction(dirGrant.actionId, 100, isTrustedHost))
        assertEquals(file, grants.takeAction(fileGrant.actionId, null, isTrustedHost))
        assertEquals(
            HomeShortcut.ADD_STORAGE, grants.takeAction(shortcutGrant.actionId, 100, isTrustedHost)
        )
        assertNull(grants.takeAction(shortcutGrant.actionId, 100, isTrustedHost))
    }

    @Test
    fun grantsStayWithTheirIssuingHostAcrossTwoLaunchers() {
        val grants = HomeContentGrants<String> { 0 }
        val first = HomeContentGrants.Entry("first")
        val second = HomeContentGrants.Entry("second")
        grants.publish(100, listOf(first))
        grants.publish(101, listOf(second))

        assertEquals("first", grants.image(first.imageId, 100))
        assertEquals("second", grants.image(second.imageId, 101))
        assertNull(grants.image(first.imageId, 101))
        assertNull(grants.image(second.imageId, 100))
        assertNull(grants.takeAction(first.actionId, 100) { it == 101 })
        assertNull(grants.takeAction(first.actionId, null) { it == 101 })
        assertEquals("first", grants.takeAction(first.actionId, null) { it == 100 })
        assertEquals("second", grants.takeAction(second.actionId, null) { it == 101 })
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
        assertEquals("first", grants.takeAction(first.actionId, null) { it == 100 })
        now = 1_000
        assertNull(grants.takeAction(second.actionId, null) { it == 100 })
    }

    @Test
    fun grantsExpireAndRevocationRemovesAnyRemainingAccess() {
        var now = 0L
        val grants = HomeContentGrants<String> { now }
        val first = HomeContentGrants.Entry("first")
        grants.publish(100, listOf(first))
        now = TTL_SECONDS * 1_000L
        assertNull(grants.image(first.imageId, 100))
        assertNull(grants.takeAction(first.actionId, 100) { it == 100 })

        val second = HomeContentGrants.Entry("second")
        grants.publish(100, listOf(second))
        grants.revoke()
        assertNull(grants.image(second.imageId, 100))
        assertNull(grants.takeAction(second.actionId, null) { it == 100 })
    }
}
