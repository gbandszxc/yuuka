package com.github.gbandszxc.yuuka.ui

import android.view.View
import android.webkit.WebView
import androidx.annotation.StringRes
import androidx.compose.runtime.State
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ai.AiProviderProfile
import com.github.gbandszxc.yuuka.ai.DevToolsTabAiState
import com.github.gbandszxc.yuuka.ai.JsApprovalDecision
import com.github.gbandszxc.yuuka.ai.JsApprovalMode
import com.github.gbandszxc.yuuka.ai.autofill.AutofillPrivacyMode
import com.github.gbandszxc.yuuka.ai.autofill.TabAutofillState
import com.github.gbandszxc.yuuka.ai.summary.SummaryMode
import com.github.gbandszxc.yuuka.ai.summary.TabSummaryState
import com.github.gbandszxc.yuuka.ai.translate.TabTranslateState
import com.github.gbandszxc.yuuka.ai.translate.TranslateColorTheme
import com.github.gbandszxc.yuuka.ai.translate.TranslateDisplayMode
import com.github.gbandszxc.yuuka.ai.translate.TranslateScope
import com.github.gbandszxc.yuuka.ai.translate.TranslateStylePreset
import com.github.gbandszxc.yuuka.ai.translate.TranslateTargetLang
import com.github.gbandszxc.yuuka.ai.userscript.TabUserscriptAiState
import com.github.gbandszxc.yuuka.browser.BrowserTabState
import com.github.gbandszxc.yuuka.browser.DevToolsNetworkEntry
import com.github.gbandszxc.yuuka.browser.PickedElementEvent
import com.github.gbandszxc.yuuka.browser.SniffedMediaItem
import com.github.gbandszxc.yuuka.browser.TabGroup
import com.github.gbandszxc.yuuka.browser.TabLayoutSnapshot
import com.github.gbandszxc.yuuka.browser.WebJsDialogRequest
import com.github.gbandszxc.yuuka.browser.WebLinkContextTarget
import com.github.gbandszxc.yuuka.data.db.BookmarkEntity
import com.github.gbandszxc.yuuka.data.db.HistoryEntity
import com.github.gbandszxc.yuuka.data.db.QuickDialEntity
import com.github.gbandszxc.yuuka.data.repository.AiConfigState
import com.github.gbandszxc.yuuka.data.repository.BrowserSettings
import com.github.gbandszxc.yuuka.data.repository.ClearDataSelection
import com.github.gbandszxc.yuuka.data.repository.HomeStyle
import com.github.gbandszxc.yuuka.data.repository.HomeTextColor
import com.github.gbandszxc.yuuka.data.repository.HomeWallpaper
import com.github.gbandszxc.yuuka.data.repository.ProfileVaultState
import com.github.gbandszxc.yuuka.data.repository.SearchEngine
import com.github.gbandszxc.yuuka.data.repository.SearchPreview
import com.github.gbandszxc.yuuka.data.repository.SiteSettings
import com.github.gbandszxc.yuuka.data.repository.UserAccount
import com.github.gbandszxc.yuuka.plugin.ConsoleLogEntry
import com.github.gbandszxc.yuuka.plugin.PluginRuntimeState
import com.github.gbandszxc.yuuka.plugin.ReaderArticle
import com.github.gbandszxc.yuuka.userscript.RegisteredMenuCommand
import com.github.gbandszxc.yuuka.userscript.UserscriptSummary
import okhttp3.HttpUrl

enum class SettingsCategory {
    ProfileSync,
    General,
    Appearance,
    Browsing,
    Privacy,
    Notifications,
    Extensions,
    Library,
    WebViewCore,
}

sealed interface BrowserTool {
    data class DevTools(val panel: DevToolsPanel = DevToolsPanel.Ai) : BrowserTool
    data object MediaSniffer : BrowserTool
    data object Translate : BrowserTool
    data object PageSummary : BrowserTool
    data object Autofill : BrowserTool
    data class AiUserscript(val repairScriptId: String? = null) : BrowserTool
}

