package me.zhanghai.android.files.homecontent

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import me.zhanghai.android.files.R
import me.zhanghai.android.files.about.AboutActivity
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.ftpserver.FtpServerActivity
import me.zhanghai.android.files.settings.BookmarkDirectoryListActivity
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.settings.StandardDirectoryListActivity
import me.zhanghai.android.files.storage.AddStorageDialogActivity
import me.zhanghai.android.files.storage.StorageListActivity
import kotlin.reflect.KClass

internal data class HomeShortcutPage(
    @StringRes val titleRes: Int,
    @DrawableRes val iconRes: Int,
    val activity: KClass<out AppActivity>
)

internal val HomeShortcut.page: HomeShortcutPage
    get() = when (this) {
        HomeShortcut.ADD_STORAGE -> HomeShortcutPage(
            R.string.storage_add_storage_title, R.drawable.add_icon_white_24dp,
            AddStorageDialogActivity::class
        )
        HomeShortcut.STORAGES -> HomeShortcutPage(
            R.string.storage_list_title, R.drawable.sd_card_icon_white_24dp, StorageListActivity::class
        )
        HomeShortcut.FTP_SERVER -> HomeShortcutPage(
            R.string.ftp_server_title, R.drawable.shared_directory_icon_white_24dp, FtpServerActivity::class
        )
        HomeShortcut.BOOKMARKS -> HomeShortcutPage(
            R.string.settings_bookmark_directories_title, R.drawable.directory_icon_white_24dp,
            BookmarkDirectoryListActivity::class
        )
        HomeShortcut.STANDARD_FOLDERS -> HomeShortcutPage(
            R.string.settings_standard_directories_title, R.drawable.document_icon_white_24dp,
            StandardDirectoryListActivity::class
        )
        HomeShortcut.SETTINGS -> HomeShortcutPage(
            R.string.settings_title, R.drawable.settings_icon_white_24dp, SettingsActivity::class
        )
        HomeShortcut.ABOUT -> HomeShortcutPage(
            R.string.about_title, R.drawable.about_icon_white_24dp, AboutActivity::class
        )
    }
