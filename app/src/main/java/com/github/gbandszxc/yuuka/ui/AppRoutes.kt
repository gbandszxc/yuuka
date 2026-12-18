package com.github.gbandszxc.yuuka.ui

import android.view.View
import android.webkit.WebView
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.browser.SniffedMediaItem
import com.github.gbandszxc.yuuka.browser.WebJsDialogRequest
import com.github.gbandszxc.yuuka.browser.WebLinkContextTarget
import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import com.github.gbandszxc.yuuka.data.db.HistoryEntity
import com.github.gbandszxc.yuuka.data.db.QuickDialEntity
import com.github.gbandszxc.yuuka.data.repository.BrowserSettings
import com.github.gbandszxc.yuuka.data.repository.ClearDataSelection
import com.github.gbandszxc.yuuka.data.repository.HomeTextColor
import com.github.gbandszxc.yuuka.data.repository.SearchEngine
import com.github.gbandszxc.yuuka.data.repository.UserAccount
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import com.github.gbandszxc.yuuka.plugin.PluginRuntimeState
import com.github.gbandszxc.yuuka.plugin.ReaderArticle
import com.github.gbandszxc.yuuka.userscript.InstalledUserscript
import com.github.gbandszxc.yuuka.userscript.RegisteredMenuCommand

sealed interface AppRoute {
    data object Browser : AppRoute
    data class Bookmarks(val folderId: String? = null) : AppRoute
    data object History : AppRoute
    data object Downloads : AppRoute
    data object Userscripts : AppRoute
    data object Plugins : AppRoute
    data object Settings : AppRoute
    data object WebViewManager : AppRoute
    data object ProfileSync : AppRoute
    data object HelpFaq : AppRoute
}

data class BrowserWorkspaceState(
    val tabs: List<BrowserTabState>,
    val activeTab: BrowserTabState?,
    val activeWebView: WebView?,
    val settings: BrowserSettings,
    val accounts: List<UserAccount>,
    val activeAccount: UserAccount,
    val homeWallpaperPath: String?,
    val quickDials: List<QuickDialEntity>,
    val bookmarks: List<BookmarkEntity>,
    val history: List<HistoryEntity>,
    val enabledUserscripts: List<InstalledUserscript>,
    val menuCommands: List<RegisteredMenuCommand>,
    val pluginStates: Map<String, PluginRuntimeState>,
    val sniffedMedia: List<SniffedMediaItem>,
    val devToolsLogs: List<ConsoleLogEntry>,
    val canReopenClosedTab: Boolean,
    val isCurrentPageBookmarked: Boolean,
    val isCompactWidth: Boolean,
    val pendingLinkContext: WebLinkContextTarget?,
    val pendingJsDialog: WebJsDialogRequest?,
    val fullscreenVideoView: View?,
)

class BrowserWorkspaceActions(
    val onNavigateInput: (String) -> Unit,
    val onGoBack: () -> Unit,
    val onGoForward: () -> Unit,
    val onReload: () -> Unit,
    val onStopLoading: () -> Unit,
    val onGoHome: () -> Unit,
    val onCreateTab: (url: String?, isIncognito: Boolean) -> Unit,
    val onSelectTab: (String) -> Unit,
    val onCloseTab: (String) -> Unit,
    val onReopenClosedTab: () -> Unit,
    val onCloseAllIncognito: () -> Unit,
    val onToggleDesktopUa: () -> Unit,
    val onToggleBookmark: () -> Unit,
    val onAddQuickDial: (title: String, url: String) -> Unit,
    val onUpdateQuickDial: (id: String, title: String, url: String) -> Unit,
    val onDeleteQuickDial: (String) -> Unit,
    val onReorderQuickDials: (List<String>) -> Unit,
    val onSaveHomeWallpaper: suspend (ByteArray?, Int, HomeTextColor) -> Unit,
    val onClearHomeWallpaper: suspend () -> Unit,
    val onUpdateSettings: ((BrowserSettings) -> BrowserSettings) -> Unit,
    val onClearBrowsingData: (ClearDataSelection) -> Unit,
    val onSwitchSearchEngine: (SearchEngine) -> Unit,
    val onSwitchAccount: (String) -> Unit,
    val onCreateAccount: (nickname: String, bio: String, avatarBytes: ByteArray?) -> Unit,
    val onFindInPage: (String) -> Unit,
    val onFindNext: (Boolean) -> Unit,
    val onClearFindInPage: () -> Unit,
    val onInvokeMenuCommand: (String) -> Unit,
    val onExtractReaderArticle: ((ReaderArticle?) -> Unit) -> Unit,
    val onEvaluateJavascript: (String, (String?) -> Unit) -> Unit,
    val onClearDevToolsLogs: () -> Unit,
    val onDownloadMedia: (url: String, title: String) -> Unit,
    val onShareUrl: (title: String, url: String) -> Unit,
    val onDismissLinkContext: () -> Unit,
    val onDismissJsDialog: () -> Unit,
    val onExitFullscreenVideo: () -> Unit,
    val onCaptureThumbnail: () -> Unit,
    val onOpenRoute: (AppRoute) -> Unit,
    val onShowToast: (String) -> Unit,
)
