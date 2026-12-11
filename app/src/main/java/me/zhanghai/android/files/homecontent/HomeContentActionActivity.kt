package me.zhanghai.android.files.homecontent

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.OpenFileActivity
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.startActivitySafe

class HomeContentActionActivity : AppActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) runCatching { openAction(intent) }
        finish()
    }

    private fun openAction(intent: Intent) {
        val hasData = intent.data != null || intent.clipData != null || intent.selector != null
        if (!acceptsActionIntent(intent.action, hasData, intent.extras?.keySet())) return
        val id = intent.getStringExtra(ACTION_ID)
        if (!isOpaqueId(id)) return
        // Some launches do not expose the caller UID. Their one-time ID still has to match
        // a snapshot issued to the currently installed GenTV UID.
        val callerUid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            launchedFromUid.takeIf { it != Process.INVALID_UID }
        } else {
            null
        }
        HomeContentAccess.withHost(callerUid) { hostUid ->
            when (val target = HomeContentAccess.grants.takeAction(id, hostUid, callerUid)?.target) {
                is HomeTarget.Directory -> startActivitySafe(FileListActivity.createViewIntent(target.path))
                is HomeTarget.File -> startActivitySafe(
                    OpenFileActivity.createRecentOpenIntent(target.path, target.mimeType)
                )
                is HomeShortcut -> startActivitySafe(target.page.activity.createIntent())
                null -> Unit
            }
        }
    }
}
