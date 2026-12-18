package me.zhanghai.android.files.homecontent

import java.util.UUID

internal sealed interface HomeTarget<out P, out M> {
    data class Directory<P, M>(val path: P) : HomeTarget<P, M>
    data class File<P, M>(val path: P, val mimeType: M) : HomeTarget<P, M>
}

internal enum class HomeShortcut : HomeTarget<Nothing, Nothing> {
    ADD_STORAGE, STORAGES, FTP_SERVER, BOOKMARKS, STANDARD_FOLDERS, SETTINGS, ABOUT
}

internal class HomeContentGrants<T>(private val now: () -> Long) {
    class Entry<T>(val target: T) {
        val actionId: String = UUID.randomUUID().toString()
        val imageId: String = UUID.randomUUID().toString()
        var actionUsed = false
    }

    private class Batch<T>(val uid: Int, val entries: List<Entry<T>>, var expiresAt: Long) {
        var imagesActive = true
    }

    private val batches = ArrayDeque<Batch<T>>()

    @Synchronized
    fun publish(uid: Int, entries: List<Entry<T>>) {
        prune()
        if (batches.size == 2) batches.removeFirst()
        batches.addLast(Batch(uid, entries, now() + TTL_SECONDS * 1000L))
    }

    @Synchronized
    fun takeAction(id: String?, callerUid: Int?, isTrustedHost: (Int) -> Boolean): T? {
        if (!isOpaqueId(id)) return null
        prune()
        for (batch in batches) {
            if (callerUid != null && callerUid != batch.uid) continue
            val entry = batch.entries.firstOrNull { it.actionId == id && !it.actionUsed } ?: continue
            if (!isTrustedHost(batch.uid)) return null
            entry.actionUsed = true
            return entry.target
        }
        return null
    }

    @Synchronized
    fun image(id: String, callerUid: Int): T? {
        prune()
        return batches.asSequence().filter { it.uid == callerUid && it.imagesActive }
            .flatMap { it.entries.asSequence() }.firstOrNull { it.imageId == id }?.target
    }

    @Synchronized
    fun unbind() {
        val deadline = now() + 1_000
        batches.forEach {
            it.imagesActive = false
            // GenTV may unbind as the launched Activity is being created.
            it.expiresAt = minOf(it.expiresAt, deadline)
        }
    }

    @Synchronized
    fun revoke() = batches.clear()

    private fun prune() {
        val time = now()
        batches.removeAll { it.expiresAt <= time }
    }
}
