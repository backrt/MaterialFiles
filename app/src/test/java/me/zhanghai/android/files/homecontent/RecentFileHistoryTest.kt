package me.zhanghai.android.files.homecontent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentFileHistoryTest {
    @Test
    fun recordIsNewestFirstDeduplicatedAndKeepsStableIdentityAcrossReload() {
        val uri = "file:///data/片段.mp4"
        val first = rememberFile(emptyList(), uri, "片段.mp4", "video/mp4")
        val second = rememberFile(first, "smb://nas/videos/episode.mkv", "episode.mkv", "video/x-matroska")
        val reloaded = decodeHistory(encodeHistory(second))
        assertEquals(second, reloaded)
        val reopened = rememberFile(reloaded, uri, "视频.mp4", "video/mp4")
        assertEquals(listOf(first[0].id, second[0].id), reopened.map { it.id })
        assertEquals("视频.mp4", reopened[0].title)
    }

    @Test
    fun dropsOldestAndRejectsInvalidOrUnboundedHistory() {
        val history = (0..MAX_RECENT_FILES).fold(emptyList<RecentFile>()) { recent, index ->
            rememberFile(recent, "file:///video-$index", "video-$index", "video/mp4")
        }
        assertEquals(MAX_RECENT_FILES, history.size)
        assertEquals("video-$MAX_RECENT_FILES", history.first().title)
        assertEquals("video-1", history.last().title)
        assertEquals(history, rememberFile(history, "a".repeat(MAX_RECENT_URI_LENGTH + 1), "x", "video/mp4"))
        assertTrue(decodeHistory("not JSON").isEmpty())
        assertTrue(decodeHistory("""[12, {"id": "/path", "uri": "file:///video"}]""").isEmpty())
    }
}
