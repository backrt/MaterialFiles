package me.zhanghai.android.files.homecontent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Paths
import java.util.UUID

class HomeContentProtocolTest {
    private val authority = "me.zhanghai.android.files.gentv_covers"
    private val activity = "me.zhanghai.android.files/.homecontent.HomeContentActionActivity"
    private val groupTitles = GridGroupTitles(
        "Recent", "Bookmarks", "Folders", "Recent & folders", "Quick access"
    )

    private fun items(count: Int) = List(count) { index ->
        SnapshotItem(
            "item-$index", UUID.randomUUID().toString(), coverUri(authority, UUID.randomUUID().toString()),
            "片".repeat(70) + "\u202E\n" + "🎞".repeat(20), "文".repeat(180), HomeCategory.FOLDER
        )
    }

    @Test
    fun missingGridCapabilityFallsBackToSixUniqueRowItems() {
        val template = HomeTemplate.forCapability()
        assertEquals(template, HomeTemplate.forCapability(mediaGrid = false))
        val input = items(15)
        val json = encodeSnapshot(template, "质感文件", activity, listOf(input.first()) + input, groupTitles)
        assertTrue(json.toByteArray(Charsets.UTF_8).size <= 65_536)
        val snapshot = JSONObject(json)
        assertEquals(1, snapshot.getInt("protocolMajor"))
        assertEquals("personal", snapshot.getString("privacy"))
        assertEquals("media_row", snapshot.getString("template"))
        assertTrue(snapshot.getInt("ttlSeconds") in 1..300)
        assertFalse(snapshot.has("background"))
        val items = snapshot.getJSONArray("items")
        assertEquals(6, items.length())
        for (index in 0 until 6) {
            val item = items.getJSONObject(index)
            assertEquals("item-$index", item.getString("id"))
            assertTrue(item.getString("title").length in 1..80)
            assertFalse(item.getString("title").any { it.isISOControl() || it == '\u202E' })
            assertFalse(item.getString("title").last().isHighSurrogate())
            assertTrue(item.getString("subtitle").length <= 160)
            assertEquals(activity, item.getString("activity"))
            assertTrue(isOpaqueId(item.getString("actionId")))
            assertNotNull(coverId(item.getString("image"), authority))
            assertFalse(item.has("showCaption"))
            assertFalse(item.has("group"))
        }
    }

    @Test
    fun gridCapabilityEncodesNineItemsWithTwoCompleteListGroups() {
        val template = HomeTemplate.forCapability(mediaGrid = true)
        val input = items(12).mapIndexed { index, item ->
            item.copy(category = when (index) {
                in 0..3 -> HomeCategory.RECENT
                4 -> HomeCategory.BOOKMARK
                else -> HomeCategory.FOLDER
            })
        }
        val snapshot = JSONObject(encodeSnapshot(template, "Files", activity, input, groupTitles))
        assertEquals("media_grid", snapshot.getString("template"))
        val items = snapshot.getJSONArray("items")
        assertEquals(9, items.length())
        for (index in 0 until 9) {
            val item = items.getJSONObject(index)
            assertEquals("item-$index", item.getString("id"))
            assertEquals(index in 1..2, item.optBoolean("showCaption"))
            when (index) {
                in 0..2 -> assertFalse(item.has("group"))
                in 3..5 -> assertEquals("Recent & folders", item.getString("group"))
                else -> assertEquals("Folders", item.getString("group"))
            }
        }
    }

    @Test
    fun gridHeadingsUseCategoryAndFitTheWireLimit() {
        val input = items(9).mapIndexed { index, item ->
            item.copy(category = if (index < 6) HomeCategory.RECENT else HomeCategory.BOOKMARK)
        }
        val titles = groupTitles.copy(recent = "\u202E" + "r".repeat(23) + "🎞")
        val snapshot = JSONObject(encodeSnapshot(HomeTemplate.GRID, "Files", activity, input, titles))
        val items = snapshot.getJSONArray("items")
        for (index in 3..5) assertEquals("r".repeat(23), items.getJSONObject(index).getString("group"))
        for (index in 6..8) assertEquals("Bookmarks", items.getJSONObject(index).getString("group"))
    }

    @Test
    fun gridFillsNinthSlotWithAddStorageAndKeepsTheLastListTogether() {
        val input = items(8)
        val shortcuts = items(HomeShortcut.entries.size).zip(HomeShortcut.entries).map { (item, shortcut) ->
            item.copy(id = shortcut.name.lowercase(), category = HomeCategory.SHORTCUT)
        }
        val groups = listOf(input.asSequence())
        val entries = selectHomeEntries(HomeTemplate.GRID, groups, shortcuts.asSequence()) { it.id }
        assertEquals(input + shortcuts.first(), entries)
        val snapshot = JSONObject(encodeSnapshot(HomeTemplate.GRID, "Files", activity, entries, groupTitles))
        val cards = snapshot.getJSONArray("items")
        assertEquals("add_storage", cards.getJSONObject(8).getString("id"))
        for (index in 6..8) assertEquals("Quick access", cards.getJSONObject(index).getString("group"))

        val row = selectHomeEntries(HomeTemplate.ROW, listOf(input.take(2).asSequence()), shortcuts.asSequence()) {
            it.id
        }
        assertEquals(input.take(2), row)
    }

