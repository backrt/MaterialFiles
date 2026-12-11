package me.zhanghai.android.files.homecontent

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID

internal const val HOST_PACKAGE = "com.gentv.tv"
internal const val PROTOCOL_MAJOR = 1
internal const val REQUEST = 1
internal const val SNAPSHOT = 2
internal const val INVALIDATE = 3
internal const val TTL_SECONDS = 30
internal const val MAX_SNAPSHOT_BYTES = 64 * 1024
internal const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
internal const val ACTION_ID = "com.gentv.tv.home.ACTION_ID"
internal const val BIND_CONTENT = "com.gentv.tv.home.BIND_CONTENT"
internal const val VIEW_ACTION = "android.intent.action.VIEW"

private const val GRID_FEATURED_ITEMS = 3
private const val GRID_LIST_ROWS = 3

internal enum class HomeTemplate(val wireName: String, val maxItems: Int) {
    ROW("media_row", 6),
    GRID("media_grid", 9);

    companion object {
        fun forCapability(mediaGrid: Boolean = false) = if (mediaGrid) GRID else ROW
    }
}

internal enum class HomeCategory { RECENT, BOOKMARK, FOLDER, SHORTCUT }

internal enum class HomeCoverSlot(
    val width: Int, val height: Int, val iconX: Float, val iconY: Float, val iconScale: Float
) {
    LEAD(480, 600, 0.65f, 0.66f, 0.37f),
    STACKED(480, 300, 0.74f, 0.39f, 0.40f),
    LIST(480, 300, 0.50f, 0.50f, 0.53f);

    companion object {
        fun forItem(template: HomeTemplate, index: Int): HomeCoverSlot = when {
            template == HomeTemplate.ROW -> LIST
            index == 0 -> LEAD
            index < GRID_FEATURED_ITEMS -> STACKED
            else -> LIST
        }
    }
}

internal data class GridGroupTitles(
    val recent: String,
    val bookmarks: String,
    val folders: String,
    val recentAndFolders: String,
    val quickAccess: String
) {
    fun forRows(rows: List<SnapshotItem>): String = when {
        rows.any { it.category == HomeCategory.SHORTCUT } -> quickAccess
        rows.all { it.category == HomeCategory.RECENT } -> recent
        rows.any { it.category == HomeCategory.RECENT } -> recentAndFolders
        rows.all { it.category == HomeCategory.BOOKMARK } -> bookmarks
        else -> folders
    }
}

internal data class SnapshotItem(
    val id: String,
    val actionId: String,
    val image: String,
    val title: String,
    val subtitle: String,
    val category: HomeCategory
)

internal fun encodeSnapshot(
    template: HomeTemplate, title: String, activity: String, items: List<SnapshotItem>,
    groupTitles: GridGroupTitles
): String {
    val snapshot = JSONObject()
        .put("protocolMajor", PROTOCOL_MAJOR)
        .put("snapshotId", UUID.randomUUID().toString())
        .put("template", template.wireName)
        .put("title", wireText(title, 80).ifEmpty { "Material Files" })
        .put("privacy", "personal")
        .put("ttlSeconds", TTL_SECONDS)
    val entries = items.asSequence().distinctBy { it.id }.take(template.maxItems).toList()
    for (size in entries.size downTo 0) {
        val visible = entries.subList(0, size)
        // GenTV opens another list when the title changes or the current list has three rows.
        // Give each consecutive block one title so every selected item fits in two lists.
        val listTitles = if (template == HomeTemplate.GRID) {
            visible.drop(GRID_FEATURED_ITEMS).chunked(GRID_LIST_ROWS)
                .map { wireText(groupTitles.forRows(it), 24) }
        } else {
            emptyList()
        }
        val snapshotItems = JSONArray()
        for ((index, item) in visible.withIndex()) {
            val encoded = JSONObject()
                .put("id", item.id)
                .put("title", wireText(item.title, 80)
                    .ifEmpty { wireText(item.subtitle, 80).ifEmpty { "Material Files" } })
                .put("subtitle", wireText(item.subtitle, 160))
                .put("image", item.image)
                .put("activity", activity)
                .put("actionId", item.actionId)
            if (template == HomeTemplate.GRID) {
                if (index == 1 || index == 2) encoded.put("showCaption", true)
                if (index >= GRID_FEATURED_ITEMS) {
                    val group = listTitles[(index - GRID_FEATURED_ITEMS) / GRID_LIST_ROWS]
                    if (group.isNotEmpty()) encoded.put("group", group)
                }
            }
            snapshotItems.put(encoded)
        }
        val json = snapshot.put("items", snapshotItems).toString()
        if (json.toByteArray(Charsets.UTF_8).size <= MAX_SNAPSHOT_BYTES) return json
    }
    error("Empty snapshot exceeds the GHCP byte limit")
}

private fun wireText(text: String, limit: Int): String {
    val sanitized = text.map { character ->
        when {
            character.isISOControl() || character in '\u202A'..'\u202E' ||
                character in '\u2066'..'\u2069' -> ' '
            else -> character
        }
    }.joinToString("").trim().take(limit)
    return if (sanitized.lastOrNull()?.isHighSurrogate() == true) sanitized.dropLast(1) else sanitized
}

private val opaqueIdPattern = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")

internal fun isOpaqueId(id: String?) = id != null && opaqueIdPattern.matches(id)

internal fun acceptsActionIntent(
    action: String?, hasData: Boolean, extraKeys: Set<String>?
): Boolean = action == VIEW_ACTION && !hasData && extraKeys == setOf(ACTION_ID)

internal fun coverUri(authority: String, id: String) = "content://$authority/cover/$id"

internal fun coverId(uri: String, authority: String): String? {
    if (uri.length > 1024) return null
    val parsed = runCatching { URI(uri) }.getOrNull() ?: return null
    if (parsed.scheme != "content" || parsed.rawAuthority != authority ||
        parsed.rawQuery != null || parsed.rawFragment != null || parsed.rawUserInfo != null
    ) return null
    val path = parsed.rawPath ?: return null
    if (!path.startsWith("/cover/")) return null
    return path.removePrefix("/cover/").takeIf(::isOpaqueId)
}

internal fun <T, P> selectHomeEntries(
    template: HomeTemplate, priorityGroups: List<Sequence<T>>,
    gridFallbacks: Sequence<T> = emptySequence(), targetPath: (T) -> P
): List<T> {
    val entries = priorityGroups.asSequence().flatten()
    val candidates = if (template == HomeTemplate.GRID) entries + gridFallbacks else entries
    return candidates.distinctBy(targetPath).take(template.maxItems).toList()
}
