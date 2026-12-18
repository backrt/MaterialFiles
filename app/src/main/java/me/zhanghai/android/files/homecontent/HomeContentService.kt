package me.zhanghai.android.files.homecontent

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import androidx.lifecycle.Observer
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asMimeTypeOrNull
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.navigation.HomeNavigationDirectory
import me.zhanghai.android.files.navigation.homeNavigationDirectories
import me.zhanghai.android.files.navigation.homeStandardDirectories
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import java.net.URI
import java.util.concurrent.Future

internal data class HomeContentEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: HomeCategory,
    val iconRes: Int,
    val target: HomeTarget<Path, MimeType>,
    val coverSlot: HomeCoverSlot = HomeCoverSlot.LIST
) {
    // Accessed under this entry's monitor by the cover provider.
    var cover: Future<ByteArray?>? = null
}

class HomeContentService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var messenger: Messenger

    @Volatile private var binding = 0
    @Volatile private var bound = false
    @Volatile private var navigationRevision = 0

    private data class PublishedSnapshot(
        val callback: Messenger,
        val token: Int,
        val binding: Int,
        val recent: List<RecentFile>
    )

    // Accessed on the Messenger thread.
    private var published: PublishedSnapshot? = null

    private val navigationObserver = Observer<Any> {
        ++navigationRevision
        if (bound) HomeContentAccess.invalidate()
    }
    private val invalidationObserver = Observer<Unit> { handler.post(::sendInvalidation) }
    private val recentRefresh = Runnable { invalidateRecentSnapshot() }
    private val recentObserver = Observer<Unit> { handler.post(recentRefresh) }

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("GenTV home content").apply { start() }
        handler = Handler(thread.looper, ::receive)
        messenger = Messenger(handler)
        Settings.STORAGES.observeForever(navigationObserver)
        Settings.BOOKMARK_DIRECTORIES.observeForever(navigationObserver)
        Settings.STANDARD_DIRECTORY_SETTINGS.observeForever(navigationObserver)
        StorageVolumeListLiveData.observeForever(navigationObserver)
        HomeContentAccess.invalidations.observeForever(invalidationObserver)
        RecentFiles.changes.observeForever(recentObserver)
    }

    @Synchronized
    override fun onBind(intent: Intent): IBinder? {
        if (intent.action != BIND_CONTENT) return null
        ++binding
        bound = true
        return messenger.binder
    }

    override fun onUnbind(intent: Intent): Boolean {
        endBinding()
        return false
    }

    override fun onDestroy() {
        Settings.STORAGES.removeObserver(navigationObserver)
        Settings.BOOKMARK_DIRECTORIES.removeObserver(navigationObserver)
        Settings.STANDARD_DIRECTORY_SETTINGS.removeObserver(navigationObserver)
        StorageVolumeListLiveData.removeObserver(navigationObserver)
        HomeContentAccess.invalidations.removeObserver(invalidationObserver)
        RecentFiles.changes.removeObserver(recentObserver)
        if (bound) endBinding()
        thread.quitSafely()
        super.onDestroy()
    }

    @Synchronized
    private fun endBinding() {
        bound = false
        HomeContentAccess.grants.unbind()
        handler.post {
            handler.removeCallbacks(recentRefresh)
            published = null
        }
    }

    private fun receive(message: Message): Boolean {
        val client = message.replyTo ?: return true
        if (message.what != REQUEST || !bound) return true
        val bindingAtRequest = binding
        val uid = message.sendingUid
        if (HomeContentAccess.resolveTrustedHostPackage(uid) == null) return true
        runCatching {
            val data = message.data
            if (data.getInt("protocolMajor") != PROTOCOL_MAJOR ||
                data.getString("component")?.let(ComponentName::unflattenFromString) !=
                ComponentName(this, FileListActivity::class.java)
            ) return true
            val template = HomeTemplate.forCapability(data.getBoolean("mediaGrid"))
            val activity = ComponentName(this, HomeContentActionActivity::class.java)
                .flattenToShortString()
            val title = getString(R.string.app_name)
            val groupTitles = GridGroupTitles(
                getString(R.string.gentv_recent_files), getString(R.string.gentv_bookmarks),
                getString(R.string.gentv_group_folders), getString(R.string.gentv_group_recent_and_folders),
                getString(R.string.gentv_group_quick_access)
            )
            // A file may finish opening while the launcher is requesting its return snapshot.
            repeat(2) {
                val revision = navigationRevision
                val recent = RecentFiles.snapshot()
                val entries = collectEntries(template, homeNavigationDirectories(this), recent)
                val grants = entries.mapIndexed { index, entry ->
                    HomeContentGrants.Entry(entry.copy(coverSlot = HomeCoverSlot.forItem(template, index)))
                }
                val items = grants.map {
                    SnapshotItem(
                        it.target.id, it.actionId, coverUri(homeCoverAuthority, it.imageId),
                        it.target.title, it.target.subtitle, it.target.category
                    )
                }
                val json = encodeSnapshot(template, title, activity, items, groupTitles)
                val needsRetry = HomeContentAccess.withHost(uid) {
                    synchronized(this) {
                        if (!bound || binding != bindingAtRequest) return@withHost false
                        if (revision != navigationRevision || recent !== RecentFiles.snapshot()) {
                            return@withHost true
                        }
                        HomeContentAccess.grants.publish(uid, grants)
                        client.send(Message.obtain(null, SNAPSHOT).apply {
                            arg1 = message.arg1
                            this.data = Bundle().apply { putString("snapshot", json) }
                        })
                        published = PublishedSnapshot(client, message.arg1, bindingAtRequest, recent)
                        false
                    }
                } == true
                if (!needsRetry) return true
            }
        }
        return true
    }

    private fun collectEntries(
        template: HomeTemplate, navigation: List<HomeNavigationDirectory>, recent: List<RecentFile>
    ): List<HomeContentEntry> {
        val (bookmarks, storage) = navigation.distinctBy { it.id }.partition { it.isBookmark }
        val recentLabel = getString(R.string.gentv_recent_files)
        val recentEntries = recent.asSequence().mapNotNull { file ->
            val path = runCatching { Paths.get(URI(file.uri)) }.getOrNull()
                ?: return@mapNotNull null
            val mime = file.mime.asMimeTypeOrNull()?.takeUnless { it == MimeType.DIRECTORY }
                ?: return@mapNotNull null
            HomeContentEntry(
                "recent-${file.id}", file.title, recentLabel, HomeCategory.RECENT,
                mime.iconRes, HomeTarget.File(path, mime)
            )
        }
        val bookmarkLabel = getString(R.string.gentv_bookmarks)
        val storageLabel = getString(R.string.gentv_storage)
        val standardLabel = getString(R.string.settings_standard_directories_title)
        val quickAccessLabel = getString(R.string.gentv_group_quick_access)
        fun directory(item: HomeNavigationDirectory, label: String): HomeContentEntry {
            val category = if (item.isBookmark) HomeCategory.BOOKMARK else HomeCategory.FOLDER
            return HomeContentEntry(
                item.id, item.title, label, category, item.iconRes, HomeTarget.Directory(item.path)
            )
        }
        return selectHomeEntries(
            template,
            listOf(
                recentEntries,
                bookmarks.asSequence().map { directory(it, bookmarkLabel) },
                storage.asSequence().map { directory(it, storageLabel) },
                homeStandardDirectories(this).map { directory(it, standardLabel) }
            ),
            gridFallbacks = HomeShortcut.entries.asSequence().map { shortcut ->
                val page = shortcut.page
                HomeContentEntry(
                    "shortcut-${shortcut.name.lowercase()}", getString(page.titleRes), quickAccessLabel,
                    HomeCategory.SHORTCUT, page.iconRes, shortcut
                )
            }
        ) {
            when (val target = it.target) {
                is HomeTarget.Directory -> destinationKey(target.path)
                is HomeTarget.File -> destinationKey(target.path)
                is HomeShortcut -> target
            }
        }
    }

    private fun destinationKey(path: Path): Path {
        // Resolve aliases for local paths without doing filesystem lookups on remote providers.
        if (path.isLinuxPath) {
            runCatching { Paths.get(path.toFile().canonicalPath) }.getOrNull()?.let { return it }
        }
        return path.toAbsolutePath().normalize()
    }

    private fun invalidateRecentSnapshot() {
        handler.removeCallbacks(recentRefresh)
        val snapshot = published ?: return
        if (!bound || snapshot.binding != binding || snapshot.recent === RecentFiles.snapshot()) return
        val delay = lastInvalidationAt + INVALIDATION_INTERVAL - SystemClock.elapsedRealtime()
        if (delay > 0) {
            handler.postDelayed(recentRefresh, delay)
        } else {
            sendInvalidation()
        }
    }

    @Synchronized
    private fun sendInvalidation() {
        val snapshot = published ?: return
        published = null
        if (!bound || snapshot.binding != binding) return
        runCatching {
            snapshot.callback.send(Message.obtain(null, INVALIDATE).apply { arg1 = snapshot.token })
            lastInvalidationAt = SystemClock.elapsedRealtime()
        }
    }

    private companion object {
        // GenTV limits automatic re-fetches to one per second, including across service rebinds.
        const val INVALIDATION_INTERVAL = 1_000L
        @Volatile var lastInvalidationAt = -INVALIDATION_INTERVAL
    }
}
