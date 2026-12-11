package me.zhanghai.android.files.homecontent

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import java.io.FileNotFoundException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

class HomeContentCoverProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri): String? {
        val uid = Binder.getCallingUid()
        val id = coverId(uri.toString(), homeCoverAuthority) ?: return null
        return HomeContentAccess.withHost(uid) {
            HomeContentAccess.grants.image(id, uid)?.let { "image/jpeg" }
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = openFile(uri, mode, null)

    override fun openFile(
        uri: Uri, mode: String, signal: CancellationSignal?
    ): ParcelFileDescriptor {
        signal?.throwIfCanceled()
        val uid = Binder.getCallingUid()
        val id = coverId(uri.toString(), homeCoverAuthority)
        if (mode != "r" || id == null) throw FileNotFoundException()
        val entry = HomeContentAccess.withHost(uid) {
            HomeContentAccess.grants.image(id, uid)
        } ?: throw FileNotFoundException()

        val (readEnd, writeEnd) = ParcelFileDescriptor.createPipe()
        try {
            transfers.execute {
                runCatching {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { output ->
                        val thumbnail = runCatching {
                            val cover = synchronized(entry) {
                                entry.cover ?: HomeContentCovers.request(uid, id, entry)
                                    .also { entry.cover = it }
                            }
                            cover?.get(700, TimeUnit.MILLISECONDS)
                        }.getOrNull()
                        val data = thumbnail ?: HomeContentCovers.fallback(entry.iconRes, entry.coverSlot)
                            ?: return@use
                        val stillAllowed = HomeContentAccess.withHost(uid) {
                            HomeContentAccess.grants.image(id, uid) != null
                        } == true
                        if (!stillAllowed) return@use
                        for (offset in data.indices step 16_384) {
                            signal?.throwIfCanceled()
                            if (HomeContentAccess.grants.image(id, uid) == null) return@use
                            output.write(data, offset, minOf(16_384, data.size - offset))
                        }
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            readEnd.close()
            writeEnd.close()
            throw FileNotFoundException()
        }
        return readEnd
    }

    override fun query(
        uri: Uri, projection: Array<String?>?, selection: String?, selectionArgs: Array<String?>?,
        sortOrder: String?
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String?>?): Int =
        throw UnsupportedOperationException()
    override fun update(
        uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String?>?
    ): Int = throw UnsupportedOperationException()

    companion object {
        private val transfers = ThreadPoolExecutor(
            2, 2, 0, TimeUnit.SECONDS, ArrayBlockingQueue(9)
        ) { task -> Thread(task, "GenTV cover transfer") }
    }
}
