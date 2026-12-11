package me.zhanghai.android.files.homecontent

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.AtomicFile
import androidx.lifecycle.MutableLiveData
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.filelist.name
import me.zhanghai.android.files.util.showToast
import java.io.File
import java.util.concurrent.Executors

internal object RecentFiles {
    private val worker = Executors.newSingleThreadExecutor()
    private val file by lazy { AtomicFile(File(application.noBackupFilesDir, "recent-opened-files")) }
    private val lock = Any()
    private var history: List<RecentFile>? = null
    val changes = MutableLiveData<Unit>()

    fun snapshot(): List<RecentFile> = synchronized(lock) {
        history ?: decodeHistory(file.readTextSafely().orEmpty()).also { history = it }
    }

    fun record(path: Path, mimeType: MimeType) {
        if (mimeType == MimeType.DIRECTORY) return
        worker.execute {
            val uri = runCatching { path.toAbsolutePath().toUri().toString() }.getOrNull()
                ?: return@execute
            val previous = snapshot()
            val next = rememberFile(previous, uri, path.name, mimeType.value)
            if (next == previous) return@execute
            synchronized(lock) { history = next }
            changes.postValue(Unit)
            file.writeTextSafely(encodeHistory(next))
        }
    }

    fun clear(onResult: (Boolean) -> Unit) {
        worker.execute {
            val cleared = file.writeTextSafely("")
            if (cleared) {
                synchronized(lock) { history = emptyList() }
                HomeContentAccess.invalidate()
            }
            onResult(cleared)
        }
    }
}

internal fun Context.startRecentFileActivity(intent: Intent, path: Path, mimeType: MimeType) {
    try {
        startActivity(intent)
        RecentFiles.record(path, mimeType)
    } catch (_: ActivityNotFoundException) {
        showToast(R.string.activity_not_found)
    }
}

private fun AtomicFile.readTextSafely(): String? =
    runCatching { readFully().toString(Charsets.UTF_8) }.getOrNull()

private fun AtomicFile.writeTextSafely(text: String): Boolean {
    val output = runCatching { startWrite() }.getOrNull() ?: return false
    return try {
        output.write(text.toByteArray(Charsets.UTF_8))
        finishWrite(output)
        true
    } catch (_: Exception) {
        failWrite(output)
        false
    }
}