enum class DevToolsPanel(@param:StringRes val labelRes: Int) {
    Ai(R.string.devtools_tab_ai),
    Console(R.string.devtools_tab_console),
    Elements(R.string.devtools_tab_elements),
    Network(R.string.devtools_tab_network),
    Storage(R.string.devtools_tab_storage),
}

sealed interface AppRoute {
    data object Browser : AppRoute
    data class Bookmarks(val folderId: String? = null) : AppRoute
    data object History : AppRoute
    data object Downloads : AppRoute
    data object Userscripts : AppRoute
    data object Plugins : AppRoute
    data object AdBlock : AppRoute
    data object AiModels : AppRoute
    data object AutofillProfiles : AppRoute
    data object Settings : AppRoute
    data class SettingsDetail(val category: SettingsCategory) : AppRoute
    data object OpenSourceCredits : AppRoute
    data object ProfileSync : AppRoute
    data object HelpFaq : AppRoute
}

data class BrowserWorkspaceSettings(
    val homeUrl: String,
    val homeStyle: HomeStyle,
    val homeShowLogo: Boolean,
    val homeSwipeToSearch: Boolean,
    val homeGridColumns: Int,
    val homeGridRows: Int,
    val homeTextColor: HomeTextColor,
    val wallpaper: HomeWallpaper,
    val menuActionIds: List<String>,
    val searchEngine: SearchEngine,
    val searchPreview: SearchPreview,
    val webPullToRefresh: Boolean,
    val sites: Map<String, SiteSettings>,
    val acceptCookies: Boolean,
    val blockThirdPartyCookies: Boolean,
    val textZoomPercent: Int,
)

fun BrowserSettings.workspaceSettings() = BrowserWorkspaceSettings(
    homeUrl = homeUrl,
    homeStyle = homeStyle,
    homeShowLogo = homeShowLogo,
    homeSwipeToSearch = homeSwipeToSearch,
    homeGridColumns = homeGridColumns,
    homeGridRows = homeGridRows,
    homeTextColor = homeTextColor,
    wallpaper = wallpaper,
    menuActionIds = menuActionIds,
    searchEngine = searchEngine,
    searchPreview = searchPreview,
    webPullToRefresh = webPullToRefresh,
    sites = sites,
    acceptCookies = acceptCookies,
    blockThirdPartyCookies = blockThirdPartyCookies,
    textZoomPercent = textZoomPercent,
)

data class BrowserWorkspaceState(
    val tabs: List<BrowserTabState>,
    val activeTab: BrowserTabState?,
    val activeWebView: WebView?,
    val thumbnailProvider: (String) -> android.graphics.Bitmap? = { null },
    val transitionFrameProvider: (String) -> android.graphics.Bitmap? = thumbnailProvider,
    val thumbnailVersion: Int = 0,
    val settings: BrowserWorkspaceSettings,
    val tabListMode: State<Boolean>,
    val activeAccount: UserAccount,
    val homeWallpaperPath: String?,
    val quickDials: List<QuickDialEntity>,
    val bookmarks: List<BookmarkEntity>,
    val history: List<HistoryEntity>,
    val scriptUpdates: Int,
    val menuCommands: List<RegisteredMenuCommand>,
    val pluginStates: Map<String, PluginRuntimeState>,
    val sniffedMedia: List<SniffedMediaItem>,
    val devToolsLogs: List<ConsoleLogEntry>,
    val devToolsNetwork: List<DevToolsNetworkEntry> = emptyList(),
    val aiConfigState: AiConfigState = AiConfigState(""),
    val devToolsAiTabState: DevToolsTabAiState? = null,
    val tabTranslateState: TabTranslateState? = null,
    val tabSummaryState: TabSummaryState? = null,
    val tabAutofillState: TabAutofillState? = null,
    val tabAiUserscriptState: TabUserscriptAiState? = null,
    val profileVaultState: ProfileVaultState = ProfileVaultState(""),
    val installedUserscripts: List<UserscriptSummary> = emptyList(),
    val pendingBrowserTool: Pair<Long, BrowserTool>? = null,
    val isRouteInteractive: Boolean = true,
    val pickedElement: PickedElementEvent? = null,
    val canReopenClosedTab: Boolean,
    val isCurrentPageBookmarked: Boolean,
    val isCompactWidth: Boolean,
    val pendingLinkContext: WebLinkContextTarget?,
    val pendingJsDialog: WebJsDialogRequest?,
    val fullscreenVideoView: View?,
) {
    val groupTabs = tabs.filter { it.group == activeTab?.group }
}