    @Test
    fun gridFillsAllSlotsWithTwoStorageRootsAndNoStandardFolders() {
        val roots = listOf("internal", "filesystem")
        val grid = selectHomeEntries(
            HomeTemplate.GRID, listOf(roots.asSequence()),
            HomeShortcut.entries.asSequence().map { it.name.lowercase() }
        ) { it }
        assertEquals(9, grid.size)
        assertEquals(roots, grid.take(2))
        assertEquals("add_storage", grid[2])
    }

    @Test
    fun fallbackSlotsReserveCaptionSpaceAndMatchTheHostDimensions() {
        val lead = HomeCoverSlot.forItem(HomeTemplate.GRID, 0)
        assertEquals(480, lead.width)
        assertEquals(600, lead.height)
        assertTrue(lead.iconX > 0.5f)
        assertTrue(lead.iconY - lead.iconScale * lead.width / lead.height / 2 > 0.4f)

        for (index in 1..2) {
            val stacked = HomeCoverSlot.forItem(HomeTemplate.GRID, index)
            assertEquals(480, stacked.width)
            assertEquals(300, stacked.height)
            assertTrue(stacked.iconX > 0.6f)
            assertTrue(stacked.iconY + stacked.iconScale / 2 < 0.65f)
        }
        for (index in 3..8) {
            assertEquals(HomeCoverSlot.LIST, HomeCoverSlot.forItem(HomeTemplate.GRID, index))
        }
        assertEquals(HomeCoverSlot.LIST, HomeCoverSlot.forItem(HomeTemplate.ROW, 0))
    }

    @Test
    fun overflowProducesCompleteJsonWithinUtf8Budget() {
        val overlong = items(9).map { it.copy(image = it.image + "片".repeat(8_192)) }
        val json = encodeSnapshot(HomeTemplate.ROW, "Files", activity, overlong, groupTitles)
        assertTrue(json.toByteArray(Charsets.UTF_8).size <= MAX_SNAPSHOT_BYTES)
        assertTrue(JSONObject(json).getJSONArray("items").length() in 1..5)
        val empty = JSONObject(encodeSnapshot(HomeTemplate.ROW, "Files", activity, emptyList(), groupTitles))
        assertEquals("media_row", empty.getString("template"))
        assertEquals(0, empty.getJSONArray("items").length())
    }

    @Test
    fun coversOnlyAcceptCanonicalOwnedUris() {
        val token = UUID.randomUUID().toString()
        val valid = coverUri(authority, token)
        assertEquals(token, coverId(valid, authority))
        for (uri in listOf("$valid?", "$valid#fragment", "$valid/", "$valid/extra", "$valid%2F",
            "content://user@$authority/cover/$token", "content://$authority:4/cover/$token",
            "content://foreign/cover/$token", "https://$authority/cover/$token",
            "content://$authority/cover/%24$token", "content://$authority/cover/file:///mnt/file",
            "content://$authority/cover/" + "a".repeat(1024)
        )) {
            assertNull(uri, coverId(uri, authority))
        }
    }

    @Test
    fun fillsBothTemplateLimitsWithUniqueStandardDirectories() {
        val groups = listOf(
            emptySequence(),
            sequenceOf("bookmark-pictures" to "/media/Pictures"),
            sequenceOf("primary" to "/media", "downloads-entry" to "/media/Downloads"),
            sequenceOf(
                "standard-downloads" to "/media/./Downloads",
                "standard-pictures" to "/media/Pictures",
                "movies" to "/media/Movies",
                "music" to "/media/Music",
                "documents" to "/media/Documents",
                "dcim" to "/media/DCIM",
                "podcasts" to "/media/Podcasts",
                "ringtones" to "/media/Ringtones"
            )
        )
        val grid = selectHomeEntries(HomeTemplate.GRID, groups) { Paths.get(it.second).normalize() }
        assertEquals(
            listOf(
                "bookmark-pictures", "primary", "downloads-entry", "movies", "music", "documents",
                "dcim", "podcasts", "ringtones"
            ),
            grid.map { it.first }
        )
        val row = selectHomeEntries(HomeTemplate.ROW, groups) { Paths.get(it.second).normalize() }
        assertEquals(grid.take(6), row)
    }

    @Test
    fun keepsTheFirstSourceForADuplicateAndStopsBeforeUnneededFallbacks() {
        val entries = selectHomeEntries(
            HomeTemplate.ROW,
            listOf(
                sequenceOf(
                    "recent-newest" to "/media/movie.mp4",
                    "recent-older" to "/media/photo.jpg"
                ),
                sequenceOf(
                    "duplicate-recent" to "/media/movie.mp4",
                    "bookmark-movies" to "/media/Movies",
                    "bookmark-downloads" to "/media/Downloads"
                ),
                sequenceOf(
                    "duplicate-bookmark" to "/media/Movies",
                    "storage-primary" to "/media",
                    "storage-root" to "/",
                    "storage-extra" to "/extra"
                ),
                sequence { error("The six slots are already filled") }
            )
        ) { it.second }
        assertEquals(
            listOf(
                "recent-newest", "recent-older", "bookmark-movies", "bookmark-downloads",
                "storage-primary", "storage-root"
            ),
            entries.map { it.first }
        )
    }

    @Test
    fun keepsOnlyAvailableUniquePathsWhenThereAreFewerThanSix() {
        assertEquals(
            listOf("/media", "/media/Pictures"),
            selectHomeEntries(HomeTemplate.ROW, listOf(
                emptySequence(), emptySequence(), sequenceOf("/media"),
                sequenceOf("/media", "/media/Pictures", "/media/Pictures")
            )) { it }
        )
    }
}
