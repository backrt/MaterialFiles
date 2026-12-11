package me.zhanghai.android.files.homecontent

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal const val MAX_RECENT_FILES = 30
internal const val MAX_RECENT_URI_LENGTH = 8_192

internal data class RecentFile(val id: String, val uri: String, val title: String, val mime: String)

internal fun rememberFile(
    history: List<RecentFile>, uri: String, title: String, mime: String
): List<RecentFile> {
    if (uri.isBlank() || uri.length > MAX_RECENT_URI_LENGTH || mime.isBlank()) return history
    val id = history.firstOrNull { it.uri == uri }?.id ?: UUID.randomUUID().toString()
    val file = RecentFile(id, uri, title.take(256), mime.take(256))
    return (listOf(file) + history.filterNot { it.uri == uri }).take(MAX_RECENT_FILES)
}

internal fun encodeHistory(history: List<RecentFile>): String = JSONArray().apply {
    history.forEach { file ->
        put(JSONObject().put("id", file.id).put("uri", file.uri)
            .put("title", file.title).put("mime", file.mime))
    }
}.toString()

internal fun decodeHistory(json: String): List<RecentFile> {
    val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
    return (0 until minOf(array.length(), MAX_RECENT_FILES)).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        val id = item.opt("id") as? String ?: return@mapNotNull null
        val uri = item.opt("uri") as? String ?: return@mapNotNull null
        val title = item.opt("title") as? String ?: return@mapNotNull null
        val mime = item.opt("mime") as? String ?: return@mapNotNull null
        if (!isOpaqueId(id) || uri.isBlank() || uri.length > MAX_RECENT_URI_LENGTH ||
            title.length > 256 || mime.isBlank() || mime.length > 256
        ) return@mapNotNull null
        RecentFile(id, uri, title, mime)
    }.distinctBy { it.uri }.distinctBy { it.id }
}