class BrowserWorkspaceActions(
    val onNavigateInput: (String) -> Unit,
    val onGoBack: () -> Unit,
    val onGoForward: () -> Unit,
    val onReload: () -> Unit,
    val onStopLoading: () -> Unit,
    val onGoHome: () -> Unit,
    val onToggleIncognito: () -> Unit,
    val onCreateTab: (url: String?, isIncognito: Boolean) -> Unit,
    val onCreateTabInGroup: (TabGroup) -> Unit,
    val onMoveTab: (String, TabGroup) -> Unit,
    val onReorderGroupTabs: (TabGroup, List<String>) -> Unit = { _, _ -> },
    val onMoveTabWithUndo: (String, TabGroup) -> TabLayoutSnapshot? = { _, _ -> null },
    val onGroupTabs: (List<String>, TabGroup) -> TabLayoutSnapshot? = { _, _ -> null },
    val onRestoreTabLayout: (TabLayoutSnapshot) -> Unit = {},
    val onRenameGroup: (TabGroup, String) -> Unit,
    val onSelectTab: (String) -> Unit,
    val onCloseTab: (String) -> Unit,
    val onReopenClosedTab: () -> Unit,
    val onCloseTabs: (Set<String>) -> Unit,
    val onToggleDesktopUa: () -> Unit,
    val onToggleBookmark: () -> Unit,
    val onAddQuickDial: (title: String, url: String, customIcon: String?) -> Unit,
    val onUpdateQuickDial: (id: String, title: String, url: String, customIcon: String?) -> Unit,
    val onDeleteQuickDial: (String) -> Unit,
    val onReorderQuickDials: (List<String>) -> Unit,
    val onEditHome: () -> Unit,
    val onUpdateSettings: ((BrowserSettings) -> BrowserSettings) -> Unit,
    val onUpdateSite: (String, (SiteSettings) -> SiteSettings) -> Unit,
    val onClearSiteData: (WebView, HttpUrl, ClearDataSelection) -> Unit,
    val onClearBrowsingData: (ClearDataSelection) -> Unit,
    val onSwitchSearchEngine: (SearchEngine) -> Unit,
    val onFindInPage: (String) -> Unit,
    val onFindNext: (Boolean) -> Unit,
    val onClearFindInPage: () -> Unit,
    val onInvokeMenuCommand: (String) -> Unit,
    val onExtractReaderArticle: ((ReaderArticle?) -> Unit) -> Unit,
    val onEvaluateJavascript: (String, (String?) -> Unit) -> Unit,
    val onExecuteDevToolsConsole: (String) -> Unit,
    val onClearDevToolsLogs: () -> Unit,
    val onClearDevToolsNetwork: () -> Unit,
    val onClearSniffedMedia: () -> Unit,
    val onRescanMedia: () -> Unit,
    val onEnsureDevToolsInjected: () -> Unit,
    val onStartElementPicker: () -> Unit,
    val onStopElementPicker: () -> Unit,
    val onConsumePickedElement: () -> Unit,
    val onSendAiMessage: (String) -> Unit = {},
    val onCancelAiRun: () -> Unit = {},
    val onRespondAiJsApproval: (toolCallId: String, decision: JsApprovalDecision) -> Unit = { _, _ -> },
    val onSetAiJsApprovalMode: (JsApprovalMode) -> Unit = {},
    val onSelectAiProfile: (String) -> Unit = {},
    val onSelectAiModel: (profileId: String, model: String) -> Unit = { _, _ -> },
    val onFetchAiModels: suspend (AiProviderProfile) -> Result<List<String>> = { Result.success(emptyList()) },
    val onAttachAiElement: (label: String, selector: String) -> Unit = { _, _ -> },
    val onClearAiAttachedElement: () -> Unit = {},
    val onAttachAiImage: (android.graphics.Bitmap) -> Unit = {},
    val onAttachAiScreenshot: () -> Unit = {},
    val onRemoveAiPendingImage: (String) -> Unit = {},
    val onNewAiSession: () -> Unit = {},
    val onSelectAiSession: (String) -> Unit = {},
    val onDeleteAiSession: (String) -> Unit = {},
    val onTranslateStartOrResume: () -> Unit = {},
    val onTranslateRetranslate: () -> Unit = {},
    val onTranslateClear: () -> Unit = {},
    val onTranslateDisplayMode: (TranslateDisplayMode) -> Unit = {},
    val onTranslateStylePreset: (TranslateStylePreset) -> Unit = {},
    val onTranslateColorTheme: (TranslateColorTheme) -> Unit = {},
    val onTranslateScope: (TranslateScope) -> Unit = {},
    val onTranslateGlossaryPass: (Boolean) -> Unit = {},
    val onTranslateTargetLang: (TranslateTargetLang) -> Unit = {},
    val onTranslateStop: () -> Unit = {},
    val onTranslateAddGlossary: (source: String, target: String) -> Unit = { _, _ -> },
    val onTranslateDeleteGlossary: (termId: String) -> Unit = {},
    val onSummarySelectMode: (SummaryMode) -> Unit = {},
    val onSummaryGenerate: (forceRefresh: Boolean) -> Unit = {},
    val onSummaryCancel: () -> Unit = {},
    val onSummaryJumpCitation: (anchorId: String) -> Unit = {},
    val onSummaryAskFollowUp: (question: String) -> Unit = {},
    val onAutofillSelectProfile: (String) -> Unit = {},
    val onAutofillPrivacyMode: (AutofillPrivacyMode) -> Unit = {},
    val onAutofillScan: () -> Unit = {},
    val onAutofillToggleProposal: (String) -> Unit = {},
    val onAutofillUpdateProposal: (String, String) -> Unit = { _, _ -> },
    val onAutofillApplySelected: () -> Unit = {},
    val onAiUserscriptSendMessage: (String) -> Unit = {},
    val onAiUserscriptCancel: () -> Unit = {},
    val onAiUserscriptSelectRepair: (String?, String?) -> Unit = { _, _ -> },
    val onAiUserscriptOpenForRepair: (String) -> Unit = {},
    val onAiUserscriptEditableCode: (String) -> Unit = {},
    val onAiUserscriptStartPreview: (onSuccess: () -> Unit) -> Unit = {},
    val onAiUserscriptRevertPreview: () -> Unit = {},
    val onAiUserscriptInstall: () -> Unit = {},
    val onAiUserscriptClearDraft: () -> Unit = {},
    val onAiUserscriptAttachElement: (label: String, selector: String) -> Unit = { _, _ -> },
    val onAiUserscriptClearAttachedElement: () -> Unit = {},
    val onAiUserscriptAttachImage: (android.graphics.Bitmap) -> Unit = {},
    val onAiUserscriptAttachScreenshot: () -> Unit = {},
    val onAiUserscriptRemovePendingImage: (String) -> Unit = {},
    val onAiUserscriptNewSession: () -> Unit = {},
    val onAiUserscriptSelectSession: (String) -> Unit = {},
    val onAiUserscriptDeleteSession: (String) -> Unit = {},
    val onAiUserscriptSelectModel: (profileId: String, model: String) -> Unit = { _, _ -> },
    val onConsumePendingBrowserTool: (Long) -> Unit = {},
    val onOpenUrlInNewTab: (String) -> Unit = {},
    val onDownloadMedia: (url: String, title: String) -> Unit,
    val onShareUrl: (title: String, url: String) -> Unit,
    val onDismissLinkContext: () -> Unit,
    val onDismissJsDialog: () -> Unit,
    val onExitFullscreenVideo: () -> Unit,
    val onExitApp: () -> Unit,
    val onCaptureThumbnail: () -> Unit,
    val onOpenRoute: (AppRoute) -> Unit,
    val onShowToast: (String) -> Unit,
)
